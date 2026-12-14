package app.snackshot.domain.sync

import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.meal.SyncState
import app.snackshot.domain.meal.SyncStateRepository
import app.snackshot.domain.meal.SyncStatus
import java.time.Clock
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

/** How one sync run ended. The local meals are never changed by a failure. */
sealed interface SyncOutcome {
    /** Not connected: nothing to do. */
    data object LocalOnly : SyncOutcome

    data class Unavailable(val availability: HealthConnectAvailability) : SyncOutcome

    /** Connected, but saving meals is no longer allowed (revoked outside the app, F-19). */
    data object PermissionRevoked : SyncOutcome

    data class Done(
        val uploaded: Int,
        val deletedRemotely: Int,
        val imported: Int,
        val removedLocally: Int,
        /** Reading isn't allowed: meals go to Health Connect, nothing comes back ("Partly connected"). */
        val readAllowed: Boolean,
    ) : SyncOutcome

    data class Failed(val error: Throwable) : SyncOutcome
}

/**
 * Google Health Connect sync (F-20, WBS 8.2 and 8.3), doc 02 §4.5 and doc 10 "Sync and recovery".
 *
 * 1. Push: every meal waiting in the sync queue is upserted with its `clientRecordId` and
 *    `clientRecordVersion`; every local delete removes its record.
 * 2. Pull, when reading is allowed:
 *    - the first time (no changes token), a bootstrap import of Snackshot's own records that this
 *      device lacks, for example after a reinstall;
 *    - afterwards, `getChanges`: a record deleted in Health Connect is deleted here too.
 *
 * Only Snackshot's own records are read: records of other apps can't be updated or deleted by
 * Snackshot, so importing them would duplicate them on the next upload. The local database stays
 * the source of truth (doc 02 §3.4).
 */
class HealthConnectSync(
    private val gateway: HealthConnectGateway,
    private val meals: MealRepository,
    private val syncStates: SyncStateRepository,
    private val store: HealthConnectStateStore,
    private val clock: Clock,
    private val zone: () -> ZoneId,
) {
    suspend fun sync(): SyncOutcome {
        val state = store.state.first()
        if (state.choice != HealthConnectChoice.CONNECTED) return SyncOutcome.LocalOnly
        val availability = gateway.availability()
        if (availability != HealthConnectAvailability.AVAILABLE) return SyncOutcome.Unavailable(availability)
        return try {
            val granted = gateway.granted()
            if (HealthPermission.WRITE_NUTRITION !in granted) return SyncOutcome.PermissionRevoked
            val (uploaded, deleted) = push()
            val readAllowed = HealthPermission.READ_NUTRITION in granted
            val (imported, removed) = if (readAllowed) pull(state.changesToken) else 0 to 0
            store.update { it.copy(lastSyncAt = clock.instant()) }
            SyncOutcome.Done(uploaded, deleted, imported, removed, readAllowed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            // Reading while the app isn't on screen (for example behind the lock screen) is refused
            // too: that is retried next time. Anything else means access was taken away between the
            // permission check and the write, or Android blocks it although the permission shows as
            // granted: the user has to allow it again.
            if (e.message.orEmpty().contains("foreground", ignoreCase = true)) SyncOutcome.Failed(e) else SyncOutcome.PermissionRevoked
        } catch (e: Exception) {
            SyncOutcome.Failed(e)
        }
    }

    private suspend fun push(): Pair<Int, Int> {
        val pending = syncStates.pending()
        val uploads = pending.filter { it.status == SyncStatus.PENDING_UPSERT }
            .mapNotNull { s -> meals.getMeal(s.mealId)?.let { s to it.toUpload(s) } }
        uploads.chunked(BATCH).forEach { batch ->
            val ids = gateway.upsert(batch.map { it.second })
            batch.zip(ids).forEach { (pair, recordId) ->
                syncStates.markUploaded(pair.first.mealId, pair.first.clientRecordVersion, recordId)
            }
        }
        val deletes = pending.filter { it.status == SyncStatus.PENDING_DELETE }
        deletes.chunked(BATCH).forEach { batch ->
            gateway.delete(batch.map { it.clientRecordId })
            batch.forEach { syncStates.markRemoteDeleted(it.mealId) }
        }
        return uploads.size to deletes.size
    }

    private suspend fun pull(token: String?): Pair<Int, Int> {
        if (token == null) return bootstrap() to 0
        var imported = 0
        var removed = 0
        var next: String = token
        do {
            val page = gateway.changes(next)
            if (page.tokenExpired) {
                store.update { it.copy(changesToken = null) }
                return bootstrap() + imported to removed
            }
            page.upserts.forEach { if (import(it)) imported++ }
            page.deletedRecordIds.forEach { recordId ->
                val local = syncStates.findByHealthConnectId(recordId) ?: return@forEach
                meals.deleteRemovedInHealthConnect(local.mealId)
                removed++
            }
            next = page.nextToken
            store.update { it.copy(changesToken = next) }
        } while (page.hasMore)
        return imported to removed
    }

    /** First connected use, or after the token expired: restore Snackshot's own records this device lacks. */
    private suspend fun bootstrap(): Int {
        // The token comes first, so a change made while reading is pulled next time instead of lost.
        val token = gateway.changesToken()
        val imported = gateway.readOwn().count { import(it) }
        store.update { it.copy(changesToken = token) }
        return imported
    }

    /** Imports a Snackshot record that this device doesn't know; returns whether it did. */
    private suspend fun import(remote: RemoteNutrition): Boolean {
        val id = remote.clientRecordId?.takeIf { it.startsWith(SyncState.CLIENT_RECORD_PREFIX) }
            ?.removePrefix(SyncState.CLIENT_RECORD_PREFIX)?.takeIf { it.isNotBlank() } ?: return false
        if (syncStates.get(MealId(id)) != null || meals.getMeal(MealId(id)) != null) return false
        val energy = remote.values.energyKcal ?: return false
        val z = zone()
        val entry = MealEntry(
            id = MealId(id),
            // Health Connect keeps no portion weight or photo, so a restored meal is a Quick add entry.
            source = MealSource.QUICK_ADD,
            name = remote.name.orEmpty(),
            mealType = remote.mealType ?: MealType.suggestFor(remote.eatenAt.atZone(z).toLocalTime()),
            eatenAt = remote.eatenAt,
            zoneOffset = remote.zoneOffset ?: z.rules.getOffset(remote.eatenAt),
            grams = null,
            values = remote.values.copy(energyKcal = energy),
            imageRef = null,
            confidence = null,
            edit = null,
            createdAt = remote.lastModified,
            updatedAt = remote.lastModified,
        )
        meals.restoreFromHealthConnect(entry, remote.clientRecordVersion, remote.recordId)
        return true
    }

    private fun MealEntry.toUpload(state: SyncState) = NutritionUpload(
        clientRecordId = state.clientRecordId,
        clientRecordVersion = state.clientRecordVersion,
        name = name,
        mealType = mealType,
        eatenAt = eatenAt,
        zoneOffset = zoneOffset,
        values = values,
    )

    private companion object {
        /** Health Connect writes up to 1,000 records per call; smaller batches keep each call quick. */
        const val BATCH = 100
    }
}

package app.snackshot.domain.meal

import java.time.Instant
import kotlinx.coroutines.flow.Flow

/** The local meal log, the app's source of truth (doc 08). */
interface MealRepository {
    /** Meals eaten in `[from, until)`, newest first. Emits again on every save or delete. */
    fun observeMeals(from: Instant, until: Instant): Flow<List<MealEntry>>

    fun observeMeal(id: MealId): Flow<MealEntry?>

    suspend fun getMeal(id: MealId): MealEntry?

    /**
     * The grams of the most recently saved meal named [name], ignoring case, or null when no meal
     * with that name has grams. Portion calibration uses it (WBS 6.5).
     */
    suspend fun lastGramsFor(name: String): Double?

    /** When the oldest saved meal was eaten, or null with no meals: S-14 stops loading older days there. */
    suspend fun oldestEatenAt(): Instant?

    /** When every saved meal was eaten, oldest first: the S-12 period picker lists periods with data. */
    fun observeEatenTimes(): Flow<List<Instant>>

    /**
     * Creates or replaces the meal and marks it for Health Connect upload in the same
     * transaction. Saving a deleted meal again (undo) brings it back with a newer version.
     */
    suspend fun save(entry: MealEntry)

    /** Deletes the meal; a meal already in Health Connect stays queued for a remote delete. */
    suspend fun delete(id: MealId)

    /**
     * Health Connect sync (WBS 8.3): a meal restored from Snackshot's own Health Connect record,
     * saved as already synced at [clientRecordVersion], so it is not uploaded again.
     */
    suspend fun restoreFromHealthConnect(entry: MealEntry, clientRecordVersion: Long, healthConnectRecordId: String)

    /** The meal's record was deleted in Health Connect: delete it here without queuing a remote delete. */
    suspend fun deleteRemovedInHealthConnect(id: MealId)
}

/** Health Connect sync bookkeeping, used by the sync engine (WBS 8.2). */
interface SyncStateRepository {
    suspend fun get(mealId: MealId): SyncState?

    /** Meals waiting for an upsert or a remote delete, oldest change first. */
    suspend fun pending(): List<SyncState>

    /** Records a finished upload; see [SyncState.uploaded]. No-op if the meal has no sync state. */
    suspend fun markUploaded(mealId: MealId, uploadedVersion: Long, healthConnectRecordId: String)

    /** Forgets a meal whose remote delete finished, unless it was saved again meanwhile. */
    suspend fun markRemoteDeleted(mealId: MealId)

    /** The meal whose Health Connect record has this id, for a deletion that came from Health Connect. */
    suspend fun findByHealthConnectId(healthConnectRecordId: String): SyncState?
}

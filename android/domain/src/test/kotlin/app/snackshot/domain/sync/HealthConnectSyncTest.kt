package app.snackshot.domain.sync

import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.meal.SyncState
import app.snackshot.domain.meal.SyncStateRepository
import app.snackshot.domain.meal.SyncStatus
import app.snackshot.domain.nutrition.NutritionValues
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HealthConnectSyncTest {
    private val now = Instant.parse("2026-12-01T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val local = InMemoryMeals(clock)
    private val gateway = FakeGateway()
    private val store = FakeStore()
    private val sync = HealthConnectSync(gateway, local, local, store, clock) { ZoneId.of("Europe/Belgrade") }

    private fun meal(id: String, kcal: Double = 450.0) = MealEntry(
        id = MealId(id),
        source = MealSource.QUICK_ADD,
        name = "Meal $id",
        mealType = MealType.LUNCH,
        eatenAt = now.minusSeconds(3600),
        zoneOffset = ZoneOffset.ofHours(1),
        grams = null,
        values = NutritionValues(kcal, 10.0, 50.0, 5.0),
        imageRef = null,
        confidence = null,
        edit = null,
        createdAt = now,
        updatedAt = now,
    )

    private fun connect() {
        store.value = HealthConnectState(choice = HealthConnectChoice.CONNECTED)
    }

    private fun outcome() = runBlocking { sync.sync() }

    @Test
    fun `local-only mode does nothing`() {
        runBlocking { local.save(meal("a")) }

        assertEquals(SyncOutcome.LocalOnly, outcome())
        assertTrue(gateway.records.isEmpty())
    }

    @Test
    fun `an unavailable Health Connect and a revoked permission keep every local meal`() {
        connect()
        runBlocking { local.save(meal("a")) }

        gateway.available = HealthConnectAvailability.UPDATE_REQUIRED
        assertEquals(SyncOutcome.Unavailable(HealthConnectAvailability.UPDATE_REQUIRED), outcome())

        gateway.available = HealthConnectAvailability.AVAILABLE
        gateway.permissions = setOf(HealthPermission.READ_NUTRITION)
        assertEquals(SyncOutcome.PermissionRevoked, outcome())
        assertNotNull(runBlocking { local.getMeal(MealId("a")) })
        assertEquals(SyncStatus.PENDING_UPSERT, runBlocking { local.get(MealId("a")) }!!.status)
    }

    @Test
    fun `a write Android refuses although the permission shows as granted is reported as access turned off`() {
        connect()
        runBlocking { local.save(meal("a")) }
        gateway.denyWrites = true

        assertEquals(SyncOutcome.PermissionRevoked, outcome())
        assertEquals(SyncStatus.PENDING_UPSERT, runBlocking { local.get(MealId("a")) }!!.status)

        // Refused only because the app isn't on screen: a failed sync, retried next time.
        gateway.denyWrites = false
        gateway.inBackground = true
        assertTrue(outcome() is SyncOutcome.Failed)
    }

    @Test
    fun `saved meals are upserted with their client record id and version, and edits raise the version`() {
        connect()
        runBlocking { local.save(meal("a")) }

        val first = outcome()
        assertEquals(1, (first as SyncOutcome.Done).uploaded)
        val record = gateway.records.getValue("snackshot-meal-a")
        assertEquals(1L, record.clientRecordVersion)
        assertEquals(SyncStatus.SYNCED, runBlocking { local.get(MealId("a")) }!!.status)

        runBlocking { local.save(meal("a", kcal = 500.0)) }
        outcome()
        assertEquals(2L, gateway.records.getValue("snackshot-meal-a").clientRecordVersion)
        assertEquals(500.0, gateway.records.getValue("snackshot-meal-a").values.energyKcal)
        assertEquals(2, gateway.upserts, "nothing is uploaded twice")
    }

    @Test
    fun `a local delete removes the record and then the sync metadata`() {
        connect()
        runBlocking { local.save(meal("a")) }
        outcome()

        runBlocking { local.delete(MealId("a")) }
        val done = outcome() as SyncOutcome.Done

        assertEquals(1, done.deletedRemotely)
        assertTrue(gateway.records.isEmpty())
        assertNull(runBlocking { local.get(MealId("a")) })
    }

    @Test
    fun `the first connected sync restores Snackshot's own records this device lacks`() {
        connect()
        gateway.records["snackshot-meal-old"] = upload("snackshot-meal-old", version = 3)
        gateway.records["other-app-1"] = upload("other-app-1", version = 1)

        val done = outcome() as SyncOutcome.Done

        assertEquals(1, done.imported)
        val restored = runBlocking { local.getMeal(MealId("old")) }!!
        assertEquals(MealSource.QUICK_ADD, restored.source)
        assertEquals(SyncStatus.SYNCED, runBlocking { local.get(MealId("old")) }!!.status)
        assertEquals(3L, runBlocking { local.get(MealId("old")) }!!.clientRecordVersion)
        assertNull(runBlocking { local.getMeal(MealId("other-app-1")) }, "other apps' records are not imported")
        assertNotNull(store.value.changesToken)
        assertEquals(0, gateway.upserts, "restored meals are not uploaded again")
    }

    @Test
    fun `a record deleted in Health Connect is deleted here without a remote delete`() {
        connect()
        runBlocking { local.save(meal("a")) }
        outcome()

        gateway.deleteInHealthConnect("snackshot-meal-a")
        val done = outcome() as SyncOutcome.Done

        assertEquals(1, done.removedLocally)
        assertNull(runBlocking { local.getMeal(MealId("a")) })
        assertNull(runBlocking { local.get(MealId("a")) })
        assertEquals(0, gateway.deletes)
    }

    @Test
    fun `an expired changes token starts over with a full read`() {
        connect()
        outcome()
        gateway.records["snackshot-meal-b"] = upload("snackshot-meal-b", version = 1)
        gateway.expireToken = true

        val done = outcome() as SyncOutcome.Done

        assertEquals(1, done.imported)
        assertNotNull(runBlocking { local.getMeal(MealId("b")) })
    }

    @Test
    fun `without reading only the push runs`() {
        connect()
        gateway.permissions = setOf(HealthPermission.WRITE_NUTRITION)
        gateway.records["snackshot-meal-old"] = upload("snackshot-meal-old", version = 1)
        runBlocking { local.save(meal("a")) }

        val done = outcome() as SyncOutcome.Done

        assertEquals(false, done.readAllowed)
        assertEquals(1, done.uploaded)
        assertNull(runBlocking { local.getMeal(MealId("old")) })
    }

    @Test
    fun `a failed call is reported and leaves the meal waiting`() {
        connect()
        runBlocking { local.save(meal("a")) }
        gateway.failUpsert = true

        assertInstanceOf(SyncOutcome.Failed::class.java, outcome())
        assertEquals(SyncStatus.PENDING_UPSERT, runBlocking { local.get(MealId("a")) }!!.status)
        assertNull(store.value.lastSyncAt)
    }

    private fun upload(clientId: String, version: Long) = NutritionUpload(
        clientRecordId = clientId,
        clientRecordVersion = version,
        name = "Soup",
        mealType = MealType.DINNER,
        eatenAt = now.minusSeconds(86_400),
        zoneOffset = ZoneOffset.ofHours(1),
        values = NutritionValues(300.0, 20.0, 30.0, 10.0),
    )

    // ---------------------------------------------------------------- Fakes

    private class FakeStore : HealthConnectStateStore {
        private val flow = MutableStateFlow(HealthConnectState())
        var value: HealthConnectState
            get() = flow.value
            set(v) {
                flow.value = v
            }
        override val state: Flow<HealthConnectState> = flow

        override suspend fun update(transform: (HealthConnectState) -> HealthConnectState) {
            flow.value = transform(flow.value)
        }
    }

    /** Health Connect for Snackshot's records, keyed by client record id; ids are "hc-<clientId>". */
    private class FakeGateway : HealthConnectGateway {
        var available = HealthConnectAvailability.AVAILABLE
        var permissions = HealthPermission.entries.toSet()
        val records = linkedMapOf<String, NutritionUpload>()
        private val pendingDeletions = mutableListOf<String>()
        var upserts = 0
        var deletes = 0
        var failUpsert = false
        var denyWrites = false
        var inBackground = false
        var expireToken = false

        override fun availability() = available

        override suspend fun granted() = permissions

        override suspend fun upsert(records: List<NutritionUpload>): List<String> {
            if (inBackground) throw SecurityException("app must be in foreground to call insertRecords method")
            if (failUpsert) error("Health Connect is busy")
            if (denyWrites) throw SecurityException("Caller requires android.permission.health.WRITE_NUTRITION")
            upserts += records.size
            records.forEach { r ->
                val existing = this.records[r.clientRecordId]
                if (existing == null || r.clientRecordVersion > existing.clientRecordVersion) this.records[r.clientRecordId] = r
            }
            return records.map { "hc-${it.clientRecordId}" }
        }

        override suspend fun delete(clientRecordIds: List<String>) {
            deletes += clientRecordIds.size
            clientRecordIds.forEach { records.remove(it) }
        }

        fun deleteInHealthConnect(clientId: String) {
            records.remove(clientId)
            pendingDeletions += "hc-$clientId"
        }

        override suspend fun readOwn() = records.values.filter { it.clientRecordId.startsWith(SyncState.CLIENT_RECORD_PREFIX) }.map {
            RemoteNutrition(
                recordId = "hc-${it.clientRecordId}",
                clientRecordId = it.clientRecordId,
                clientRecordVersion = it.clientRecordVersion,
                name = it.name,
                mealType = it.mealType,
                eatenAt = it.eatenAt,
                zoneOffset = it.zoneOffset,
                values = it.values,
                lastModified = it.eatenAt,
            )
        }

        override suspend fun changesToken() = "token-${records.size}"

        override suspend fun changes(token: String): RemoteChanges {
            if (expireToken) {
                expireToken = false
                return RemoteChanges(emptyList(), emptyList(), token, hasMore = false, tokenExpired = true)
            }
            val deleted = pendingDeletions.toList()
            pendingDeletions.clear()
            return RemoteChanges(emptyList(), deleted, "$token+", hasMore = false, tokenExpired = false)
        }
    }

    /** Meals and their sync metadata in memory, with the same rules as the Room repositories. */
    private class InMemoryMeals(private val clock: Clock) :
        MealRepository,
        SyncStateRepository {
        private val meals = linkedMapOf<MealId, MealEntry>()
        private val states = linkedMapOf<MealId, SyncState>()

        override fun observeMeals(from: Instant, until: Instant): Flow<List<MealEntry>> = MutableStateFlow(meals.values.toList()).map { it }

        override fun observeMeal(id: MealId): Flow<MealEntry?> = MutableStateFlow(meals[id])

        override suspend fun getMeal(id: MealId) = meals[id]

        override suspend fun lastGramsFor(name: String): Double? = null

        override suspend fun oldestEatenAt(): Instant? = meals.values.minOfOrNull { it.eatenAt }

        override fun observeEatenTimes(): Flow<List<Instant>> = MutableStateFlow(meals.values.map { it.eatenAt }.sorted())

        override suspend fun save(entry: MealEntry) {
            meals[entry.id] = entry
            states[entry.id] = states[entry.id]?.edited() ?: SyncState.newMeal(entry.id)
        }

        override suspend fun delete(id: MealId) {
            meals.remove(id)
            val next = states[id]?.deleted()
            if (next == null) states.remove(id) else states[id] = next
        }

        override suspend fun restoreFromHealthConnect(entry: MealEntry, clientRecordVersion: Long, healthConnectRecordId: String) {
            meals[entry.id] = entry
            states[entry.id] =
                SyncState(entry.id, SyncState.clientRecordIdFor(entry.id), clientRecordVersion, SyncStatus.SYNCED, healthConnectRecordId)
        }

        override suspend fun deleteRemovedInHealthConnect(id: MealId) {
            meals.remove(id)
            states.remove(id)
        }

        override suspend fun get(mealId: MealId) = states[mealId]

        override suspend fun pending() = states.values.filter { it.status != SyncStatus.SYNCED }

        override suspend fun markUploaded(mealId: MealId, uploadedVersion: Long, healthConnectRecordId: String) {
            states[mealId]?.let { states[mealId] = it.uploaded(uploadedVersion, healthConnectRecordId) }
        }

        override suspend fun markRemoteDeleted(mealId: MealId) {
            if (states[mealId]?.status == SyncStatus.PENDING_DELETE) states.remove(mealId)
        }

        override suspend fun findByHealthConnectId(healthConnectRecordId: String) =
            states.values.firstOrNull { it.healthConnectRecordId == healthConnectRecordId }
    }
}

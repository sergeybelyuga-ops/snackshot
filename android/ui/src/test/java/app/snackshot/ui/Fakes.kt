package app.snackshot.ui

import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AiAccess
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.AiAccessStatus
import app.snackshot.domain.access.PendingPictureReports
import app.snackshot.domain.access.PictureAllowance
import app.snackshot.domain.access.TrialNotices
import app.snackshot.domain.meal.MealEdit
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.meal.PendingMeal
import app.snackshot.domain.meal.PendingMealStore
import app.snackshot.domain.nutrition.GoalsRepository
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.domain.settings.EntryMethod
import app.snackshot.domain.settings.EntryMethodStore
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

val TEST_ZONE: ZoneId = ZoneId.of("Europe/Belgrade")

/** 27 Nov 2026, 13:00 in Belgrade. */
val TEST_NOW: Instant = Instant.parse("2026-11-27T12:00:00Z")

class MutableClock(var now: Instant = TEST_NOW) : Clock() {
    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId?): Clock = object : Clock() {
        override fun instant() = now

        override fun getZone() = zone

        override fun withZone(zone: ZoneId?) = this@MutableClock.withZone(zone)
    }
}

class FakeMealRepository(initial: List<MealEntry> = emptyList()) : MealRepository {
    val meals = MutableStateFlow(initial)

    override fun observeMeals(from: Instant, until: Instant): Flow<List<MealEntry>> =
        meals.map { list -> list.filter { !it.eatenAt.isBefore(from) && it.eatenAt.isBefore(until) }.sortedByDescending { it.eatenAt } }

    override fun observeMeal(id: MealId): Flow<MealEntry?> = meals.map { list -> list.firstOrNull { it.id == id } }

    override suspend fun getMeal(id: MealId): MealEntry? = meals.value.firstOrNull { it.id == id }

    override suspend fun oldestEatenAt(): Instant? = meals.value.minOfOrNull { it.eatenAt }

    override fun observeEatenTimes(): Flow<List<Instant>> = meals.map { list -> list.map { it.eatenAt }.sorted() }

    override suspend fun lastGramsFor(name: String): Double? =
        meals.value.filter { it.name.equals(name.trim(), ignoreCase = true) && it.grams != null }.maxByOrNull { it.updatedAt }?.grams

    override suspend fun save(entry: MealEntry) {
        meals.value = meals.value.filterNot { it.id == entry.id } + entry
    }

    override suspend fun delete(id: MealId) {
        meals.value = meals.value.filterNot { it.id == id }
    }

    override suspend fun restoreFromHealthConnect(entry: MealEntry, clientRecordVersion: Long, healthConnectRecordId: String) = save(entry)

    override suspend fun deleteRemovedInHealthConnect(id: MealId) = delete(id)
}

class FakeGoals(initial: NutritionGoals = NutritionGoals.NONE) : GoalsRepository {
    val state = MutableStateFlow(initial)
    override val goals: Flow<NutritionGoals> = state

    override suspend fun setGoals(goals: NutritionGoals) {
        state.value = goals
    }
}

class FakeAccess : AiAccessRepository {
    val state = MutableStateFlow<AiAccess?>(null)
    var next: AccessCheck = AccessCheck.Available(access())

    /** When set, ensureAccess waits for it (to test a slow broker). */
    var gate: CompletableDeferred<Unit>? = null
    var ensureCalls = 0
    var refreshCalls = 0

    override val access: Flow<AiAccess?> = state

    override suspend fun ensureAccess(): AccessCheck {
        ensureCalls++
        gate?.await()
        return next
    }

    /** What [refreshIfStale] answers; null means "not provisioned yet". */
    var refreshResult: AccessCheck? = null

    override suspend fun refreshIfStale(): AccessCheck? {
        refreshCalls++
        return refreshResult
    }

    var refreshNowCalls = 0

    override suspend fun refreshNow(): AccessCheck? {
        refreshNowCalls++
        return refreshResult
    }

    val reported = mutableListOf<String>()

    override suspend fun reportPicture(requestId: String): AccessCheck {
        reported += requestId
        return next
    }

    var profileOk = true
    val profiles = mutableListOf<Pair<String, String>>()

    override suspend fun updateProfile(language: String, country: String): Boolean {
        profiles += language to country
        return profileOk
    }

    var deleteOk = true
    var deleteCalls = 0

    override suspend fun deleteAccount(): Boolean {
        deleteCalls++
        return deleteOk
    }

    companion object {
        fun access(status: AiAccessStatus = AiAccessStatus.TRIAL, used: Int = 0, aiEnabled: Boolean = true) =
            AiAccess(status, null, PictureAllowance(used, 90), isTest = true, aiEnabled = aiEnabled, checkedAt = TEST_NOW)
    }
}

class FakePendingReports : PendingPictureReports {
    val ids = linkedSetOf<String>()

    override suspend fun all(): Set<String> = ids.toSet()

    override suspend fun add(requestId: String) {
        ids += requestId
    }

    override suspend fun remove(requestId: String) {
        ids -= requestId
    }
}

class FakeTrialNotices : TrialNotices {
    val shown = MutableStateFlow(false)
    override val headsUpShown: Flow<Boolean> = shown

    override suspend fun markHeadsUpShown() {
        shown.value = true
    }
}

fun quickAddMeal(
    id: String,
    eatenAt: Instant,
    kcal: Double,
    name: String = "Meal $id",
    protein: Double? = null,
    carbs: Double? = null,
    fat: Double? = null,
) = MealEntry(
    id = MealId(id),
    source = MealSource.QUICK_ADD,
    name = name,
    mealType = MealType.LUNCH,
    eatenAt = eatenAt,
    zoneOffset = TEST_ZONE.rules.getOffset(eatenAt),
    grams = null,
    values = NutritionValues(kcal, protein, carbs, fat),
    imageRef = null,
    confidence = null,
    edit = null,
    createdAt = eatenAt,
    updatedAt = eatenAt,
)

/** An AI result, for rows that show a photo source. */
fun photoMeal(id: String, eatenAt: Instant, kcal: Double) = quickAddMeal(id, eatenAt, kcal).copy(
    source = MealSource.PHOTO,
    grams = 250.0,
    values = NutritionValues(kcal, 10.0, 20.0, 5.0),
    confidence = 0.9,
    edit = MealEdit.NONE,
)

/** The pending meal flow in memory; [discarded] and [completed] count the endings. */
class FakePendingMeals(initial: PendingMeal? = null) : PendingMealStore {
    val state = MutableStateFlow(initial)
    var completed = 0
    var discarded = 0

    override val pending: Flow<PendingMeal?> = state

    override suspend fun save(meal: PendingMeal) {
        state.value = meal
    }

    override suspend fun complete() {
        completed++
        state.value = null
    }

    override suspend fun discard() {
        discarded++
        state.value = null
    }
}

/** Processed photos in a temporary folder. */
class FakeImages(private val dir: java.io.File) : MealImageStore {
    override suspend fun newCaptureFile(): java.io.File = java.io.File.createTempFile("capture", ".jpg", dir)

    override suspend fun deleteCapture(file: java.io.File) {
        file.delete()
    }

    override suspend fun saveProcessed(jpeg: ByteArray): String {
        val name = "meal-images/${java.util.UUID.randomUUID()}.jpg"
        java.io.File(dir, name).apply { parentFile?.mkdirs() }.writeBytes(jpeg)
        return name
    }

    override fun fileFor(ref: String): java.io.File? = java.io.File(dir, ref).takeIf { it.isFile }

    override suspend fun delete(ref: String) {
        java.io.File(dir, ref).delete()
    }
}

/** A fresh empty directory for [FakeImages] in tests without a TemporaryFolder rule. */
fun tmpDir(): java.io.File = kotlin.io.path.createTempDirectory("snackshot-test").toFile().apply { deleteOnExit() }

/** Health Connect state kept in memory. */
class FakeHealthConnectStore(initial: app.snackshot.domain.sync.HealthConnectState = app.snackshot.domain.sync.HealthConnectState()) :
    app.snackshot.domain.sync.HealthConnectStateStore {
    val value = MutableStateFlow(initial)
    override val state: Flow<app.snackshot.domain.sync.HealthConnectState> = value

    override suspend fun update(transform: (app.snackshot.domain.sync.HealthConnectState) -> app.snackshot.domain.sync.HealthConnectState) {
        value.value = transform(value.value)
    }
}

/** Sync progress a test sets directly. */
class FakeSyncProgress : app.snackshot.ui.healthconnect.SyncProgressSource {
    override val progress = MutableStateFlow(app.snackshot.ui.healthconnect.SyncProgress())
    var syncs = 0
    var outcome: app.snackshot.domain.sync.SyncOutcome = app.snackshot.domain.sync.SyncOutcome.Done(0, 0, 0, 0, readAllowed = true)

    override suspend fun syncNow(): app.snackshot.domain.sync.SyncOutcome {
        syncs++
        return outcome
    }
}

/** Health Connect that is available with nothing granted, and records nothing. */
class FakeHealthConnectGateway : app.snackshot.domain.sync.HealthConnectGateway {
    var available = app.snackshot.domain.sync.HealthConnectAvailability.AVAILABLE
    var permissions = emptySet<app.snackshot.domain.sync.HealthPermission>()

    override fun availability() = available

    override suspend fun granted() = permissions

    override suspend fun upsert(records: List<app.snackshot.domain.sync.NutritionUpload>) = records.map { "hc-${it.clientRecordId}" }

    override suspend fun delete(clientRecordIds: List<String>) = Unit

    override suspend fun readOwn() = emptyList<app.snackshot.domain.sync.RemoteNutrition>()

    override suspend fun changesToken() = "token"

    override suspend fun changes(token: String) =
        app.snackshot.domain.sync.RemoteChanges(emptyList(), emptyList(), token, hasMore = false, tokenExpired = false)
}

/** No meal waits for Health Connect. */
class FakeSyncStates : app.snackshot.domain.meal.SyncStateRepository {
    override suspend fun get(mealId: MealId) = null

    override suspend fun pending() = emptyList<app.snackshot.domain.meal.SyncState>()

    override suspend fun markUploaded(mealId: MealId, uploadedVersion: Long, healthConnectRecordId: String) = Unit

    override suspend fun markRemoteDeleted(mealId: MealId) = Unit

    override suspend fun findByHealthConnectId(healthConnectRecordId: String) = null
}

class FakeSettings(initial: app.snackshot.domain.settings.AppSettings = app.snackshot.domain.settings.AppSettings()) :
    app.snackshot.domain.settings.SettingsRepository {
    val value = MutableStateFlow(initial)
    override val settings: Flow<app.snackshot.domain.settings.AppSettings> = value

    override suspend fun setProductMetricsEnabled(enabled: Boolean) {
        value.value = value.value.copy(productMetricsEnabled = enabled)
    }

    override suspend fun setTheme(theme: app.snackshot.domain.settings.ThemePreference) {
        value.value = value.value.copy(theme = theme)
    }

    override suspend fun setRecognitionLocale(language: String?, country: String?) {
        value.value = value.value.copy(recognitionLanguage = language, recognitionCountry = country)
    }

    override suspend fun setImageRetention(choice: app.snackshot.domain.settings.ImageRetentionChoice) {
        value.value = value.value.copy(imageRetention = choice)
    }
}

class FakeMetricsStore : app.snackshot.domain.metrics.MetricsStore {
    val counters = mutableMapOf<Pair<java.time.LocalDate, app.snackshot.domain.metrics.MetricCounter>, Long>()
    val samples = mutableMapOf<Pair<java.time.LocalDate, app.snackshot.domain.metrics.MetricSample>, MutableList<Long>>()
    var deletedAll = 0

    override suspend fun increment(day: java.time.LocalDate, counter: app.snackshot.domain.metrics.MetricCounter, by: Long) {
        counters[day to counter] = (counters[day to counter] ?: 0) + by
    }

    override suspend fun addSample(day: java.time.LocalDate, sample: app.snackshot.domain.metrics.MetricSample, value: Long) {
        samples.getOrPut(day to sample) { mutableListOf() } += value
    }

    override suspend fun daysBefore(today: java.time.LocalDate) =
        (counters.keys.map { it.first } + samples.keys.map { it.first }).distinct().filter { it < today }.sorted()

    override suspend fun dailyMetrics(day: java.time.LocalDate) = app.snackshot.domain.metrics.DailyMetrics(
        day,
        counters.filterKeys { it.first == day }.mapKeys { it.key.second },
        samples.filterKeys { it.first == day }.mapKeys { it.key.second }.mapValues { it.value.toList() },
    )

    override suspend fun deleteDay(day: java.time.LocalDate) {
        counters.keys.removeAll { it.first == day }
        samples.keys.removeAll { it.first == day }
    }

    override suspend fun deleteAll() {
        deletedAll++
        counters.clear()
        samples.clear()
    }
}

/** Records the product metric events a screen sends. */
class FakeProductMetrics : app.snackshot.domain.metrics.ProductMetrics {
    val recognitions = mutableListOf<Boolean>()
    val saved = mutableListOf<MealEntry>()

    override fun appOpened() = Unit

    override suspend fun recognitionFinished(succeeded: Boolean, latencyMs: Long, highConfidence: Boolean, confidence: Double?) {
        recognitions += succeeded
    }

    override suspend fun mealSaved(entry: MealEntry) {
        saved += entry
    }
}

/** Meal photos on the phone: [photos] of [bytes] in all, until [deleteAllNow]. */
class FakePhotoStorage(var photos: Int = 0, var bytes: Long = 0) : app.snackshot.domain.meal.PhotoStorage {
    var deleted = 0

    override suspend fun usage() = app.snackshot.domain.meal.PhotoUsage(photos, bytes)

    override suspend fun deleteAllNow(): app.snackshot.domain.meal.RetentionReport {
        deleted++
        val report = app.snackshot.domain.meal.RetentionReport(photos, 0, 0, photos)
        photos = 0
        bytes = 0
        return report
    }
}

/** My foods in memory, with the same name matching and order as the Room store. */
class FakeCustomFoods(initial: List<app.snackshot.domain.food.CustomFood> = emptyList()) : app.snackshot.domain.food.CustomFoodRepository {
    val foods = MutableStateFlow(initial)
    private var next = 0

    override fun search(query: String): Flow<List<app.snackshot.domain.food.CustomFood>> = foods.map { list ->
        val key = app.snackshot.domain.food.CustomFood.keyOf(query)
        list.filter { app.snackshot.domain.food.CustomFood.keyOf(it.name).contains(key) }
            .sortedWith(compareByDescending<app.snackshot.domain.food.CustomFood> { it.timesUsed }.thenByDescending { it.lastUsedAt })
    }

    override suspend fun save(
        name: String,
        servingGrams: Double?,
        values: app.snackshot.domain.nutrition.NutritionValues,
        photoRef: String?,
    ): app.snackshot.domain.food.CustomFood {
        val key = app.snackshot.domain.food.CustomFood.keyOf(name)
        val existing = foods.value.firstOrNull { app.snackshot.domain.food.CustomFood.keyOf(it.name) == key }
        val food = app.snackshot.domain.food.CustomFood(
            id = existing?.id ?: app.snackshot.domain.food.FoodId("food-${next++}"),
            name = app.snackshot.domain.food.CustomFood.displayName(name),
            servingGrams = servingGrams,
            values = values,
            createdAt = existing?.createdAt ?: Instant.EPOCH,
            lastUsedAt = Instant.EPOCH,
            timesUsed = existing?.timesUsed ?: 0,
            photoRef = photoRef ?: existing?.photoRef,
        )
        foods.value = foods.value.filterNot { it.id == food.id } + food
        return food
    }

    override suspend fun update(
        id: app.snackshot.domain.food.FoodId,
        name: String,
        servingGrams: Double?,
        values: app.snackshot.domain.nutrition.NutritionValues,
        photoRef: String?,
    ): app.snackshot.domain.food.CustomFood {
        val key = app.snackshot.domain.food.CustomFood.keyOf(name)
        val current = foods.value.first { it.id == id }
        if (foods.value.any { it.id != id && app.snackshot.domain.food.CustomFood.keyOf(it.name) == key }) {
            throw app.snackshot.domain.food.FoodNameTaken(name)
        }
        val food = current.copy(
            name = app.snackshot.domain.food.CustomFood.displayName(name),
            servingGrams = servingGrams,
            values = values,
            photoRef = photoRef,
        )
        foods.value = foods.value.map { if (it.id == id) food else it }
        return food
    }

    override suspend fun photoRefs(): Set<String> = foods.value.mapNotNull { it.photoRef }.toSet()

    override suspend fun markUsed(id: app.snackshot.domain.food.FoodId) {
        foods.value = foods.value.map { if (it.id == id) it.copy(timesUsed = it.timesUsed + 1) else it }
    }

    override suspend fun delete(id: app.snackshot.domain.food.FoodId) {
        foods.value = foods.value.filterNot { it.id == id }
    }

    override suspend fun restore(food: app.snackshot.domain.food.CustomFood) {
        foods.value = foods.value + food
    }
}

class FakeEntryMethods : EntryMethodStore {
    val chosen = MutableStateFlow(EntryMethod.TAKE_PHOTO)
    override val default: Flow<EntryMethod> = chosen

    override suspend fun remember(method: EntryMethod) {
        chosen.value = method
    }
}

/** Food photos in memory: a reference per stored JPEG. */
class FakeFoodPhotos : app.snackshot.domain.food.FoodPhotoStore {
    val photos = mutableMapOf<String, ByteArray>()
    private var next = 0

    override suspend fun save(jpeg: ByteArray): String = "food-images/photo-${next++}.jpg".also { photos[it] = jpeg }

    override fun fileFor(ref: String): java.io.File? = null

    override suspend fun delete(ref: String) {
        photos.remove(ref)
    }
}

/** Processes every photo into a 4-byte JPEG stored as a meal image, like the real preprocessor. */
class FakePhotoPreprocessor(private val images: FakeImages = FakeImages(tmpDir())) : app.snackshot.domain.meal.PhotoPreprocessor {
    var invalid: app.snackshot.domain.meal.InvalidPhoto? = null
    val sources = mutableListOf<app.snackshot.domain.meal.PhotoSource>()

    override suspend fun process(source: app.snackshot.domain.meal.PhotoSource): app.snackshot.domain.meal.PreprocessResult {
        sources += source
        invalid?.let { return app.snackshot.domain.meal.PreprocessResult.Invalid(it) }
        val jpeg = byteArrayOf(-1, -40, 7, 7)
        return app.snackshot.domain.meal.PreprocessResult.Processed(images.saveProcessed(jpeg), jpeg, 1000, 750, 90)
    }
}

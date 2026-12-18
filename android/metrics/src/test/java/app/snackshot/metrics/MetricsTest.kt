package app.snackshot.metrics

import app.snackshot.domain.AppCheckProvider
import app.snackshot.domain.EnvironmentConfig
import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AiAccess
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.RecognitionLocale
import app.snackshot.domain.meal.MealEdit
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.metrics.DailyMetrics
import app.snackshot.domain.metrics.MetricCounter
import app.snackshot.domain.metrics.MetricSample
import app.snackshot.domain.metrics.MetricsReport
import app.snackshot.domain.metrics.MetricsStore
import app.snackshot.domain.metrics.Percentiles
import app.snackshot.domain.metrics.SendResult
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.domain.settings.AppSettings
import app.snackshot.domain.settings.SettingsRepository
import app.snackshot.domain.settings.ThemePreference
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val ZONE: ZoneId = ZoneId.of("Europe/Belgrade")
private val NOW: Instant = Instant.parse("2026-12-02T12:00:00Z")
private val TODAY: LocalDate = LocalDate.of(2026, 12, 2)

class MetricsTest {
    private val store = MemoryStore()
    private val settings = Settings()
    private var now = NOW
    private val clock = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = Clock.fixed(now, zone)

        override fun instant(): Instant = now
    }
    private val metrics = RecordingProductMetrics(store, settings, clock) { ZONE }

    @Test
    fun `recognitions and saves are counted per day, with latency and time-to-log`() = runTest {
        metrics.appOpened()
        metrics.recognitionFinished(succeeded = true, latencyMs = 2_140, highConfidence = true)
        metrics.recognitionFinished(succeeded = false, latencyMs = 900, highConfidence = false)
        now = NOW.plusSeconds(14)
        metrics.mealSaved(meal(MealSource.PHOTO, MealEdit.GRAMS_ONLY))
        metrics.mealSaved(meal(MealSource.QUICK_ADD, null))

        val day = store.dailyMetrics(TODAY)
        assertEquals(2L, day.counters[MetricCounter.PHOTO_RECOGNITIONS])
        assertEquals(1L, day.counters[MetricCounter.RECOGNITION_FAILURES])
        assertEquals(1L, day.counters[MetricCounter.HIGH_CONFIDENCE])
        assertEquals(1L, day.counters[MetricCounter.SAVED_GRAMS_EDITED])
        assertEquals(1L, day.counters[MetricCounter.QUICK_ADDS])
        assertEquals(2L, day.counters[MetricCounter.MEALS_LOGGED])
        assertEquals(listOf(2_140L), day.samples[MetricSample.RECOGNITION_LATENCY_MS])
        assertEquals("only the first save after opening the app", listOf(14L), day.samples[MetricSample.TIME_TO_LOG_SEC])
    }

    @Test
    fun `recognition quality sums LogMeal's confidence in percent over successful recognitions`() = runTest {
        metrics.recognitionFinished(succeeded = true, latencyMs = 1_000, highConfidence = true, confidence = 0.876)
        metrics.recognitionFinished(succeeded = true, latencyMs = 1_000, highConfidence = false, confidence = 0.41)
        metrics.recognitionFinished(succeeded = false, latencyMs = 900, highConfidence = false)
        val day = store.dailyMetrics(TODAY)
        assertEquals(129L, day.counters[MetricCounter.CONFIDENCE_PCT_SUM])
        assertEquals(2L, day.counters[MetricCounter.CONFIDENCE_RESULTS])

        val report = builder(emptyList()).build(TODAY)
        assertEquals(129L, report.confidencePctSum)
        assertEquals(2L, report.confidenceResults)
    }

    @Test
    fun `nothing is recorded while metrics are off`() = runTest {
        settings.value.value = AppSettings(productMetricsEnabled = false)
        metrics.recognitionFinished(succeeded = true, latencyMs = 1_000, highConfidence = true)
        metrics.mealSaved(meal(MealSource.QUICK_ADD, null))
        assertTrue(store.counters.isEmpty())
    }

    @Test
    fun `percentiles are nearest-rank and rounded`() {
        assertEquals(Percentiles(1_800, 2_900), DailyReportBuilder.percentiles(listOf(1_760, 1_820, 2_870, 1_640, 1_790), 100))
        assertNull(DailyReportBuilder.percentiles(emptyList(), 100))
    }

    @Test
    fun `the report carries counts, habit days and a stable id, and no identifier`() = runTest {
        store.increment(TODAY, MetricCounter.PHOTO_RECOGNITIONS, 4)
        store.addSample(TODAY, MetricSample.RECOGNITION_LATENCY_MS, 1_840)
        val meals = (0L..6L).flatMap { d -> List(if (d % 2 == 0L) 2 else 1) { meal(MealSource.QUICK_ADD, null, TODAY.minusDays(d)) } }
        val builder = builder(meals)

        val report = builder.build(TODAY)
        assertEquals(4L, report.photoRecognitions)
        assertEquals(Percentiles(1_800, 1_800), report.recognitionLatencyMs)
        assertEquals("days 0, 2, 4 and 6 had 2 meals", 4, report.daysWith2PlusMealsLast7)
        assertEquals("eng-RS", report.locale)
        assertTrue("dev builds are test reports", report.test)
        assertEquals(64, report.reportId.length)
        assertEquals("the same day keeps its id", report.reportId, builder.build(TODAY).reportId)
        assertNotEquals(report.reportId, builder.build(TODAY.minusDays(1)).reportId)
    }

    @Test
    fun `finished days are sent and deleted, an unsent day waits, switching off deletes everything`() = runTest {
        store.increment(TODAY.minusDays(1), MetricCounter.QUICK_ADDS)
        store.increment(TODAY.minusDays(20), MetricCounter.QUICK_ADDS)
        store.increment(TODAY, MetricCounter.QUICK_ADDS)
        val sent = mutableListOf<MetricsReport>()
        var answer = SendResult.NOT_SIGNED_IN
        val uploader = MetricsUploader(store, builder(emptyList()), {
            sent += it
            answer
        }, settings, clock) { ZONE }

        assertEquals(MetricsUploader.Result.DONE, uploader.upload())
        assertEquals("older than a week: dropped unsent", listOf(TODAY.minusDays(1), TODAY), store.days())

        answer = SendResult.RETRY
        assertEquals(MetricsUploader.Result.RETRY, uploader.upload())

        answer = SendResult.SENT
        assertEquals(MetricsUploader.Result.DONE, uploader.upload())
        assertEquals("today isn't finished: not sent", listOf(TODAY), store.days())
        assertEquals(TODAY.minusDays(1), sent.last().day)

        settings.value.value = AppSettings(productMetricsEnabled = false)
        uploader.upload()
        assertTrue(store.days().isEmpty())
    }

    private fun builder(meals: List<MealEntry>) = DailyReportBuilder(
        store = store,
        meals = Meals(meals),
        locale = { RecognitionLocale("eng", "RS") },
        access = Access(),
        environment = EnvironmentConfig("dev", "https://b", "https://l", false, AppCheckProvider.DEBUG, false, "1.0.0"),
        secret = { "a".repeat(64) },
        zone = { ZONE },
    )

    private fun meal(source: MealSource, edit: MealEdit?, day: LocalDate = TODAY) = MealEntry(
        id = MealId.random(),
        source = source,
        name = "x",
        mealType = MealType.LUNCH,
        eatenAt = day.atTime(12, 0).atZone(ZONE).toInstant(),
        zoneOffset = ZoneOffset.ofHours(1),
        grams = if (source == MealSource.QUICK_ADD) null else 150.0,
        values = NutritionValues(energyKcal = 100.0),
        imageRef = null,
        confidence = if (source == MealSource.QUICK_ADD) null else 0.9,
        edit = edit,
        createdAt = NOW,
        updatedAt = NOW,
    )
}

private class Settings : SettingsRepository {
    val value = MutableStateFlow(AppSettings())
    override val settings: Flow<AppSettings> = value

    override suspend fun setProductMetricsEnabled(enabled: Boolean) {
        value.value = value.value.copy(productMetricsEnabled = enabled)
    }

    override suspend fun setTheme(theme: ThemePreference) = Unit

    override suspend fun setRecognitionLocale(language: String?, country: String?) = Unit

    override suspend fun setImageRetention(choice: app.snackshot.domain.settings.ImageRetentionChoice) = Unit
}

private class MemoryStore : MetricsStore {
    val counters = mutableMapOf<Pair<LocalDate, MetricCounter>, Long>()
    private val samples = mutableMapOf<Pair<LocalDate, MetricSample>, MutableList<Long>>()

    fun days() = (counters.keys.map { it.first } + samples.keys.map { it.first }).distinct().sorted()

    override suspend fun increment(day: LocalDate, counter: MetricCounter, by: Long) {
        counters[day to counter] = (counters[day to counter] ?: 0) + by
    }

    override suspend fun addSample(day: LocalDate, sample: MetricSample, value: Long) {
        samples.getOrPut(day to sample) { mutableListOf() } += value
    }

    override suspend fun daysBefore(today: LocalDate) = days().filter { it < today }

    override suspend fun dailyMetrics(day: LocalDate) = DailyMetrics(
        day,
        counters.filterKeys { it.first == day }.mapKeys { it.key.second },
        samples.filterKeys { it.first == day }.mapKeys { it.key.second }.mapValues { it.value.toList() },
    )

    override suspend fun deleteDay(day: LocalDate) {
        counters.keys.removeAll { it.first == day }
        samples.keys.removeAll { it.first == day }
    }

    override suspend fun deleteAll() {
        counters.clear()
        samples.clear()
    }
}

private class Meals(private val all: List<MealEntry>) : MealRepository by unsupported() {
    override fun observeMeals(from: Instant, until: Instant): Flow<List<MealEntry>> =
        flowOf(all.filter { !it.eatenAt.isBefore(from) && it.eatenAt.isBefore(until) })
}

private class Access : AiAccessRepository {
    override val access: Flow<AiAccess?> = flowOf(null)

    override suspend fun ensureAccess(): AccessCheck = error("unused")

    override suspend fun refreshIfStale(): AccessCheck? = null

    override suspend fun refreshNow(): AccessCheck? = null

    override suspend fun reportPicture(requestId: String): AccessCheck = error("unused")

    override suspend fun updateProfile(language: String, country: String) = true

    override suspend fun deleteAccount() = true
}

@Suppress("UNCHECKED_CAST")
private inline fun <reified T : Any> unsupported(): T = java.lang.reflect.Proxy.newProxyInstance(
    T::class.java.classLoader,
    arrayOf(T::class.java),
) { _, method, _ -> throw UnsupportedOperationException(method.name) } as T

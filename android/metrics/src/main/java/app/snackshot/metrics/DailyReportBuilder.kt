package app.snackshot.metrics

import app.snackshot.domain.EnvironmentConfig
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.RecognitionLocaleSource
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.metrics.MetricCounter
import app.snackshot.domain.metrics.MetricSample
import app.snackshot.domain.metrics.MetricsReport
import app.snackshot.domain.metrics.MetricsSecret
import app.snackshot.domain.metrics.MetricsStore
import app.snackshot.domain.metrics.Percentiles
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import kotlin.math.ceil
import kotlinx.coroutines.flow.first

/**
 * Turns one day's counters and samples into the anonymous daily report (WBS §6.3): counts, coarse
 * percentiles (latency rounded to 100 ms, time-to-log to whole seconds) and the habit days. No
 * food names, images, nutrition values or identifiers.
 */
class DailyReportBuilder @Inject constructor(
    private val store: MetricsStore,
    private val meals: MealRepository,
    private val locale: RecognitionLocaleSource,
    private val access: AiAccessRepository,
    private val environment: EnvironmentConfig,
    private val secret: MetricsSecret,
    private val zone: Provider<ZoneId>,
) {
    suspend fun build(day: LocalDate): MetricsReport {
        val m = store.dailyMetrics(day)
        fun count(c: MetricCounter) = m.counters[c] ?: 0L
        val language = runCatching { locale.current() }.getOrNull()
        return MetricsReport(
            reportId = reportId(day),
            day = day,
            appVersion = environment.appVersion.ifBlank { "0" },
            locale = language?.let { "${it.language}-${it.country}" } ?: "und",
            // Dev and local builds, and the owner's devices (isTest), are excluded from pilot totals.
            test = environment.name != PROD || runCatching { access.access.first()?.isTest }.getOrNull() == true,
            photoRecognitions = count(MetricCounter.PHOTO_RECOGNITIONS),
            recognitionFailures = count(MetricCounter.RECOGNITION_FAILURES),
            quickAdds = count(MetricCounter.QUICK_ADDS),
            highConfidence = count(MetricCounter.HIGH_CONFIDENCE),
            savedZeroEdit = count(MetricCounter.SAVED_ZERO_EDIT),
            savedGramsEdited = count(MetricCounter.SAVED_GRAMS_EDITED),
            savedNameChanged = count(MetricCounter.SAVED_NAME_CHANGED),
            savedValuesChanged = count(MetricCounter.SAVED_VALUES_CHANGED),
            confidencePctSum = count(MetricCounter.CONFIDENCE_PCT_SUM),
            confidenceResults = count(MetricCounter.CONFIDENCE_RESULTS),
            recognitionLatencyMs = m.samples[MetricSample.RECOGNITION_LATENCY_MS]?.let { percentiles(it, LATENCY_STEP_MS) },
            timeToLogSec = m.samples[MetricSample.TIME_TO_LOG_SEC]?.let { percentiles(it, 1) },
            mealsLogged = count(MetricCounter.MEALS_LOGGED),
            daysWith2PlusMealsLast7 = habitDays(day),
        )
    }

    /** Days among the 7 ending with [day] on which at least 2 meals were logged. */
    private suspend fun habitDays(day: LocalDate): Int {
        val z = zone.get()
        val from = day.minusDays(HABIT_WINDOW_DAYS - 1).atStartOfDay(z).toInstant()
        val until = day.plusDays(1).atStartOfDay(z).toInstant()
        val days = runCatching { meals.observeMeals(from, until).first() }.getOrDefault(emptyList())
            .groupingBy { it.eatenAt.atZone(z).toLocalDate() }
            .eachCount()
        return days.count { it.value >= 2 }
    }

    private suspend fun reportId(day: LocalDate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("${secret.get()}:$day".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PROD = "prod"
        private const val LATENCY_STEP_MS = 100L
        private const val HABIT_WINDOW_DAYS = 7L

        /** Nearest-rank p50 and p95, rounded to [step]. */
        fun percentiles(values: List<Long>, step: Long): Percentiles? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            fun rank(p: Double) = sorted[(ceil(p * sorted.size).toInt() - 1).coerceIn(0, sorted.lastIndex)]
            fun round(v: Long) = (v + step / 2) / step * step
            return Percentiles(round(rank(0.5)), round(rank(0.95)))
        }
    }
}

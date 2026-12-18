package app.snackshot.metrics

import app.snackshot.domain.meal.MealEdit
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.metrics.MetricCounter
import app.snackshot.domain.metrics.MetricSample
import app.snackshot.domain.metrics.MetricsStore
import app.snackshot.domain.metrics.ProductMetrics
import app.snackshot.domain.settings.SettingsRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.first

/**
 * Product metrics on the device (WBS 10.1, §6.2): daily counters and samples in Room, recorded
 * only while metrics are on. A failure here never reaches the caller: saving a meal or
 * recognizing a photo must not depend on metrics.
 */
@Singleton
class RecordingProductMetrics @Inject constructor(
    private val store: MetricsStore,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val zone: Provider<ZoneId>,
) : ProductMetrics {
    @Volatile private var openedAt: Instant? = null

    override fun appOpened() {
        openedAt = clock.instant()
    }

    override suspend fun recognitionFinished(succeeded: Boolean, latencyMs: Long, highConfidence: Boolean, confidence: Double?) =
        record { day ->
            // Every attempt counts as a recognition; the success rate is (attempts − failures) / attempts.
            store.increment(day, MetricCounter.PHOTO_RECOGNITIONS)
            if (succeeded) {
                store.addSample(day, MetricSample.RECOGNITION_LATENCY_MS, latencyMs.coerceAtLeast(0))
                if (highConfidence) store.increment(day, MetricCounter.HIGH_CONFIDENCE)
                if (confidence != null && confidence.isFinite()) {
                    store.increment(day, MetricCounter.CONFIDENCE_PCT_SUM, (confidence.coerceIn(0.0, 1.0) * 100).roundToLong())
                    store.increment(day, MetricCounter.CONFIDENCE_RESULTS)
                }
            } else {
                store.increment(day, MetricCounter.RECOGNITION_FAILURES)
            }
        }

    override suspend fun mealSaved(entry: MealEntry) = record { day ->
        store.increment(day, MetricCounter.MEALS_LOGGED)
        val counter = if (entry.source == MealSource.QUICK_ADD) {
            MetricCounter.QUICK_ADDS
        } else {
            when (entry.edit) {
                MealEdit.NONE, null -> MetricCounter.SAVED_ZERO_EDIT
                MealEdit.GRAMS_ONLY -> MetricCounter.SAVED_GRAMS_EDITED
                MealEdit.NAME_CHANGED -> MetricCounter.SAVED_NAME_CHANGED
                MealEdit.VALUES_CHANGED -> MetricCounter.SAVED_VALUES_CHANGED
            }
        }
        store.increment(day, counter)
        // Time-to-log: from opening the app to the first save after it.
        openedAt?.let { opened ->
            val seconds = Duration.between(opened, clock.instant()).seconds
            if (seconds in 0..MAX_TIME_TO_LOG_SEC) store.addSample(day, MetricSample.TIME_TO_LOG_SEC, seconds)
        }
        openedAt = null
    }

    private suspend fun record(block: suspend (LocalDate) -> Unit) {
        runCatching {
            if (!settings.settings.first().productMetricsEnabled) return
            block(LocalDate.now(clock.withZone(zone.get())))
        }
    }

    private companion object {
        /** Longer than this is not one logging session (the app was left open). */
        const val MAX_TIME_TO_LOG_SEC = 30 * 60L
    }
}

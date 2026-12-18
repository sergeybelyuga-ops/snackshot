package app.snackshot.domain.metrics

import app.snackshot.domain.meal.MealEntry
import java.time.LocalDate

/**
 * Records product metric events on the device (WBS 10.1, §6.2). Only counts and durations are kept;
 * nothing is recorded while product metrics are switched off in Settings.
 */
interface ProductMetrics {
    /** The app came to the foreground: the start of time-to-log. */
    fun appOpened()

    /**
     * A photo recognition ended. [latencyMs] runs from the photo being sent to the result being
     * shown; [highConfidence] is LogMeal's confidence of at least 80 %, and [confidence] that
     * confidence (0..1) for the average recognition quality.
     */
    suspend fun recognitionFinished(succeeded: Boolean, latencyMs: Long, highConfidence: Boolean, confidence: Double? = null)

    /** A new meal was saved (not an edit of a saved one). */
    suspend fun mealSaved(entry: MealEntry)

    companion object {
        /** For tests and previews: records nothing. */
        val NONE: ProductMetrics = object : ProductMetrics {
            override fun appOpened() = Unit

            override suspend fun recognitionFinished(succeeded: Boolean, latencyMs: Long, highConfidence: Boolean, confidence: Double?) =
                Unit

            override suspend fun mealSaved(entry: MealEntry) = Unit
        }
    }
}

data class Percentiles(val p50: Long, val p95: Long)

/**
 * One day's anonymous report, exactly as sent to the broker (WBS §6.3). It carries no client,
 * device or user identifier. [reportId] is derived from a random secret kept only on this device
 * and the [day], so a report sent twice is stored once, and reports of different days can't be
 * linked to each other.
 */
data class MetricsReport(
    val reportId: String,
    val day: LocalDate,
    val appVersion: String,
    val locale: String,
    val test: Boolean,
    val photoRecognitions: Long,
    val recognitionFailures: Long,
    val quickAdds: Long,
    val highConfidence: Long,
    val savedZeroEdit: Long,
    val savedGramsEdited: Long,
    val savedNameChanged: Long,
    val savedValuesChanged: Long,
    /** Recognition quality: LogMeal's confidence in whole percent, summed over [confidenceResults]. */
    val confidencePctSum: Long,
    val confidenceResults: Long,
    val recognitionLatencyMs: Percentiles?,
    val timeToLogSec: Percentiles?,
    val mealsLogged: Long,
    val daysWith2PlusMealsLast7: Int,
) {
    val schema: Int get() = SCHEMA

    companion object {
        const val SCHEMA = 1
    }
}

/** What happened to one report. */
enum class SendResult {
    SENT,

    /** No broker session yet (no AI action so far, doc 11 §9): the day is kept and sent later. */
    NOT_SIGNED_IN,

    /** Offline or the broker is down: try again later. */
    RETRY,

    /** The broker refused it; it would never be accepted. */
    REFUSED,
}

/** Sends a report through the broker (`POST /v1/metrics`). */
fun interface MetricsReportSender {
    suspend fun send(report: MetricsReport): SendResult
}

/** The random secret behind [MetricsReport.reportId]; created once, kept only on the device. */
fun interface MetricsSecret {
    suspend fun get(): String
}

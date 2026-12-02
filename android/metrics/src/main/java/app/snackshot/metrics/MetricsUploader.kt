package app.snackshot.metrics

import app.snackshot.domain.metrics.MetricsReportSender
import app.snackshot.domain.metrics.MetricsStore
import app.snackshot.domain.metrics.SendResult
import app.snackshot.domain.settings.SettingsRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.flow.first

/**
 * The daily upload (WBS 10.2): every finished day is sent as one report and deleted once the
 * broker has it. With metrics switched off, everything recorded is deleted and nothing is sent.
 * Days that can't be sent (no AI action yet, so no broker session) are kept for a week.
 */
class MetricsUploader @Inject constructor(
    private val store: MetricsStore,
    private val builder: DailyReportBuilder,
    private val sender: MetricsReportSender,
    private val settings: SettingsRepository,
    private val clock: Clock,
    private val zone: Provider<ZoneId>,
) {
    enum class Result { DONE, RETRY }

    suspend fun upload(): Result {
        if (!settings.settings.first().productMetricsEnabled) {
            store.deleteAll()
            return Result.DONE
        }
        val today = LocalDate.now(clock.withZone(zone.get()))
        for (day in store.daysBefore(today)) {
            if (day.isBefore(today.minusDays(MAX_AGE_DAYS))) {
                store.deleteDay(day)
                continue
            }
            when (sender.send(builder.build(day))) {
                SendResult.SENT, SendResult.REFUSED -> store.deleteDay(day)
                SendResult.NOT_SIGNED_IN -> return Result.DONE
                SendResult.RETRY -> return Result.RETRY
            }
        }
        return Result.DONE
    }

    private companion object {
        const val MAX_AGE_DAYS = 7L
    }
}

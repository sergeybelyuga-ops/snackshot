package app.snackshot.access

import app.snackshot.access.broker.BrokerApi
import app.snackshot.access.broker.BrokerHttpException
import app.snackshot.access.broker.MetricsReportDto
import app.snackshot.access.broker.PercentilesDto
import app.snackshot.domain.metrics.MetricsReport
import app.snackshot.domain.metrics.MetricsReportSender
import app.snackshot.domain.metrics.Percentiles
import app.snackshot.domain.metrics.SendResult
import java.io.IOException
import javax.inject.Inject

/**
 * Sends the daily report with the app's anonymous identity and App Check, like every broker call
 * (WBS §6.1). Without a session, nothing is sent: product metrics never sign in on their own, so
 * nothing happens before the first AI action (doc 11 §9).
 */
class BrokerMetricsSender @Inject constructor(private val api: BrokerApi, private val session: BrokerSession) : MetricsReportSender {
    override suspend fun send(report: MetricsReport): SendResult {
        if (!session.isSignedIn) return SendResult.NOT_SIGNED_IN
        val body = report.toDto()
        return try {
            try {
                api.metrics(session.auth(forceRefresh = false), body)
            } catch (e: BrokerHttpException) {
                if (e.status != UNAUTHENTICATED) throw e
                api.metrics(session.auth(forceRefresh = true), body)
            }
            SendResult.SENT
        } catch (e: BrokerHttpException) {
            if (e.status in CLIENT_ERRORS) SendResult.REFUSED else SendResult.RETRY
        } catch (_: IOException) {
            SendResult.RETRY
        } catch (_: BrokerSessionException) {
            SendResult.RETRY
        }
    }

    private fun MetricsReport.toDto() = MetricsReportDto(
        reportId = reportId,
        schema = schema,
        day = day.toString(),
        appVersion = appVersion,
        locale = locale,
        test = test,
        photoRecognitions = photoRecognitions,
        recognitionFailures = recognitionFailures,
        quickAdds = quickAdds,
        highConfidence = highConfidence,
        savedZeroEdit = savedZeroEdit,
        savedGramsEdited = savedGramsEdited,
        savedNameChanged = savedNameChanged,
        savedValuesChanged = savedValuesChanged,
        confidencePctSum = confidencePctSum,
        confidenceResults = confidenceResults,
        recognitionLatencyMs = recognitionLatencyMs?.toDto(),
        timeToLogSec = timeToLogSec?.toDto(),
        mealsLogged = mealsLogged,
        daysWith2PlusMealsLast7 = daysWith2PlusMealsLast7,
    )

    private fun Percentiles.toDto() = PercentilesDto(p50, p95)

    private companion object {
        const val UNAUTHENTICATED = 401

        /** The payload itself was refused; App Check problems (401) are retried instead. */
        val CLIENT_ERRORS = setOf(400, 413, 422)
    }
}

package app.snackshot.ui.meal

import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AccessError
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.PendingPictureReports
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Reports each successful recognition to the broker as one picture (I-4, doc 11 §6.1a). It runs
 * outside the screen that asked for it, so leaving S-05 for the review never cancels a report.
 * A report that can't be delivered (offline, broker busy) is kept and sent again by [flush], at
 * app start and on pull to refresh. Reports are idempotent by their request id.
 */
@Singleton
class PictureReporter internal constructor(
    private val access: AiAccessRepository,
    private val pending: PendingPictureReports,
    private val scope: CoroutineScope,
) {
    @Inject constructor(access: AiAccessRepository, pending: PendingPictureReports) :
        this(access, pending, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val mutex = Mutex()

    fun report(requestId: String = UUID.randomUUID().toString()) {
        scope.launch {
            runCatching { pending.add(requestId) }
            send(requestId)
        }
    }

    /** Sends every report still waiting. */
    suspend fun flush() {
        runCatching { pending.all() }.getOrDefault(emptySet()).forEach { send(it) }
    }

    private suspend fun send(requestId: String) = mutex.withLock {
        val check = runCatching { access.reportPicture(requestId) }.getOrNull() ?: return@withLock
        // Kept only when it may go through later; a refused report would never be accepted.
        val retry = check is AccessCheck.Failed && (check.error == AccessError.OFFLINE || check.error == AccessError.BUSY)
        if (!retry) runCatching { pending.remove(requestId) }
    }
}

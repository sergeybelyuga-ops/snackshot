package app.snackshot.ui.healthconnect

import android.util.Log
import app.snackshot.domain.sync.HealthConnectSync
import app.snackshot.domain.sync.SyncOutcome
import app.snackshot.domain.sync.SyncRequester
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What Home's chip and Settings show about Google Health Connect sync (doc 02 §4.6). */
data class SyncProgress(val running: Boolean = false, val last: SyncOutcome? = null)

/** Sync progress, and a sync on demand (pull to refresh on Home). */
interface SyncProgressSource {
    val progress: StateFlow<SyncProgress>

    suspend fun syncNow(): SyncOutcome
}

/**
 * Runs Health Connect sync for the whole app, one run at a time: on app start and resume, after
 * every save, edit and delete, and from "Sync now". Requests that arrive during a run are folded
 * into one more run, so a burst of saves costs at most two syncs. Runs outlive the screens.
 */
@Singleton
class HealthConnectSyncCoordinator @Inject constructor(private val sync: HealthConnectSync) :
    SyncRequester,
    SyncProgressSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val again = AtomicBoolean(false)
    private val _progress = MutableStateFlow(SyncProgress())
    override val progress: StateFlow<SyncProgress> = _progress.asStateFlow()

    override fun requestSync() {
        if (mutex.isLocked) {
            again.set(true)
            return
        }
        scope.launch { run() }
    }

    /** "Sync now" and the first sync on S-11: waits for the run and returns how it ended. */
    override suspend fun syncNow(): SyncOutcome = run()

    private suspend fun run(): SyncOutcome = mutex.withLock {
        var outcome: SyncOutcome
        do {
            again.set(false)
            _progress.update { it.copy(running = true) }
            outcome = sync.sync()
            log(outcome)
            _progress.value = SyncProgress(running = false, last = outcome)
        } while (again.get())
        outcome
    }

    /** A failed sync is otherwise silent apart from the chip; the log says why (no meal data in it). */
    private fun log(outcome: SyncOutcome) {
        val line = when (outcome) {
            is SyncOutcome.Failed ->
                "Health Connect sync failed: ${outcome.error.javaClass.simpleName}: ${outcome.error.message?.take(MESSAGE_CHARS)}"
            is SyncOutcome.Done ->
                "Health Connect sync: ${outcome.uploaded} up, ${outcome.deletedRemotely} deleted, " +
                    "${outcome.imported} imported, ${outcome.removedLocally} removed, read ${outcome.readAllowed}"
            else -> "Health Connect sync: $outcome"
        }
        runCatching { if (outcome is SyncOutcome.Failed) Log.w(TAG, line, outcome.error) else Log.i(TAG, line) }
    }

    private companion object {
        const val TAG = "Snackshot"
        const val MESSAGE_CHARS = 200
    }
}

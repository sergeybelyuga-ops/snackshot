package app.snackshot.ui.healthconnect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.sync.HealthConnectAvailability
import app.snackshot.domain.sync.HealthConnectChoice
import app.snackshot.domain.sync.HealthConnectGateway
import app.snackshot.domain.sync.HealthConnectStateStore
import app.snackshot.domain.sync.HealthPermission
import app.snackshot.domain.sync.SyncOutcome
import app.snackshot.healthconnect.HealthConnectClientGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the Health Connect screen shows (S-11 states, plus the Settings management page). */
enum class HealthConnectView {
    CHECKING,

    /** Not supported on this phone or profile. */
    UNAVAILABLE,

    /** Android 13 and earlier: install or update Health Connect from Google Play. */
    UPDATE_REQUIRED,

    /** Available, not connected: what connecting adds, and Connect. */
    NOT_CONNECTED,

    /** The permission dialog just returned without "Save meals". */
    DECLINED,

    CONNECTED,

    /** Saving meals is allowed, reading isn't: nothing comes back from Health Connect. */
    PARTIAL,

    /** Connected earlier, but access was turned off outside the app (F-19). */
    REVOKED,
}

data class HealthConnectUiState(
    val view: HealthConnectView = HealthConnectView.CHECKING,
    val granted: Set<HealthPermission> = emptySet(),
    val syncing: Boolean = false,
    val lastSyncAt: Instant? = null,
    val last: SyncOutcome? = null,
)

/**
 * Google Health Connect connect flow and management (WBS 8.1, doc 10 §4.9): availability,
 * the permission result, the first sync, Sync now and Disconnect. Local meals are never touched
 * by any of it; Disconnect leaves the records already in Health Connect in place.
 */
@HiltViewModel
class HealthConnectViewModel @Inject constructor(
    private val gateway: HealthConnectGateway,
    private val store: HealthConnectStateStore,
    private val coordinator: HealthConnectSyncCoordinator,
) : ViewModel() {
    private val checked = MutableStateFlow<Check?>(null)

    val state: StateFlow<HealthConnectUiState> = combine(checked, store.state, coordinator.progress) { check, stored, progress ->
        val view = when {
            check == null -> HealthConnectView.CHECKING
            check.availability == HealthConnectAvailability.UNAVAILABLE -> HealthConnectView.UNAVAILABLE
            check.availability == HealthConnectAvailability.UPDATE_REQUIRED -> HealthConnectView.UPDATE_REQUIRED
            stored.choice == HealthConnectChoice.CONNECTED -> when {
                HealthPermission.WRITE_NUTRITION !in check.granted -> HealthConnectView.REVOKED
                HealthPermission.READ_NUTRITION !in check.granted -> HealthConnectView.PARTIAL
                else -> HealthConnectView.CONNECTED
            }
            check.requested -> HealthConnectView.DECLINED
            else -> HealthConnectView.NOT_CONNECTED
        }
        HealthConnectUiState(
            view = view,
            granted = check?.granted.orEmpty(),
            syncing = progress.running,
            lastSyncAt = stored.lastSyncAt,
            last = progress.last,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HealthConnectUiState())

    init {
        refresh()
    }

    /** Set while the user is in Health Connect's own settings, sent there to allow access. */
    private var awaitingExternalGrant = false

    /** On open and on every return to the screen (for example from Health Connect's settings). */
    fun refresh() {
        viewModelScope.launch {
            check(requested = checked.value?.requested ?: false)
            // Back from Health Connect with "Save meals" allowed there: that is a connect.
            if (awaitingExternalGrant && HealthPermission.WRITE_NUTRITION in checked.value?.granted.orEmpty()) {
                awaitingExternalGrant = false
                connected()
            }
        }
    }

    /** The user was sent to Health Connect's settings to allow access (the dialog no longer opens). */
    fun openedHealthConnect() {
        awaitingExternalGrant = true
    }

    /** The system dialog returned. "Save meals" connects; anything less keeps the phone-only mode. */
    fun onPermissionResult(granted: Set<String>) {
        viewModelScope.launch {
            val permissions = HealthConnectClientGateway.fromStrings(granted)
            if (HealthPermission.WRITE_NUTRITION in permissions) {
                connected()
            } else {
                store.update { if (it.choice == HealthConnectChoice.UNDECIDED) it.copy(choice = HealthConnectChoice.LOCAL_ONLY) else it }
                check(requested = true)
            }
        }
    }

    private suspend fun connected() {
        store.update { it.copy(choice = HealthConnectChoice.CONNECTED) }
        check(requested = true)
        // The first sync: every meal saved so far goes out, Snackshot's own records come back.
        coordinator.syncNow()
        check(requested = true)
    }

    fun syncNow() {
        viewModelScope.launch {
            coordinator.syncNow()
            check(requested = false)
        }
    }

    /**
     * Stops syncing. Meals stay here, and records stay in Health Connect. The permissions are left
     * as they are (see [HealthConnectGateway]); the user removes them in Health Connect if wanted.
     */
    fun disconnect() {
        viewModelScope.launch {
            // A later connect starts again with a bootstrap import.
            store.update { it.copy(choice = HealthConnectChoice.LOCAL_ONLY, changesToken = null) }
            check(requested = false)
        }
    }

    private suspend fun check(requested: Boolean) {
        val availability = gateway.availability()
        val granted = if (availability == HealthConnectAvailability.AVAILABLE) {
            try {
                gateway.granted()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptySet()
            }
        } else {
            emptySet()
        }
        checked.value = Check(availability, granted, requested)
    }

    private data class Check(val availability: HealthConnectAvailability, val granted: Set<HealthPermission>, val requested: Boolean)

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

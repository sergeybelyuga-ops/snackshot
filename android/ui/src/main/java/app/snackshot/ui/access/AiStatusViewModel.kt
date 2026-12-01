package app.snackshot.ui.access

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AiAccess
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.AiAccessStatus
import app.snackshot.domain.access.PictureAllowance
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The S-16 AI recognition row (doc 10 §4.12). */
sealed interface AiStatus {
    /** No AI action yet: nothing is provisioned. */
    data object NotStarted : AiStatus

    data class Trial(val pictures: PictureAllowance) : AiStatus

    /** Recognition is on outside the trial. */
    data object Active : AiStatus

    /** Opens S-19. */
    data object TrialEnded : AiStatus

    /** Opens S-20. */
    data object Waitlisted : AiStatus

    /** The kill switch is off, or the client is paused, suspended or cancelled. */
    data object Paused : AiStatus

    val opensSheet: Boolean get() = this == TrialEnded || this == Waitlisted
}

fun AiAccess?.toStatus(): AiStatus = when {
    this == null -> AiStatus.NotStarted
    !aiEnabled -> AiStatus.Paused
    else -> when (status) {
        AiAccessStatus.TRIAL -> AiStatus.Trial(pictures)
        AiAccessStatus.ACTIVE -> AiStatus.Active
        AiAccessStatus.TRIAL_ENDED -> AiStatus.TrialEnded
        AiAccessStatus.WAITLISTED -> AiStatus.Waitlisted
        AiAccessStatus.PAUSED, AiAccessStatus.SUSPENDED, AiAccessStatus.CANCELLED -> AiStatus.Paused
    }
}

/**
 * Settings' AI recognition row and the S-19 / S-20 sheet it opens. Opening the sheet re-checks the
 * status (from the cache while it is fresh), so an approved waitlist place shows up here too.
 */
@HiltViewModel
class AiStatusViewModel @Inject constructor(private val access: AiAccessRepository) : ViewModel() {
    val status: StateFlow<AiStatus?> = access.access
        .map { it.toStatus() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _sheet = MutableStateFlow<AiSheet?>(null)
    val sheet: StateFlow<AiSheet?> = _sheet.asStateFlow()

    fun open() {
        if (_sheet.value == AiSheet.Checking) return
        _sheet.value = AiSheet.Checking
        viewModelScope.launch {
            val check = access.refreshIfStale()
            _sheet.value = when (check) {
                null -> null
                is AccessCheck.Failed -> AiSheet.Failed(check.error)
                // Available again (approved, or the status changed): nothing to explain.
                else -> check.toSheet()
            }
        }
    }

    fun close() {
        _sheet.value = null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

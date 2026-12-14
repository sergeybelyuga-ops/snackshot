package app.snackshot.ui.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.RecognitionLocale
import app.snackshot.domain.access.RecognitionLocaleSource
import app.snackshot.domain.meal.ImageRetentionJob
import app.snackshot.domain.meal.PhotoStorage
import app.snackshot.domain.meal.PhotoUsage
import app.snackshot.domain.settings.AppSettings
import app.snackshot.domain.settings.ImageRetentionChoice
import app.snackshot.domain.settings.LocalDataEraser
import app.snackshot.domain.settings.SettingsRepository
import app.snackshot.domain.settings.ThemePreference
import app.snackshot.domain.sync.HealthConnectGateway
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Updating LogMeal's language and country through the broker after a change (doc 10 §4.12). */
enum class LocaleSync { IDLE, SAVING, FAILED }

/** S-17 Delete all data. */
enum class DeleteState { IDLE, DELETING, FAILED, DONE }

/**
 * The S-16 preferences without a screen of their own elsewhere: theme, image retention, the
 * recognition language and country, and Delete all data (WBS 11.1).
 */
@HiltViewModel
class PreferencesViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val locale: RecognitionLocaleSource,
    private val access: AiAccessRepository,
    private val retention: ImageRetentionJob,
    private val photos: PhotoStorage,
    private val eraser: LocalDataEraser,
    private val healthConnect: HealthConnectGateway,
) : ViewModel() {
    val state: StateFlow<AppSettings?> = settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** What LogMeal uses now: the Settings choice, else the phone's languages and region. */
    val effectiveLocale: StateFlow<RecognitionLocale?> = settings.settings
        .map { runCatching { locale.current() }.getOrNull() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _localeSync = MutableStateFlow(LocaleSync.IDLE)
    val localeSync: StateFlow<LocaleSync> = _localeSync.asStateFlow()

    private val _delete = MutableStateFlow(DeleteState.IDLE)
    val delete: StateFlow<DeleteState> = _delete.asStateFlow()

    fun setTheme(theme: ThemePreference) {
        viewModelScope.launch { settings.setTheme(theme) }
    }

    private val _photoUsage = MutableStateFlow<PhotoUsage?>(null)

    /** What meal photos take on this phone; null until [refreshPhotoUsage] has measured it. */
    val photoUsage: StateFlow<PhotoUsage?> = _photoUsage.asStateFlow()

    fun refreshPhotoUsage() {
        viewModelScope.launch { measure() }
    }

    /** A shorter policy applies at once: older photos are deleted now. */
    fun setRetention(choice: ImageRetentionChoice) {
        viewModelScope.launch {
            settings.setImageRetention(choice)
            runCatching { retention.run() }
            measure()
        }
    }

    /** "Delete photos now": every meal photo, whatever the policy; the meals keep their values. */
    fun deletePhotosNow() {
        viewModelScope.launch {
            runCatching { photos.deleteAllNow() }.onFailure { if (it is CancellationException) throw it }
            measure()
        }
    }

    private suspend fun measure() {
        runCatching { photos.usage() }
            .onFailure { if (it is CancellationException) throw it }
            .onSuccess { _photoUsage.value = it }
    }

    /**
     * Saves the choice (null follows the phone) and sends the resulting language and country to
     * the broker, so LogMeal names dishes for them. Before the first AI action there is nothing to
     * send: provisioning uses the choice.
     */
    fun setLocale(language: String?, country: String?) {
        viewModelScope.launch {
            settings.setRecognitionLocale(language, country)
            sendLocale()
        }
    }

    fun retryLocale() {
        viewModelScope.launch { sendLocale() }
    }

    private suspend fun sendLocale() {
        _localeSync.value = LocaleSync.SAVING
        val current = runCatching { locale.current() }.getOrNull()
        val sent = current != null && runCatching { access.updateProfile(current.language, current.country) }.getOrDefault(false)
        _localeSync.value = if (sent) LocaleSync.IDLE else LocaleSync.FAILED
    }

    /**
     * The broker record goes first (the device keeps its used-picture count there); if the broker
     * can't be reached nothing is deleted, so the user can try again. Then everything on the phone,
     * and Health Connect access is given up. Records already in Health Connect stay there.
     */
    fun deleteAll() {
        if (_delete.value == DeleteState.DELETING) return
        _delete.value = DeleteState.DELETING
        viewModelScope.launch {
            val removed = runCatching { access.deleteAccount() }
                .onFailure { Log.w(TAG, "Delete all data: broker call failed with ${it.javaClass.simpleName}") }
                .getOrDefault(false)
            if (!removed) {
                _delete.value = DeleteState.FAILED
                return@launch
            }
            runCatching { healthConnect.revokeAll() }
            eraser.eraseAll()
            _delete.value = DeleteState.DONE
        }
    }

    fun deleteDismissed() {
        if (_delete.value == DeleteState.FAILED) _delete.value = DeleteState.IDLE
    }

    private companion object {
        const val TAG = "SnackshotSettings"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

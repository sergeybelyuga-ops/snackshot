package app.snackshot.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AccessError
import app.snackshot.domain.access.AiAccess
import app.snackshot.domain.access.AiAccessRepository
import app.snackshot.domain.access.AiAccessStatus
import app.snackshot.domain.access.PictureAllowance
import app.snackshot.domain.access.TrialNotices
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.nutrition.GoalsRepository
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionTotals
import app.snackshot.domain.nutrition.total
import app.snackshot.domain.settings.EntryMethod
import app.snackshot.domain.settings.EntryMethodStore
import app.snackshot.domain.sync.HealthConnectChoice
import app.snackshot.domain.sync.HealthConnectStateStore
import app.snackshot.domain.sync.SyncOutcome
import app.snackshot.ui.access.AiSheet
import app.snackshot.ui.access.toSheet
import app.snackshot.ui.healthconnect.HealthConnectPrompt
import app.snackshot.ui.healthconnect.PromptStep
import app.snackshot.ui.healthconnect.SyncProgressSource
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.meal.MealListItem
import app.snackshot.ui.meal.PictureReporter
import app.snackshot.ui.meal.toListItem
import app.snackshot.ui.state.UiError
import app.snackshot.ui.state.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import javax.inject.Provider
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One row of Recent meals. [name] is blank for a Quick add saved without a name. */
/** S-02 Home content: today's totals against the optional goals, and today's and yesterday's meals. */
data class HomeContent(
    val day: LocalDate,
    val totals: NutritionTotals,
    val goals: NutritionGoals,
    val today: List<MealListItem>,
    val yesterday: List<MealListItem>,
) {
    val isEmpty: Boolean get() = today.isEmpty() && yesterday.isEmpty()
}

/** A one-off message for the snackbar. */
/** Home's sync chip (doc 10 §4.4): where the meals are kept and whether sync is working. */
enum class SyncChip { ON_DEVICE, SYNCING, SYNCED, NOT_SYNCED, JUST_SYNCED }

sealed interface HomeMessage {
    data class MealSaved(val id: MealId) : HomeMessage

    /** "Save changes" on a saved meal (S-15 saved mode). */
    data class MealEdited(val id: MealId) : HomeMessage

    /** The one-time heads-up: few free pictures are left (doc 10 §2.3); the count is read when shown. */
    data object FewPicturesLeft : HomeMessage

    /** The kill switch is off. */
    data object AiPaused : HomeMessage

    /** Paused, suspended or cancelled by the broker. */
    data object AiUnavailable : HomeMessage

    data object Offline : HomeMessage

    data object Busy : HomeMessage

    data object ServiceError : HomeMessage
}

/**
 * S-02 Home (doc 10 §4.4, WBS 5.1). Reads only local data, so it works offline; AI access is
 * asked only when the user picks Take a photo or Gallery.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val meals: MealRepository,
    private val goals: GoalsRepository,
    private val access: AiAccessRepository,
    private val clock: Clock,
    private val images: MealImageStore,
    private val deleter: MealDeleter,
    private val healthConnect: HealthConnectStateStore,
    private val syncProgress: SyncProgressSource,
    private val notices: TrialNotices,
    private val reporter: PictureReporter,
    private val entryMethods: EntryMethodStore,
    private val zone: Provider<ZoneId>,
) : ViewModel() {
    private val attempts = MutableStateFlow(0)

    /** The local date, re-checked every minute so Home moves to a new day at midnight. */
    private val day = flow {
        while (true) {
            emit(LocalDate.now(clock.withZone(zone.get())))
            delay(DAY_CHECK_MS)
        }
    }.distinctUntilChanged()

    val state: StateFlow<UiState<HomeContent>> = attempts
        .flatMapLatest { day }
        .flatMapLatest { today ->
            val z = zone.get()
            val from = today.minusDays(1).atStartOfDay(z).toInstant()
            val until = today.plusDays(1).atStartOfDay(z).toInstant()
            combine(meals.observeMeals(from, until), goals.goals) { entries, goals ->
                val (todays, yesterdays) = entries.partition { it.eatenAt.atZone(z).toLocalDate() == today }
                UiState.Success(
                    HomeContent(
                        day = today,
                        totals = todays.map { it.values }.total(),
                        goals = goals,
                        today = todays.map { it.toListItem(z, it.imageRef?.let(images::fileFor)) },
                        yesterday = yesterdays.map { it.toListItem(z, it.imageRef?.let(images::fileFor)) },
                    ),
                ) as UiState<HomeContent>
            }
        }
        .catch { emit(UiState.Error(UiError(operation = "home"))) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading())

    private val _message = MutableStateFlow<HomeMessage?>(null)
    val message: StateFlow<HomeMessage?> = _message.asStateFlow()

    private val _checkingAccess = MutableStateFlow(false)

    /** An AI action is waiting for the broker; the entry action shows progress. */
    val checkingAccess: StateFlow<Boolean> = _checkingAccess.asStateFlow()

    private val _capture = MutableStateFlow<MealSource?>(null)

    /** AI access is available: open the camera (S-03) or the photo picker (S-04), then [captureOpened]. */
    val capture: StateFlow<MealSource?> = _capture.asStateFlow()

    /** "N of 90 free pictures left" while the trial runs, once AI access exists; null otherwise. */
    val trial: StateFlow<PictureAllowance?> = access.access
        .map { it?.takeIf { a -> a.status == AiAccessStatus.TRIAL && a.aiEnabled }?.pictures }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The entry action the carousel starts on (F-35); null until it is read. */
    val entryDefault: StateFlow<EntryMethod?> = entryMethods.default
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The user chose [method] in the carousel: it is the default from now on. */
    fun chooseEntry(method: EntryMethod) {
        viewModelScope.launch { entryMethods.remember(method) }
    }

    private val _aiSheet = MutableStateFlow<AiSheet?>(null)

    /** S-19 paywall or S-20 waitlist after an AI action (doc 10 §4.13). */
    val aiSheet: StateFlow<AiSheet?> = _aiSheet.asStateFlow()

    /** The AI action the open sheet answered, repeated by Try again. */
    private var sheetSource: MealSource? = null

    /** Messages that arrived while another one was showing. */
    private val queued = ArrayDeque<HomeMessage>()

    init {
        // At app start: a stale AI status is refreshed in the background (doc 11 §8, cached ~1 h).
        // Picture reports that couldn't be sent before go out now.
        viewModelScope.launch {
            runCatching { access.refreshIfStale() }
            reporter.flush()
        }
        // The heads-up once, when a reported picture leaves 10 or fewer (doc 10 §2.3).
        viewModelScope.launch {
            val low = combine(access.access, notices.headsUpShown) { a, shown -> if (shown) 0 else lowLeft(a) }
                .first { it != null }
            if (low != null && low > 0) {
                notices.markHeadsUpShown()
                post(HomeMessage.FewPicturesLeft)
            }
        }
    }

    /** Free pictures left when the trial is low, or null; 0 once the heads-up was shown. */
    private fun lowLeft(a: AiAccess?): Int? =
        a?.takeIf { it.status == AiAccessStatus.TRIAL && it.pictures.isLow && it.pictures.left > 0 }?.pictures?.left

    private fun post(message: HomeMessage) {
        if (_message.value == null) _message.value = message else queued.addLast(message)
    }

    fun retry() {
        attempts.value++
    }

    /**
     * Take a photo or Gallery: the first AI action provisions this install (doc 11 §9).
     *
     * When the saved status already allows recognition, the camera or picker opens at once, even
     * if the status is over an hour old, and the status is checked in the background while the
     * user frames the photo. The broker often needs 3–4 s to start (measured December 2026), and
     * recognition checks access again before anything is sent. Without a saved status (first use)
     * or with one that doesn't allow recognition, the tap waits for the broker, so the paywall or
     * waitlist (S-19, S-20) shows instead of the camera.
     */
    fun onAiAction(source: MealSource) {
        require(source.isAiRecognition) { "Quick add needs no AI access" }
        if (_checkingAccess.value) return
        _checkingAccess.value = true
        viewModelScope.launch {
            try {
                val saved = try {
                    access.access.first()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (saved?.canRecognize == true) {
                    _aiSheet.value = null
                    _capture.value = source
                    _checkingAccess.value = false
                    refreshInBackground()
                } else {
                    answer(source, access.ensureAccess())
                }
            } finally {
                _checkingAccess.value = false
            }
        }
    }

    /** Refreshes a stale status (and wakes the broker) without holding up the camera. */
    private fun refreshInBackground() {
        viewModelScope.launch {
            try {
                access.ensureAccess()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Recognition asks again and reports what it finds.
            }
        }
    }

    private fun answer(source: MealSource, check: AccessCheck) {
        val sheet = check.toSheet()
        when {
            check is AccessCheck.Available -> {
                _aiSheet.value = null
                _capture.value = source
            }
            sheet != null -> {
                sheetSource = source
                _aiSheet.value = sheet
            }
            // Try again from the sheet failed again: the sheet says so itself.
            _aiSheet.value != null && check is AccessCheck.Failed -> _aiSheet.value = AiSheet.Failed(check.error)
            else -> {
                _aiSheet.value = null
                messageFor(check)?.let(::post)
            }
        }
    }

    /** Try again on S-19 / S-20 after the broker couldn't be asked. */
    fun retryAiAccess() {
        val source = sheetSource ?: return
        if (_aiSheet.value == AiSheet.Checking) return
        _aiSheet.value = AiSheet.Checking
        viewModelScope.launch { answer(source, access.ensureAccess()) }
    }

    fun closeAiSheet() {
        _aiSheet.value = null
        sheetSource = null
    }

    fun captureOpened() {
        _capture.value = null
    }

    fun onMealSaved(id: MealId) {
        viewModelScope.launch {
            // The first save offers Health Connect (S-10); its sheet confirms the save itself.
            if (healthConnect.state.first().choice == HealthConnectChoice.UNDECIDED) {
                val meal = meals.getMeal(id)
                _prompt.value = HealthConnectPrompt(PromptStep.ASK, meal?.let { savedSummary(it) }.orEmpty())
            } else {
                post(HomeMessage.MealSaved(id))
            }
        }
    }

    private val _prompt = MutableStateFlow<HealthConnectPrompt?>(null)

    /** S-10, shown after the first save until the user decides. */
    val prompt: StateFlow<HealthConnectPrompt?> = _prompt.asStateFlow()

    /** Later: the sheet closes undecided and comes back at the next save. */
    fun promptLater() {
        _prompt.value = null
    }

    fun promptKeepLocal() {
        viewModelScope.launch {
            healthConnect.update { it.copy(choice = HealthConnectChoice.LOCAL_ONLY) }
            _prompt.update { it?.copy(step = PromptStep.KEPT_LOCAL) }
        }
    }

    /** Connect: S-11 takes over and opens the system dialog. */
    fun promptConnect() {
        _prompt.value = null
    }

    private val _refreshing = MutableStateFlow(false)

    /** Pull to refresh on Home: Health Connect and the broker are being brought up to date. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val justSynced = MutableStateFlow(false)

    /**
     * Pull to refresh: syncs with Health Connect when connected and, at the same time, sends any
     * waiting picture reports and asks the broker for the AI status now, instead of waiting for the
     * hourly check. Afterwards the chip reads "Synced at 15:42" for a moment.
     */
    fun refresh() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            var synced = false
            try {
                coroutineScope {
                    launch {
                        reporter.flush()
                        runCatching { access.refreshNow() }
                    }
                    if (healthConnect.state.first().choice == HealthConnectChoice.CONNECTED) {
                        synced = syncProgress.syncNow() is SyncOutcome.Done
                    }
                }
            } finally {
                _refreshing.value = false
            }
            if (synced) {
                justSynced.value = true
                delay(JUST_SYNCED_MS)
                justSynced.value = false
            }
        }
    }

    /** "Synced at …": the time of the last sync, 24-hour. */
    val lastSyncTime: StateFlow<String?> = healthConnect.state
        .map { s -> s.lastSyncAt?.atZone(zone.get())?.toLocalTime()?.format(DateTimeFormatter.ofPattern("HH:mm")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** The "On device" chip: local-only, syncing, synced, or needing attention. */
    val syncChip: StateFlow<SyncChip> = combine(healthConnect.state, syncProgress.progress, justSynced) { hc, progress, just ->
        when {
            hc.choice != HealthConnectChoice.CONNECTED -> SyncChip.ON_DEVICE
            progress.running -> SyncChip.SYNCING
            just -> SyncChip.JUST_SYNCED
            progress.last is SyncOutcome.PermissionRevoked ||
                progress.last is SyncOutcome.Failed ||
                progress.last is SyncOutcome.Unavailable -> SyncChip.NOT_SYNCED
            else -> SyncChip.SYNCED
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SyncChip.ON_DEVICE)

    private fun savedSummary(meal: MealEntry): String {
        val time = meal.eatenAt.atZone(zone.get()).toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        return listOfNotNull(meal.name.ifBlank { null }, "${meal.energyKcal.roundToInt()} kcal", time).joinToString(" · ")
    }

    fun onMealEdited(id: MealId) {
        post(HomeMessage.MealEdited(id))
    }

    /** A meal deleted from S-15 opened from Home: S-18 offers Undo here. */
    val deleted: StateFlow<MealEntry?> = deleter.deleted

    fun undoDelete(entry: MealEntry) {
        viewModelScope.launch { deleter.undo(entry) }
    }

    fun deleteDismissed(entry: MealEntry) = deleter.dismiss(entry)

    fun messageShown() {
        _message.value = queued.removeFirstOrNull()
    }

    private fun messageFor(check: AccessCheck): HomeMessage? = when (check) {
        is AccessCheck.Available -> null
        is AccessCheck.NotAvailable -> when {
            !check.access.aiEnabled -> HomeMessage.AiPaused
            else -> HomeMessage.AiUnavailable
        }
        is AccessCheck.Failed -> when (check.error) {
            AccessError.OFFLINE -> HomeMessage.Offline
            AccessError.AI_PAUSED -> HomeMessage.AiPaused
            AccessError.BUSY -> HomeMessage.Busy
            AccessError.SERVICE -> HomeMessage.ServiceError
        }
    }

    private companion object {
        const val DAY_CHECK_MS = 60_000L
        const val STOP_TIMEOUT_MS = 5_000L
        const val JUST_SYNCED_MS = 2_000L
    }
}

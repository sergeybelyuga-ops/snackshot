package app.snackshot.ui.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealType
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.meal.MealListItem
import app.snackshot.ui.meal.toListItem
import app.snackshot.ui.state.UiError
import app.snackshot.ui.state.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One day of S-14: its meals (after the filters) and the day's total for all its meals. */
data class HistoryDay(val date: LocalDate, val meals: List<MealListItem>, val mealCount: Int, val dayKcal: Double) {
    val shownKcal: Double get() = meals.sumOf { it.energyKcal }

    /** A meal type filter hides some of the day's meals: the total reads "450 of 770 kcal". */
    val partial: Boolean get() = meals.size < mealCount
}

data class HistoryContent(
    val today: LocalDate,
    /** Days with at least one meal after the filters, newest first. */
    val days: List<HistoryDay>,
    val typeFilter: MealType?,
    val dayFilter: LocalDate?,
    /** Older days exist before the loaded ones (prototype "Loading older meals"). */
    val hasOlder: Boolean,
) {
    val filtered: Boolean get() = typeFilter != null || dayFilter != null
}

/**
 * S-14 Meal history (doc 10 §4.x, F-23, WBS 7.2): every saved meal, newest first, grouped by local
 * day. The last [PAGE_DAYS] days load first; older days follow 7 at a time as the list reaches its
 * end. Meal-type chips and a date filter narrow the list; day totals stay the day's real totals.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val meals: MealRepository,
    private val images: MealImageStore,
    private val deleter: MealDeleter,
    private val clock: Clock,
    private val zone: Provider<ZoneId>,
) : ViewModel() {
    private val days = MutableStateFlow(PAGE_DAYS)
    private val typeFilter = MutableStateFlow(handle.get<String>(KEY_TYPE)?.let { runCatching { MealType.valueOf(it) }.getOrNull() })
    private val dayFilter = MutableStateFlow(handle.get<String>(KEY_DAY)?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    private val attempts = MutableStateFlow(0)

    val state: StateFlow<UiState<HistoryContent>> = combine(days, dayFilter, attempts) { d, day, _ -> d to day }
        .flatMapLatest { (loadedDays, day) ->
            val z = zone.get()
            val today = LocalDate.now(clock.withZone(z))
            val first = day ?: today.minusDays(loadedDays - 1L)
            val last = day ?: today
            val from = first.atStartOfDay(z).toInstant()
            val until = last.plusDays(1).atStartOfDay(z).toInstant()
            combine(meals.observeMeals(from, until), typeFilter) { entries, type -> entries to type }
                .map { (entries, type) ->
                    val oldest = meals.oldestEatenAt()
                    if (oldest == null) return@map UiState.Empty
                    UiState.Success(content(entries, type, day, today, z, hasOlder = day == null && oldest < from))
                }
        }
        .catch { emit(UiState.Error(UiError(operation = "history"))) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading())

    private val _highlighted = MutableStateFlow<MealId?>(null)

    /** The meal just edited or restored, briefly highlighted (prototype `.is-restored`). */
    val highlighted: StateFlow<MealId?> = _highlighted.asStateFlow()
    private var highlightJob: Job? = null

    private val _changesSaved = MutableStateFlow(false)

    /** "Changes saved" after S-15 saved mode returns here. */
    val changesSaved: StateFlow<Boolean> = _changesSaved.asStateFlow()

    /** The meal whose S-18 Undo is offered (deleted here or on S-15). */
    val deleted: StateFlow<MealEntry?> = deleter.deleted

    fun retry() {
        attempts.value++
    }

    fun setTypeFilter(type: MealType?) {
        typeFilter.value = type
        handle[KEY_TYPE] = type?.name
    }

    fun setDayFilter(day: LocalDate?) {
        dayFilter.value = day
        handle[KEY_DAY] = day?.toString()
    }

    fun clearFilters() {
        setTypeFilter(null)
        setDayFilter(null)
    }

    /** The list reached its end: 7 more days. Days without meals are skipped, so this may repeat. */
    fun loadOlder() {
        val content = (state.value as? UiState.Success)?.data ?: return
        if (content.hasOlder) days.value += PAGE_DAYS
    }

    /** S-17 confirmed. */
    fun delete(id: MealId) {
        viewModelScope.launch { deleter.delete(id) }
    }

    fun undoDelete(entry: MealEntry) {
        viewModelScope.launch {
            deleter.undo(entry)
            highlight(entry.id)
        }
    }

    fun deleteDismissed(entry: MealEntry) = deleter.dismiss(entry)

    fun onMealEdited(id: MealId) {
        highlight(id)
        _changesSaved.value = true
    }

    fun changesSavedShown() {
        _changesSaved.value = false
    }

    private fun highlight(id: MealId) {
        highlightJob?.cancel()
        _highlighted.value = id
        highlightJob = viewModelScope.launch {
            delay(HIGHLIGHT_MS)
            _highlighted.value = null
        }
    }

    private fun content(
        entries: List<MealEntry>,
        type: MealType?,
        day: LocalDate?,
        today: LocalDate,
        z: ZoneId,
        hasOlder: Boolean,
    ): HistoryContent {
        val byDay = entries.groupBy { it.eatenAt.atZone(z).toLocalDate() }
        val shown = byDay.keys.sortedDescending().mapNotNull { date ->
            val all = byDay.getValue(date)
            val visible = all.filter { type == null || it.mealType == type }.sortedByDescending { it.eatenAt }
            if (visible.isEmpty()) {
                null
            } else {
                HistoryDay(
                    date = date,
                    meals = visible.map { it.toListItem(z, it.imageRef?.let(images::fileFor)) },
                    mealCount = all.size,
                    dayKcal = all.sumOf { it.energyKcal },
                )
            }
        }
        return HistoryContent(today = today, days = shown, typeFilter = type, dayFilter = day, hasOlder = hasOlder)
    }

    companion object {
        /** The first page and every "older" step, in days. */
        const val PAGE_DAYS = 7
        private const val KEY_TYPE = "typeFilter"
        private const val KEY_DAY = "dayFilter"
        private const val HIGHLIGHT_MS = 1_600L
        private const val STOP_TIMEOUT_MS = 5_000L
    }
}

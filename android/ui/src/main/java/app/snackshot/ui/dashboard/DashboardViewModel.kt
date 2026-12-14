package app.snackshot.ui.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.dashboard.DashboardMetric
import app.snackshot.domain.dashboard.DashboardPeriod
import app.snackshot.domain.dashboard.DashboardRange
import app.snackshot.domain.dashboard.DayIntake
import app.snackshot.domain.dashboard.IntakeAverage
import app.snackshot.domain.dashboard.IntakeSpan
import app.snackshot.domain.dashboard.intakeByDay
import app.snackshot.domain.dashboard.monthsOf
import app.snackshot.domain.dashboard.periodsWithData
import app.snackshot.domain.dashboard.weeksOf
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.nutrition.GoalsRepository
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionTotals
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What S-12 shows for the selected period. */
data class DashboardContent(
    val today: LocalDate,
    val period: DashboardPeriod,
    val metric: DashboardMetric,
    val goals: NutritionGoals,
    /** Logged days in the period ("no data" days are absent, not zero). */
    val days: Map<LocalDate, DayIntake>,
    /** Daily averages over the period's logged days. */
    val average: IntakeAverage,
    /** `D`: the day's totals and meals. */
    val dayTotals: NutritionTotals = NutritionTotals.ZERO,
    val dayMeals: List<MealListItem> = emptyList(),
    /** `3M` and `Y`: one bar per calendar month, oldest first. */
    val months: List<IntakeSpan> = emptyList(),
    /** `M`: weeks; `3M` and `Y`: months with data; both newest first. */
    val rows: List<IntakeSpan> = emptyList(),
    /** An earlier period still has meals; Previous is offered. */
    val hasEarlier: Boolean = false,
    /** `M`, `3M` and `Y`: the periods of this range with meals, newest first, for the period picker. */
    val choices: List<DashboardPeriod> = emptyList(),
) {
    val range: DashboardRange get() = period.range
    val isCurrent: Boolean get() = period.isCurrent(today)
    val hasData: Boolean get() = average.loggedDays > 0

    /** Today is inside the period, so its numbers are still changing. */
    val includesToday: Boolean get() = isCurrent && today in days
}

/**
 * S-12 Dashboard and S-13 Weekly summary (doc 10 §4.10, F-16, WBS 7.3). Totals come from the local
 * meals of the selected period only, grouped by local day, and update on every save, edit and
 * delete. Goals are the optional local ones from Nutrition preferences.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val meals: MealRepository,
    private val goals: GoalsRepository,
    private val images: MealImageStore,
    private val clock: Clock,
    private val zone: Provider<ZoneId>,
) : ViewModel() {
    private val range = MutableStateFlow(
        handle.get<String>(KEY_RANGE)?.let { runCatching { DashboardRange.valueOf(it) }.getOrNull() } ?: DashboardRange.DAY,
    )
    private val anchor =
        MutableStateFlow(handle.get<String>(KEY_ANCHOR)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today())
    private val metric = MutableStateFlow(
        handle.get<String>(KEY_METRIC)?.let { runCatching { DashboardMetric.valueOf(it) }.getOrNull() } ?: DashboardMetric.CALORIES,
    )
    private val attempts = MutableStateFlow(0)

    private val period = combine(range, anchor) { r, a -> DashboardPeriod.of(r, a) }

    val state: StateFlow<UiState<DashboardContent>> = combine(period, metric, attempts) { p, m, _ -> p to m }
        .flatMapLatest { (p, m) ->
            val z = zone.get()
            val from = p.start.atStartOfDay(z).toInstant()
            val until = p.end.plusDays(1).atStartOfDay(z).toInstant()
            combine(meals.observeMeals(from, until), goals.goals, meals.observeEatenTimes()) { entries, g, times ->
                Triple(entries, g, times)
            }.map { (entries, g, times) ->
                val oldest = meals.oldestEatenAt() ?: return@map UiState.Empty
                val today = today()
                val byDay = intakeByDay(entries, z)
                val content = DashboardContent(
                    today = today,
                    period = p,
                    metric = m,
                    goals = g,
                    days = byDay,
                    average = IntakeAverage.of(byDay.values),
                    hasEarlier = oldest.atZone(z).toLocalDate().isBefore(p.start),
                    choices = if (p.range == DashboardRange.DAY || p.range == DashboardRange.WEEK) {
                        emptyList()
                    } else {
                        periodsWithData(p.range, times.map { it.atZone(z).toLocalDate() }.toSet())
                    },
                )
                UiState.Success(
                    when (p.range) {
                        DashboardRange.DAY -> content.copy(
                            dayTotals = byDay[p.start]?.totals ?: NutritionTotals.ZERO,
                            dayMeals = entries.sortedBy { it.eatenAt }.map { it.toListItem(z, it.imageRef?.let(images::fileFor)) },
                        )
                        DashboardRange.WEEK -> content
                        DashboardRange.MONTH -> content.copy(rows = weeksOf(p, byDay, today))
                        // The current year shows months up to this one, not the months still ahead.
                        DashboardRange.THREE_MONTHS, DashboardRange.YEAR -> monthsOf(
                            p.copy(end = minOf(p.end, today)),
                            byDay,
                        ).let { months ->
                            content.copy(months = months, rows = months.filter { it.average.loggedDays > 0 }.reversed())
                        }
                    },
                )
            }
        }
        .catch { emit(UiState.Error(UiError(operation = "dashboard"))) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UiState.Loading())

    fun retry() {
        attempts.value++
    }

    /** A range segment: its current period. */
    fun setRange(next: DashboardRange) {
        select(next, today())
    }

    fun setMetric(next: DashboardMetric) {
        metric.value = next
        handle[KEY_METRIC] = next.name
    }

    fun previous() = shift(-1)

    fun next() = shift(1)

    /** Back to the period that contains today. */
    fun current() = select(range.value, today())

    /** The period picker: the period containing [date] (a day of `D` or `W`, a listed period's start), never after today. */
    fun pick(date: LocalDate) = select(range.value, minOf(date, today()))

    /** A day row or bar opens `D` for that day. */
    fun openDay(date: LocalDate) = select(DashboardRange.DAY, date)

    /** A week row of `M` opens S-13 for that week. */
    fun openWeek(date: LocalDate) = select(DashboardRange.WEEK, date)

    /** A month row of `3M` or `Y` opens `M` for that month. */
    fun openMonth(date: LocalDate) = select(DashboardRange.MONTH, date)

    private fun shift(steps: Long) {
        val today = today()
        val next = DashboardPeriod.of(range.value, anchor.value).shifted(steps)
        if (next.start.isAfter(today)) return
        select(range.value, next.start)
    }

    private fun select(r: DashboardRange, date: LocalDate) {
        range.value = r
        anchor.value = date
        handle[KEY_RANGE] = r.name
        handle[KEY_ANCHOR] = date.toString()
    }

    private fun today(): LocalDate = LocalDate.now(clock.withZone(zone.get()))

    private companion object {
        const val KEY_RANGE = "range"
        const val KEY_ANCHOR = "anchor"
        const val KEY_METRIC = "metric"
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

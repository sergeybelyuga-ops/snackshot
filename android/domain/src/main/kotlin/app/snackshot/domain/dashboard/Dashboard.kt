package app.snackshot.domain.dashboard

import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionTotals
import app.snackshot.domain.nutrition.total
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** S-12 time ranges (F-16): `D`, `W`, `M`, `3M`, `Y`. */
enum class DashboardRange { DAY, WEEK, MONTH, THREE_MONTHS, YEAR }

/**
 * A selected period, `[start, end]` in local dates. Weeks run Monday to Sunday; months, three months
 * (calendar quarters: Jan – Mar, Apr – Jun, Jul – Sep, Oct – Dec) and years are calendar ones
 * (doc 10 §4.10). The current period may end in the future: days after today simply have no data.
 */
data class DashboardPeriod(val range: DashboardRange, val start: LocalDate, val end: LocalDate) {
    init {
        require(!end.isBefore(start)) { "Period ends before it starts: $start..$end" }
    }

    operator fun contains(date: LocalDate): Boolean = !date.isBefore(start) && !date.isAfter(end)

    fun isCurrent(today: LocalDate): Boolean = today in this

    /** The period [steps] before (negative) or after (positive) this one, of the same range. */
    fun shifted(steps: Long): DashboardPeriod = when (range) {
        DashboardRange.DAY -> of(range, start.plusDays(steps))
        DashboardRange.WEEK -> of(range, start.plusWeeks(steps))
        DashboardRange.MONTH -> of(range, start.plusMonths(steps))
        DashboardRange.THREE_MONTHS -> of(range, start.plusMonths(3 * steps))
        DashboardRange.YEAR -> of(range, start.plusYears(steps))
    }

    /** Days from [start] to [end] that are not after [today]. */
    fun daysUntil(today: LocalDate): List<LocalDate> =
        generateSequence(start) { it.plusDays(1) }.takeWhile { !it.isAfter(end) && !it.isAfter(today) }.toList()

    companion object {
        /** The period of [range] that contains [date]. */
        fun of(range: DashboardRange, date: LocalDate): DashboardPeriod = when (range) {
            DashboardRange.DAY -> DashboardPeriod(range, date, date)
            DashboardRange.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let {
                DashboardPeriod(range, it, it.plusDays(6))
            }
            DashboardRange.MONTH -> YearMonth.from(date).let { DashboardPeriod(range, it.atDay(1), it.atEndOfMonth()) }
            DashboardRange.THREE_MONTHS -> YearMonth.of(date.year, (date.monthValue - 1) / 3 * 3 + 1).let {
                DashboardPeriod(range, it.atDay(1), it.plusMonths(2).atEndOfMonth())
            }
            DashboardRange.YEAR -> DashboardPeriod(range, date.withDayOfYear(1), date.withDayOfYear(date.lengthOfYear()))
        }
    }
}

/**
 * The periods of [range] that contain at least one of [dates], newest first: the choices of the
 * S-12 period picker for `M`, `3M` and `Y`.
 */
fun periodsWithData(range: DashboardRange, dates: Collection<LocalDate>): List<DashboardPeriod> =
    dates.map { DashboardPeriod.of(range, it) }.distinct().sortedByDescending { it.start }

/** One local day's totals; only days with at least one meal exist ("no data" is not zero). */
data class DayIntake(val date: LocalDate, val totals: NutritionTotals, val meals: Int)

/** Daily averages over the logged days of a span (F-16 "average per day"). */
data class IntakeAverage(val loggedDays: Int, val perDay: NutritionTotals) {
    companion object {
        val NONE = IntakeAverage(0, NutritionTotals.ZERO)

        fun of(days: Collection<DayIntake>): IntakeAverage {
            if (days.isEmpty()) return NONE
            val sum = days.fold(NutritionTotals.ZERO) { acc, d -> acc + d.totals }
            val n = days.size.toDouble()
            return IntakeAverage(days.size, NutritionTotals(sum.energyKcal / n, sum.proteinGrams / n, sum.carbsGrams / n, sum.fatGrams / n))
        }
    }
}

/** A part of a period (a week of a month, a month of 3M or Y) with its daily average. */
data class IntakeSpan(val start: LocalDate, val end: LocalDate, val average: IntakeAverage) {
    /** A month cut by the period's edges, such as "Jun 24 – 30". */
    fun isPartialMonth(): Boolean = start.dayOfMonth != 1 || end != YearMonth.from(end).atEndOfMonth()
}

/** Meals grouped by the device's local day (the same day boundaries as Home and History). */
fun intakeByDay(meals: List<MealEntry>, zone: ZoneId): Map<LocalDate, DayIntake> =
    meals.groupBy { it.eatenAt.atZone(zone).toLocalDate() }.mapValues { (date, list) ->
        DayIntake(date, list.map { it.values }.total(), list.size)
    }

/** M rows: Monday–Sunday weeks clipped to the month and to today, newest first. */
fun weeksOf(period: DashboardPeriod, days: Map<LocalDate, DayIntake>, today: LocalDate): List<IntakeSpan> {
    val last = minOf(period.end, today)
    if (last.isBefore(period.start)) return emptyList()
    val spans = mutableListOf<IntakeSpan>()
    var from = period.start
    while (!from.isAfter(last)) {
        val to = minOf(from.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)), last)
        spans += span(from, to, days)
        from = to.plusDays(1)
    }
    return spans.reversed()
}

/** 3M and Y bars and rows: each calendar month in the period, clipped to the period, oldest first. */
fun monthsOf(period: DashboardPeriod, days: Map<LocalDate, DayIntake>): List<IntakeSpan> {
    val spans = mutableListOf<IntakeSpan>()
    var month = YearMonth.from(period.start)
    while (!month.atDay(1).isAfter(period.end)) {
        spans += span(maxOf(month.atDay(1), period.start), minOf(month.atEndOfMonth(), period.end), days)
        month = month.plusMonths(1)
    }
    return spans
}

private fun span(from: LocalDate, to: LocalDate, days: Map<LocalDate, DayIntake>): IntakeSpan {
    val logged = days.values.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
    return IntakeSpan(from, to, IntakeAverage.of(logged))
}

/** The value a chart shows (S-12 metric selector). */
enum class DashboardMetric {
    CALORIES,
    CARBS,
    FAT,
    PROTEIN,
    ;

    fun of(totals: NutritionTotals): Double = when (this) {
        CALORIES -> totals.energyKcal
        CARBS -> totals.carbsGrams
        FAT -> totals.fatGrams
        PROTEIN -> totals.proteinGrams
    }

    /** The personal range: the calorie goal range, or ±10 % around a macro goal; null without a goal. */
    fun band(goals: NutritionGoals): ClosedFloatingPointRange<Double>? = when (this) {
        CALORIES -> goals.calories?.let { it.minKcal.toDouble()..it.maxKcal.toDouble() }
        CARBS -> goals.carbsGrams?.let(::macro)
        FAT -> goals.fatGrams?.let(::macro)
        PROTEIN -> goals.proteinGrams?.let(::macro)
    }

    /** The goal itself, for "68 of 220 g"; the middle of the calorie range. */
    fun goal(goals: NutritionGoals): Double? = when (this) {
        CALORIES -> goals.calories?.targetKcal?.toDouble()
        CARBS -> goals.carbsGrams?.toDouble()
        FAT -> goals.fatGrams?.toDouble()
        PROTEIN -> goals.proteinGrams?.toDouble()
    }

    private fun macro(grams: Int) = NutritionGoals.macroBand(grams).let { it.first.toDouble()..it.last.toDouble() }
}

/** Below, inside or above the personal range; always shown with its label (doc 10 §3.1). */
enum class GoalStatus {
    BELOW,
    IN_RANGE,
    ABOVE,
    ;

    companion object {
        fun of(value: Double, band: ClosedFloatingPointRange<Double>): GoalStatus = when {
            value < band.start -> BELOW
            value > band.endInclusive -> ABOVE
            else -> IN_RANGE
        }
    }
}

private operator fun NutritionTotals.plus(other: NutritionTotals) = NutritionTotals(
    energyKcal + other.energyKcal,
    proteinGrams + other.proteinGrams,
    carbsGrams + other.carbsGrams,
    fatGrams + other.fatGrams,
)

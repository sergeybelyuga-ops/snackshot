package app.snackshot.domain.dashboard

import app.snackshot.domain.nutrition.CalorieRange
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionTotals
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DashboardTest {
    private val today = LocalDate.parse("2026-09-24") // Thursday

    private fun day(date: String, kcal: Double, carbs: Double = 0.0) =
        LocalDate.parse(date).let { it to DayIntake(it, NutritionTotals(kcal, 0.0, carbs, 0.0), 1) }

    @Test
    fun `periods follow weeks from Monday, calendar months, quarters and years`() {
        assertEquals(
            LocalDate.parse("2026-09-21")..LocalDate.parse("2026-09-27"),
            DashboardPeriod.of(DashboardRange.WEEK, today).let {
                it.start..it.end
            },
        )
        assertEquals(LocalDate.parse("2026-09-01"), DashboardPeriod.of(DashboardRange.MONTH, today).start)
        assertEquals(LocalDate.parse("2026-09-30"), DashboardPeriod.of(DashboardRange.MONTH, today).end)
        // Jul – Sep for today (doc 10 §4.10); the previous one is Apr – Jun.
        val threeMonths = DashboardPeriod.of(DashboardRange.THREE_MONTHS, today)
        assertEquals(LocalDate.parse("2026-07-01")..LocalDate.parse("2026-09-30"), threeMonths.start..threeMonths.end)
        assertEquals(LocalDate.parse("2026-04-01")..LocalDate.parse("2026-06-30"), threeMonths.shifted(-1).let { it.start..it.end })
        assertEquals(LocalDate.parse("2026-10-01"), DashboardPeriod.of(DashboardRange.THREE_MONTHS, LocalDate.parse("2026-12-31")).start)
        assertEquals(LocalDate.parse("2026-01-01"), DashboardPeriod.of(DashboardRange.YEAR, today).start)
        assertEquals(LocalDate.parse("2025-12-31"), DashboardPeriod.of(DashboardRange.YEAR, today).shifted(-1).end)
    }

    @Test
    fun `a week lists only days up to today, and the current period knows it`() {
        val week = DashboardPeriod.of(DashboardRange.WEEK, today)

        assertEquals(4, week.daysUntil(today).size)
        assertTrue(week.isCurrent(today))
        assertFalse(week.shifted(-1).isCurrent(today))
    }

    @Test
    fun `averages count logged days only`() {
        val avg = IntakeAverage.of(listOf(day("2026-09-21", 2000.0).second, day("2026-09-23", 1000.0).second))

        assertEquals(2, avg.loggedDays)
        assertEquals(1500.0, avg.perDay.energyKcal, 0.0)
        assertEquals(IntakeAverage.NONE, IntakeAverage.of(emptyList()))
    }

    @Test
    fun `month rows are Monday to Sunday weeks, clipped to the month and today, newest first`() {
        val days = mapOf(day("2026-09-01", 2000.0), day("2026-09-07", 1800.0), day("2026-09-24", 900.0))

        val weeks = weeksOf(DashboardPeriod.of(DashboardRange.MONTH, today), days, today)

        assertEquals(
            listOf("2026-09-21..2026-09-24", "2026-09-14..2026-09-20", "2026-09-07..2026-09-13", "2026-09-01..2026-09-06"),
            weeks.map { "${it.start}..${it.end}" },
        )
        assertEquals(900.0, weeks[0].average.perDay.energyKcal, 0.0)
        assertEquals(0, weeks[1].average.loggedDays)
    }

    @Test
    fun `three months has a bar per calendar month, the current one partial`() {
        val days = mapOf(day("2026-06-30", 2400.0), day("2026-07-10", 2200.0), day("2026-07-11", 2000.0))
        val quarter = DashboardPeriod.of(DashboardRange.THREE_MONTHS, today)

        val months = monthsOf(quarter.copy(end = today), days)

        assertEquals(listOf("2026-07-01", "2026-08-01", "2026-09-01"), months.map { it.start.toString() })
        assertFalse(months.first().isPartialMonth())
        assertTrue(months.last().isPartialMonth())
        assertEquals(2100.0, months[0].average.perDay.energyKcal, 0.0)
    }

    @Test
    fun `the picker lists only periods with meals, newest first`() {
        val dates = listOf("2025-11-03", "2026-02-10", "2026-02-11", "2026-09-24").map(LocalDate::parse)

        assertEquals(
            listOf("2026-09-01", "2026-02-01", "2025-11-01"),
            periodsWithData(DashboardRange.MONTH, dates).map { it.start.toString() },
        )
        assertEquals(
            listOf("2026-07-01", "2026-01-01", "2025-10-01"),
            periodsWithData(DashboardRange.THREE_MONTHS, dates).map { it.start.toString() },
        )
        assertEquals(listOf(2026, 2025), periodsWithData(DashboardRange.YEAR, dates).map { it.start.year })
    }

    @Test
    fun `the personal range is the calorie goal range or ±10 percent of a macro goal`() {
        val goals = NutritionGoals(calories = CalorieRange(2070, 2530), carbsGrams = 220)

        assertEquals(2070.0..2530.0, DashboardMetric.CALORIES.band(goals))
        assertEquals(198.0..242.0, DashboardMetric.CARBS.band(goals))
        assertNull(DashboardMetric.FAT.band(goals))
        assertEquals(GoalStatus.BELOW, GoalStatus.of(770.0, 2070.0..2530.0))
        assertEquals(GoalStatus.IN_RANGE, GoalStatus.of(2530.0, 2070.0..2530.0))
        assertEquals(GoalStatus.ABOVE, GoalStatus.of(2610.0, 2070.0..2530.0))
    }
}

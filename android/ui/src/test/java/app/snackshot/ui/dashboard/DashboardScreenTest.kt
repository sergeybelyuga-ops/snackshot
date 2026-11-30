package app.snackshot.ui.dashboard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.snackshot.domain.dashboard.DashboardMetric
import app.snackshot.domain.dashboard.DashboardPeriod
import app.snackshot.domain.dashboard.DashboardRange
import app.snackshot.domain.dashboard.DayIntake
import app.snackshot.domain.dashboard.IntakeAverage
import app.snackshot.domain.nutrition.CalorieRange
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionTotals
import app.snackshot.ui.state.UiState
import app.snackshot.ui.theme.SnackshotTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class DashboardScreenTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.parse("2026-09-24")
    private val opened = mutableListOf<LocalDate>()

    private fun week(goals: NutritionGoals): DashboardContent {
        val days = listOf(
            DayIntake(LocalDate.parse("2026-09-21"), NutritionTotals(2190.0, 132.0, 248.0, 74.0), 4),
            DayIntake(LocalDate.parse("2026-09-23"), NutritionTotals(530.0, 25.0, 77.0, 13.0), 2),
        )
        return DashboardContent(
            today = today,
            period = DashboardPeriod.of(DashboardRange.WEEK, today),
            metric = DashboardMetric.CALORIES,
            goals = goals,
            days = days.associateBy { it.date },
            average = IntakeAverage.of(days),
            hasEarlier = true,
        )
    }

    private fun show(content: DashboardContent) {
        compose.setContent {
            SnackshotTheme {
                DashboardScreen(UiState.Success(content), DashboardActions(onOpenDay = { opened += it }))
            }
        }
    }

    @Test
    fun `the week shows its daily average, a spoken chart summary, and day rows that open D`() {
        show(week(NutritionGoals(calories = CalorieRange(2070, 2530))))

        // The period title; the day rows repeat it as their section title.
        compose.onAllNodesWithText("Sep 21 – 27", substring = true, useUnmergedTree = true)[0].assertIsDisplayed()
        compose.onNode(
            hasContentDescription("Personal range 2,070 to 2,530 kilocalories", substring = true) and
                hasContentDescription("Mon, Sep 21: 2,190 kilocalories, In range", substring = true),
        ).assertExists()

        compose.onNode(hasContentDescription("Wed, Sep 23", substring = true) and hasContentDescription("Open day", substring = true))
            .performScrollTo()
            .performClick()
        assertEquals(listOf(LocalDate.parse("2026-09-23")), opened)
    }

    @Test
    fun `without goals the dashboard still works and says no goal is set`() {
        show(week(NutritionGoals.NONE))

        compose.onNodeWithText("No calorie goal set, so your average can’t be compared with a target.").assertIsDisplayed()
        compose.onNode(hasContentDescription("No goal set", substring = true)).assertExists()
    }
}

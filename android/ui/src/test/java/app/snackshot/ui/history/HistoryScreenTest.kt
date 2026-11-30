package app.snackshot.ui.history

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.meal.MealListItem
import app.snackshot.ui.state.UiState
import app.snackshot.ui.theme.SnackshotTheme
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HistoryScreenTest {
    @get:Rule val compose = createComposeRule()

    private val today = LocalDate.parse("2026-11-27")
    private val opened = mutableListOf<MealId>()
    private val deleted = mutableListOf<MealId>()
    private var types = mutableListOf<MealType?>()
    private var cleared = 0

    private fun item(id: String, name: String, type: MealType, hour: Int, kcal: Double) = MealListItem(
        id = MealId(id),
        name = name,
        source = MealSource.PHOTO,
        mealType = type,
        time = LocalTime.of(hour, 0),
        grams = 350.0,
        energyKcal = kcal,
        values = NutritionValues(kcal, 38.0, 14.0, 26.0),
    )

    private val salad = item("salad", "Grilled chicken salad", MealType.LUNCH, 11, 450.0)

    private fun show(content: HistoryContent) {
        compose.setContent {
            SnackshotTheme {
                HistoryScreen(
                    state = UiState.Success(content),
                    highlighted = null,
                    actions = HistoryActions(
                        onType = { types += it },
                        onClearFilters = { cleared++ },
                        onOpen = { opened += it },
                        onDelete = { deleted += it },
                    ),
                )
            }
        }
    }

    @Test
    fun `a filtered day shows the shown and the full total, and a row opens its meal`() {
        show(
            HistoryContent(
                today = today,
                days = listOf(HistoryDay(today, listOf(salad), mealCount = 2, dayKcal = 770.0)),
                typeFilter = MealType.LUNCH,
                dayFilter = null,
                hasOlder = false,
            ),
        )

        compose.onNodeWithText("Today").assertIsDisplayed()
        compose.onNodeWithContentDescription("450 of 770 kilocalories for the day").assertIsDisplayed()
        compose.onNodeWithText("That’s the start of your history").assertIsDisplayed()

        compose.onNode(hasContentDescription("Grilled chicken salad, Lunch", substring = true) and hasClickAction()).performClick()
        assertEquals(listOf(salad.id), opened)

        compose.onNodeWithText("All").performClick()
        assertEquals(listOf<MealType?>(null), types)
    }

    @Test
    fun `Delete from the row menu asks first`() {
        show(HistoryContent(today, listOf(HistoryDay(today, listOf(salad), 1, 450.0)), null, null, hasOlder = false))

        compose.onNodeWithContentDescription("More options for Grilled chicken salad").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete this meal?").assertIsDisplayed()
        assertEquals("nothing is deleted before the confirmation", emptyList<MealId>(), deleted)

        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf(salad.id), deleted)
    }

    @Test
    fun `filters with no match explain it and offer to clear them`() {
        show(HistoryContent(today, emptyList(), MealType.SNACK, today, hasOlder = false))

        compose.onNodeWithText("Nothing was logged as Snack today. Change the filters to see other meals.").assertIsDisplayed()
        compose.onNodeWithText("Clear filters").performClick()
        assertEquals(1, cleared)
    }
}

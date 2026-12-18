package app.snackshot.ui.food

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.FakeCustomFoods
import app.snackshot.ui.FakeFoodPhotos
import app.snackshot.ui.FakeGoals
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_NOW
import app.snackshot.ui.TEST_ZONE
import app.snackshot.ui.meal.MealSaver
import app.snackshot.ui.quickAddMeal
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.tmpDir
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class FoodSearchScreenTest {
    @get:Rule val compose = createComposeRule()

    private val clock = MutableClock()
    private val meals = FakeMealRepository()
    private val foods = FakeCustomFoods()
    private var saved: MealId? = null
    private var opened = ""

    private fun show() {
        val vm =
            FoodSearchViewModel(meals, foods, FakeGoals(), MealSaver(meals, clock), clock, FakeFoodPhotos(), FakeImages(tmpDir())) {
                TEST_ZONE
            }
        compose.setContent {
            SnackshotTheme {
                FoodSearchScreenRoute(vm, onSaved = { saved = it }, onQuickAdd = { opened = "quick add" }, onBack = { opened = "back" })
            }
        }
    }

    private fun search(text: String) = compose.onNode(hasSetTextAction() and hasText("What did you eat?")).performTextInput(text)

    private fun hasText(text: String) = androidx.compose.ui.test.hasText(text)

    @Test
    fun `the start view offers Quick add, recent meals and My foods`() {
        meals.meals.value = listOf(quickAddMeal("1", TEST_NOW.minusSeconds(3600), 450.0, name = "Chicken soup"))
        runBlocking { foods.save("Kefir", 250.0, NutritionValues(energyKcal = 100.0)) }
        show()
        compose.onNodeWithText("Know the calories? Enter kcal and macros directly.").performClick()
        assertEquals("quick add", opened)
        compose.onNodeWithText("Recent").assertIsDisplayed()
        compose.onNodeWithContentDescription("Chicken soup.", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Kefir. 100 kcal, Per serving · 250 g. Choose portion").assertIsDisplayed()
    }

    @Test
    fun `a search finds a food, and its portion is saved to the log`() {
        runBlocking { foods.save("Grilled chicken", 100.0, NutritionValues(energyKcal = 165.0, proteinGrams = 31.0)) }
        show()
        search("chick")
        compose.onNodeWithText("1 result for “chick”").assertIsDisplayed()
        compose.onNodeWithContentDescription("Grilled chicken.", substring = true).performClick()
        compose.onNodeWithText("165 kcal per 100 g", substring = true).assertIsDisplayed()
        compose.onNodeWithText("150 g").performClick()
        compose.onNodeWithText("kcal for 150 g", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Save to log").performClick()
        compose.waitForIdle()

        val meal = meals.meals.value.single()
        assertEquals(saved, meal.id)
        assertEquals("Grilled chicken", meal.name)
        assertEquals(247.5, meal.energyKcal, 1e-9)
    }

    @Test
    fun `an invalid portion can't be saved`() {
        runBlocking { foods.save("Rice", 100.0, NutritionValues(energyKcal = 130.0)) }
        show()
        compose.onNodeWithContentDescription("Rice.", substring = true).performClick()
        compose.onNode(hasSetTextAction() and hasText("100")).performTextReplacement("0")
        compose.onNodeWithText("Enter a portion above 0").assertIsDisplayed()
        compose.onNodeWithText("Save to log").assertIsNotEnabled()
    }

    @Test
    fun `no results offer Quick add and clearing the search`() {
        show()
        search("dragon fruit")
        compose.onNodeWithText("No results for “dragon fruit”").assertIsDisplayed()
        compose.onNodeWithText("Clear search").performClick()
        compose.onNodeWithText("Recent").assertIsDisplayed()
    }
}

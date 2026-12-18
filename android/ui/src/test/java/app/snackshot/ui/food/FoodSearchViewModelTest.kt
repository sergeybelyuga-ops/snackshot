package app.snackshot.ui.food

import app.snackshot.domain.food.FoodChoice
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.CalorieRange
import app.snackshot.domain.nutrition.NutritionGoals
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
import app.snackshot.ui.tmpDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FoodSearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableClock()
    private val meals = FakeMealRepository()
    private val foods = FakeCustomFoods()
    private val goals = FakeGoals()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): FoodSearchViewModel {
        val vm =
            FoodSearchViewModel(meals, foods, goals, MealSaver(meals, clock), clock, FakeFoodPhotos(), FakeImages(tmpDir())) { TEST_ZONE }
        backgroundScope.launch { vm.content.collect() }
        backgroundScope.launch { vm.day.collect() }
        advanceUntilIdle()
        return vm
    }

    private suspend fun saveFood(name: String, grams: Double?, kcal: Double) =
        foods.save(name, grams, NutritionValues(energyKcal = kcal, proteinGrams = 10.0, carbsGrams = 20.0, fatGrams = 5.0))

    @Test
    fun `the start view lists recent meals and My foods, and a query finds both`() = runTest(dispatcher) {
        meals.meals.value = listOf(
            quickAddMeal("1", TEST_NOW.minusSeconds(3600), 450.0, name = "Chicken soup").copy(grams = 400.0),
            quickAddMeal("2", TEST_NOW.minusSeconds(7200), 300.0, name = ""),
        )
        saveFood("Grilled chicken", 100.0, 165.0)
        saveFood("Kefir", 250.0, 100.0)
        val vm = viewModel()

        val start = vm.content.value
        assertEquals(listOf("Chicken soup"), start.recent.map { it.name })
        assertEquals(setOf("Grilled chicken", "Kefir"), start.saved.map { it.name }.toSet())

        vm.onQuery("chick")
        advanceUntilIdle()
        assertEquals(listOf("Chicken soup", "Grilled chicken"), vm.content.value.matches.map { it.choice.name })
    }

    @Test
    fun `a saved food logs its portion scaled by grams and moves up in My foods`() = runTest(dispatcher) {
        val rice = saveFood("Rice", 100.0, 130.0)
        val vm = viewModel()
        vm.choose(FoodChoice.Saved(rice))
        assertEquals("100", vm.portion.value!!.amount)
        vm.step(up = true)
        vm.onAmount("150")
        assertEquals(195.0, vm.portion.value!!.values!!.energyKcal!!, 1e-9)

        vm.save()
        advanceUntilIdle()
        val meal = meals.meals.value.single()
        assertEquals(vm.saved.value, meal.id)
        assertEquals(MealSource.QUICK_ADD, meal.source)
        assertEquals("Rice", meal.name)
        assertEquals(150.0, meal.grams!!, 1e-9)
        assertEquals(195.0, meal.energyKcal, 1e-9)
        assertEquals(MealType.LUNCH, meal.mealType)
        assertEquals(TEST_NOW, meal.eatenAt)
        assertEquals(1, foods.foods.value.single().timesUsed)
    }

    @Test
    fun `a recent meal starts at its last portion and is not saved to My foods`() = runTest(dispatcher) {
        val soup = quickAddMeal("1", TEST_NOW.minusSeconds(3600), 120.0, name = "Chicken soup", carbs = 9.0).copy(grams = 400.0)
        meals.meals.value = listOf(soup)
        val vm = viewModel()
        vm.choose(FoodChoice.Recent(soup))
        assertEquals("400", vm.portion.value!!.amount)
        vm.onAmount("200")
        vm.save()
        advanceUntilIdle()

        assertEquals(2, meals.meals.value.size)
        assertEquals(60.0, meals.meals.value.first { it.id != soup.id }.energyKcal, 1e-9)
        assertTrue(foods.foods.value.isEmpty())
    }

    @Test
    fun `a food without a weight is logged by servings`() = runTest(dispatcher) {
        val bar = saveFood("Protein bar", null, 210.0)
        val vm = viewModel()
        vm.choose(FoodChoice.Saved(bar))
        assertTrue(vm.portion.value!!.byServing)
        vm.step(up = true)
        assertEquals("1.5", vm.portion.value!!.amount)
        vm.save()
        advanceUntilIdle()
        val meal = meals.meals.value.single()
        assertNull(meal.grams)
        assertEquals(315.0, meal.energyKcal, 1e-9)
    }

    @Test
    fun `invalid portions block the save and say why`() = runTest(dispatcher) {
        val rice = saveFood("Rice", 100.0, 130.0)
        val vm = viewModel()
        vm.choose(FoodChoice.Saved(rice))
        for ((typed, error) in listOf(
            "" to PortionError.EMPTY,
            "abc" to PortionError.NOT_A_NUMBER,
            "0" to PortionError.ZERO,
            "5001" to PortionError.TOO_HIGH,
        )) {
            vm.onAmount(typed)
            assertEquals(typed, error, vm.portion.value!!.error)
            assertNull(vm.portion.value!!.values)
        }
        // 9,000 g of a 130 kcal food is under the gram limit but over what a meal can hold.
        val fat = saveFood("Oil", 100.0, 900.0)
        vm.choose(FoodChoice.Saved(fat))
        vm.onAmount("2000")
        assertEquals(PortionError.TOO_HIGH, vm.portion.value!!.error)
        vm.save()
        advanceUntilIdle()
        assertTrue(meals.meals.value.isEmpty())
        assertNotNull(vm.portion.value)
    }

    @Test
    fun `today's calories and the goal are known for the total after saving`() = runTest(dispatcher) {
        goals.state.value = NutritionGoals(calories = CalorieRange(2000, 2600))
        meals.meals.value = listOf(quickAddMeal("1", TEST_NOW.minusSeconds(3600), 770.0))
        val vm = viewModel()
        val day = vm.day.value!!
        assertEquals(770.0, day.todayKcal, 1e-9)
        assertEquals(2300, day.goals.calories!!.targetKcal)
    }
}

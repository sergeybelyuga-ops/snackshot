package app.snackshot.ui.review

import androidx.lifecycle.SavedStateHandle
import app.snackshot.domain.meal.MealDraft
import app.snackshot.domain.meal.MealEdit
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.meal.NutritionEstimate
import app.snackshot.domain.meal.PendingMeal
import app.snackshot.domain.nutrition.NutrientField
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.FakeCustomFoods
import app.snackshot.ui.FakeFoodPhotos
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.FakePendingMeals
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_NOW
import app.snackshot.ui.TEST_ZONE
import app.snackshot.ui.food.FoodSaver
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.meal.MealSaver
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class MealReviewViewModelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableClock()
    private val meals = FakeMealRepository()
    private val foods = FakeCustomFoods()
    private val foodPhotos = FakeFoodPhotos()

    private fun foodSaver() = FoodSaver(foods, foodPhotos, FakeImages(tmp.root))

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun draft(values: NutritionValues = NutritionValues(400.0, 30.0, 40.0, 10.0), confidence: Double = 0.86) =
        MealDraft.fromEstimate(
            source = MealSource.PHOTO,
            estimate = NutritionEstimate("Grilled chicken salad", 200.0, values, confidence),
            eatenAt = TEST_NOW,
            zoneOffset = TEST_ZONE.rules.getOffset(TEST_NOW),
            mealType = MealType.LUNCH,
            imageRef = "meal-images/x.jpg",
        )

    private fun TestScope.viewModel(pending: FakePendingMeals, handle: SavedStateHandle = SavedStateHandle()): MealReviewViewModel {
        val vm =
            MealReviewViewModel(
                handle,
                meals,
                MealDeleter(meals),
                pending,
                FakeImages(tmp.root),
                MealSaver(meals, clock),
                clock,
                foodSaver(),
            ) {
                TEST_ZONE
            }
        advanceUntilIdle()
        return vm
    }

    @Test
    fun `the portion rescales the values and every change is kept in the draft`() = runTest(dispatcher) {
        val pending = FakePendingMeals(PendingMeal.Reviewing(draft()))
        val vm = viewModel(pending)

        vm.onGrams("300")
        advanceUntilIdle()

        assertEquals(600.0, vm.state.value.draft!!.values.energyKcal!!, 0.001)
        assertEquals(300.0, (pending.state.value as PendingMeal.Reviewing).draft.grams)
        assertTrue(vm.state.value.canReset)

        vm.stepGrams(up = false)
        assertEquals(290.0, vm.state.value.draft!!.grams)
        assertEquals("290", vm.state.value.gramsText)
    }

    @Test
    fun `Save to My foods keeps the food as shown, with a copy of the meal photo`() = runTest(dispatcher) {
        java.io.File(tmp.root, "meal-images").mkdirs()
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2)
        java.io.File(tmp.root, "meal-images/x.jpg").writeBytes(jpeg)
        val vm = viewModel(FakePendingMeals(PendingMeal.Reviewing(draft())))
        vm.onGrams("300")
        vm.saveToMyFoods()
        // The photo is copied on the IO dispatcher: wait for the answer.
        vm.state.first { it.foodSaved != null }

        val food = foods.foods.value.single()
        assertEquals("Grilled chicken salad", food.name)
        assertEquals(300.0, food.servingGrams!!, 0.0)
        assertEquals(600.0, food.values.energyKcal!!, 0.001)
        assertTrue(foodPhotos.photos.getValue(food.photoRef!!).contentEquals(jpeg))
        assertEquals(FoodSaved.SAVED, vm.state.value.foodSaved)
        assertTrue(vm.state.value.savedAsFood)
        vm.foodSavedShown()
        assertEquals(null, vm.state.value.foodSaved)
        assertTrue("the icon keeps showing it", vm.state.value.savedAsFood)
        assertEquals("the meal itself is not saved by this", 0, meals.meals.value.size)
    }

    @Test
    fun `an invalid portion blocks Save without losing the typed text`() = runTest(dispatcher) {
        val vm = viewModel(FakePendingMeals(PendingMeal.Reviewing(draft())))

        vm.onGrams("0")

        assertTrue(vm.state.value.gramsInvalid)
        assertFalse(vm.state.value.canSave)
        assertEquals("0", vm.state.value.gramsText)
        assertEquals(200.0, vm.state.value.draft!!.grams)
    }

    @Test
    fun `the edit sheet keeps only values that differ from what it showed`() = runTest(dispatcher) {
        val vm = viewModel(FakePendingMeals(PendingMeal.Reviewing(draft())))

        val ok = vm.applyEdit(
            NutritionEdit(
                name = "Chicken salad",
                mealType = MealType.DINNER,
                time = LocalTime.of(12, 30),
                grams = "100",
                // 100 g shows 200 kcal, 20 g carbs, 5 g fat, 15 g protein; only protein is changed.
                energy = "200",
                carbs = "20",
                fat = "5",
                protein = "25",
            ),
        )

        assertTrue(ok)
        val d = vm.state.value.draft!!
        assertEquals("Chicken salad", d.name)
        assertEquals(MealType.DINNER, d.mealType)
        assertEquals(100.0, d.grams)
        assertEquals(NutritionValues(proteinGrams = 25.0), d.overrides)
        assertEquals(MealEdit.NAME_CHANGED, d.edit)
        assertEquals(LocalTime.of(12, 30), d.eatenAt.atZone(TEST_ZONE).toLocalTime())
    }

    @Test
    fun `an unreadable number in the sheet changes nothing`() = runTest(dispatcher) {
        val vm = viewModel(FakePendingMeals(PendingMeal.Reviewing(draft())))

        val ok = vm.applyEdit(NutritionEdit("x", MealType.LUNCH, LocalTime.NOON, "200", "abc", "", "", ""))

        assertFalse(ok)
        assertEquals("Grilled chicken salad", vm.state.value.draft!!.name)
    }

    @Test
    fun `a partial result saves once the missing values are typed`() = runTest(dispatcher) {
        val vm = viewModel(FakePendingMeals(PendingMeal.Reviewing(draft(NutritionValues(400.0, null, 40.0, null)))))
        assertEquals(setOf(NutrientField.PROTEIN, NutrientField.FAT), vm.state.value.missingFields)
        assertFalse(vm.state.value.canSave)

        vm.onMissingValue(NutrientField.PROTEIN, "30")
        vm.onMissingValue(NutrientField.FAT, "10")

        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun `saving stores the meal and completes the draft`() = runTest(dispatcher) {
        val pending = FakePendingMeals(PendingMeal.Reviewing(draft()))
        val vm = viewModel(pending)

        vm.save()
        vm.state.first { it.saved != null }

        assertEquals(1, pending.completed)
        val saved = meals.observeMeals(TEST_NOW.minusSeconds(60), TEST_NOW.plusSeconds(60)).first().single()
        assertEquals("Grilled chicken salad", saved.name)
        assertEquals(MealEdit.NONE, saved.edit)
        assertEquals("meal-images/x.jpg", saved.imageRef)
    }

    @Test
    fun `low confidence is flagged below 80 percent`() = runTest(dispatcher) {
        val vm = viewModel(FakePendingMeals(PendingMeal.Reviewing(draft(confidence = 0.73))))

        assertTrue(vm.state.value.lowConfidence)
        assertEquals(73, vm.state.value.confidencePercent)
    }

    @Test
    fun `discard deletes the draft and closes`() = runTest(dispatcher) {
        val pending = FakePendingMeals(PendingMeal.Reviewing(draft()))
        val vm = viewModel(pending)

        vm.discard()
        advanceUntilIdle()

        assertEquals(1, pending.discarded)
        assertTrue(vm.state.value.closed)
        assertNull(pending.state.value)
    }

    @Test
    fun `without a draft the review closes`() = runTest(dispatcher) {
        val vm = viewModel(FakePendingMeals())

        assertTrue(vm.state.value.closed)
    }

    // ---------------------------------------------------------------- Saved mode (History, Home)

    private fun saved(): MealEntry = draft().withGrams(250.0).toEntry(TEST_NOW) {
        MealId("saved-1")
    }.also { meals.meals.value = listOf(it) }

    private fun TestScope.savedViewModel(id: String = "saved-1", pending: FakePendingMeals = FakePendingMeals()) =
        viewModel(pending, SavedStateHandle(mapOf(MealReviewViewModel.ARG_MEAL_ID to id)))

    @Test
    fun `a saved meal opens with its own values, and edits stay off the pending draft`() = runTest(dispatcher) {
        val entry = saved()
        val pending = FakePendingMeals()
        val vm = savedViewModel(pending = pending)

        assertTrue(vm.state.value.savedMode)
        assertEquals(250.0, vm.state.value.draft!!.grams)
        assertEquals(500.0, vm.state.value.draft!!.values.energyKcal!!, 0.001)
        assertFalse(vm.state.value.canReset)

        vm.onGrams("125")
        advanceUntilIdle()
        assertEquals(250.0, vm.state.value.draft!!.values.energyKcal!!, 0.001)
        assertTrue(vm.state.value.changed)
        assertNull("saved mode never writes a pending draft", pending.state.value)

        vm.reset()
        assertEquals(entry.grams, vm.state.value.draft!!.grams)
        assertFalse(vm.state.value.changed)
    }

    @Test
    fun `Save changes updates the same meal and keeps its first-save classification`() = runTest(dispatcher) {
        val entry = saved()
        val vm = savedViewModel()

        vm.onGrams("300")
        vm.save()
        vm.state.first { it.saved != null }

        val updated = meals.meals.value.single()
        assertEquals(entry.id, updated.id)
        assertEquals(300.0, updated.grams)
        assertEquals("Zero-Edit counts first saves only", entry.edit, updated.edit)
        assertEquals(entry.createdAt, updated.createdAt)
    }

    @Test
    fun `Save changes without changes writes nothing`() = runTest(dispatcher) {
        val entry = saved()
        val vm = savedViewModel()

        vm.save()
        advanceUntilIdle()

        assertEquals(entry.id, vm.state.value.saved)
        assertEquals(entry, meals.meals.value.single())
    }

    @Test
    fun `Delete removes the meal and leaves Undo to the previous screen`() = runTest(dispatcher) {
        val entry = saved()
        val deleter = MealDeleter(meals)
        val vm = MealReviewViewModel(
            SavedStateHandle(mapOf(MealReviewViewModel.ARG_MEAL_ID to entry.id.value)),
            meals,
            deleter,
            FakePendingMeals(),
            FakeImages(tmp.root),
            MealSaver(meals, clock),
            clock,
            foodSaver(),
        ) { TEST_ZONE }
        advanceUntilIdle()

        vm.delete()
        advanceUntilIdle()

        assertTrue(vm.state.value.deleted)
        assertTrue(meals.meals.value.isEmpty())
        assertEquals(entry, deleter.deleted.value)
    }

    @Test
    fun `a meal that no longer exists shows as unavailable`() = runTest(dispatcher) {
        val vm = savedViewModel(id = "gone")

        assertTrue(vm.state.value.unavailable)
        assertTrue(vm.state.value.savedMode)
        assertNull(vm.state.value.draft)
        assertFalse(vm.state.value.closed)
    }

    @Test
    fun `a Quick add meal may have no serving size`() = runTest(dispatcher) {
        val quick = MealDraft.quickAdd(TEST_NOW, TEST_ZONE.rules.getOffset(TEST_NOW), MealType.SNACK)
            .withOverrides(NutritionValues(energyKcal = 250.0))
            .toEntry(TEST_NOW) { MealId("quick-1") }
        meals.meals.value = listOf(quick)
        val vm = savedViewModel(id = "quick-1")

        assertTrue(vm.state.value.missingFields.isEmpty())
        vm.onGrams("")
        assertFalse(vm.state.value.gramsInvalid)

        val ok = vm.applyEdit(NutritionEdit("Granola bar", MealType.SNACK, LocalTime.of(12, 0), "", "260", "", "", ""))
        assertTrue(ok)
        vm.save()
        vm.state.first { it.saved != null }

        val updated = meals.meals.value.single()
        assertEquals("Granola bar", updated.name)
        assertNull(updated.grams)
        assertEquals(260.0, updated.energyKcal, 0.0)
    }
}

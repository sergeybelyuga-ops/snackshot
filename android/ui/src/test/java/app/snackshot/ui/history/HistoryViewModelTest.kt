package app.snackshot.ui.history

import androidx.lifecycle.SavedStateHandle
import app.snackshot.domain.meal.MealEdit
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_NOW
import app.snackshot.ui.TEST_ZONE
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.state.UiState
import app.snackshot.ui.tmpDir
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableClock()
    private val today: LocalDate = TEST_NOW.atZone(TEST_ZONE).toLocalDate()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun meal(id: String, daysAgo: Long, hour: Int, type: MealType, kcal: Double, name: String = id) = MealEntry(
        id = MealId(id),
        source = MealSource.PHOTO,
        name = name,
        mealType = type,
        eatenAt = today.minusDays(daysAgo).atTime(hour, 0).atZone(TEST_ZONE).toInstant(),
        zoneOffset = TEST_ZONE.rules.getOffset(TEST_NOW),
        grams = 300.0,
        values = NutritionValues(kcal, 20.0, 30.0, 10.0),
        imageRef = null,
        confidence = 0.9,
        edit = MealEdit.NONE,
        createdAt = TEST_NOW.minus(Duration.ofDays(daysAgo + 1)),
        updatedAt = TEST_NOW.minus(Duration.ofDays(daysAgo + 1)),
    )

    private class Setup(val vm: HistoryViewModel, val meals: FakeMealRepository, val deleter: MealDeleter)

    private fun TestScope.setup(vararg entries: MealEntry): Setup {
        val meals = FakeMealRepository(entries.toList())
        val deleter = MealDeleter(meals)
        val vm = HistoryViewModel(SavedStateHandle(), meals, FakeImages(tmpDir()), deleter, clock) { TEST_ZONE }
        vm.state.launchIn(backgroundScope)
        advanceUntilIdle()
        return Setup(vm, meals, deleter)
    }

    private fun HistoryViewModel.content() = (state.value as UiState.Success).data

    @Test
    fun `meals are grouped by day, newest first, with each day's total`() = runTest(dispatcher) {
        val s = setup(
            meal("breakfast", 0, 8, MealType.BREAKFAST, 320.0),
            meal("lunch", 0, 12, MealType.LUNCH, 450.0),
            meal("dinner", 1, 19, MealType.DINNER, 530.0),
        )

        val days = s.vm.content().days
        assertEquals(listOf(today, today.minusDays(1)), days.map { it.date })
        assertEquals(listOf("lunch", "breakfast"), days[0].meals.map { it.id.value })
        assertEquals(770.0, days[0].dayKcal, 0.0)
        assertFalse(days[0].partial)
        assertFalse("everything is already loaded", s.vm.content().hasOlder)
    }

    @Test
    fun `a meal type filter keeps the day's real total`() = runTest(dispatcher) {
        val s = setup(meal("breakfast", 0, 8, MealType.BREAKFAST, 320.0), meal("lunch", 0, 12, MealType.LUNCH, 450.0))

        s.vm.setTypeFilter(MealType.LUNCH)
        advanceUntilIdle()

        val day = s.vm.content().days.single()
        assertEquals(listOf("lunch"), day.meals.map { it.id.value })
        assertTrue(day.partial)
        assertEquals(450.0, day.shownKcal, 0.0)
        assertEquals(770.0, day.dayKcal, 0.0)
    }

    @Test
    fun `a date filter shows only that day, and an empty result is not the empty history`() = runTest(dispatcher) {
        val s = setup(meal("old", 20, 12, MealType.LUNCH, 600.0), meal("lunch", 0, 12, MealType.LUNCH, 450.0))

        s.vm.setDayFilter(today.minusDays(20))
        advanceUntilIdle()
        assertEquals(listOf("old"), s.vm.content().days.single().meals.map { it.id.value })
        assertFalse("a single day never loads older days", s.vm.content().hasOlder)

        s.vm.setDayFilter(today.minusDays(3))
        advanceUntilIdle()
        assertTrue(s.vm.content().days.isEmpty())
        assertTrue(s.vm.content().filtered)

        s.vm.clearFilters()
        advanceUntilIdle()
        assertEquals(listOf(today), s.vm.content().days.map { it.date })
    }

    @Test
    fun `older days load seven at a time until the first meal`() = runTest(dispatcher) {
        val s = setup(meal("recent", 2, 12, MealType.LUNCH, 450.0), meal("old", 12, 12, MealType.LUNCH, 600.0))
        assertEquals(listOf("recent"), s.vm.content().days.flatMap { d -> d.meals.map { it.id.value } })
        assertTrue(s.vm.content().hasOlder)

        s.vm.loadOlder()
        advanceUntilIdle()

        assertEquals(listOf("recent", "old"), s.vm.content().days.flatMap { d -> d.meals.map { it.id.value } })
        assertFalse(s.vm.content().hasOlder)
    }

    @Test
    fun `with no meals at all the history is empty`() = runTest(dispatcher) {
        val s = setup()

        assertEquals(UiState.Empty, s.vm.state.value)
    }

    @Test
    fun `delete removes the meal at once and Undo brings it back highlighted`() = runTest(dispatcher) {
        val lunch = meal("lunch", 0, 12, MealType.LUNCH, 450.0, name = "Grilled chicken salad")
        val s = setup(lunch, meal("breakfast", 0, 8, MealType.BREAKFAST, 320.0))

        s.vm.delete(lunch.id)
        advanceUntilIdle()
        assertEquals(listOf("breakfast"), s.vm.content().days.single().meals.map { it.id.value })
        assertEquals(lunch, s.vm.deleted.value)

        s.vm.undoDelete(lunch)
        runCurrent()
        assertEquals(listOf("lunch", "breakfast"), s.vm.content().days.single().meals.map { it.id.value })
        assertEquals(lunch.id, s.vm.highlighted.value)
        assertNull("Undo is used up", s.vm.deleted.value)

        advanceUntilIdle()
        assertNull("the highlight fades", s.vm.highlighted.value)
    }

    @Test
    fun `a dismissed Undo makes the delete final`() = runTest(dispatcher) {
        val lunch = meal("lunch", 0, 12, MealType.LUNCH, 450.0)
        val s = setup(lunch)

        s.vm.delete(lunch.id)
        advanceUntilIdle()
        s.vm.deleteDismissed(lunch)
        s.vm.undoDelete(lunch)
        advanceUntilIdle()

        assertNull(s.meals.getMeal(lunch.id))
        assertEquals(UiState.Empty, s.vm.state.value)
    }
}

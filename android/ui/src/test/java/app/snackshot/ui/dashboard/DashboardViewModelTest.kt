package app.snackshot.ui.dashboard

import androidx.lifecycle.SavedStateHandle
import app.snackshot.domain.dashboard.DashboardMetric
import app.snackshot.domain.dashboard.DashboardRange
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.CalorieRange
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.FakeGoals
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_NOW
import app.snackshot.ui.TEST_ZONE
import app.snackshot.ui.state.UiState
import app.snackshot.ui.tmpDir
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableClock()
    private val today: LocalDate = TEST_NOW.atZone(TEST_ZONE).toLocalDate()
    private val meals = FakeMealRepository()
    private val goals = FakeGoals(NutritionGoals(calories = CalorieRange(2070, 2530), carbsGrams = 220))

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private var n = 0

    private fun meal(date: LocalDate, kcal: Double, hour: Int = 12) = MealEntry(
        id = MealId("m${n++}"),
        source = MealSource.QUICK_ADD,
        name = "Meal",
        mealType = MealType.LUNCH,
        eatenAt = date.atTime(hour, 0).atZone(TEST_ZONE).toInstant(),
        zoneOffset = TEST_ZONE.rules.getOffset(TEST_NOW),
        grams = null,
        values = NutritionValues(kcal, 10.0, kcal / 10, 5.0),
        imageRef = null,
        confidence = null,
        edit = null,
        createdAt = TEST_NOW,
        updatedAt = TEST_NOW,
    )

    private fun TestScope.viewModel(): DashboardViewModel {
        val vm = DashboardViewModel(SavedStateHandle(), meals, goals, FakeImages(tmpDir()), clock) { TEST_ZONE }
        vm.state.launchIn(backgroundScope)
        advanceUntilIdle()
        return vm
    }

    private fun DashboardViewModel.content() = (state.value as UiState.Success).data

    @Test
    fun `D starts on today with its totals and meals, and updates after a save`() = runTest(dispatcher) {
        meals.meals.value = listOf(meal(today, 450.0, hour = 9), meal(today.minusDays(1), 900.0))
        val vm = viewModel()

        val c = vm.content()
        assertEquals(DashboardRange.DAY, c.range)
        assertEquals(450.0, c.dayTotals.energyKcal, 0.0)
        assertEquals(1, c.dayMeals.size)
        assertTrue(c.isCurrent)
        assertTrue("yesterday has meals", c.hasEarlier)

        meals.save(meal(today, 320.0, hour = 8))
        advanceUntilIdle()
        assertEquals(770.0, vm.content().dayTotals.energyKcal, 0.0)
    }

    @Test
    fun `W averages the logged days only`() = runTest(dispatcher) {
        val monday = today.with(java.time.DayOfWeek.MONDAY)
        meals.meals.value = listOf(meal(monday, 2000.0), meal(monday, 400.0, hour = 19), meal(monday.plusDays(2), 1800.0))
        val vm = viewModel()

        vm.setRange(DashboardRange.WEEK)
        advanceUntilIdle()

        val c = vm.content()
        assertEquals(monday, c.period.start)
        assertEquals(2, c.average.loggedDays)
        assertEquals(2100.0, c.average.perDay.energyKcal, 0.0)
    }

    @Test
    fun `Previous and Next move by one period and never past the current one`() = runTest(dispatcher) {
        meals.meals.value = listOf(meal(today.minusMonths(2), 2000.0))
        val vm = viewModel()
        vm.setRange(DashboardRange.MONTH)

        vm.next()
        advanceUntilIdle()
        assertTrue("next from the current month does nothing", vm.content().isCurrent)

        vm.previous()
        advanceUntilIdle()
        assertEquals(today.minusMonths(1).withDayOfMonth(1), vm.content().period.start)
        assertTrue(vm.content().hasEarlier)

        vm.current()
        advanceUntilIdle()
        assertTrue(vm.content().isCurrent)
    }

    @Test
    fun `Y has a bar per month up to this one, and a month row opens M`() = runTest(dispatcher) {
        val january = today.withDayOfYear(1)
        meals.meals.value = listOf(meal(january, 2200.0), meal(january.plusDays(1), 2000.0), meal(today, 1000.0))
        val vm = viewModel()

        vm.setRange(DashboardRange.YEAR)
        advanceUntilIdle()
        val c = vm.content()
        assertEquals(today.monthValue, c.months.size)
        assertEquals(2100.0, c.months.first().average.perDay.energyKcal, 0.0)
        assertEquals(listOf(today.monthValue, 1), c.rows.map { it.start.monthValue }.distinct())

        vm.openMonth(january)
        advanceUntilIdle()
        assertEquals(DashboardRange.MONTH, vm.content().range)
        assertEquals(january, vm.content().period.start)
        assertTrue(vm.content().rows.isNotEmpty())
    }

    @Test
    fun `a week row opens S-13 and a day opens D`() = runTest(dispatcher) {
        meals.meals.value = listOf(meal(today.minusDays(10), 2000.0))
        val vm = viewModel()

        vm.openWeek(today.minusDays(10))
        advanceUntilIdle()
        assertEquals(DashboardRange.WEEK, vm.content().range)
        assertFalse(vm.content().isCurrent)

        vm.openDay(today.minusDays(10))
        advanceUntilIdle()
        assertEquals(2000.0, vm.content().dayTotals.energyKcal, 0.0)
    }

    @Test
    fun `the metric picks the value and the personal range`() = runTest(dispatcher) {
        meals.meals.value = listOf(meal(today, 2000.0))
        val vm = viewModel()

        vm.setMetric(DashboardMetric.CARBS)
        advanceUntilIdle()

        val c = vm.content()
        assertEquals(200.0, c.metric.of(c.average.perDay), 0.0)
        assertEquals(198.0..242.0, c.metric.band(c.goals))
    }

    @Test
    fun `a period without meals has no data, and no meals at all is empty`() = runTest(dispatcher) {
        meals.meals.value = listOf(meal(today.minusDays(3), 2000.0))
        val vm = viewModel()
        assertFalse(vm.content().hasData)

        meals.meals.value = emptyList()
        advanceUntilIdle()
        assertEquals(UiState.Empty, vm.state.value)
    }
}

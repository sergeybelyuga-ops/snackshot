package app.snackshot.ui.meal

import app.snackshot.domain.meal.MealDraft
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.domain.sync.SyncRequester
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.FakeProductMetrics
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_NOW
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MealSaverTest {
    private val meals = FakeMealRepository()
    private val metrics = FakeProductMetrics()
    private val saver = MealSaver(meals, MutableClock(), SyncRequester.NONE, metrics)

    @Test
    fun `a new meal is counted in the product metrics, an edit of a saved one is not`() = runTest {
        val draft = MealDraft.quickAdd(
            TEST_NOW,
            ZoneOffset.UTC,
            MealType.LUNCH,
        ).withName("Soup").withOverrides(NutritionValues(energyKcal = 120.0))
        val saved = saver.save(draft)
        assertEquals(listOf(saved), metrics.saved)

        saver.save(MealDraft.fromEntry(saved).withName("Tomato soup"))
        assertEquals("the edit isn't a new meal", 1, metrics.saved.size)
    }
}

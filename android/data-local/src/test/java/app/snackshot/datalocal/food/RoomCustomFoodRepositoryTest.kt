package app.snackshot.datalocal.food

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.snackshot.datalocal.db.SnackshotDatabase
import app.snackshot.domain.food.FoodNameTaken
import app.snackshot.domain.nutrition.NutritionValues
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomCustomFoodRepositoryTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SnackshotDatabase::class.java).build()
    private val clock = Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC)
    private val foods = RoomCustomFoodRepository(db, clock)

    @After fun close() = db.close()

    private val yogurt = NutritionValues(energyKcal = 97.0, proteinGrams = 9.0, carbsGrams = 4.0, fatGrams = 5.0)

    @Test
    fun `saving the same name again updates the one food`() = runTest {
        val first = foods.save("Greek yogurt", 100.0, yogurt)
        val second = foods.save("  greek   YOGURT ", 150.0, yogurt.scaled(1.5))

        assertEquals(first.id, second.id)
        val all = foods.search("").first()
        assertEquals(1, all.size)
        assertEquals(150.0, all.single().servingGrams!!, 0.0)
        assertEquals("greek YOGURT", all.single().name)
    }

    @Test
    fun `a photo is kept when the food is saved again without one, and an edit can rename and drop it`() = runTest {
        val kefir = foods.save("Kefir", 250.0, yogurt, photoRef = "food-images/a.jpg")
        assertEquals("food-images/a.jpg", foods.save("kefir", 200.0, yogurt).photoRef)
        assertEquals(setOf("food-images/a.jpg"), foods.photoRefs())

        val edited = foods.update(kefir.id, "Kefir 1%", 250.0, NutritionValues(energyKcal = 100.0), photoRef = null)
        assertEquals("Kefir 1%", edited.name)
        assertEquals(null, edited.photoRef)
        assertTrue(foods.photoRefs().isEmpty())
        assertEquals(listOf("Kefir 1%"), foods.search("1%").first().map { it.name })
    }

    @Test
    fun `an edit can't take another food's name`() = runTest {
        foods.save("Apple", 180.0, NutritionValues(energyKcal = 94.0))
        val pear = foods.save("Pear", 170.0, NutritionValues(energyKcal = 96.0))
        val error = runCatching { foods.update(pear.id, " APPLE ", 170.0, pear.values, null) }.exceptionOrNull()
        assertTrue(error is FoodNameTaken)
        assertEquals(setOf("Apple", "Pear"), foods.search("").first().map { it.name }.toSet())
    }

    @Test
    fun `search matches any part of the name in any case, Cyrillic too, and literally`() = runTest {
        foods.save("Greek yogurt", 100.0, yogurt)
        foods.save("Гречка", 200.0, NutritionValues(energyKcal = 220.0))
        foods.save("50% dark chocolate", null, NutritionValues(energyKcal = 540.0))

        assertEquals(listOf("Greek yogurt"), foods.search("YOG").first().map { it.name })
        assertEquals(listOf("Гречка"), foods.search("греч").first().map { it.name })
        assertEquals(listOf("50% dark chocolate"), foods.search("0%").first().map { it.name })
        assertTrue(foods.search("_").first().isEmpty())
    }

    @Test
    fun `the most used foods come first, and a deleted food can be restored`() = runTest {
        foods.save("Apple", 180.0, NutritionValues(energyKcal = 94.0))
        val banana = foods.save("Banana", 120.0, NutritionValues(energyKcal = 107.0))
        foods.markUsed(banana.id)

        assertEquals(listOf("Banana", "Apple"), foods.search("").first().map { it.name })

        val used = foods.search("banana").first().single()
        assertEquals(1, used.timesUsed)
        foods.delete(used.id)
        assertEquals(listOf("Apple"), foods.search("").first().map { it.name })
        foods.restore(used)
        assertEquals(used, foods.search("banana").first().single())
    }
}

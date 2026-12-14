package app.snackshot.domain.food

import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import java.time.Instant
import java.time.ZoneOffset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FoodSearchTest {
    private val t0 = Instant.parse("2026-12-14T08:00:00Z")

    private fun food(name: String, grams: Double? = 100.0, kcal: Double = 100.0) =
        CustomFood(FoodId(name), name, grams, NutritionValues(energyKcal = kcal, proteinGrams = 10.0), t0, t0, 0)

    private fun meal(name: String, hoursAgo: Long, grams: Double? = 300.0) = MealEntry(
        id = MealId("$name-$hoursAgo"),
        source = MealSource.QUICK_ADD,
        name = name,
        mealType = MealType.LUNCH,
        eatenAt = t0.minusSeconds(hoursAgo * 3600),
        zoneOffset = ZoneOffset.UTC,
        grams = grams,
        values = NutritionValues(energyKcal = 450.0, carbsGrams = 14.0),
        imageRef = null,
        confidence = null,
        edit = null,
        createdAt = t0,
        updatedAt = t0,
    )

    @Test
    fun `recent meals are named, newest first, and one per name`() {
        val recent = FoodSearch.recent(
            listOf(meal("Soup", 30), meal("", 1), meal("Chicken salad", 20), meal("chicken  SALAD", 2)),
        )
        assertEquals(listOf("chicken  SALAD", "Soup"), recent.map { it.name })
    }

    @Test
    fun `matches start of name first, then start of a word, then anywhere`() {
        val saved = listOf(food("Grilled chicken"), food("Chickpeas"), food("Buckwheat"))
        val recent = FoodSearch.recent(listOf(meal("Chicken soup", 1), meal("Kidchicken", 2)))
        val names = FoodSearch.match("chick", saved, recent).map { it.choice.name }
        assertEquals(listOf("Chickpeas", "Chicken soup", "Grilled chicken", "Kidchicken"), names)
    }

    @Test
    fun `a saved food hides the meal with its name, and accents and case are ignored`() {
        val saved = listOf(food("Ćevapi"))
        val recent = FoodSearch.recent(listOf(meal("ćevapi", 1), meal("Čorba", 2)))
        val matches = FoodSearch.match("CEV", saved, recent)
        assertEquals(1, matches.size)
        assertEquals(FoodChoice.Saved(saved[0]), matches[0].choice)
        assertEquals(0 to 3, matches[0].at to matches[0].length)
        assertEquals(listOf("Čorba"), FoodSearch.match(" cor ", saved, recent).map { it.choice.name })
    }

    @Test
    fun `a blank query matches nothing`() {
        assertEquals(emptyList<FoodMatch>(), FoodSearch.match("  ", listOf(food("Apple")), emptyList()))
    }

    @Test
    fun `values scale by grams, or by servings without a weight`() {
        assertEquals(150.0, FoodChoice.Saved(food("Rice", 100.0)).valuesFor(150.0).energyKcal!!, 1e-9)
        assertEquals(200.0, FoodChoice.Saved(food("Bar", null)).valuesFor(2.0).energyKcal!!, 1e-9)
        assertEquals(225.0, FoodChoice.Recent(meal("Salad", 1, 300.0)).valuesFor(150.0).energyKcal!!, 1e-9)
    }
}

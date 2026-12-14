package app.snackshot.domain.food

import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.nutrition.NutritionValues
import java.text.Normalizer

/**
 * Something S-08 Manual food search (F-10) can log again: a saved food from My foods, or a meal
 * logged before. Its [values] are for [grams], or for one serving when the weight is unknown.
 */
sealed interface FoodChoice {
    val name: String
    val grams: Double?
    val values: NutritionValues

    /** A food from My foods (F-13). */
    data class Saved(val food: CustomFood) : FoodChoice {
        override val name: String get() = food.name
        override val grams: Double? get() = food.servingGrams
        override val values: NutritionValues get() = food.values
    }

    /** The last portion of a meal logged before, under its name. */
    data class Recent(val meal: MealEntry) : FoodChoice {
        override val name: String get() = meal.name
        override val grams: Double? get() = meal.grams?.takeIf { it > 0.0 }
        override val values: NutritionValues get() = meal.values
    }

    /** The values for [amount]: grams when the weight is known, servings otherwise. */
    fun valuesFor(amount: Double): NutritionValues = values.scaled(amount / (grams ?: 1.0))
}

/** A search result: the choice and where the query matched its name, for highlighting. */
data class FoodMatch(val choice: FoodChoice, val at: Int, val length: Int)

/**
 * S-08 search over what the phone already knows: My foods and the meals logged before. There is
 * no online food database; the prototype's "Food database" states are not needed.
 */
object FoodSearch {
    /** How many recent meals the start view lists. */
    const val RECENT_LIMIT = 5

    /** Named meals, the newest first, one per name (any case and spacing): the last portion of each. */
    fun recent(meals: List<MealEntry>): List<FoodChoice.Recent> = meals
        .filter { it.name.isNotBlank() }
        .sortedByDescending { it.eatenAt }
        .distinctBy { CustomFood.keyOf(it.name) }
        .map(FoodChoice::Recent)

    /**
     * Saved foods and recent meals whose name contains [query], ignoring case and accents. Names
     * starting with it come first, then a word starting with it, then the rest; on a tie a saved
     * food comes before a meal, and a meal with a saved food's name is left out.
     */
    fun match(query: String, saved: List<CustomFood>, recent: List<FoodChoice.Recent>): List<FoodMatch> {
        val q = normalize(query.trim())
        if (q.isEmpty()) return emptyList()
        val savedKeys = saved.map { CustomFood.keyOf(it.name) }.toSet()
        val choices = saved.map(FoodChoice::Saved) + recent.filter { CustomFood.keyOf(it.name) !in savedKeys }
        return choices.mapIndexedNotNull { order, choice ->
            val name = normalize(choice.name)
            val at = name.indexOf(q)
            if (at < 0) return@mapIndexedNotNull null
            val rank = when {
                at == 0 -> 0
                !name[at - 1].isLetterOrDigit() -> 1
                else -> 2
            }
            Triple(rank, order, FoodMatch(choice, at, q.length))
        }.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
    }

    /**
     * Lowercase without accents, one character for each character of the name, so a match
     * position is also a position in the name as shown.
     */
    internal fun normalize(text: String): String = buildString(text.length) {
        for (c in text) {
            val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).firstOrNull() ?: c
            append(base.lowercaseChar())
        }
    }
}

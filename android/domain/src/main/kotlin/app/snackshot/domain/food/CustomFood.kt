package app.snackshot.domain.food

import app.snackshot.domain.nutrition.NutritionValues
import java.time.Instant
import kotlinx.coroutines.flow.Flow

@JvmInline
value class FoodId(val value: String)

/**
 * A food the user saved to reuse (F-13 "My foods"): a name, the nutrition of one serving, and the
 * serving's weight when known. Stored only on this phone and never synced: the meals logged from
 * it are what go to Health Connect.
 */
data class CustomFood(
    val id: FoodId,
    val name: String,
    /** The serving the values are for, in grams; null when only the values are known. */
    val servingGrams: Double?,
    val values: NutritionValues,
    val createdAt: Instant,
    val lastUsedAt: Instant,
    val timesUsed: Int,
    /** The food's photo in [FoodPhotoStore], when it has one. */
    val photoRef: String? = null,
) {
    /** The values for [grams] of this food, scaled from its serving; the serving values without a weight. */
    fun valuesFor(grams: Double?): NutritionValues {
        val serving = servingGrams
        if (grams == null || serving == null || serving <= 0.0) return values
        return values.scaled(grams / serving)
    }

    companion object {
        /** The same food whatever the case and spacing: "Greek yogurt" and " greek YOGURT". */
        fun keyOf(name: String): String = displayName(name).lowercase()

        /** The name as saved: trimmed, with runs of spaces made one. */
        fun displayName(name: String): String = name.trim().replace(SPACES, " ")

        private val SPACES = Regex("""\s+""")
    }
}

/** The user's saved foods (F-13), searched by name. */
interface CustomFoodRepository {
    /** Foods whose name contains [query] (any case), the most used and most recent first; all for a blank query. */
    fun search(query: String): Flow<List<CustomFood>>

    /**
     * Saves a food under [name]; a food with the same name (any case) is updated, so saving again
     * after a change keeps one entry. [photoRef] replaces the food's photo when given; null keeps it.
     */
    suspend fun save(name: String, servingGrams: Double?, values: NutritionValues, photoRef: String? = null): CustomFood

    /**
     * Changes a saved food (Settings → My foods): its name, serving, values and photo ([photoRef]
     * null removes it). Fails with [FoodNameTaken] when another food already has the new name.
     */
    suspend fun update(id: FoodId, name: String, servingGrams: Double?, values: NutritionValues, photoRef: String?): CustomFood

    /** Every photo a saved food refers to, so unused photo files can be deleted. */
    suspend fun photoRefs(): Set<String>

    /** A meal was logged from [id]: it moves up in the list. */
    suspend fun markUsed(id: FoodId)

    suspend fun delete(id: FoodId)

    /** Undo of [delete]: the food comes back as it was. */
    suspend fun restore(food: CustomFood)
}

/** Another saved food already has this name (any case and spacing). */
class FoodNameTaken(name: String) : IllegalArgumentException("A food named \"$name\" already exists")

/**
 * The photos of saved foods (F-13), kept apart from meal photos: the meal photo retention policy
 * never deletes them. A food's photo is a copy, so deleting a meal or its photo leaves it.
 */
interface FoodPhotoStore {
    /** Stores a processed JPEG and returns its reference for [CustomFood.photoRef]. */
    suspend fun save(jpeg: ByteArray): String

    /** The file behind [ref] for display, or null when it is gone or [ref] is invalid. */
    fun fileFor(ref: String): java.io.File?

    suspend fun delete(ref: String)
}

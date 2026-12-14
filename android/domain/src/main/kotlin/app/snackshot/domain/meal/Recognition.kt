package app.snackshot.domain.meal

import app.snackshot.domain.nutrition.NutritionValues
import java.time.Duration

/** Where a recognition lives at the provider, for a later grams correction (LogMeal `confirm/quantity`). */
data class RecognitionRef(val imageId: Long, val itemPosition: Int) {
    init {
        require(itemPosition >= 1) { "LogMeal item positions start at 1: $itemPosition" }
    }
}

/**
 * One food of a recognized plate with its own portion. [included] is false once the user unticks
 * it in the review; it then no longer counts toward the meal.
 */
data class PlateItem(val name: String, val grams: Double, val values: NutritionValues, val included: Boolean = true) {
    init {
        require(name.isNotBlank()) { "A plate item has a name" }
        require(grams.isFinite() && grams > 0.0) { "Plate item grams must be positive: $grams" }
    }

    fun scaled(factor: Double) = copy(grams = grams * factor, values = values.scaled(factor))

    companion object {
        /** "Fried egg, bacon, lettuce": the first name capitalized, as many as fit [maxLength]. */
        fun nameOf(items: List<PlateItem>, maxLength: Int = MealDraft.MAX_NAME_LENGTH): String {
            val names = items.map { it.name.trim() }.filter { it.isNotEmpty() }
            var name = ""
            for (n in names) {
                val next = if (name.isEmpty()) n.replaceFirstChar { it.uppercaseChar() } else "$name, $n"
                if (next.length > maxLength) break
                name = next
            }
            return name.ifEmpty { names.firstOrNull().orEmpty().take(maxLength) }
        }

        /** Field by field: the sum when every item knows the value, otherwise unknown. */
        fun totalOf(items: List<PlateItem>): NutritionValues {
            fun sum(field: (NutritionValues) -> Double?): Double? =
                items.map { field(it.values) }.takeIf { v -> v.isNotEmpty() && v.all { it != null } }?.sumOf { it!! }
            return NutritionValues(
                energyKcal = sum { it.energyKcal },
                proteinGrams = sum { it.proteinGrams },
                carbsGrams = sum { it.carbsGrams },
                fatGrams = sum { it.fatGrams },
            )
        }
    }
}

/**
 * The provider's answer for one photo, before portion calibration (WBS 6.5). When the provider
 * finds several foods on the plate, they are logged together as one meal: [items] lists them (the
 * main one first), [foodName] joins their names, and [grams] and [values] are their totals.
 *
 * @property grams the provider's portion; null when it gave none. [values] are for this portion.
 * @property items the foods of a mixed plate, two or more; empty for a single food.
 * @property otherItems how many more items the provider saw and that were left out (specks, the edge of the photo).
 * @property dailyRemaining recognitions left today for this APIUser, when the provider said.
 */
data class Recognition(
    val foodName: String,
    val confidence: Double,
    val grams: Double?,
    val values: NutritionValues,
    val ref: RecognitionRef,
    val otherItems: Int = 0,
    val dailyRemaining: Int? = null,
    val items: List<PlateItem> = emptyList(),
) {
    init {
        require(foodName.isNotBlank()) { "A recognition has a food name" }
        require(confidence in 0.0..1.0) { "Confidence must be within 0..1: $confidence" }
        require(grams == null || (grams.isFinite() && grams > 0.0)) { "Recognized grams must be positive: $grams" }
        require(otherItems >= 0) { "otherItems must not be negative" }
    }
}

/** Why a photo was not recognized. Every case keeps the draft and offers Quick add (S-05). */
enum class RecognitionFailure {
    /** No connection, or the provider didn't answer in time, also after one retry. */
    OFFLINE,

    /** No LogMeal token, or LogMeal rejected it again after the broker was asked once (401, 403/116). */
    NO_ACCESS,

    /** LogMeal's daily limit for this APIUser (HTTP 429). */
    DAILY_LIMIT,

    /** LogMeal refused the image (format, size). */
    INVALID_IMAGE,

    /** The photo was read, but no food was found in it. */
    NO_FOOD,

    /** Anything else: a server error after one retry, or an answer that couldn't be read. */
    SERVICE,
}

sealed interface RecognitionOutcome {
    data class Success(val recognition: Recognition) : RecognitionOutcome

    /** [retryAfter] is when the daily limit resets, if the provider said. */
    data class Failure(val reason: RecognitionFailure, val retryAfter: Duration? = null) : RecognitionOutcome
}

/** Food recognition for one processed photo (WBS 6.3). */
interface FoodRecognizer {
    /** Recognizes one processed JPEG (WBS 6.2). Never throws for network or provider errors. */
    suspend fun recognize(jpeg: ByteArray): RecognitionOutcome

    /**
     * Tells the provider the portion the user corrected, so its own records match. Optional: values
     * are rescaled locally either way. False when it couldn't be sent.
     */
    suspend fun confirmQuantity(ref: RecognitionRef, grams: Double): Boolean
}

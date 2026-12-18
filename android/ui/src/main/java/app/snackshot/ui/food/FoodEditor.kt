package app.snackshot.ui.food

import app.snackshot.domain.food.CustomFood
import app.snackshot.domain.food.FoodId
import app.snackshot.domain.meal.MealDraft
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.quickadd.FieldError
import app.snackshot.ui.quickadd.parseAmount
import kotlin.math.roundToInt

enum class FoodField { NAME, SERVING, ENERGY, PROTEIN, CARBS, FAT }

/** Why the food can't be saved as typed, besides the per-field errors. */
enum class FoodEditProblem {
    /** No calories and no macro. */
    NO_VALUES,

    /** Another saved food has this name. */
    NAME_TAKEN,

    /** The photo couldn't be read or stored. */
    PHOTO_FAILED,
}

/**
 * The edit dialog of a saved food (Settings → My foods). Numbers stay text until saved, as in
 * Quick add. [photoRef] is the photo shown now; [originalPhotoRef] the one the food had, deleted
 * only when the change is saved.
 */
data class FoodEditForm(
    val id: FoodId,
    val name: String,
    val serving: String,
    val energy: String,
    val protein: String,
    val carbs: String,
    val fat: String,
    val photoRef: String?,
    val originalPhotoRef: String?,
    val attempted: Boolean = false,
    val problem: FoodEditProblem? = null,
    val photoBusy: Boolean = false,
    val saving: Boolean = false,
) {
    /** Per-field errors: number format always, the name and ranges once Save was tried. */
    val errors: Map<FoodField, FieldError?>
        get() = buildMap {
            listOf(
                FoodField.SERVING to serving,
                FoodField.ENERGY to energy,
                FoodField.PROTEIN to protein,
                FoodField.CARBS to carbs,
                FoodField.FAT to fat,
            ).forEach { (field, text) -> parseAmount(text).error?.let { put(field, it) } }
            if (CustomFood.displayName(name).length > MAX_NAME) put(FoodField.NAME, FieldError.TOO_LONG)
            if (attempted && FoodField.SERVING !in this) {
                parseAmount(serving).value?.let {
                    if (it < MealDraft.MIN_GRAMS ||
                        it > MealDraft.MAX_GRAMS
                    ) {
                        put(FoodField.SERVING, FieldError.PORTION_RANGE)
                    }
                }
            }
            if (attempted && FoodField.ENERGY !in this && (parseAmount(energy).value ?: 0.0) > MealDraft.MAX_ENERGY_KCAL) {
                put(FoodField.ENERGY, FieldError.TOO_HIGH)
            }
            listOf(FoodField.PROTEIN to protein, FoodField.CARBS to carbs, FoodField.FAT to fat).forEach { (field, text) ->
                if (attempted &&
                    field !in this &&
                    (parseAmount(text).value ?: 0.0) > MealDraft.MAX_NUTRIENT_GRAMS
                ) {
                    put(field, FieldError.TOO_HIGH)
                }
            }
        }

    /** The name is required: a food is found by it. */
    val nameMissing: Boolean get() = attempted && name.isBlank()

    val values: NutritionValues
        get() = NutritionValues(
            energyKcal = parseAmount(energy).value,
            proteinGrams = parseAmount(protein).value,
            carbsGrams = parseAmount(carbs).value,
            fatGrams = parseAmount(fat).value,
        )

    val servingGrams: Double? get() = parseAmount(serving).value

    /** Ready to save: a name, valid numbers, and at least one value. */
    val valid: Boolean get() = name.isNotBlank() && errors.isEmpty() && !values.isEmpty

    companion object {
        const val MAX_NAME = 80

        fun of(food: CustomFood) = FoodEditForm(
            id = food.id,
            name = food.name,
            serving = food.servingGrams?.let(::formatAmount).orEmpty(),
            energy = food.values.energyKcal?.roundToInt()?.toString().orEmpty(),
            protein = food.values.proteinGrams?.let(::formatAmount).orEmpty(),
            carbs = food.values.carbsGrams?.let(::formatAmount).orEmpty(),
            fat = food.values.fatGrams?.let(::formatAmount).orEmpty(),
            photoRef = food.photoRef,
            originalPhotoRef = food.photoRef,
        )
    }
}

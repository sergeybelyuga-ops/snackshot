package app.snackshot.ui.food

import app.snackshot.domain.food.CustomFood
import app.snackshot.domain.food.CustomFoodRepository
import app.snackshot.domain.food.FoodPhotoStore
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.nutrition.Atwater
import app.snackshot.domain.nutrition.NutritionValues
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Saves a meal as a food in My foods (F-13): its name, portion and values, and a copy of its
 * photo when the meal still has one. The copy belongs to the food, so the meal photo retention
 * policy and deleting the meal leave it.
 */
class FoodSaver @Inject constructor(
    private val foods: CustomFoodRepository,
    private val photos: FoodPhotoStore,
    private val images: MealImageStore,
) {
    suspend fun saveMeal(name: String, grams: Double?, values: NutritionValues, imageRef: String?): CustomFood {
        val complete = values.copy(energyKcal = values.energyKcal ?: Atwater.energyFromMacros(values))
        val photo = imageRef?.let { copyPhoto(it) }
        return foods.save(name, grams, complete, photo)
    }

    /** A food without its photo is still worth saving: a photo that can't be copied is skipped. */
    private suspend fun copyPhoto(ref: String): String? = try {
        val bytes = withContext(Dispatchers.IO) { images.fileFor(ref)?.readBytes() }
        bytes?.let { photos.save(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

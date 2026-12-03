package app.snackshot.ui.meal

import app.snackshot.domain.meal.MealDraft
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.metrics.ProductMetrics
import app.snackshot.domain.settings.ImageRetentionChoice
import app.snackshot.domain.settings.SettingsRepository
import app.snackshot.domain.sync.SyncRequester
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * The shared save path (WBS 5.2): Quick add now, photo results (6.x) and history edits (7.x) later.
 * Saving locally is always first; Health Connect sync is requested after it (WBS 8.2).
 */
class MealSaver @Inject constructor(
    private val meals: MealRepository,
    private val clock: Clock,
    private val sync: SyncRequester = SyncRequester.NONE,
    private val metrics: ProductMetrics = ProductMetrics.NONE,
    private val settings: SettingsRepository? = null,
    private val images: MealImageStore? = null,
) {
    /** Saves a valid draft and returns the saved meal. */
    suspend fun save(draft: MealDraft): MealEntry {
        var entry = draft.toEntry(clock.instant())
        // "Do not keep photos": the meal is saved without its photo, which is deleted (S-16).
        val photo = entry.imageRef
        val keepPhotos = settings?.let { runCatching { it.settings.first().imageRetention }.getOrNull() } != ImageRetentionChoice.NONE
        if (photo != null && !keepPhotos) entry = entry.copy(imageRef = null)
        meals.save(entry)
        if (photo != null && !keepPhotos) runCatching { images?.delete(photo) }
        // The meal is saved first; Health Connect follows in the background (F-20).
        sync.requestSync()
        // Product metrics count new meals only, not edits of saved ones (WBS §6.2).
        if (draft.editing == null) metrics.mealSaved(entry)
        return entry
    }
}

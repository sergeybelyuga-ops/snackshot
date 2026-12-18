package app.snackshot.datalocal.images

import app.snackshot.datalocal.db.SnackshotDatabase
import app.snackshot.datalocal.food.FileFoodPhotoStore
import app.snackshot.domain.meal.ImageRetention
import app.snackshot.domain.meal.ImageRetentionJob
import app.snackshot.domain.meal.PendingMealStore
import app.snackshot.domain.meal.PhotoStorage
import app.snackshot.domain.meal.PhotoUsage
import app.snackshot.domain.meal.RetentionReport
import app.snackshot.domain.settings.SettingsRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Applies [ImageRetention] (doc 02 §8.4): processed photos older than the Settings choice (365
 * days by default, 30 days, forever, or not kept at all) are deleted and
 * their meals keep all values without a photo; unreferenced photos and leftover raw captures
 * are deleted after a day. Runs at app start. Meal rows are changed without a sync version
 * bump, because photos are not part of the Health Connect record.
 */
class ImageRetentionCleaner @Inject constructor(
    private val dirs: ImageDirectories,
    private val db: SnackshotDatabase,
    private val pending: PendingMealStore,
    private val clock: Clock,
    private val settings: SettingsRepository,
) : ImageRetentionJob,
    PhotoStorage {
    override suspend fun run(): RetentionReport {
        val choice = runCatching { settings.settings.first().imageRetention }.getOrNull()
        return apply(if (choice == null) ImageRetention.PROCESSED else choice.keepOrNull)
    }

    override suspend fun deleteAllNow(): RetentionReport = apply(Duration.ZERO)

    override suspend fun usage(): PhotoUsage = withContext(Dispatchers.IO) {
        val photos = dirs.processed.listFiles().orEmpty().filter { it.isFile && !it.name.endsWith(".tmp") }
        val captures = dirs.captures.listFiles().orEmpty().filter { it.isFile }
        PhotoUsage(photos = photos.size, bytes = (photos + captures).sumOf { it.length() })
    }

    /** [keep] null keeps processed photos forever; orphans and captures are cleaned up either way. */
    private suspend fun apply(keep: Duration?): RetentionReport = withContext(Dispatchers.IO) {
        val now = clock.instant()
        val meals = db.meals()
        val mealRefs = meals.imageRefs().toSet()
        val pendingRef = pending.pending.first()?.imageRef

        var expired = 0
        var orphans = 0
        var cleared = 0
        val present = mutableSetOf<String>()

        dirs.processed.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
            val storedAt = Instant.ofEpochMilli(file.lastModified())
            val name = file.name
            if (name.endsWith(".tmp")) {
                // An interrupted write; never referenced.
                if (ImageRetention.isExpired(storedAt, now, ImageRetention.ORPHAN) && file.delete()) orphans++
                return@forEach
            }
            val ref = FileMealImageStore.refFor(name)
            when {
                // The draft's photo is never deleted, whatever the policy: it is still being reviewed.
                ref != pendingRef && keep != null && (keep.isZero || ImageRetention.isExpired(storedAt, now, keep)) ->
                    if (file.delete()) expired++
                ref !in mealRefs && ref != pendingRef && ImageRetention.isExpired(storedAt, now, ImageRetention.ORPHAN) ->
                    if (file.delete()) orphans++
                else -> present += ref
            }
        }
        // Meals whose photo is gone (expired now, or deleted earlier) show the placeholder.
        (mealRefs - present).forEach { ref -> cleared += meals.clearImageRef(ref) }

        // Food photos follow their food, not the retention policy: only those no food refers to go.
        val foodRefs = db.customFoods().photoRefs().toSet()
        dirs.foods.listFiles().orEmpty().filter { it.isFile }.forEach { file ->
            val referenced = !file.name.endsWith(".tmp") && FileFoodPhotoStore.refFor(file.name) in foodRefs
            if (!referenced &&
                ImageRetention.isExpired(Instant.ofEpochMilli(file.lastModified()), now, ImageRetention.ORPHAN) &&
                file.delete()
            ) {
                orphans++
            }
        }

        val captures = dirs.captures.listFiles().orEmpty().count { file ->
            file.isFile && ImageRetention.isExpired(Instant.ofEpochMilli(file.lastModified()), now, ImageRetention.CAPTURE) && file.delete()
        }
        RetentionReport(expiredDeleted = expired, orphansDeleted = orphans, capturesDeleted = captures, mealRefsCleared = cleared)
    }
}

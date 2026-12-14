package app.snackshot.datalocal.images

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.snackshot.datalocal.TEST_JPEG
import app.snackshot.datalocal.db.RoomMealRepository
import app.snackshot.datalocal.db.SnackshotDatabase
import app.snackshot.datalocal.testMeal
import app.snackshot.datalocal.testReviewDraft
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.PendingMeal
import app.snackshot.domain.meal.PendingMealStore
import app.snackshot.domain.meal.RetentionReport
import app.snackshot.domain.settings.AppSettings
import app.snackshot.domain.settings.ImageRetentionChoice
import app.snackshot.domain.settings.SettingsRepository
import app.snackshot.domain.settings.ThemePreference
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ImageRetentionCleanerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = Instant.parse("2026-11-26T12:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SnackshotDatabase::class.java).build()
    private val meals = RoomMealRepository(db, clock)
    private val dirs by lazy { ImageDirectories(File(tmp.root, "meal-images"), File(tmp.root, "captures")) }
    private val images by lazy { FileMealImageStore(dirs) }

    private val pendingFlow = MutableStateFlow<PendingMeal?>(null)
    private val pending = object : PendingMealStore {
        override val pending = pendingFlow

        override suspend fun save(meal: PendingMeal) {
            pendingFlow.value = meal
        }

        override suspend fun complete() {
            pendingFlow.value = null
        }

        override suspend fun discard() {
            pendingFlow.value = null
        }
    }

    private val settingsFlow = MutableStateFlow(AppSettings())
    private val settings = object : SettingsRepository {
        override val settings = settingsFlow

        override suspend fun setProductMetricsEnabled(enabled: Boolean) = Unit

        override suspend fun setTheme(theme: ThemePreference) = Unit

        override suspend fun setRecognitionLocale(language: String?, country: String?) = Unit

        override suspend fun setImageRetention(choice: ImageRetentionChoice) {
            settingsFlow.value = settingsFlow.value.copy(imageRetention = choice)
        }
    }

    private val cleaner by lazy { ImageRetentionCleaner(dirs, db, pending, clock, settings) }

    @After fun close() = db.close()

    private suspend fun photo(age: Duration): String = images.saveProcessed(TEST_JPEG).also { ref ->
        images.fileFor(ref)!!.setLastModified(now.minus(age).toEpochMilli())
    }

    @Test
    fun `photos older than 365 days are deleted and the meal keeps its values`() = runTest {
        val old = photo(Duration.ofDays(366))
        val recent = photo(Duration.ofDays(364))
        meals.save(testMeal("old", old))
        meals.save(testMeal("recent", recent))
        val versionBefore = db.syncState().get("old")!!.clientRecordVersion

        assertEquals(RetentionReport(expiredDeleted = 1, orphansDeleted = 0, capturesDeleted = 0, mealRefsCleared = 1), cleaner.run())

        assertNull(images.fileFor(old))
        val oldMeal = meals.getMeal(MealId("old"))!!
        assertNull(oldMeal.imageRef)
        assertEquals(450.0, oldMeal.energyKcal, 0.0)
        assertEquals("No sync change for a photo", versionBefore, db.syncState().get("old")!!.clientRecordVersion)
        assertEquals(recent, meals.getMeal(MealId("recent"))!!.imageRef)
        assertNotNull(images.fileFor(recent))
    }

    @Test
    fun `with 30 days or no photos kept, older photos go at once, the draft's photo stays`() = runTest {
        val month = photo(Duration.ofDays(31))
        val week = photo(Duration.ofDays(7))
        meals.save(testMeal("month", month))
        meals.save(testMeal("week", week))
        settings.setImageRetention(ImageRetentionChoice.DAYS_30)

        assertEquals(1, cleaner.run().expiredDeleted)
        assertNull(images.fileFor(month))
        assertNotNull(images.fileFor(week))

        val draft = photo(Duration.ZERO)
        pendingFlow.value = PendingMeal.AwaitingRecognition(MealSource.PHOTO, draft, now, ZoneOffset.UTC)
        settings.setImageRetention(ImageRetentionChoice.NONE)
        assertEquals(1, cleaner.run().expiredDeleted)
        assertNull(images.fileFor(week))
        assertNotNull("the draft is still being reviewed", images.fileFor(draft))
    }

    @Test
    fun `unreferenced photos go after a day, the pending draft's photo stays`() = runTest {
        val orphan = photo(Duration.ofHours(25))
        val fresh = photo(Duration.ofHours(2))
        val draftPhoto = photo(Duration.ofDays(3))
        pending.save(PendingMeal.Reviewing(testReviewDraft(draftPhoto)))

        assertEquals(1, cleaner.run().orphansDeleted)
        assertNull(images.fileFor(orphan))
        assertNotNull(images.fileFor(fresh)) // may belong to a flow that is just saving
        assertNotNull(images.fileFor(draftPhoto))
    }

    @Test
    fun `leftover raw captures are deleted after a day`() = runTest {
        val old = images.newCaptureFile().apply { setLastModified(now.minus(Duration.ofDays(2)).toEpochMilli()) }
        val current = images.newCaptureFile().apply { setLastModified(now.minus(Duration.ofMinutes(1)).toEpochMilli()) }
        assertEquals(1, cleaner.run().capturesDeleted)
        assertFalse(old.exists())
        assertTrue(current.exists())
    }

    @Test
    fun `meals pointing at a missing photo are cleared`() = runTest {
        meals.save(testMeal("gone", "meal-images/00000000-0000-0000-0000-00000000dead.jpg"))
        assertEquals(1, cleaner.run().mealRefsCleared)
        assertNull(meals.getMeal(MealId("gone"))!!.imageRef)
    }

    @Test
    fun `interrupted writes are removed`() = runTest {
        dirs.processed.mkdirs()
        val partial = File(dirs.processed, "00000000-0000-0000-0000-000000000001.jpg.tmp").apply {
            writeBytes(TEST_JPEG)
            setLastModified(now.minus(Duration.ofDays(2)).toEpochMilli())
        }
        cleaner.run()
        assertFalse(partial.exists())
    }

    @Test
    fun `kept forever, old photos stay, and Delete photos now removes all but the draft's`() = runTest {
        val ancient = photo(Duration.ofDays(5 * 365))
        meals.save(testMeal("ancient", ancient))
        settings.setImageRetention(ImageRetentionChoice.FOREVER)
        assertEquals(0, cleaner.run().expiredDeleted)
        assertNotNull(images.fileFor(ancient))
        assertEquals(1, cleaner.usage().photos)
        assertTrue(cleaner.usage().bytes > 0)

        val draft = photo(Duration.ZERO)
        pendingFlow.value = PendingMeal.AwaitingRecognition(MealSource.PHOTO, draft, now, ZoneOffset.UTC)
        assertEquals(1, cleaner.deleteAllNow().expiredDeleted)
        assertNull(images.fileFor(ancient))
        assertNull(meals.getMeal(MealId("ancient"))!!.imageRef)
        assertNotNull("the draft is still being reviewed", images.fileFor(draft))
        assertEquals(1, cleaner.usage().photos)
        assertEquals(ImageRetentionChoice.FOREVER, settingsFlow.value.imageRetention)
    }

    @Test
    fun `nothing to do on a fresh install`() = runTest {
        assertEquals(RetentionReport(0, 0, 0, 0), cleaner.run())
    }
}

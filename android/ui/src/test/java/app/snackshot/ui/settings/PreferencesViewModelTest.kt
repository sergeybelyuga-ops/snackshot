package app.snackshot.ui.settings

import app.snackshot.domain.access.LogMealLocale
import app.snackshot.domain.meal.PhotoUsage
import app.snackshot.domain.meal.RetentionReport
import app.snackshot.domain.settings.ImageRetentionChoice
import app.snackshot.domain.settings.ThemePreference
import app.snackshot.domain.sync.HealthPermission
import app.snackshot.ui.FakeAccess
import app.snackshot.ui.FakeHealthConnectGateway
import app.snackshot.ui.FakePhotoStorage
import app.snackshot.ui.FakeSettings
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PreferencesViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings = FakeSettings()
    private val access = FakeAccess()
    private val gateway = FakeHealthConnectGateway()
    private var retentionRuns = 0
    private var erased = 0
    private val photos = FakePhotoStorage(photos = 3, bytes = 600_000)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = PreferencesViewModel(
        settings = settings,
        // The real resolution: the Settings choice, else the phone (English, Serbia here).
        locale = {
            val s = settings.value.value
            LogMealLocale.resolve(
                listOf(Locale.forLanguageTag("en-RS")),
                chosenLanguage = s.recognitionLanguage,
                chosenCountry = s.recognitionCountry,
            )
        },
        access = access,
        retention = {
            retentionRuns++
            RetentionReport(0, 0, 0, 0)
        },
        photos = photos,
        eraser = { erased++ },
        healthConnect = gateway,
    )

    @Test
    fun `theme and retention are saved and a new retention policy applies at once`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.setTheme(ThemePreference.DARK)
        vm.setRetention(ImageRetentionChoice.NONE)
        advanceUntilIdle()
        assertEquals(ThemePreference.DARK, settings.value.value.theme)
        assertEquals(ImageRetentionChoice.NONE, settings.value.value.imageRetention)
        assertEquals(1, retentionRuns)
    }

    @Test
    fun `a new language or region goes to the broker and a failure can be retried`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.setLocale("spa", null)
        advanceUntilIdle()
        assertEquals(listOf("spa" to "RS"), access.profiles)
        assertEquals(LocaleSync.IDLE, vm.localeSync.value)

        access.profileOk = false
        vm.setLocale("spa", "ES")
        advanceUntilIdle()
        assertEquals(LocaleSync.FAILED, vm.localeSync.value)
        assertEquals("ES", settings.value.value.recognitionCountry)

        access.profileOk = true
        vm.retryLocale()
        advanceUntilIdle()
        assertEquals(LocaleSync.IDLE, vm.localeSync.value)
        assertEquals("spa" to "ES", access.profiles.last())

        vm.setLocale(null, null)
        advanceUntilIdle()
        assertEquals("following the phone again", "eng" to "RS", access.profiles.last())
    }

    @Test
    fun `delete all data needs the broker first and then the phone is erased and Health Connect let go`() = runTest(dispatcher) {
        gateway.permissions = HealthPermission.entries.toSet()
        val vm = viewModel()
        access.deleteOk = false
        vm.deleteAll()
        advanceUntilIdle()
        assertEquals(DeleteState.FAILED, vm.delete.value)
        assertEquals("nothing deleted while the broker can't be reached", 0, erased)

        access.deleteOk = true
        vm.deleteAll()
        advanceUntilIdle()
        assertEquals(DeleteState.DONE, vm.delete.value)
        assertEquals(1, erased)
        assertTrue(gateway.permissions.isEmpty())
        assertEquals(2, access.deleteCalls)
        vm.state.first()
    }

    @Test
    fun `photo usage is measured, and Delete photos now deletes them whatever the policy`() = runTest(dispatcher) {
        val vm = viewModel()
        assertNull(vm.photoUsage.value)
        vm.refreshPhotoUsage()
        advanceUntilIdle()
        assertEquals(PhotoUsage(3, 600_000), vm.photoUsage.value)

        vm.deletePhotosNow()
        advanceUntilIdle()
        assertEquals(1, photos.deleted)
        assertEquals(PhotoUsage(0, 0), vm.photoUsage.value)
        assertEquals(0, retentionRuns)
    }
}

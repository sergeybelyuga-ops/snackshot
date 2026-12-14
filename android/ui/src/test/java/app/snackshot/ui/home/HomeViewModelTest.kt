package app.snackshot.ui.home

import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AccessError
import app.snackshot.domain.access.AiAccessStatus
import app.snackshot.domain.access.PictureAllowance
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.nutrition.CalorieRange
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionTotals
import app.snackshot.domain.settings.EntryMethod
import app.snackshot.domain.sync.HealthConnectChoice
import app.snackshot.domain.sync.HealthConnectState
import app.snackshot.domain.sync.SyncOutcome
import app.snackshot.ui.FakeAccess
import app.snackshot.ui.FakeEntryMethods
import app.snackshot.ui.FakeGoals
import app.snackshot.ui.FakeHealthConnectStore
import app.snackshot.ui.FakeImages
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.FakePendingReports
import app.snackshot.ui.FakeSyncProgress
import app.snackshot.ui.FakeTrialNotices
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_ZONE
import app.snackshot.ui.access.AiSheet
import app.snackshot.ui.healthconnect.PromptStep
import app.snackshot.ui.healthconnect.SyncProgress
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.meal.PictureReporter
import app.snackshot.ui.quickAddMeal
import app.snackshot.ui.state.UiState
import app.snackshot.ui.tmpDir
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val clock = MutableClock()
    private val meals = FakeMealRepository()
    private val goals = FakeGoals()
    private val access = FakeAccess()
    private val healthConnect = FakeHealthConnectStore()
    private val notices = FakeTrialNotices()
    private val entryMethods = FakeEntryMethods()
    private val pendingReports = FakePendingReports()

    private fun TestScope.reporter() = PictureReporter(access, pendingReports, backgroundScope)

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): HomeViewModel {
        val vm =
            HomeViewModel(
                meals, goals, access, clock,
                FakeImages(
                    tmpDir(),
                ),
                MealDeleter(meals), healthConnect, FakeSyncProgress(), notices, reporter(), entryMethods,
            ) {
                TEST_ZONE
            }
        backgroundScope.launch { vm.state.collect() }
        backgroundScope.launch { vm.trial.collect() }
        runCurrent()
        return vm
    }

    private fun HomeViewModel.content() = (state.value as UiState.Success).data

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(TEST_ZONE).toInstant()

    @Test
    fun `the carousel default is the remembered entry action, and a choice is remembered`() = runTest(dispatcher) {
        entryMethods.chosen.value = EntryMethod.GALLERY
        val vm = viewModel()
        backgroundScope.launch { vm.entryDefault.collect() }
        runCurrent()
        assertEquals(EntryMethod.GALLERY, vm.entryDefault.value)

        vm.chooseEntry(EntryMethod.MANUAL_ADD)
        runCurrent()
        assertEquals(EntryMethod.MANUAL_ADD, entryMethods.chosen.value)
        assertEquals(EntryMethod.MANUAL_ADD, vm.entryDefault.value)
    }

    @Test
    fun `today's totals count only today's meals in the local time zone`() = runTest(dispatcher) {
        meals.meals.value = listOf(
            quickAddMeal("breakfast", at("2026-11-27T08:00"), 300.0, protein = 20.0, carbs = 40.0, fat = 5.0),
            quickAddMeal("lunch", at("2026-11-27T12:30"), 450.0, protein = 38.0, carbs = 14.0, fat = 26.0),
            // Late last night, local time: yesterday, not today.
            quickAddMeal("late", at("2026-11-26T23:30"), 200.0),
            quickAddMeal("old", at("2026-11-25T12:00"), 999.0),
        )

        val content = viewModel().content()

        assertEquals(LocalDate.parse("2026-11-27"), content.day)
        assertEquals(NutritionTotals(750.0, 58.0, 54.0, 31.0), content.totals)
        assertEquals(listOf("lunch", "breakfast"), content.today.map { it.id.value })
        assertEquals(listOf("late"), content.yesterday.map { it.id.value })
        assertEquals("12:30", content.today.first().time.toString())
    }

    @Test
    fun `a new meal shows up immediately`() = runTest(dispatcher) {
        val vm = viewModel()
        assertTrue(vm.content().isEmpty)

        meals.save(quickAddMeal("new", at("2026-11-27T13:00"), 120.0))
        runCurrent()

        assertEquals(120.0, vm.content().totals.energyKcal, 0.0)
        // Health Connect is decided already, so the save is confirmed by the snackbar.
        healthConnect.value.value = HealthConnectState(choice = HealthConnectChoice.LOCAL_ONLY)
        vm.onMealSaved(MealId("new"))
        runCurrent()
        assertEquals(HomeMessage.MealSaved(MealId("new")), vm.message.value)
        assertNull(vm.prompt.value)
        vm.messageShown()
        assertNull(vm.message.value)
    }

    @Test
    fun `the first save offers Health Connect until the user decides`() = runTest(dispatcher) {
        meals.save(quickAddMeal("new", at("2026-11-27T12:30"), 210.0))
        val vm = viewModel()

        vm.onMealSaved(MealId("new"))
        runCurrent()
        assertEquals(PromptStep.ASK, vm.prompt.value!!.step)
        assertTrue(vm.prompt.value!!.savedMeal.contains("210 kcal"))
        assertNull("the sheet confirms the save itself", vm.message.value)

        // Later: closed undecided, offered again next time.
        vm.promptLater()
        assertNull(vm.prompt.value)
        vm.onMealSaved(MealId("new"))
        runCurrent()
        assertEquals(PromptStep.ASK, vm.prompt.value!!.step)

        vm.promptKeepLocal()
        runCurrent()
        assertEquals(PromptStep.KEPT_LOCAL, vm.prompt.value!!.step)
        assertEquals(HealthConnectChoice.LOCAL_ONLY, healthConnect.value.value.choice)
    }

    @Test
    fun `pull to refresh syncs when connected and shows the sync time for two seconds`() = runTest(dispatcher) {
        val progress = FakeSyncProgress()
        val vm =
            HomeViewModel(
                meals, goals, access, clock,
                FakeImages(
                    tmpDir(),
                ),
                MealDeleter(meals), healthConnect, progress, notices, reporter(), entryMethods,
            ) {
                TEST_ZONE
            }
        backgroundScope.launch { vm.syncChip.collect {} }
        runCurrent()

        pendingReports.ids += "request-offline-1"
        vm.refresh()
        runCurrent()
        assertEquals("not connected: nothing to sync", 0, progress.syncs)
        assertFalse(vm.refreshing.value)
        // The broker is asked every time, connected or not, and waiting reports go out.
        assertEquals(1, access.refreshNowCalls)
        assertEquals(listOf("request-offline-1"), access.reported)
        assertTrue(pendingReports.ids.isEmpty())

        healthConnect.value.value = HealthConnectState(choice = HealthConnectChoice.CONNECTED)
        vm.refresh()
        runCurrent()
        assertEquals(1, progress.syncs)
        assertEquals(SyncChip.JUST_SYNCED, vm.syncChip.value)
        assertFalse(vm.refreshing.value)

        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(SyncChip.SYNCED, vm.syncChip.value)
    }

    @Test
    fun `the sync chip follows the Health Connect choice and the last sync`() = runTest(dispatcher) {
        val progress = FakeSyncProgress()
        val vm =
            HomeViewModel(
                meals, goals, access, clock,
                FakeImages(
                    tmpDir(),
                ),
                MealDeleter(meals), healthConnect, progress, notices, reporter(), entryMethods,
            ) {
                TEST_ZONE
            }
        backgroundScope.launch { vm.syncChip.collect {} }
        runCurrent()
        assertEquals(SyncChip.ON_DEVICE, vm.syncChip.value)

        healthConnect.value.value = HealthConnectState(choice = HealthConnectChoice.CONNECTED)
        progress.progress.value = SyncProgress(running = true)
        runCurrent()
        assertEquals(SyncChip.SYNCING, vm.syncChip.value)

        progress.progress.value = SyncProgress(last = SyncOutcome.PermissionRevoked)
        runCurrent()
        assertEquals(SyncChip.NOT_SYNCED, vm.syncChip.value)

        progress.progress.value = SyncProgress(last = SyncOutcome.Done(1, 0, 0, 0, readAllowed = true))
        runCurrent()
        assertEquals(SyncChip.SYNCED, vm.syncChip.value)
    }

    @Test
    fun `goals are shown when set`() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(NutritionGoals.NONE, vm.content().goals)
        val set = NutritionGoals(calories = CalorieRange(2070, 2530), proteinGrams = 150)
        goals.setGoals(set)
        runCurrent()
        assertEquals(set, vm.content().goals)
    }

    @Test
    fun `Home moves to the new day at midnight`() = runTest(dispatcher) {
        meals.meals.value = listOf(quickAddMeal("today", at("2026-11-27T12:00"), 500.0))
        val vm = viewModel()
        assertEquals(1, vm.content().today.size)

        clock.now = at("2026-11-28T00:00:30")
        advanceTimeBy(61_000)
        runCurrent()

        assertEquals(LocalDate.parse("2026-11-28"), vm.content().day)
        assertTrue(vm.content().today.isEmpty())
        assertEquals(listOf("today"), vm.content().yesterday.map { it.id.value })
    }

    @Test
    fun `a stale AI status is refreshed at start`() = runTest(dispatcher) {
        viewModel()
        assertEquals(1, access.refreshCalls)
        assertEquals(0, access.ensureCalls)
    }

    @Test
    fun `Take a photo asks for AI access once, even when tapped twice`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        access.gate = gate
        access.next = AccessCheck.Available(FakeAccess.access(used = 3))
        val vm = viewModel()

        vm.onAiAction(MealSource.PHOTO)
        vm.onAiAction(MealSource.PHOTO)
        runCurrent()
        assertTrue(vm.checkingAccess.value)

        gate.complete(Unit)
        runCurrent()

        assertEquals(1, access.ensureCalls)
        assertFalse(vm.checkingAccess.value)
        // Access is available: the camera opens instead of a message.
        assertEquals(MealSource.PHOTO, vm.capture.value)
        assertEquals(null, vm.message.value)
        vm.captureOpened()
        assertEquals(null, vm.capture.value)
    }

    @Test
    fun `with a saved status that allows AI, the camera opens at once and the status is checked behind it`() = runTest(dispatcher) {
        access.state.value = FakeAccess.access(used = 3)
        val gate = CompletableDeferred<Unit>()
        access.gate = gate
        val vm = viewModel()

        vm.onAiAction(MealSource.PHOTO)
        runCurrent()
        // The broker hasn't answered yet, but the camera is already open.
        assertEquals(MealSource.PHOTO, vm.capture.value)
        assertFalse(vm.checkingAccess.value)
        assertEquals(1, access.ensureCalls)

        // Whatever the background check finds, it shows nothing over the camera: recognition reports it.
        access.next = AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.TRIAL_ENDED))
        gate.complete(Unit)
        runCurrent()
        assertEquals(null, vm.aiSheet.value)
        assertEquals(null, vm.message.value)
    }

    @Test
    fun `a saved status that doesn't allow AI waits for the broker and can show the paywall`() = runTest(dispatcher) {
        access.state.value = FakeAccess.access(AiAccessStatus.TRIAL_ENDED)
        access.next = AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.TRIAL_ENDED))
        val vm = viewModel()
        vm.onAiAction(MealSource.GALLERY)
        runCurrent()
        assertEquals(null, vm.capture.value)
        assertEquals(1, access.ensureCalls)
        assertTrue(vm.aiSheet.value != null)
    }

    @Test
    fun `every other AI access answer has a message`() = runTest(dispatcher) {
        val vm = viewModel()
        val cases = listOf(
            AccessCheck.NotAvailable(FakeAccess.access(aiEnabled = false)) to HomeMessage.AiPaused,
            AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.SUSPENDED)) to HomeMessage.AiUnavailable,
            AccessCheck.Failed(AccessError.OFFLINE, null) to HomeMessage.Offline,
            AccessCheck.Failed(AccessError.AI_PAUSED, null) to HomeMessage.AiPaused,
            AccessCheck.Failed(AccessError.BUSY, null) to HomeMessage.Busy,
            AccessCheck.Failed(AccessError.SERVICE, null) to HomeMessage.ServiceError,
        )
        cases.forEach { (check, expected) ->
            access.next = check
            vm.onAiAction(MealSource.GALLERY)
            runCurrent()
            assertEquals(check.toString(), expected, vm.message.value)
            vm.messageShown()
        }
    }

    @Test
    fun `free pictures left are known once a trial exists`() = runTest(dispatcher) {
        val vm = viewModel()
        assertNull(vm.trial.value)
        access.state.value = FakeAccess.access(used = 10)
        runCurrent()
        assertEquals(PictureAllowance(10, 90), vm.trial.value)
        access.state.value = FakeAccess.access(AiAccessStatus.WAITLISTED)
        runCurrent()
        assertNull(vm.trial.value)
    }

    @Test
    fun `trial ended opens S-19 and a full pilot opens S-20 instead of a message`() = runTest(dispatcher) {
        val vm = viewModel()
        access.next = AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.TRIAL_ENDED, used = 90))
        vm.onAiAction(MealSource.PHOTO)
        runCurrent()
        assertEquals(AiSheet.Paywall(PictureAllowance(90, 90)), vm.aiSheet.value)
        assertNull(vm.message.value)
        assertNull(vm.capture.value)
        vm.closeAiSheet()
        assertNull(vm.aiSheet.value)

        access.next = AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.WAITLISTED))
        vm.onAiAction(MealSource.GALLERY)
        runCurrent()
        assertEquals(AiSheet.Waitlist, vm.aiSheet.value)
    }

    @Test
    fun `Try again on the sheet opens the camera once a place is free`() = runTest(dispatcher) {
        val vm = viewModel()
        access.next = AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.WAITLISTED))
        vm.onAiAction(MealSource.GALLERY)
        runCurrent()

        access.next = AccessCheck.Failed(AccessError.OFFLINE, null)
        vm.retryAiAccess()
        runCurrent()
        assertEquals("the sheet itself says it couldn't check", AiSheet.Failed(AccessError.OFFLINE), vm.aiSheet.value)
        assertNull(vm.message.value)

        access.next = AccessCheck.Available(FakeAccess.access())
        vm.retryAiAccess()
        runCurrent()
        assertNull(vm.aiSheet.value)
        assertEquals(MealSource.GALLERY, vm.capture.value)
    }

    @Test
    fun `the heads-up at 10 pictures left is shown once, after the message before it`() = runTest(dispatcher) {
        val vm = viewModel()
        access.state.value = FakeAccess.access(used = 79)
        runCurrent()
        assertNull("11 left: no heads-up yet", vm.message.value)

        vm.onMealEdited(MealId("m1"))
        access.state.value = FakeAccess.access(used = 80)
        runCurrent()
        assertEquals(HomeMessage.MealEdited(MealId("m1")), vm.message.value)
        assertTrue(notices.shown.value)

        vm.messageShown()
        assertEquals(HomeMessage.FewPicturesLeft, vm.message.value)
        vm.messageShown()

        access.state.value = FakeAccess.access(used = 81)
        runCurrent()
        assertNull("only once", vm.message.value)
        assertNull(viewModel().message.value)
    }
}

package app.snackshot.ui.access

import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AccessError
import app.snackshot.domain.access.AiAccessStatus
import app.snackshot.domain.access.PictureAllowance
import app.snackshot.ui.FakeAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class AiStatusViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val access = FakeAccess()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): AiStatusViewModel {
        val vm = AiStatusViewModel(access)
        backgroundScope.launch { vm.status.collect() }
        runCurrent()
        return vm
    }

    @Test
    fun `the Settings row follows the broker status`() = runTest(dispatcher) {
        val vm = viewModel()
        assertEquals(AiStatus.NotStarted, vm.status.value)

        val cases = listOf(
            FakeAccess.access(used = 33) to AiStatus.Trial(PictureAllowance(33, 90)),
            FakeAccess.access(AiAccessStatus.ACTIVE) to AiStatus.Active,
            FakeAccess.access(AiAccessStatus.TRIAL_ENDED, used = 90) to AiStatus.TrialEnded,
            FakeAccess.access(AiAccessStatus.WAITLISTED) to AiStatus.Waitlisted,
            FakeAccess.access(AiAccessStatus.SUSPENDED) to AiStatus.Paused,
            FakeAccess.access(aiEnabled = false) to AiStatus.Paused,
        )
        cases.forEach { (access, expected) ->
            this@AiStatusViewModelTest.access.state.value = access
            runCurrent()
            assertEquals(access.toString(), expected, vm.status.value)
        }
        assertTrue(AiStatus.TrialEnded.opensSheet && AiStatus.Waitlisted.opensSheet)
        assertFalse(AiStatus.Trial(PictureAllowance(0, 90)).opensSheet)
    }

    @Test
    fun `opening the sheet checks the status first`() = runTest(dispatcher) {
        val vm = viewModel()
        access.refreshResult = AccessCheck.NotAvailable(FakeAccess.access(AiAccessStatus.WAITLISTED))

        vm.open()
        assertEquals(AiSheet.Checking, vm.sheet.value)
        runCurrent()
        assertEquals(AiSheet.Waitlist, vm.sheet.value)

        access.refreshResult = AccessCheck.Failed(AccessError.OFFLINE, null)
        vm.open()
        runCurrent()
        assertEquals(AiSheet.Failed(AccessError.OFFLINE), vm.sheet.value)

        // Approved meanwhile: nothing to explain any more.
        access.refreshResult = AccessCheck.Available(FakeAccess.access())
        vm.open()
        runCurrent()
        assertNull(vm.sheet.value)
    }
}

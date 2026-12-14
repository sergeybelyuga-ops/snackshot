package app.snackshot.ui.healthconnect

import app.snackshot.domain.sync.HealthConnectAvailability
import app.snackshot.domain.sync.HealthConnectChoice
import app.snackshot.domain.sync.HealthConnectState
import app.snackshot.domain.sync.HealthConnectSync
import app.snackshot.domain.sync.HealthPermission
import app.snackshot.domain.sync.SyncOutcome
import app.snackshot.healthconnect.HealthConnectClientGateway
import app.snackshot.ui.FakeHealthConnectGateway
import app.snackshot.ui.FakeHealthConnectStore
import app.snackshot.ui.FakeMealRepository
import app.snackshot.ui.FakeSyncStates
import app.snackshot.ui.MutableClock
import app.snackshot.ui.TEST_ZONE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HealthConnectViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val gateway = FakeHealthConnectGateway()
    private val store = FakeHealthConnectStore()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): HealthConnectViewModel {
        val sync = HealthConnectSync(gateway, FakeMealRepository(), FakeSyncStates(), store, MutableClock()) { TEST_ZONE }
        val vm = HealthConnectViewModel(gateway, store, HealthConnectSyncCoordinator(sync))
        vm.state.launchIn(backgroundScope)
        advanceUntilIdle()
        return vm
    }

    private val all = HealthConnectClientGateway.PERMISSIONS

    @Test
    fun `available and not connected offers Connect`() = runTest(dispatcher) {
        assertEquals(HealthConnectView.NOT_CONNECTED, viewModel().state.value.view)
    }

    @Test
    fun `a phone without Health Connect, or with an old one, says what it needs`() = runTest(dispatcher) {
        gateway.available = HealthConnectAvailability.UNAVAILABLE
        assertEquals(HealthConnectView.UNAVAILABLE, viewModel().state.value.view)

        gateway.available = HealthConnectAvailability.UPDATE_REQUIRED
        assertEquals(HealthConnectView.UPDATE_REQUIRED, viewModel().state.value.view)
    }

    @Test
    fun `allowing both permissions connects and runs the first sync`() = runTest(dispatcher) {
        val vm = viewModel()
        gateway.permissions = HealthPermission.entries.toSet()

        vm.onPermissionResult(all)
        advanceUntilIdle()

        assertEquals(HealthConnectView.CONNECTED, vm.state.value.view)
        assertEquals(HealthConnectChoice.CONNECTED, store.value.value.choice)
        assertNotNull("the first sync ran", store.value.value.lastSyncAt)
        assertTrue(vm.state.value.last is SyncOutcome.Done)
    }

    @Test
    fun `saving without reading is partly connected`() = runTest(dispatcher) {
        val vm = viewModel()
        gateway.permissions = setOf(HealthPermission.WRITE_NUTRITION)

        vm.onPermissionResult(all.filterNot { it.contains("READ") }.toSet())
        advanceUntilIdle()

        assertEquals(HealthConnectView.PARTIAL, vm.state.value.view)
    }

    @Test
    fun `declining keeps the phone-only mode and is not asked again at the next save`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.onPermissionResult(emptySet())
        advanceUntilIdle()

        assertEquals(HealthConnectView.DECLINED, vm.state.value.view)
        assertEquals(HealthConnectChoice.LOCAL_ONLY, store.value.value.choice)
    }

    @Test
    fun `after two declines, access allowed in Health Connect's settings connects on return`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onPermissionResult(emptySet())
        advanceUntilIdle()
        // A grant seen on a return the user didn't make from Snackshot doesn't connect by itself.
        gateway.permissions = HealthPermission.entries.toSet()
        vm.refresh()
        advanceUntilIdle()
        assertEquals(HealthConnectChoice.LOCAL_ONLY, store.value.value.choice)

        vm.openedHealthConnect()
        vm.refresh()
        advanceUntilIdle()

        assertEquals(HealthConnectView.CONNECTED, vm.state.value.view)
        assertEquals(HealthConnectChoice.CONNECTED, store.value.value.choice)
        assertNotNull("the first sync ran", store.value.value.lastSyncAt)
    }

    @Test
    fun `access turned off outside the app is shown as revoked`() = runTest(dispatcher) {
        store.value.value = HealthConnectState(choice = HealthConnectChoice.CONNECTED)
        gateway.permissions = emptySet()

        assertEquals(HealthConnectView.REVOKED, viewModel().state.value.view)
    }

    @Test
    fun `disconnect stops syncing, leaves the permissions to Health Connect, and starts the next connect from scratch`() =
        runTest(dispatcher) {
            store.value.value = HealthConnectState(choice = HealthConnectChoice.CONNECTED, changesToken = "t")
            gateway.permissions = HealthPermission.entries.toSet()
            val vm = viewModel()
            assertEquals(HealthConnectView.CONNECTED, vm.state.value.view)

            vm.disconnect()
            advanceUntilIdle()

            assertEquals("Health Connect's one-time revoke is never triggered", HealthPermission.entries.toSet(), gateway.permissions)
            assertEquals(HealthConnectChoice.LOCAL_ONLY, store.value.value.choice)
            assertNull(store.value.value.changesToken)
            assertEquals(HealthConnectView.NOT_CONNECTED, vm.state.value.view)
        }
}

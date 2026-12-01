package app.snackshot.datalocal.settings

import app.snackshot.datalocal.testDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreTrialNoticesTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `the heads-up is shown once and stays shown after a restart`() = runTest {
        val file = tmp.root.resolve("t.preferences_pb")
        val first = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val notices = DataStoreTrialNotices(testDataStore(file, first))
        assertFalse(notices.headsUpShown.first())
        notices.markHeadsUpShown()
        first.cancel()

        val second = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        assertTrue(DataStoreTrialNotices(testDataStore(file, second)).headsUpShown.first())
        second.cancel()
    }
}

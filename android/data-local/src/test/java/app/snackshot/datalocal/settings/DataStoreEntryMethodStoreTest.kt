package app.snackshot.datalocal.settings

import app.snackshot.datalocal.testDataStore
import app.snackshot.domain.settings.EntryMethod
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DataStoreEntryMethodStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `the chosen entry action is the default after a restart`() = runTest {
        val file = tmp.root.resolve("e.preferences_pb")
        val first = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        val store = DataStoreEntryMethodStore(testDataStore(file, first))
        assertEquals(EntryMethod.TAKE_PHOTO, store.default.first())
        store.remember(EntryMethod.MANUAL_ADD)
        first.cancel()

        val second = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        assertEquals(EntryMethod.MANUAL_ADD, DataStoreEntryMethodStore(testDataStore(file, second)).default.first())
        second.cancel()
    }
}

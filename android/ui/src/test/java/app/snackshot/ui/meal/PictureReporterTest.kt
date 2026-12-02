package app.snackshot.ui.meal

import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AccessError
import app.snackshot.ui.FakeAccess
import app.snackshot.ui.FakePendingReports
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PictureReporterTest {
    private val access = FakeAccess()
    private val pending = FakePendingReports()

    @Test
    fun `a report that can't be delivered is kept and sent again by flush`() = runTest {
        val reporter = PictureReporter(access, pending, backgroundScope)
        access.next = AccessCheck.Failed(AccessError.OFFLINE, null)
        reporter.report("request-0001")
        runCurrent()
        assertEquals(setOf("request-0001"), pending.ids)

        access.next = AccessCheck.Available(FakeAccess.access(used = 1))
        reporter.flush()
        assertEquals(listOf("request-0001", "request-0001"), access.reported)
        assertTrue("delivered: nothing waits any more", pending.ids.isEmpty())
    }

    @Test
    fun `a report the broker refuses is not kept`() = runTest {
        val reporter = PictureReporter(access, pending, backgroundScope)
        access.next = AccessCheck.Failed(AccessError.SERVICE, null)
        reporter.report("request-0002")
        runCurrent()
        assertTrue(pending.ids.isEmpty())
    }
}

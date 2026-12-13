package io.github.manuelrtsch.sidetrack

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What a crash report has to carry to be worth asking a user for.
 *
 * The reporter cannot run adb, so the file is the report: it has to say which build and device it
 * came from, what the playback path was doing in the seconds before, and the trace itself. The log
 * line buffer behind the middle of that is bounded and keeps the newest lines, because the lines
 * before a crash are the ones that explain it.
 */
@RunWith(RobolectricTestRunner::class)
class DiagnosticsTest {

    @Test
    fun `a crash report names the build, the recent lines and the trace`() {
        val report = Diagnostics.crashReport(
            header = "version 0.5.0 (505) release",
            trace = "java.lang.IllegalStateException: boom\n\tat Track.start(Track.kt:1)",
            recentLines = listOf("viewModel.startRemote key=spotify:track:1", "event type=Loading")
        )

        assertTrue(report.contains("===== Sidetrack crash "))
        assertTrue(report.contains("version 0.5.0 (505) release"))
        assertTrue(report.contains("last 2 lines"))
        assertTrue(report.contains("event type=Loading"))
        assertTrue(report.contains("java.lang.IllegalStateException: boom"))
    }

    @Test
    fun `a report with no recent lines still carries the trace`() {
        val report = Diagnostics.crashReport(
            header = "version 0.5.0",
            trace = "java.lang.IllegalStateException: boom",
            recentLines = emptyList()
        )

        assertTrue(report.contains("java.lang.IllegalStateException: boom"))
        assertTrue(!report.contains("----- last"))
    }

    @Test
    fun `the log keeps the newest lines and drops the oldest`() {
        val marker = "diagnostics-test-${System.nanoTime()}"

        repeat(Diagnostics.CRASH_LOG_LINES * 3) { index ->
            SidetrackDebug.log("$marker line $index")
        }

        val recent = SidetrackDebug.recentLines()
        assertTrue(recent.size <= SidetrackDebug.RECENT_LINES)
        assertTrue(recent.last().contains("$marker line ${Diagnostics.CRASH_LOG_LINES * 3 - 1}"))
        // The beginning of the run is gone: a buffer that grows without bound would be a leak in
        // the one code path that runs on every playback event.
        assertTrue(recent.none { it.contains("$marker line 0") })
    }
}

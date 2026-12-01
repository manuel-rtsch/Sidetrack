package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The words on the timer's four surfaces; the countdown arithmetic stays in `:core`. */
@RunWith(AndroidJUnit4::class)
class SleepTimerCopyTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `status text reports the live remainder`() {
        val timer = SleepTimerState.Countdown(30, 1_800_000L, 23)

        assertEquals("Sleep timer · 23 min left", timer.rowText().resolve(resources))
        assertEquals("Sleep timer, pauses in 23 minutes", timer.statusDescription().resolve(resources))
        assertEquals("23 MIN LEFT", timer.tileText()?.resolve(resources))
        assertEquals("pauses in 23 min", timer.notificationSuffix()?.resolve(resources))
        assertEquals(
            "Sleep timer, pauses in 1 minute",
            timer.copy(remainingMinutes = 1).statusDescription().resolve(resources)
        )
    }

    @Test
    fun `end of track is a mode, not a countdown`() {
        assertEquals("Sleep timer · after this track", SleepTimerState.EndOfTrack.rowText().resolve(resources))
        assertEquals(
            "Sleep timer, pauses after this track",
            SleepTimerState.EndOfTrack.statusDescription().resolve(resources)
        )
        assertEquals("END OF TRACK", SleepTimerState.EndOfTrack.tileText()?.resolve(resources))
        assertEquals(
            "pauses after this track",
            SleepTimerState.EndOfTrack.notificationSuffix()?.resolve(resources)
        )
    }

    @Test
    fun `off clears every surface`() {
        // The row is a control, so it still names its destination with nothing armed; the tile and
        // the notification have nothing to say and stay away.
        assertEquals("Sleep timer", SleepTimerState.Off.rowText().resolve(resources))
        assertEquals("Sleep timer, not set", SleepTimerState.Off.statusDescription().resolve(resources))
        assertNull(SleepTimerState.Off.tileText())
        assertNull(SleepTimerState.Off.notificationSuffix())
    }

    @Test
    fun `finished explains the pause`() {
        assertEquals("Sleep timer · playback paused", SleepTimerState.Finished.rowText().resolve(resources))
        assertEquals(
            "Sleep timer finished, playback paused",
            SleepTimerState.Finished.statusDescription().resolve(resources)
        )
        // The home overline is one line and ellipsized "PAUSED BY TIMER", so the tile says the
        // outcome in short words; the long sentence stays on Now Playing.
        assertEquals("TIMER DONE", SleepTimerState.Finished.tileText()?.resolve(resources))
        assertNull(SleepTimerState.Finished.notificationSuffix())
    }
}

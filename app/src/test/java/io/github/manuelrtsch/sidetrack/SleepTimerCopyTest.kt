package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.notificationSuffix
import io.github.manuelrtsch.sidetrack.playback.statusDescription
import io.github.manuelrtsch.sidetrack.playback.tileText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The words on the timer's three surfaces; the countdown arithmetic stays in `:core`. */
@RunWith(AndroidJUnit4::class)
class SleepTimerCopyTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `status text reports the live remainder`() {
        val timer = SleepTimerState.Countdown(30, 1_800_000L, 23)

        assertEquals(
            "Sleep timer, pauses in 23 minutes",
            timer.statusDescription().resolve(resources)
        )
        assertEquals("23 min left", timer.tileText()?.resolve(resources))
        assertEquals("pauses in 23 min", timer.notificationSuffix()?.resolve(resources))
        assertEquals(
            "Sleep timer, pauses in 1 minute",
            timer.copy(remainingMinutes = 1).statusDescription().resolve(resources)
        )
    }

    @Test
    fun `end of track is a mode, not a countdown`() {
        assertEquals(
            "Sleep timer, pauses after this track",
            SleepTimerState.EndOfTrack.statusDescription().resolve(resources)
        )
        assertEquals("End of track", SleepTimerState.EndOfTrack.tileText()?.resolve(resources))
        assertEquals(
            "pauses after this track",
            SleepTimerState.EndOfTrack.notificationSuffix()?.resolve(resources)
        )
    }

    @Test
    fun `off clears every surface`() {
        // The square is a control, so it still names itself with nothing armed; the tile and the
        // notification have nothing to say and stay away.
        assertEquals(
            "Sleep timer, not set",
            SleepTimerState.Off.statusDescription().resolve(resources)
        )
        assertNull(SleepTimerState.Off.tileText())
        assertNull(SleepTimerState.Off.notificationSuffix())
    }

    @Test
    fun `finished explains the pause`() {
        assertEquals(
            "Sleep timer finished, playback paused",
            SleepTimerState.Finished.statusDescription().resolve(resources)
        )
        // The home overline is one line and ellipsized "PAUSED BY TIMER", so the tile says the
        // outcome in short words; the long sentence stays on Now Playing.
        assertEquals("Timer done", SleepTimerState.Finished.tileText()?.resolve(resources))
        assertNull(SleepTimerState.Finished.notificationSuffix())
    }
}

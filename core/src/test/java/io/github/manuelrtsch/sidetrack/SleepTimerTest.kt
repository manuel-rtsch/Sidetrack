package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.sleepTimerRemainingMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    @Test fun `remaining minutes round up through the last partial minute`() {
        assertEquals(5, sleepTimerRemainingMinutes(300_000L, 0L))
        assertEquals(5, sleepTimerRemainingMinutes(300_000L, 1L))
        assertEquals(5, sleepTimerRemainingMinutes(300_000L, 59_999L))
        assertEquals(4, sleepTimerRemainingMinutes(300_000L, 60_000L))
        assertEquals(1, sleepTimerRemainingMinutes(300_000L, 299_999L))
        assertEquals(0, sleepTimerRemainingMinutes(300_000L, 300_000L))
    }

    @Test fun `a held countdown keeps its rounded remainder`() {
        val held = SleepTimerState.Countdown(2, 0L, 1, heldMs = 59_000L)

        assertEquals(59_000L, held.heldMs)
        assertEquals(1, sleepTimerRemainingMinutes(held.heldMs!!))
        assertTrue(held.active)
    }
}

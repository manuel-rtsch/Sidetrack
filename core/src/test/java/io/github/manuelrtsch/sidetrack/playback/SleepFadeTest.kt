package io.github.manuelrtsch.sidetrack.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepFadeTest {

    @Test
    fun `the curve leaves unity, halves in the middle and reaches silence`() {
        assertEquals(1f, SleepFade.gainAt(0f), 0.0001f)
        assertEquals(0.5f, SleepFade.gainAt(0.5f), 0.0001f)
        assertEquals(0f, SleepFade.gainAt(1f), 0.0001f)
        assertEquals(1f, SleepFade.gainAt(-1f), 0.0001f)
        assertEquals(0f, SleepFade.gainAt(2f), 0.0001f)
    }

    @Test
    fun `a ramp steps monotonically to silence and reports completion`() = runTest {
        val gains = mutableListOf<Float>()
        var completed = false
        val fade = SleepFade(this, { gains += it }, stepMs = 10, durationMs = 40)

        fade.start { completed = true }
        advanceUntilIdle()

        assertTrue(completed)
        assertEquals(1f, gains.first(), 0.0001f)
        assertEquals(0f, gains.last(), 0.0001f)
        assertTrue(
            "the ramp must not rise: $gains",
            gains.zipWithNext().all { (before, after) -> after <= before }
        )
        assertFalse(fade.isRunning)
    }

    @Test
    fun `cancelling mid-ramp restores unity and never completes the pause`() = runTest {
        val gains = mutableListOf<Float>()
        var completed = false
        val fade = SleepFade(this, { gains += it }, stepMs = 10, durationMs = 100)

        fade.start { completed = true }
        advanceTimeBy(25)

        fade.cancel()
        advanceUntilIdle()

        assertFalse(completed)
        assertEquals(1f, gains.last(), 0.0001f)
        assertTrue(gains.any { it < 1f })
        assertFalse(fade.isRunning)
    }

    @Test
    fun `a second start replaces the running ramp and begins at unity`() = runTest {
        val gains = mutableListOf<Float>()
        val fade = SleepFade(this, { gains += it }, stepMs = 10, durationMs = 100)

        fade.start {}
        advanceTimeBy(35)
        fade.start {}
        advanceTimeBy(1)

        assertEquals(1f, gains.last(), 0.0001f)
        assertTrue(fade.isRunning)
        fade.cancel()
    }
}

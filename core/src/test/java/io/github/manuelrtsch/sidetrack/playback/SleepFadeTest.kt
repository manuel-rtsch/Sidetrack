package io.github.manuelrtsch.sidetrack.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepFadeTest {

    @Test
    fun `the curve leaves unity, lands at silence and clamps its ends`() {
        assertEquals(1f, SleepFade.gainAt(0f), 0.0001f)
        assertEquals(1f, SleepFade.gainAt(-1f), 0.0001f)
        assertEquals(0f, SleepFade.gainAt(1f), 0.0001f)
        assertEquals(0f, SleepFade.gainAt(2f), 0.0001f)
    }

    @Test
    fun `the ramp stays audible until its landing`() {
        fun db(progress: Float) = 20.0 * kotlin.math.log10(SleepFade.gainAt(progress).toDouble())

        // A fade is over where an ear stops following it, so the whole ramp but its landing has to
        // be above the floor: the seconds of silence under a -60 dB ramp were the complaint.
        assertEquals(-SleepFade.FLOOR_DB.toDouble(), db(1f - SleepFade.LANDING_FRACTION), 0.01)
        assertTrue("${db(0.9f)} dB at 90%", db(0.9f) > -SleepFade.FLOOR_DB)
        assertTrue(SleepFade.gainAt(1f - SleepFade.LANDING_FRACTION / 2f) < SleepFade.gainAt(0.9f))
    }

    @Test
    fun `the ramp is even in decibels once its ease-in is over`() {
        fun db(progress: Float) = 20.0 * kotlin.math.log10(SleepFade.gainAt(progress).toDouble())

        val steps = (4..9).map { db(it / 10f) - db((it - 1) / 10f) }
        steps.zipWithNext().forEach { (before, after) ->
            assertEquals("equal loudness change per second: $steps", before, after, 0.01)
        }
    }

    @Test
    fun `the start is eased so the ramp does not begin at full rate`() {
        fun db(progress: Float) = 20.0 * kotlin.math.log10(SleepFade.gainAt(progress).toDouble())

        // A linear-in-dB ramp would already be 2 dB down after 5% of the time; the ease is far
        // gentler, and it joins the steady rate rather than bending the whole curve.
        assertTrue("the start must barely move the level: ${db(0.05f)} dB", db(0.05f) > -1.0)
        assertTrue(db(0.10f) < db(0.05f))
        assertEquals(-4.4, db(0.6f) - db(0.5f), 0.1)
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
    fun `the default ramp lasts ten seconds and holds a second of silence before reporting`() =
        runTest {
            val gains = mutableListOf<Float>()
            var completed = false
            val fade = SleepFade(this, { gains += it })

            fade.start { completed = true }
            advanceTimeBy(SleepFade.DEFAULT_DURATION_MS - 100L)
            runCurrent()
            assertTrue("the ramp must not finish early", gains.last() > 0f)
            assertFalse(completed)

            advanceTimeBy(200L)
            runCurrent()
            assertEquals(0f, gains.last(), 0.0001f)
            assertFalse("silence is held before the pause", completed)

            advanceTimeBy(SleepFade.DEFAULT_SILENCE_HOLD_MS)
            runCurrent()
            assertTrue(completed)
            assertFalse(fade.isRunning)
        }

    @Test
    fun `an end-of-track ramp passes its own duration and skips the hold`() = runTest {
        val gains = mutableListOf<Float>()
        var completed = false
        val fade = SleepFade(this, { gains += it }, stepMs = 10)

        fade.start(durationMs = 500L, silenceHoldMs = 0L) { completed = true }
        advanceTimeBy(400L)
        runCurrent()
        assertFalse(completed)

        advanceTimeBy(200L)
        runCurrent()
        assertTrue("a zero hold must report at silence", completed)
        assertEquals(0f, gains.last(), 0.0001f)
    }

    @Test
    fun `cancelling during the silence hold restores unity and never completes`() = runTest {
        val gains = mutableListOf<Float>()
        var completed = false
        val fade = SleepFade(this, { gains += it }, stepMs = 10)

        fade.start(durationMs = 100L, silenceHoldMs = 1_000L) { completed = true }
        advanceTimeBy(200L)
        runCurrent()
        assertEquals(0f, gains.last(), 0.0001f)

        fade.cancel()
        advanceUntilIdle()

        assertFalse("clearing the timer must beat the pause", completed)
        assertEquals(1f, gains.last(), 0.0001f)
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

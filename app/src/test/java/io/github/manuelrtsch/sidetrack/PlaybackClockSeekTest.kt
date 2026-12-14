package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.PlaybackClock
import io.github.manuelrtsch.sidetrack.playback.SEEK_CONFIRM_TIMEOUT_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which player events the seek bar believes.
 *
 * A seek is answered by the player some time later, and not necessarily in the order the taps were
 * made: the player works through the queue. These cases pin the two rules that keep the bar honest
 * — a superseded answer is dropped, and a refill that ends on the target ends the hold.
 */
class PlaybackClockSeekTest {
    private var now = 1_000L
    private val positions = mutableListOf<Long>()
    private var episodes = 0
    private val clock = PlaybackClock(
        snapshot = { SidetrackUiState() },
        onPosition = { positions.add(it) },
        onPlaying = {},
        onEpisodeProgress = { episodes++ },
        now = { now }
    )

    @Test fun `a seek holds the bar at its target until the player answers`() {
        clock.beginSeek(30_000L)

        assertEquals(30_000L, clock.value)
        assertEquals(30_000L, clock.activeSeekTarget())
    }

    @Test fun `an answer for the target is adopted`() {
        clock.beginSeek(30_000L)
        now += 400L

        assertFalse(clock.confirmsAbandonedSeek(30_000L))
        clock.adoptSeek(30_000L)

        assertEquals(30_000L, clock.value)
        assertNull("the hold ends with the answer", clock.activeSeekTarget())
    }

    @Test fun `an answer near the target still counts`() {
        clock.beginSeek(30_000L)

        assertFalse(clock.confirmsAbandonedSeek(30_400L))
    }

    @Test fun `an answer for a seek the user replaced is dropped`() {
        // Tap 27.8 s, then change your mind to 27.8 s from 37.8 s: the player answers 37.8 s late.
        clock.beginSeek(37_919L)
        now += 1_000L
        clock.beginSeek(27_819L)
        now += 1_400L

        assertTrue("the abandoned target must not be adopted", clock.confirmsAbandonedSeek(37_819L))
        assertEquals("the bar stays where the audio is going", 27_819L, clock.value)
        assertEquals(27_819L, clock.activeSeekTarget())
    }

    @Test fun `an answer that is neither the target nor an older one is news`() {
        clock.beginSeek(27_819L)

        // A clamp to the end of the item, or a seek from another client: nothing asked for it, and
        // refusing it would leave the bar on a position the audio never reaches.
        assertFalse(clock.confirmsAbandonedSeek(180_000L))
    }

    @Test fun `an older target stops being recognised once the confirm window passes`() {
        clock.beginSeek(37_819L)
        clock.beginSeek(27_819L)
        now += SEEK_CONFIRM_TIMEOUT_MS + 1

        assertFalse(clock.confirmsAbandonedSeek(37_819L))
    }

    @Test fun `a new item forgets the seeks of the one before it`() {
        clock.beginSeek(37_819L)
        clock.beginSeek(27_819L)
        clock.beginStart(0L)

        assertFalse(clock.confirmsAbandonedSeek(37_819L))
    }

    @Test fun `playing again on the target ends the hold`() {
        clock.beginSeek(27_819L)

        clock.confirmSeekAt(27_819L)

        assertNull(
            "a refill that ends on the target needs no separate answer",
            clock.activeSeekTarget()
        )
    }

    @Test fun `playing again somewhere else leaves the hold alone`() {
        clock.beginSeek(27_819L)

        clock.confirmSeekAt(18_710L)

        assertEquals(27_819L, clock.activeSeekTarget())
    }
}

package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import io.github.manuelrtsch.sidetrack.playback.forApplication
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * One drained batch of engine events becomes the events worth applying.
 *
 * A seek or a reconnect reports its position several times on the way to the confirmation, and
 * applying every one of them walked the clock through offsets the batch had already left behind
 * while the confirmation waited behind them.
 */
class PlaybackEventBatchTest {
    @Test fun `an event that is not a position is applied as it arrived`() {
        val events = listOf(
            PlaybackEvent.Loading("spotify:track:a", 1_000L),
            PlaybackEvent.Playing("spotify:track:a", 1_000L),
            PlaybackEvent.Ended("spotify:track:a")
        )

        assertEquals(events, events.forApplication())
    }

    @Test fun `only the last position in a burst is applied`() {
        val events = listOf(
            PlaybackEvent.Position(1_000L),
            PlaybackEvent.Position(1_500L),
            PlaybackEvent.Playing("spotify:track:a", 2_000L),
            PlaybackEvent.Position(2_400L),
            PlaybackEvent.Position(2_900L)
        )

        assertEquals(
            listOf(
                PlaybackEvent.Playing("spotify:track:a", 2_000L),
                PlaybackEvent.Position(2_900L)
            ),
            events.forApplication()
        )
    }

    @Test fun `a correction or a seek confirmation is not coalesced away`() {
        // These are not periodic positions: the clock needs both, so they survive the batch.
        val events = listOf(
            PlaybackEvent.Position(1_000L),
            PlaybackEvent.Seeked(60_000L),
            PlaybackEvent.PositionCorrection(60_100L),
            PlaybackEvent.Position(60_400L)
        )

        assertEquals(events.drop(1), events.forApplication())
    }

    @Test fun `a batch without positions is left untouched`() {
        val events = listOf(PlaybackEvent.Paused("spotify:track:a", 5_000L))

        assertEquals(events, events.forApplication())
    }
}

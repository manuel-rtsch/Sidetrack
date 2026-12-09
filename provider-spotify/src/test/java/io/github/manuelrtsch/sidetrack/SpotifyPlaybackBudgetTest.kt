package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.playback.AudioTrackBuilder
import io.github.manuelrtsch.sidetrack.playback.SpotifyAudioSink
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shape of the Spotify buffer and stall budgets, pinned because they are the two numbers that
 * decide whether a short network drought is audible at all.
 *
 * A drought is inaudible while the [AudioTrackBuilder] cushion still holds PCM, so the sink's
 * playing budget must be longer than that cushion. A budget shorter than the cushion — which this
 * was — rebuilds playback for a hiccup the listener would never have heard.
 */
class SpotifyPlaybackBudgetTest {
    @Test fun `the playing stall budget outlasts the audio cushion`() {
        assertTrue(
            "a stall shorter than the cushion is inaudible and must not rebuild playback",
            SpotifyAudioSink.PLAYING_STARVE_TIMEOUT_MS > AudioTrackBuilder.TARGET_BUFFER_MS
        )
    }

    @Test fun `the cushion is deep enough to cover a slow access point`() {
        // Under a second the cushion only hides the jitter of a healthy link, and every hiccup
        // reaches the listener; the field captures needed a second or two.
        assertTrue(AudioTrackBuilder.TARGET_BUFFER_MS >= 1_000L)
    }

    @Test fun `a track still starts quickly on a deep cushion`() {
        // The prefill target is a fixed short time, not a share of the cushion: a deep buffer must
        // not turn into a slow start for every track.
        assertTrue(
            "prefill must stay well below the cushion so starting a track stays snappy",
            AudioTrackBuilder.PREFILL_MS * 4 <= AudioTrackBuilder.TARGET_BUFFER_MS
        )
    }

    @Test fun `a track that never starts is waited for longer than one that ran dry`() {
        // A first fetch is allowed to take its time; a playing track that went silent means the
        // listener is already hearing nothing, so that one is called dead sooner.
        assertTrue(SpotifyAudioSink.STARVE_TIMEOUT_MS > SpotifyAudioSink.PLAYING_STARVE_TIMEOUT_MS)
    }
}

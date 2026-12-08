package io.github.manuelrtsch.sidetrack.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether a paused item can resume on the source it still holds.
 *
 * Services that sign their audio URLs hand out one that stops working while the item is paused.
 * Resuming on it is answered with a 403 across the same path a taken-down track uses, so the
 * player reported "this track isn't available" for a track that was fine.
 */
class PlaybackSourceExpiryTest {

    @Test
    fun `a source without an expiry never needs a refresh`() {
        val source = PlaybackSource("navidrome:track:1", "http://host/stream?id=1")

        assertFalse(source.expired(nowMs = Long.MAX_VALUE))
        assertFalse(source.needsRefresh(nowMs = Long.MAX_VALUE))
    }

    @Test
    fun `a signed source is reused until its expiry`() {
        val source = PlaybackSource("yt:track:1", "https://cdn/a", expiresAtMs = 1_000L)

        assertFalse(source.needsRefresh(nowMs = 999L))
    }

    @Test
    fun `a signed source past its expiry needs a fresh one`() {
        val source = PlaybackSource("yt:track:1", "https://cdn/a", expiresAtMs = 1_000L)

        assertTrue(source.expired(nowMs = 1_001L))
        assertTrue(source.needsRefresh(nowMs = 1_001L))
    }

    @Test
    fun `no source at all needs a fresh one`() {
        assertTrue((null as PlaybackSource?).needsRefresh())
    }
}

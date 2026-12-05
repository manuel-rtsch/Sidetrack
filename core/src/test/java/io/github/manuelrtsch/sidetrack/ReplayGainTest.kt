package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.playback.ReplayGain
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayGainTest {

    @Test
    fun `track gain wins when both pairs exist and album gain is opt-in`() {
        val tags = ReplayGain(trackGainDb = -7f, albumGainDb = -3f)

        assertEquals(-7f, tags.gainDb())
        assertEquals(-3f, tags.gainDb(useAlbum = true))
    }

    @Test
    fun `a missing track gain falls back to the album gain`() {
        assertEquals(-3f, ReplayGain(albumGainDb = -3f).gainDb())
        assertEquals(-3f, ReplayGain(albumGainDb = -3f).gainDb(useAlbum = true))
    }

    @Test
    fun `tags without any gain report nothing`() {
        val tags = ReplayGain(trackPeak = 0.9f)

        assertFalse(tags.hasGain)
        assertNull(tags.gainDb())
        assertNull(ReplayGain.linearGain(tags))
    }

    @Test
    fun `tags with any gain report that they can be normalised`() {
        assertTrue(ReplayGain(trackGainDb = 0f).hasGain)
        assertTrue(ReplayGain(albumGainDb = 0f).hasGain)
    }

    @Test
    fun `album mode still falls back to the track pair`() {
        val tags = ReplayGain(trackGainDb = -7f)

        assertEquals(-7f, tags.gainDb(useAlbum = true))
        assertEquals(0.4467f, ReplayGain.linearGain(tags, useAlbum = true)!!, 0.0005f)
    }

    @Test
    fun `decibels become a linear multiplier`() {
        assertEquals(1f, ReplayGain.dbToLinear(0f), 0.0001f)
        assertEquals(0.5f, ReplayGain.dbToLinear(-6.0206f), 0.0005f)
        assertEquals(2f, ReplayGain.dbToLinear(6.0206f), 0.0005f)
        assertTrue(abs(ReplayGain.dbToLinear(-12f) - 0.2512f) < 0.0005f)
    }

    @Test
    fun `linearGain resolves the same pair the caller asks for`() {
        val tags = ReplayGain(trackGainDb = -6.0206f, albumGainDb = 6.0206f)

        assertEquals(0.5f, ReplayGain.linearGain(tags)!!, 0.0005f)
        assertEquals(2f, ReplayGain.linearGain(tags, useAlbum = true)!!, 0.0005f)
    }
}

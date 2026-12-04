package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.spotifyOwnerName
import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifyOwnerNameTest {
    @Test
    fun `spotify's own account reads as the brand`() {
        assertEquals("Spotify", spotifyOwnerName("spotify"))
        assertEquals("Spotify", spotifyOwnerName("Spotify"))
    }

    @Test
    fun `a listener keeps their own name`() {
        assertEquals("alice", spotifyOwnerName("alice"))
    }
}

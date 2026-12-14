package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.mediaRowKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Persisted order and Compose keys both use [mediaRowKey]. For a collection that identity must be
 * its [LibraryEntry.key], not the data class's string form: artwork, counts or a title refresh
 * change the payload without changing which saved row the user placed.
 */
class RowKeysTest {
    private fun album(title: String = "Blue", year: Int = 1971) = Album(
        id = "album-1",
        title = title,
        artist = "Joni Mitchell",
        artistId = "artist-1",
        year = year,
        artRes = 0,
        tracks = emptyList(),
        service = ServiceId.Spotify
    )

    @Test
    fun `a collection keeps its row key when its metadata changes`() {
        assertEquals(
            mediaRowKey(album()),
            mediaRowKey(album(title = "Blue (Remastered)", year = 2021))
        )
    }

    @Test
    fun `every library entry kind uses its service-scoped key`() {
        val playlist = Playlist(
            id = "playlist-1",
            name = "Morning",
            owner = "Manuel",
            ownerId = "user-1",
            artRes = 0,
            tracks = emptyList(),
            service = ServiceId.Jellyfin
        )
        val artist = Artist(
            id = "artist-1",
            name = "Joni Mitchell",
            artRes = 0,
            albumIds = listOf("album-1"),
            service = ServiceId.Plex
        )
        val show = Show(
            id = "show-1",
            name = "A Show",
            publisher = "A Publisher",
            artRes = 0,
            episodes = emptyList(),
            service = ServiceId.Navidrome
        )

        assertEquals("spotify:album:album-1", mediaRowKey(album()))
        assertEquals("jellyfin:playlist:playlist-1", mediaRowKey(playlist))
        assertEquals("plex:artist:artist-1", mediaRowKey(artist))
        assertEquals("navidrome:show:show-1", mediaRowKey(show))
    }

    @Test
    fun `the same id on another service is another row`() {
        val spotify = album()
        val jellyfin = spotify.copy(service = ServiceId.Jellyfin)

        assertNotEquals(mediaRowKey(spotify), mediaRowKey(jellyfin))
    }
}

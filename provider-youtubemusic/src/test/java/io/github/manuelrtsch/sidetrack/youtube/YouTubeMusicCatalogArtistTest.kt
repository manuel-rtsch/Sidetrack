package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.CATALOG_PAGE_SIZE
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.ServiceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Artist pages, the discography and top-list they carry, and the radio stations they name. */
internal class YouTubeMusicCatalogArtistTest : YouTubeMusicCatalogTestBase() {
    @Test fun `an artist page becomes an artist, a discography and a top list`() = runTest {
        api.artistPage = YouTubeArtistPage(
            artist = YouTubeArtist("UCboards", "Boards of Canada", "https://boards"),
            topTracks = listOf(row.copy(videoId = "a"), row.copy(videoId = "b")),
            albums = listOf(
                YouTubeAlbum("MPREb1", "Music Has the Right to Children", year = 1998),
                YouTubeAlbum("MPREb2", "Geogaddi", year = 2002)
            )
        )
        val key = MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards")

        val artist = catalog.artist(key)!!
        assertEquals("Boards of Canada", artist.name)
        assertEquals(listOf("MPREb1", "MPREb2"), artist.albumIds)
        assertEquals(2, artist.albumCount)

        val albums = catalog.albums(key, 0, 20)
        assertEquals(
            listOf("Music Has the Right to Children", "Geogaddi"),
            albums.items.map {
                it.title
            }
        )
        assertFalse(albums.hasMore)

        val top = catalog.topTracks(key, 0, 20)
        assertEquals(listOf("a", "b"), top.items.map { it.id })
        assertFalse(top.hasMore)

        // One page, one request: the carousels are most of the answer, so it is fetched once.
        assertEquals(1, api.artistCalls)
    }

    @Test fun `an artist's whole catalogue is the playlist the shortlist links to`() = runTest {
        val shelf = (1..CATALOG_PAGE_SIZE).map { row.copy(videoId = "songs$it") }
        api.artistPage = YouTubeArtistPage(
            artist = YouTubeArtist("UCboards", "Boards of Canada"),
            topTracks = listOf(row.copy(videoId = "a")),
            songsPlaylistId = "VLOLAK5uy_boards"
        )
        api.collectionPages +=
            YouTubeCollectionPage(null, YouTubePage(shelf, continuation = "songs-2"))
        api.collectionPages +=
            YouTubeCollectionPage(null, YouTubePage(listOf(row.copy(videoId = "last"))))
        val key = MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards")

        val first = catalog.artistSongs(key, offset = 0, limit = CATALOG_PAGE_SIZE)
        val second = catalog.artistSongs(key, offset = CATALOG_PAGE_SIZE, limit = CATALOG_PAGE_SIZE)

        assertEquals(CATALOG_PAGE_SIZE, first.items.size)
        assertTrue("the shelf answered a token, so there is more", first.hasMore)
        assertEquals(listOf("last"), second.items.map { it.id })
        assertFalse(second.hasMore)
        // The shortlist heading's playlist is opened like any other collection and pages on its token.
        assertEquals(
            listOf("VLOLAK5uy_boards" to null, "VLOLAK5uy_boards" to "songs-2"),
            api.collectionCalls
        )
        // The artist page itself is still fetched once, however many pages of songs follow.
        assertEquals(1, api.artistCalls)
    }

    @Test fun `an artist page without a catalogue playlist answers no songs`() = runTest {
        api.artistPage = YouTubeArtistPage(artist = YouTubeArtist("UCboards", "Boards of Canada"))

        val page = catalog.artistSongs(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards"),
            0,
            20
        )

        assertTrue(page.items.isEmpty())
        assertFalse("nothing links to a catalogue, so nothing is asked for", page.hasMore)
        assertTrue(api.collectionCalls.isEmpty())
    }

    @Test fun `an artist page that answers nothing is not an artist`() = runTest {
        assertNull(catalog.artist(MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCnone")))
    }

    @Test fun `radio is the queue around a track`() = runTest {
        api.radioPages += YouTubePage(listOf(row.copy(videoId = "a"), row.copy(videoId = "b")))

        val page = catalog.radio(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "dQw4w9WgXcQ"),
            0,
            20
        )

        assertEquals(listOf("a", "b"), page.items.map { it.id })
        assertEquals(listOf(YouTubeStation("RDAMVMdQw4w9WgXcQ", "dQw4w9WgXcQ")), api.radioCalls)
    }

    @Test fun `an artist's radio is the station its page names`() = runTest {
        api.artistPage = YouTubeArtistPage(
            artist = YouTubeArtist("UCboards", "Boards of Canada"),
            radio = YouTubeStation("RDEMboards", videoId = "seed", params = "wAEB")
        )
        api.radioPages += YouTubePage(listOf(row.copy(videoId = "a")))

        val page = catalog.radio(
            MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCboards"),
            0,
            20
        )

        assertEquals(listOf("a"), page.items.map { it.id })
        assertEquals(
            listOf(YouTubeStation("RDEMboards", videoId = "seed", params = "wAEB")),
            api.radioCalls
        )
    }

    @Test fun `an artist page with no radio button has no station`() = runTest {
        api.artistPage = YouTubeArtistPage(artist = YouTubeArtist("UCnone", "Nobody"), radio = null)

        assertTrue(
            catalog.radio(
                MediaKey(ServiceId.YouTubeMusic, MediaType.Artist, "UCnone"),
                0,
                20
            ).items.isEmpty()
        )
        assertTrue(api.radioCalls.isEmpty())
    }

    @Test fun `radio refuses a seed it has no station for`() = runTest {
        assertTrue(
            catalog.radio(
                MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "MPREb"),
                0,
                20
            ).items.isEmpty()
        )
        assertTrue(api.radioCalls.isEmpty())
    }
}

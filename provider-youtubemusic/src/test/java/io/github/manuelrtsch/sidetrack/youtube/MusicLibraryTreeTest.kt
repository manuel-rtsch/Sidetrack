package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.LibrarySection
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the library sections read, and which container each one expects.
 *
 * The shelf halves run over captured answers: a library shelf is the same `musicShelfRenderer` a
 * search answers with, so the rows are checked against the shape YouTube really sent. The grid
 * halves are written by hand — no captured signed-in answer exists yet — and are the part an opt-in
 * run against a real account has to confirm.
 */
class MusicLibraryTreeTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `liked songs read the shelf's rows and its continuation`() {
        val page = MusicLibraryTree.page(root("search-songs"), LibrarySection.Liked)

        assertTrue(page.items.all { it is YouTubeRow.Song })
        assertEquals("QAo_Ycocl1E", (page.items.first() as YouTubeRow.Song).track.videoId)
        assertTrue("a library shelf must hand back its token", page.continuation != null)
    }

    @Test
    fun `library artists read rows as artists`() {
        val page = MusicLibraryTree.page(root("search-artists"), LibrarySection.Artists)

        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.all { it is YouTubeRow.ArtistRow })
        assertTrue((page.items.first() as YouTubeRow.ArtistRow).artist.browseId.startsWith("UC"))
    }

    @Test
    fun `a library artist is followed to the channel its address prefixes`() {
        // What the library really answers for a followed artist: an `MPLAUC…` address whose page is
        // the library's own list of that artist's songs, not the artist page. The channel id the
        // prefix wraps is the same artist with its top songs and albums.
        val page = MusicLibraryTree.page(shelf(LIBRARY_ARTIST_ROW), LibrarySection.Artists)

        val artist = (page.items.single() as YouTubeRow.ArtistRow).artist
        assertEquals("UC4dW20H96zkAdeWVg62r6-A", artist.browseId)
        assertEquals("Galantis", artist.name)
    }

    @Test
    fun `saved albums read a grid of cards, with the artist and the year`() {
        val page = MusicLibraryTree.page(grid(ALBUM_CARD), LibrarySection.Albums)

        val album = (page.items.single() as YouTubeRow.AlbumRow).album
        assertEquals("MPREb_geogaddi", album.browseId)
        assertEquals("Geogaddi", album.title)
        assertEquals("Boards of Canada", album.artist)
        assertEquals("UCboards", album.artistBrowseId)
        assertEquals(2002, album.year)
        assertEquals("grid-2", page.continuation)
    }

    @Test
    fun `saved playlists read the VL address off the title run`() {
        val page = MusicLibraryTree.page(grid(PLAYLIST_CARD), LibrarySection.Playlists)

        val playlist = (page.items.single() as YouTubeRow.PlaylistRow).playlist
        // The card itself only plays; the page is behind the title run's browse endpoint.
        assertEquals("VLPLlate", playlist.browseId)
        assertEquals("Late night", playlist.title)
        assertEquals(24, playlist.trackCount)
        assertEquals("", playlist.owner)
    }

    @Test
    fun `a playlist card without a page address is read from its watch endpoint`() {
        val page = MusicLibraryTree.page(
            grid(PLAYLIST_CARD.replace("\"browseId\":\"VLPLlate\"", "\"playlistId\":\"PLlate\"")),
            LibrarySection.Playlists
        )

        assertEquals("VLPLlate", (page.items.single() as YouTubeRow.PlaylistRow).playlist.browseId)
    }

    @Test
    fun `a grid entry that is not a card is skipped, not read as one`() {
        val page = MusicLibraryTree.page(
            json.parseToJsonElement(
                """{"gridRenderer":{"items":[{"musicTwoRowItemRenderer":{"title":{"runs":[]}}},{"musicTwoRowItemRenderer":$ALBUM_CARD}]}}"""
            ),
            LibrarySection.Albums
        )

        assertEquals(1, page.items.size)
    }

    @Test
    fun `a section without an address or an answer is empty`() {
        assertNull(MusicLibraryTree.browseIdOf(LibrarySection.Shows))
        assertTrue(
            MusicLibraryTree.page(
                json.parseToJsonElement("""{"contents":{}}"""),
                LibrarySection.Liked
            ).items.isEmpty()
        )
        assertTrue(
            MusicLibraryTree.page(
                json.parseToJsonElement("""{"contents":{}}"""),
                LibrarySection.Albums
            ).items.isEmpty()
        )
        assertTrue(
            MusicLibraryTree.page(root("search-songs"), LibrarySection.Shows).items.isEmpty()
        )
    }

    @Test
    fun `each section is the address the web player uses`() {
        assertEquals("FEmusic_liked_videos", MusicLibraryTree.browseIdOf(LibrarySection.Liked))
        assertEquals(
            "FEmusic_liked_playlists",
            MusicLibraryTree.browseIdOf(LibrarySection.Playlists)
        )
        assertEquals("FEmusic_liked_albums", MusicLibraryTree.browseIdOf(LibrarySection.Albums))
        assertEquals(
            "FEmusic_library_corpus_track_artists",
            MusicLibraryTree.browseIdOf(LibrarySection.Artists)
        )
    }

    private fun grid(card: String): JsonElement = json.parseToJsonElement(
        """{"contents":{"gridRenderer":{"items":[{"musicTwoRowItemRenderer":$card}],
           "continuations":[{"nextContinuationData":{"continuation":"grid-2"}}]}}}"""
    )

    private fun shelf(row: String): JsonElement = json.parseToJsonElement(
        """{"contents":{"musicShelfRenderer":{"contents":[{"musicResponsiveListItemRenderer":$row}]}}}"""
    )

    private fun root(name: String): JsonElement =
        json.parseToJsonElement(javaClass.getResource("/youtube/$name.json")!!.readText())

    private companion object {
        const val LIBRARY_ARTIST_ROW = """{
            "flexColumns":[
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Galantis"}]}}},
                {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"13 songs"}]}}}],
            "navigationEndpoint":{"browseEndpoint":{
                "browseId":"MPLAUC4dW20H96zkAdeWVg62r6-A",
                "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{
                    "pageType":"MUSIC_PAGE_TYPE_LIBRARY_ARTIST"}}}}
        }"""

        const val ALBUM_CARD = """{
            "title":{"runs":[{"text":"Geogaddi","navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_geogaddi"}}}]},
            "subtitle":{"runs":[
                {"text":"Album"},{"text":" • "},
                {"text":"Boards of Canada","navigationEndpoint":{"browseEndpoint":{"browseId":"UCboards"}}},
                {"text":" • "},{"text":"2002"}]},
            "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://cover.test/geo","width":544}]}}},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"MPREb_geogaddi"}}
        }"""

        const val PLAYLIST_CARD = """{
            "title":{"runs":[{"text":"Late night","navigationEndpoint":{"browseEndpoint":{"browseId":"VLPLlate"}}}]},
            "subtitle":{"runs":[{"text":"Playlist"},{"text":" • "},{"text":"24 songs"}]},
            "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://cover.test/late","width":544}]}}},
            "navigationEndpoint":{"watchEndpoint":{"playlistId":"PLlate"}}
        }"""
    }
}

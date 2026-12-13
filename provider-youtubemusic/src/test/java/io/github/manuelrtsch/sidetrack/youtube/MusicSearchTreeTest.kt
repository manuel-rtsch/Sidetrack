package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.SearchScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the search walk against real answers.
 *
 * Every fixture under `src/test/resources/youtube` is a live response cut down to two rows per shelf
 * by `EndpointShapeIntegrationTest`, so these tests keep asserting the shape YouTube actually sends
 * without keeping 200 KB of the rest of it. What they cannot check is that YouTube still sends it;
 * the opt-in integration test is what says so.
 */
class MusicSearchTreeTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `reads a song row's title, artist, album and duration`() {
        val page = MusicSearchTree.page(root("search-songs"), SearchScope.Tracks)

        val track = (page.items.first() as YouTubeRow.Song).track
        assertEquals("Africa", track.title)
        assertEquals("QAo_Ycocl1E", track.videoId)
        assertEquals("Toto", track.artist)
        assertEquals("Toto IV", track.album)
        assertEquals("4:56", track.durationText)
        // The row's own links: without them the app could only show a name where it wants a page.
        assertEquals("UCewH1MBbYlEZMWx3ZUNywyg", track.artistBrowseId)
        assertEquals("MPREb_dL9I6V1S1Ta", track.albumBrowseId)
        assertNotNull(track.artUrl)
    }

    @Test
    fun `keeps every row of the shelf and its continuation token`() {
        val page = MusicSearchTree.page(root("search-songs"), SearchScope.Tracks)

        assertEquals(2, page.items.size)
        assertEquals("QytF-FjCIX4", (page.items[1] as YouTubeRow.Song).track.videoId)
        assertNotNull("a shelf with more rows must hand back its token", page.continuation)
    }

    @Test
    fun `the continuation page continues, and is not the first page`() {
        val first = MusicSearchTree.page(root("search-songs"), SearchScope.Tracks)
        val second = MusicSearchTree.page(root("search-songs-page2"), SearchScope.Tracks)

        assertTrue(first.items.isNotEmpty() && second.items.isNotEmpty())
        assertTrue(
            "the second page must not repeat the first",
            first.items.map { (it as YouTubeRow.Song).track.videoId }
                .intersect(second.items.map { (it as YouTubeRow.Song).track.videoId }.toSet())
                .isEmpty()
        )
    }

    @Test
    fun `reads an album row's page id, title, artist and year`() {
        val page = MusicSearchTree.page(root("search-albums"), SearchScope.Albums)

        val album = (page.items.first() as YouTubeRow.AlbumRow).album
        assertEquals("MPREb_EXDQDMlS89A", album.browseId)
        assertEquals("Toto Africa", album.title)
        assertEquals("Pedro Henrique Sax", album.artist)
        assertEquals("UCRWCThtKHt7MC_cgP61sQYg", album.artistBrowseId)
        assertEquals(2025, album.year)
        assertNotNull(album.artUrl)
    }

    @Test
    fun `reads an artist row's channel id and name`() {
        val page = MusicSearchTree.page(root("search-artists"), SearchScope.Artists)

        val artist = (page.items.first() as YouTubeRow.ArtistRow).artist
        assertEquals("UCewH1MBbYlEZMWx3ZUNywyg", artist.browseId)
        assertEquals("Toto", artist.name)
        assertNotNull(artist.artUrl)
    }

    @Test
    fun `reads a playlist row's page id, owner and owner link`() {
        val page = MusicSearchTree.page(root("search-playlists"), SearchScope.Playlists)

        val playlist = (page.items.first() as YouTubeRow.PlaylistRow).playlist
        assertEquals("VLPL8G3dOf_m8s4KWt1ULWx_-AJBUWyotwSa", playlist.browseId)
        assertEquals("DRUM toto africa", playlist.title)
        assertEquals("JL", playlist.owner)
        assertEquals("UCz44GDxb01FBQvmD7A2nHFA", playlist.ownerBrowseId)
    }

    @Test
    fun `a scope YouTube Music cannot answer yields nothing`() {
        assertTrue(MusicSearchTree.page(root("search-songs"), SearchScope.Shows).items.isEmpty())
    }

    @Test
    fun `an answer with no shelf is an empty page, not a crash`() {
        val page = MusicSearchTree.page(
            json.parseToJsonElement("""{"contents":{}}"""),
            SearchScope.Tracks
        )

        assertTrue(page.items.isEmpty())
        assertNull(page.continuation)
    }

    private fun root(name: String): JsonElement =
        json.parseToJsonElement(javaClass.getResource("/youtube/$name.json")!!.readText())
}

package io.github.manuelrtsch.sidetrack.youtube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the three pages a search row can open: an album, a playlist, an artist, and the queue a radio
 * station is made of.
 *
 * Same fixtures as [MusicSearchTreeTest] — live answers cut down to two rows per shelf — so the walk
 * is asserted against the shapes YouTube sends rather than the shape it was written for.
 */
class MusicBrowseTreeTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `an album page carries its header and its one row`() {
        val page = MusicBrowseTree.collectionPage(root("album"))

        val head = page.head!!
        assertEquals("Toto Africa", head.title)
        assertEquals("Single • 2025", head.subtitle)
        assertEquals("Pedro Henrique Sax", head.artist)
        assertEquals("UCRWCThtKHt7MC_cgP61sQYg", head.artistBrowseId)
        assertEquals(1, head.trackCount)
        // An album's banner totals its tracks the same way a playlist's does: `1 song • 4 minutes,
        // 50 seconds`.
        assertEquals("4 minutes, 50 seconds", head.durationText)
        assertNotNull(head.artUrl)

        val track = page.tracks.items.single()
        assertEquals("PN_GYgDvXpo", track.videoId)
        assertEquals("Toto Africa", track.title)
        // A row inside an album does not repeat the album; the header is where it comes from.
        assertEquals("Toto Africa", track.album)
        assertEquals("4:50", track.durationText)
    }

    @Test
    fun `a playlist page carries its rows and the token that continues them`() {
        val page = MusicBrowseTree.collectionPage(root("playlist"))

        assertEquals("DRUM toto africa", page.head!!.title)
        assertEquals(17, page.head!!.trackCount)
        // The banner's own line: `17 tracks • 1 hour, 44 minutes`.
        assertEquals("1 hour, 44 minutes", page.head!!.durationText)
        assertEquals(
            listOf("pJ8Cn1z4fes", "UQn-7GCh2r0"),
            page.tracks.items.map(YouTubeTrack::videoId)
        )
        assertEquals(listOf("5:04", "11:30"), page.tracks.items.map(YouTubeTrack::durationText))
        // The continuation lives on the section list, not on the shelf itself.
        assertNotNull(page.tracks.continuation)
    }

    @Test
    fun `a playlist row's artist is the byline it prints`() {
        val page = MusicBrowseTree.collectionPage(root("playlist"))

        assertEquals("Mike Barnes Drums", page.tracks.items.first().artist)
    }

    @Test
    fun `an artist page carries the header, the top songs and the albums`() {
        val page = MusicBrowseTree.artistPage(root("artist"), "UCewH1MBbYlEZMWx3ZUNywyg")!!

        assertEquals("Toto", page.artist.name)
        assertEquals("UCewH1MBbYlEZMWx3ZUNywyg", page.artist.browseId)
        assertNotNull(page.artist.artUrl)
        assertEquals(listOf("Africa", "Hold the Line"), page.topTracks.map(YouTubeTrack::title))
        assertEquals(
            listOf("QAo_Ycocl1E", "ZP69PLBqFUo"),
            page.topTracks.map(YouTubeTrack::videoId)
        )
        assertEquals(
            listOf("Out On The Run", "Helter Skelter"),
            page.albums.map(YouTubeAlbum::title)
        )
        assertEquals(
            listOf("MPREb_d3AzBbZ4qVR", "MPREb_DDrvS9fKygv"),
            page.albums.map(YouTubeAlbum::browseId)
        )
        assertEquals(listOf(2024, 2022), page.albums.map(YouTubeAlbum::year))
        // The shortlist's heading is the only place the whole catalogue is addressed.
        assertEquals("VLOLAK5uy_nOXf9c2H6WX3CXnsmK0oddGvxuyZvoGTk", page.songsPlaylistId)
    }

    @Test
    fun `an artist page names the station its radio button starts`() {
        val page = MusicBrowseTree.artistPage(root("artist"), "UCewH1MBbYlEZMWx3ZUNywyg")!!

        val radio = page.radio!!
        assertEquals("RDEMBPIgsLRmgoFX57sM3d9NCw", radio.playlistId)
        assertEquals("9syMmgQQTW0", radio.videoId)
        assertEquals("wAEB", radio.params)
    }

    @Test
    fun `an artist page with no header is not a page`() {
        assertNull(
            MusicBrowseTree.artistPage(json.parseToJsonElement("""{"contents":{}}"""), "UCnone")
        )
    }

    @Test
    fun `an artist page whose shortlist links nowhere has no catalogue`() {
        val page = MusicBrowseTree.artistPage(
            json.parseToJsonElement(
                """{"contents":{"musicImmersiveHeaderRenderer":{"title":{"runs":[{"text":"Toto"}]}}}}"""
            ),
            "UCewH1MBbYlEZMWx3ZUNywyg"
        )!!

        assertEquals("Toto", page.artist.name)
        assertNull(page.songsPlaylistId)
        assertTrue(page.topTracks.isEmpty())
    }

    @Test
    fun `a radio queue keeps the video ids, bylines and durations it prints`() {
        val page = MusicBrowseTree.radioPage(root("radio"))

        assertEquals(listOf("QAo_Ycocl1E", "s-ho49Do8yg"), page.items.map(YouTubeTrack::videoId))
        assertEquals("Africa", page.items.first().title)
        assertEquals("Toto", page.items.first().artist)
        assertEquals("4:56", page.items.first().durationText)
        assertNotNull(page.items.first().artUrl)
        assertNotNull(page.continuation)
    }

    @Test
    fun `a collection page with nothing in it is empty rather than broken`() {
        val page = MusicBrowseTree.collectionPage(json.parseToJsonElement("""{"contents":{}}"""))

        assertNull(page.head)
        assertTrue(page.tracks.items.isEmpty())
        assertNull(page.tracks.continuation)
    }

    private fun root(name: String): JsonElement =
        json.parseToJsonElement(javaClass.getResource("/youtube/$name.json")!!.readText())
}

package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.LibrarySection
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The YouTube Music catalog against a faked API: what a search row becomes, what the catalog
 * refuses to claim, and how a request failure reaches the UI.
 *
 * Everything here is the part that would otherwise only be observable on a phone with a network.
 */
class YouTubeMusicCatalogTest {

    private val api = FakeMusicApi()
    private val catalog = YouTubeMusicCatalog { api }

    private val row = YouTubeTrack(
        videoId = "dQw4w9WgXcQ",
        title = "ROYGBIV",
        artist = "Boards of Canada",
        album = "Music Has the Right to Children",
        durationText = "4:06",
        artUrl = "https://lh3.googleusercontent.com/cover"
    )

    @Test fun `advertises search but no library`() {
        val caps = catalog.capabilities
        assertEquals(setOf(SearchScope.Tracks), caps.searchScopes)
        assertTrue(caps.librarySections.isEmpty())
        // Nothing that needs an account or a page the walk cannot fill.
        assertFalse(caps.supportsRadio)
        assertFalse(caps.supportsPodcasts)
        assertFalse(caps.supportsFollowArtist)
        assertFalse(caps.supportsPlaylistEdit)
        assertFalse(caps.supportsProgressReporting)
        assertFalse(caps.supportsScrobbling)
    }

    @Test fun `maps a search row onto a track`() = runTest {
        api.rows = listOf(row)

        val results = catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 20)

        assertEquals(1, results.tracks.size)
        val track = results.tracks.single()
        assertEquals("dQw4w9WgXcQ", track.id)
        assertEquals("ROYGBIV", track.title)
        assertEquals("Boards of Canada", track.artist)
        assertEquals("Boards of Canada", track.artistId)
        assertEquals("", track.albumId)
        assertEquals(246_000L, track.durationMs)
        assertEquals("https://lh3.googleusercontent.com/cover", track.artUrl)
        assertEquals(ServiceId.YouTubeMusic, track.service)
        assertEquals(MediaKey(ServiceId.YouTubeMusic, MediaType.Track, "dQw4w9WgXcQ"), track.key)
        assertTrue(track.playable)
    }

    @Test fun `asks for at least one search page so a short limit still fills a screen`() = runTest {
        api.rows = listOf(row)

        catalog.search("roygbiv", setOf(SearchScope.Tracks), offset = 0, limit = 1)

        assertEquals(20, api.lastLimit)
    }

    @Test fun `answers nothing for a scope it cannot fill`() = runTest {
        api.rows = listOf(row)

        assertTrue(catalog.search("roygbiv", setOf(SearchScope.Albums), 0, 20).tracks.isEmpty())
        assertTrue(catalog.search("roygbiv", setOf(SearchScope.Tracks, SearchScope.Artists), offset = 20, limit = 20).tracks.isEmpty())
        assertTrue(catalog.search("   ", setOf(SearchScope.Tracks), 0, 20).tracks.isEmpty())
        assertEquals(0, api.searches)
    }

    @Test fun `resolves a video id to a playable source`() = runTest {
        api.stream = stream("https://rr8---sn.googlevideo.com/videoplayback?expire=1")

        val source = catalog.resolvePlaybackSource(track())

        assertEquals("https://rr8---sn.googlevideo.com/videoplayback?expire=1", source.uri)
        assertEquals("dQw4w9WgXcQ", api.resolved)
    }

    @Test fun `a stream with no url is refused instead of handed to the player`() = runTest {
        api.stream = stream(null, note = "SABR-only: needs a DataSource over SabrAudioStream")

        val failure = serviceFailure { catalog.resolvePlaybackSource(track()) }

        assertEquals(ServiceFailure.TrackUnavailable, failure.failure)
        assertEquals("SABR-only: needs a DataSource over SabrAudioStream", failure.message)
    }

    @Test fun `a request failure becomes a network failure`() = runTest {
        api.failure = java.io.IOException("connection reset")

        val search = serviceFailure { catalog.search("roygbiv", setOf(SearchScope.Tracks), 0, 20) }
        assertEquals(ServiceFailure.Network, search.failure)
        assertEquals("Couldn't search YouTube Music", search.message)
    }

    @Test fun `a signed-out session says so rather than pretending the service is empty`() = runTest {
        val signedOut = YouTubeMusicCatalog { null }

        val search = serviceFailure { signedOut.search("roygbiv", setOf(SearchScope.Tracks), 0, 20) }
        assertEquals(ServiceFailure.NotConnected, search.failure)

        // The library answers neutrally: there is no section to page, signed in or not.
        assertTrue(signedOut.library(LibrarySection.Liked, 0, 20).items.isEmpty())
        assertNull(signedOut.collection(MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "MPREb"), 0, 20))
    }

    @Test fun `a row without a duration cannot claim one`() = runTest {
        assertEquals(3_723_000L, durationOf("1:02:03"))
        assertEquals(246_000L, durationOf("4:06"))
        assertEquals(0L, durationOf(null))
        assertEquals(0L, durationOf("live"))
    }

    private fun track() = Track(
        id = "dQw4w9WgXcQ",
        title = "ROYGBIV",
        artist = "Boards of Canada",
        artistId = "Boards of Canada",
        albumId = "",
        artRes = 0,
        durationMs = 246_000L,
        service = ServiceId.YouTubeMusic
    )

    private fun stream(url: String?, note: String = "") = YouTubeStream(
        videoId = "dQw4w9WgXcQ",
        source = url?.let { PlaybackSource(id = "dQw4w9WgXcQ", uri = it) },
        transport = if (url == null) "none" else "direct",
        mimeType = "audio/webm",
        codecs = "opus",
        bitrate = 146_000,
        clientName = "VISIONOS",
        expiresInSeconds = 21_600,
        note = note
    )

    /** The failure the UI would map to copy, or a failed assertion when nothing was thrown. */
    private suspend fun serviceFailure(block: suspend () -> Unit): ServiceException {
        try {
            block()
        } catch (e: ServiceException) {
            return e
        }
        throw AssertionError("expected a ServiceException")
    }

    /** The duration mapping is the catalog's own, so it is checked through the public read. */
    private suspend fun durationOf(text: String?): Long {
        api.rows = listOf(row.copy(durationText = text))
        return catalog.search("roygbiv", setOf(SearchScope.Tracks), 0, 20).tracks.single().durationMs
    }
}

/** A [MusicApi] that answers with whatever the test set, and counts what it was asked. */
internal class FakeMusicApi : MusicApi {
    var rows: List<YouTubeTrack> = emptyList()
    var stream: YouTubeStream? = null
    var failure: Exception? = null
    var resolved: String? = null
    var searches: Int = 0
        private set
    var lastLimit: Int = 0
        private set
    var closed: Boolean = false
        private set

    override suspend fun search(query: String, limit: Int): List<YouTubeTrack> {
        searches++
        lastLimit = limit
        failure?.let { throw it }
        return rows
    }

    override suspend fun resolve(videoId: String): YouTubeStream {
        resolved = videoId
        failure?.let { throw it }
        return stream ?: YouTubeStream(videoId, null, "none", null, null, null, "none", null, "no playable stream")
    }

    override fun close() {
        closed = true
    }
}

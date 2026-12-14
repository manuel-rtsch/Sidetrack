package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.SearchScope
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Extraction: the quality a stream is asked for, what a refusal looks like, and error mapping. */
internal class YouTubeMusicCatalogPlaybackTest : YouTubeMusicCatalogTestBase() {
    @Test fun `an extraction asks for the quality the settings hold`() = runTest {
        var quality = AudioQuality.Normal
        val settingAware = YouTubeMusicCatalog(audioQuality = { quality }, api = { api })
        api.stream = stream("https://media")

        settingAware.resolvePlaybackSource(track())

        assertEquals(AudioQuality.Normal, api.resolvedQuality)
        quality = AudioQuality.VeryHigh
        settingAware.resolvePlaybackSource(track())
        assertEquals(AudioQuality.VeryHigh, api.resolvedQuality)
    }

    @Test fun `resolves a video id to a playable source`() = runTest {
        api.stream = stream("https://rr8---sn.googlevideo.com/videoplayback?expire=1")

        val source = catalog.resolvePlaybackSource(track())

        assertEquals("https://rr8---sn.googlevideo.com/videoplayback?expire=1", source.uri)
        assertEquals("dQw4w9WgXcQ", api.resolved)
    }

    @Test fun `a stream with no url is refused instead of handed to the player`() = runTest {
        api.stream = stream(null, note = SABR_REFUSAL)

        val failure = serviceFailure { catalog.resolvePlaybackSource(track()) }

        assertEquals(ServiceFailure.TrackUnavailable, failure.failure)
        assertEquals(SABR_REFUSAL, failure.message)
    }

    @Test fun `a request failure becomes a network failure`() = runTest {
        api.failure = java.io.IOException("connection reset")

        val search = serviceFailure { catalog.search("roygbiv", setOf(SearchScope.Tracks), 0, 20) }
        assertEquals(ServiceFailure.Network, search.failure)
        assertEquals("Couldn't search YouTube Music", search.message)

        val collection =
            serviceFailure {
                catalog.collection(MediaKey(ServiceId.YouTubeMusic, MediaType.Album, "x"), 0, 20)
            }
        assertEquals("Couldn't open this album", collection.message)
    }
}

package io.github.manuelrtsch.sidetrack.youtube

import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Opt-in live check: search YouTube Music anonymously and resolve one track to a stream.
 *
 * `./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration --info` runs it and
 * prints the report it builds. It never runs in the default gate, because it needs the network and
 * because YouTube's answer to the same query is not stable enough to assert on.
 */
class YouTubeMusicSpikeIntegrationTest {
    private val query = System.getenv("YOUTUBE_MUSIC_SPIKE_QUERY") ?: "boards of canada roygbiv"

    @Test
    fun `searches and resolves one track`() = runBlocking {
        YouTubeMusicSpike.create().use { spike ->
            val tracks = spike.search(query, limit = 5)
            println("[spike] query: $query")
            println("[spike] tracks: ${tracks.size}")
            tracks.forEach { track ->
                println("[spike]   ${track.videoId}  ${track.title} — ${track.artist} / ${track.album} ${track.durationText.orEmpty()}")
            }
            assertTrue("search returned no rows for '$query'", tracks.isNotEmpty())

            val stream = spike.resolve(tracks.first().videoId)
            println("[spike] stream: ${stream.transport} client=${stream.clientName} itag-mime=${stream.mimeType} codecs=${stream.codecs} bitrate=${stream.bitrate} expires=${stream.expiresInSeconds}s")
            if (stream.note.isNotBlank()) println("[spike] note: ${stream.note}")

            val source = stream.source
            assertNotNull("extraction produced no PlaybackSource: ${stream.note}", source)
            requireNotNull(source)
            println("[spike] uri host: ${URI(source.uri).host} headers=${source.headers.keys}")

            // A URL that Media3 cannot fetch is not a working adapter, so the media request is part
            // of the check rather than an assumption.
            val status = head(source.uri, source.headers)
            println("[spike] media HEAD: $status")
            assertTrue("media request answered $status", status in 200..299)
        }
    }

    private fun head(uri: String, headers: Map<String, String>): Int {
        val connection = (URI(uri).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 15_000
            readTimeout = 15_000
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        return try {
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}

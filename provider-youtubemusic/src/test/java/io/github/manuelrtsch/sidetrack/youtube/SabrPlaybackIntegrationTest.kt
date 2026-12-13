package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.AudioQuality
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in live check: a real SABR stream, served to the player as a loopback file.
 *
 * The proxy is the one part of this provider whose failure mode is a broken player rather than a
 * broken page, and the ordinary extraction answers a direct URL, so this asks for SABR on purpose
 * (`resolveWithSabr`). What it checks is what Media3 would: the whole body arrives and adds up to the
 * length the extraction promised, the first bytes are the container it says it is, and a range in
 * the middle of the track is answered — which is the backward seek, and therefore the one path that
 * restarts the stream.
 *
 *     ./gradlew :provider-youtubemusic:testDebugUnitTest -PsidetrackIntegration \
 *       --tests '*SabrPlaybackIntegrationTest*'
 */
class SabrPlaybackIntegrationTest {
    private val videoId = System.getenv("YOUTUBE_MUSIC_VIDEO") ?: "QAo_Ycocl1E"

    @Test
    fun `a SABR extraction is served as a file the player can fetch and seek`() = runBlocking {
        InnerTubeMusicApi.create().use { api ->
            val stream = api.resolveWithSabr(videoId, AudioQuality.High)
            println(
                "[sabr] $videoId: ${stream.transport} mime=${stream.mimeType} bitrate=${stream.bitrate} note=${stream.note}"
            )
            assumeTrue(
                "YouTube answered ${stream.transport}, so there is no SABR stream to check",
                stream.transport == "SABR (loopback)"
            )

            val source = stream.source
            assertNotNull("a SABR transport without a source is not playable", source)
            val uri = URI(source!!.uri)
            assertEquals("the proxy must be loopback", "127.0.0.1", uri.host)

            val whole = get(source.uri)
            println("[sabr] whole body: ${whole.body.size} bytes, status ${whole.status}")
            assertEquals(200, whole.status)
            assertTrue("the body is empty", whole.body.size > 1024)
            whole.header("Content-Length")?.let { promised ->
                assertEquals(
                    "the served body and the promised length disagree",
                    promised.toInt(),
                    whole.body.size
                )
            }
            // Media3 sniffs the container from these bytes; a wrong first segment would play as noise.
            println(
                "[sabr] first bytes: ${whole.body.take(4).joinToString(" ") {
                    "%02x".format(it)
                }}"
            )
            assertTrue(
                "not a WebM/Matroska container",
                whole.body.take(4) == listOf(0x1A, 0x45, 0xDF, 0xA3).map(Int::toByte)
            )

            // A seek back into the middle of the track: past the window, so the stream restarts.
            val middle = whole.body.size / 2
            val part = get(source.uri, range = "bytes=$middle-${middle + 65_535}")
            println("[sabr] range $middle+: ${part.body.size} bytes, status ${part.status}")
            assertEquals(206, part.status)
            assertTrue("the seek answered nothing", part.body.size > 0)
            // The bytes at an offset are the bytes that belong there: a restart that dropped the
            // wrong amount would answer the start of the track, which is also checked directly.
            assertTrue(
                "the seek did not answer the bytes at $middle",
                part.body.copyOfRange(0, 16).contentEquals(
                    whole.body.copyOfRange(
                        middle,
                        middle + 16
                    )
                )
            )
            assertTrue(
                "the seek answered the start of the track",
                !part.body.copyOfRange(0, 16).contentEquals(whole.body.copyOfRange(0, 16))
            )
        }
    }

    private class Answer(
        val status: Int,
        val headers: Map<String, List<String>>,
        val body: ByteArray
    ) {
        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()
    }

    private fun get(url: String, range: String? = null): Answer {
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 60_000
            range?.let { setRequestProperty("Range", it) }
        }
        return try {
            val status = connection.responseCode
            val headers = connection.headerFields.filterKeys {
                it != null
            }.mapKeys { it.key.lowercase() }
            val body = connection.inputStream.use { it.readBytes() }
            Answer(status, headers, body)
        } finally {
            connection.disconnect()
        }
    }
}

package io.github.manuelrtsch.sidetrack.youtube

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The half of SABR playback Media3 actually talks to: a localhost URL that behaves like a file.
 *
 * The two answers ExoPlayer needs are "the whole thing" and "these bytes", and a range it cannot
 * satisfy has to say so with 416 rather than with a body — that is the difference between a player
 * that reports a broken seek and one that reports nothing.
 */
class SabrProxyTest {
    private val bytes = ByteArray(1000) { (it % 251).toByte() }

    @Test
    fun `a whole request answers the whole stream`() = withProxy { proxy ->
        val answer = get(proxy.url)

        assertEquals(200, answer.status)
        assertEquals("bytes", answer.header("Accept-Ranges"))
        assertEquals("audio/webm", answer.header("Content-Type"))
        assertEquals("1000", answer.header("Content-Length"))
        assertArrayEquals(bytes, answer.body)
    }

    @Test
    fun `a range answers the bytes it names, and says which they are`() = withProxy { proxy ->
        val answer = get(proxy.url, range = "bytes=100-199")

        assertEquals(206, answer.status)
        assertEquals("bytes 100-199/1000", answer.header("Content-Range"))
        assertEquals("100", answer.header("Content-Length"))
        assertArrayEquals(bytes.copyOfRange(100, 200), answer.body)
    }

    @Test
    fun `an open-ended range runs to the end`() = withProxy { proxy ->
        val answer = get(proxy.url, range = "bytes=900-")

        assertEquals(206, answer.status)
        assertEquals("bytes 900-999/1000", answer.header("Content-Range"))
        assertArrayEquals(bytes.copyOfRange(900, 1000), answer.body)
    }

    @Test
    fun `two requests read the same play at different offsets`() = withProxy { proxy ->
        assertArrayEquals(bytes.copyOfRange(0, 100), get(proxy.url, range = "bytes=0-99").body)
        assertArrayEquals(bytes.copyOfRange(500, 600), get(proxy.url, range = "bytes=500-599").body)
        assertArrayEquals(bytes.copyOfRange(10, 20), get(proxy.url, range = "bytes=10-19").body)
    }

    @Test
    fun `a head answers the headers and no body`() = withProxy { proxy ->
        val answer = get(proxy.url, method = "HEAD")

        assertEquals(200, answer.status)
        assertEquals("1000", answer.header("Content-Length"))
        assertEquals(0, answer.body.size)
    }

    @Test
    fun `a token that is not this play is not found`() = withProxy { proxy ->
        val answer = get(proxy.url.replace(SabrProxy.PATH, SabrProxy.PATH + "0"))

        assertEquals(404, answer.status)
    }

    @Test
    fun `a range past the end is unsatisfiable, not empty`() = withProxy { proxy ->
        val answer = get(proxy.url, range = "bytes=2000-")

        assertEquals(416, answer.status)
        assertEquals("bytes */1000", answer.header("Content-Range"))
    }

    @Test
    fun `a method that is not a read is refused`() = withProxy { proxy ->
        assertEquals(405, get(proxy.url, method = "POST").status)
    }

    @Test
    fun `an unknown length answers the stream without promising ranges`() =
        withProxy(contentLength = null) { proxy ->
            val answer = get(proxy.url)

            assertEquals(200, answer.status)
            assertEquals("none", answer.header("Accept-Ranges"))
            assertNull(answer.header("Content-Length"))
            assertArrayEquals(bytes, answer.body)
        }

    private fun withProxy(contentLength: Long? = 1000, block: suspend (SabrProxy) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val open: suspend () -> Flow<ByteArray> = {
                flow { bytes.asList().chunked(64).forEach { emit(it.toByteArray()) } }
            }
            val proxy =
                SabrProxy(scope, SabrByteStream(scope, open = open), "audio/webm", contentLength)
            try {
                block(proxy)
            } finally {
                proxy.close()
                scope.cancel()
            }
        }

    private class Answer(
        val status: Int,
        val headers: Map<String, List<String>>,
        val body: ByteArray
    ) {
        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()
    }

    private fun get(url: String, range: String? = null, method: String = "GET"): Answer {
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5_000
            readTimeout = 10_000
            range?.let { setRequestProperty("Range", it) }
        }
        try {
            val status = connection.responseCode
            val headers = connection.headerFields.filterKeys { it != null }
                .mapKeys { it.key.lowercase() }
            val stream: InputStream? = if (status <
                400
            ) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.use { it.readBytes() } ?: ByteArray(0)
            return Answer(status, headers, body)
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `the url is loopback and carries a token`() = withProxy { proxy ->
        assertTrue(proxy.url, proxy.url.startsWith("http://127.0.0.1:"))
        assertTrue(proxy.url, proxy.url.substringAfter(SabrProxy.PATH).length >= 32)
    }
}

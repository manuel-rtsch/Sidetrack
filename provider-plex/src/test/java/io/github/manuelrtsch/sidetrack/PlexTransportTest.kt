package io.github.manuelrtsch.sidetrack

import com.sun.net.httpserver.HttpServer
import io.github.manuelrtsch.sidetrack.data.HttpPlexTransport
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What a Plex status reads as, over a real socket.
 *
 * The app's copy comes from the [ServiceFailure] rather than from the message, so each status is
 * asserted where it is read and not on the shared table alone: the same mapping serves the media
 * server and plex.tv, and only a request that really came back 401 proves this side reads it that
 * way. A status Plex has no opinion about stays [ServiceFailure.Unknown], which is the case that
 * keeps a new status from being read as something it is not.
 */
@RunWith(RobolectricTestRunner::class)
class PlexTransportTest {
    private val server = FakePlexServer()
    private val transport = HttpPlexTransport(mapOf("X-Plex-Token" to "token"))

    @After fun stop() = server.stop()

    @Test fun `every status the server answers maps to the failure the UI explains`() = runTest {
        val expected = listOf(
            401 to ServiceFailure.AuthenticationExpired,
            403 to ServiceFailure.AuthenticationExpired,
            404 to ServiceFailure.TrackUnavailable,
            418 to ServiceFailure.Unknown,
            429 to ServiceFailure.RateLimited,
            500 to ServiceFailure.Unavailable,
            503 to ServiceFailure.Unavailable
        )

        expected.forEach { (status, failure) ->
            server.status = status

            val error = runCatching { transport.get(server.url) }.exceptionOrNull()

            assertTrue("HTTP $status did not raise a ServiceException", error is ServiceException)
            assertEquals(
                "HTTP $status read as the wrong failure",
                failure,
                (error as ServiceException).failure
            )
            assertEquals("HTTP $status", "Plex returned HTTP $status", error.message)
        }
    }

    /** A write goes through the same mapping, and ratings, playlist edits and scrobbles are writes. */
    @Test fun `a refused write reads the same as a refused read`() = runTest {
        server.status = 401

        val error = runCatching { transport.send("PUT", server.url, "rating=80") }.exceptionOrNull()

        assertTrue("the write did not raise a ServiceException", error is ServiceException)
        assertEquals(ServiceFailure.AuthenticationExpired, (error as ServiceException).failure)
    }

    /** A Plex server on a loopback port that answers whatever status the test last set. */
    private class FakePlexServer {
        private val http = HttpServer.create(
            InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0),
            0
        )

        @Volatile
        var status = 200

        val url = "http://127.0.0.1:${http.address.port}/library/sections/1/all"

        init {
            http.createContext("/") { exchange ->
                val bytes = "[]".toByteArray()
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            http.start()
        }

        fun stop() = http.stop(0)
    }
}

package io.github.manuelrtsch.sidetrack

import com.sun.net.httpserver.HttpServer
import io.github.manuelrtsch.sidetrack.auth.HttpSpotifyTokenClient
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The token endpoint against a loopback server: the form each grant sends, and what every shape of
 * answer becomes. The messages are asserted verbatim because they reach the notice bar unchanged.
 */
@RunWith(RobolectricTestRunner::class)
class SpotifyTokenClientTest {
    private val server = FakeTokenServer()

    @After fun stop() = server.stop()

    private fun client() = HttpSpotifyTokenClient(server.tokenUrl)

    // --- requests ------------------------------------------------------------------------------

    @Test fun `the code exchange sends the five fields and maps the lifetime`() = runTest {
        server.body =
            """{"access_token":"tok","expires_in":3600,"refresh_token":"ref","scope":"streaming","token_type":"Bearer"}"""
        val before = System.currentTimeMillis()

        val credentials = client().exchange(
            "client",
            "code/with+chars",
            "verifier-=",
            "http://127.0.0.1:9/login"
        )

        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals(
            "grant_type=authorization_code" +
                "&code=code%2Fwith%2Bchars" +
                "&redirect_uri=http%3A%2F%2F127.0.0.1%3A9%2Flogin" +
                "&client_id=client" +
                "&code_verifier=verifier-%3D",
            request.form
        )
        assertEquals("application/x-www-form-urlencoded", request.contentType)
        assertEquals("application/json", request.accept)
        assertEquals("tok", credentials.accessToken)
        assertTrue(credentials.expiresAtMs >= before + 3_600_000L)
    }

    @Test fun `a refresh sends the three fields`() = runTest {
        server.body = """{"access_token":"tok","expires_in":3600,"refresh_token":"ref"}"""

        client().refresh("client", "old token")

        assertEquals(
            "grant_type=refresh_token&refresh_token=old+token&client_id=client",
            server.requests.single().form
        )
    }

    // --- response mapping ----------------------------------------------------------------------

    @Test fun `a rotated refresh token replaces the old one and an absent one keeps it`() = runTest {
        server.body = """{"access_token":"fresh","expires_in":3600,"refresh_token":"rotated"}"""
        assertEquals("rotated", client().refresh("client", "old").refreshToken)

        server.body = """{"access_token":"fresh","expires_in":3600}"""
        assertEquals("old", client().refresh("client", "old").refreshToken)
    }

    @Test fun `missing token type scope and refresh token take their defaults`() = runTest {
        server.body = """{"access_token":"tok","expires_in":60}"""

        val credentials = client().exchange(
            "client",
            "code",
            "verifier",
            "http://127.0.0.1:9/login"
        )

        assertEquals("Bearer", credentials.tokenType)
        assertEquals("", credentials.scope)
        assertEquals(null, credentials.refreshToken)
    }

    @Test fun `a missing or negative lifetime counts as already expired`() = runTest {
        server.body = """{"access_token":"tok"}"""
        val missing = client().refresh("client", "old")

        server.body = """{"access_token":"tok","expires_in":-90}"""
        val negative = client().refresh("client", "old")

        val now = System.currentTimeMillis()
        val window = 5_000L
        assertTrue(missing.expiresAtMs in (now - window)..(now + window))
        assertTrue(negative.expiresAtMs in (now - window)..(now + window))
    }

    // --- failures ------------------------------------------------------------------------------

    @Test fun `a refusal carries Spotify's error description`() = runTest {
        server.status = 400
        server.body = """{"error":"invalid_grant","error_description":"Refresh token revoked"}"""

        val failure = runCatching { client().refresh("client", "old") }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals("Refresh token revoked", failure?.message)
    }

    @Test fun `a refusal without a description names the status`() = runTest {
        server.status = 401
        server.body = """{"error":"invalid_client","error_description":""}"""

        val failure = runCatching { client().refresh("client", "old") }.exceptionOrNull()

        assertEquals("Spotify token request failed (HTTP 401)", failure?.message)
    }

    @Test fun `an html body is reported as unreadable with the status`() = runTest {
        server.status = 502
        server.body = "<html><body>Bad gateway</body></html>"

        val failure = runCatching { client().refresh("client", "old") }.exceptionOrNull()

        assertTrue(failure is IOException)
        assertEquals("Spotify returned an unreadable token response (HTTP 502)", failure?.message)
    }

    @Test fun `a response without an access token fails`() = runTest {
        server.body = """{"expires_in":3600,"scope":"streaming"}"""

        val failure = runCatching { client().refresh("client", "old") }.exceptionOrNull()

        assertEquals("Spotify did not return an access token", failure?.message)
    }

    /** One request as the server saw it, so the form is asserted exactly as it went out. */
    private class Recorded(
        val method: String,
        val form: String,
        val contentType: String?,
        val accept: String?
    )

    /** A token endpoint that answers with whatever the test last set. */
    private class FakeTokenServer {
        private val http = HttpServer.create(
            InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0),
            0
        )
        val requests: MutableList<Recorded> = Collections.synchronizedList(mutableListOf())

        @Volatile var status = 200

        @Volatile var body = "{}"

        val tokenUrl = "http://127.0.0.1:${http.address.port}/api/token"

        init {
            http.createContext("/api/token") { exchange ->
                requests += Recorded(
                    exchange.requestMethod,
                    exchange.requestBody.bufferedReader().use { it.readText() },
                    exchange.requestHeaders.getFirst("Content-Type"),
                    exchange.requestHeaders.getFirst("Accept")
                )
                val bytes = body.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            http.start()
        }

        fun stop() = http.stop(0)
    }
}

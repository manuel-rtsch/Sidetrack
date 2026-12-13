package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.auth.EncryptedJsonCredentialStore
import io.github.manuelrtsch.sidetrack.auth.SpotifyAuth
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentialStore
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentials
import io.github.manuelrtsch.sidetrack.auth.SpotifyPkce
import io.github.manuelrtsch.sidetrack.auth.SpotifyTokenClient
import java.io.IOException
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The refresh policy and the browser round trip. The sign-in tests drive a real loopback listener:
 * the fake browser reads the URL the app would have opened, parses its own redirect URI out of it and
 * requests it, which is exactly what the system browser does — the only part left out is the consent
 * page. No sleeps: the test joins the request it started.
 */
class SpotifyAuthTest {
    private val now = 1_700_000_000_000L

    // --- the token ---------------------------------------------------------------------------

    @Test fun `a valid token is returned without a refresh`() = runTest {
        val store = FakeStore(credentials(expiresAtMs = now + 600_000L))
        val tokens = FakeTokens()
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        assertEquals("access", auth.accessToken())
        assertEquals(0, tokens.refreshes)
        assertEquals(0, store.saves)
    }

    @Test fun `a token inside the refresh window is refreshed stored and returned`() = runTest {
        val store = FakeStore(credentials(expiresAtMs = now + 30_000L))
        val tokens = FakeTokens(next = SpotifyCredentials("fresh", "rotated", now + 3_600_000L, ""))
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        assertEquals("fresh", auth.accessToken())
        assertEquals(1, tokens.refreshes)
        assertEquals("rotated", store.credentials?.refreshToken)
        // A refresh answer need not repeat the scopes; the granted ones are kept as they were.
        assertEquals("streaming", store.credentials?.scope)
        assertEquals(1, store.saves)
    }

    @Test fun `a failed refresh returns null and leaves the store untouched`() = runTest {
        val store = FakeStore(credentials(expiresAtMs = now - 1L))
        val tokens = FakeTokens(fail = true)
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        assertNull(auth.accessToken())
        assertEquals("access", store.credentials?.accessToken)
        assertEquals(0, store.saves)
    }

    @Test fun `a store that rejects the refreshed session still yields the new token`() = runTest {
        val store = FakeStore(credentials(expiresAtMs = now - 1L))
        store.failSave = CredentialPersistenceException("cannot persist")
        val tokens =
            FakeTokens(next = SpotifyCredentials("fresh", "rotated", now + 3_600_000L, "streaming"))
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        assertEquals("fresh", auth.accessToken())
    }

    @Test fun `an unreadable store means no token and no credentials`() = runTest {
        val store = FakeStore(credentials()).apply { failRead = true }
        val tokens = FakeTokens()
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        assertNull(auth.accessToken())
        assertFalse(auth.hasCredentials())
        assertEquals(0, tokens.refreshes)
    }

    @Test fun `stored credentials count as signed in`() {
        assertTrue(
            SpotifyAuth(FakeStore(credentials()), FakeTokens(), nowMs = {
                now
            }).hasCredentials()
        )
        assertFalse(SpotifyAuth(FakeStore(), FakeTokens(), nowMs = { now }).hasCredentials())
    }

    // --- sign in -----------------------------------------------------------------------------

    @Test fun `sign-in stores the exchanged session and serves the landing page`() = runTest {
        val store = FakeStore()
        val tokens =
            FakeTokens(next = SpotifyCredentials("fresh", "refresh", now + 3_600_000L, "streaming"))
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        val outcome = signIn(auth)
        val credentials = outcome.credentials ?: error("sign-in failed: ${outcome.failure}")

        assertEquals("fresh", credentials.accessToken)
        assertSame(credentials, store.credentials)
        assertEquals(1, store.saves)
        // The code came off the listener and the verifier that arrives with it is the one behind the
        // challenge the browser was given.
        assertEquals("the-code", tokens.lastCode)
        assertEquals(
            "the redirect the browser is told to return to",
            tokens.lastRedirect,
            outcome.redirect
        )
        assertEquals(SpotifyPkce.challenge(tokens.lastVerifier), outcome.challenge)
        assertNull(outcome.failure)

        val page = outcome.page
        assertTrue(page.startsWith("HTTP/1.1 200 OK\r\n"))
        assertEquals(1, page.occurrences("HTTP/1.1 200 OK"))
        assertEquals(1, page.occurrences("<!doctype html>"))
        assertEquals(1, page.occurrences("</html>"))
        assertTrue(page.contains("Content-Type: text/html; charset=utf-8"))
        assertTrue(page.contains("Welcome to Sidetrack"))
        assertTrue(page.contains("<title>Welcome to Sidetrack · Sidetrack</title>"))
        assertTrue(page.contains("sidetrack://auth"))
        assertTrue(page.contains("Signed in successfully.<br>You can now close this page."))
    }

    @Test fun `a probe is answered and the listener keeps waiting for the code`() = runTest {
        val store = FakeStore()
        val tokens =
            FakeTokens(next = SpotifyCredentials("fresh", "refresh", now + 3_600_000L, "streaming"))
        val auth = SpotifyAuth(store, tokens, nowMs = { now })
        val pages = mutableListOf<String>()
        var browser: Job? = null

        val credentials = auth.signIn { url ->
            browser = launch(Dispatchers.IO) {
                val redirect = URI(redirectOf(url))
                pages += fetch("http://${redirect.host}:${redirect.port}/favicon.ico")
                pages += fetch(redirectOf(url) + "?code=the-code&state=" + parameter(url, "state"))
            }
        }
        browser?.join()

        assertEquals(2, pages.size)
        assertTrue(pages[0].contains("Waiting for Spotify…"))
        assertTrue(pages[0].contains("Complete sign-in in the browser."))
        assertTrue(pages[1].contains("Welcome to Sidetrack"))
        assertEquals("fresh", credentials.accessToken)
        assertEquals(1, tokens.exchanges)
    }

    @Test fun `a cancelled sign-in keeps its cancellation and frees the listener`() = runTest {
        val auth = SpotifyAuth(FakeStore(), FakeTokens())
        val opened = CompletableDeferred<String>()
        var failure: Throwable? = null
        val job = launch(Dispatchers.IO) {
            try {
                auth.signIn { url -> opened.complete(url) }
            } catch (e: Throwable) {
                failure = e
                throw e
            }
        }
        val port = URI(redirectOf(opened.await())).port
        // A connection the listener has taken but the browser never finishes: the socket the
        // cancellation has to reach, not just the listener.
        val probe = connect(port)
        try {
            job.cancelAndJoin()

            assertTrue(job.isCancelled)
            assertTrue("was $failure", failure is CancellationException)
            val stillListening = runCatching {
                Socket("127.0.0.1", port).use { true }
            }.getOrDefault(false)
            assertFalse("the listener outlived the cancelled sign-in", stillListening)
        } finally {
            probe.close()
        }
    }

    @Test fun `a sign-in nobody answers times out with the documented message`() = runTest {
        // The timeout is a constructor seam so the test waits milliseconds, not five minutes.
        val auth = SpotifyAuth(FakeStore(), FakeTokens(), callbackTimeoutMs = 200)

        val failure = runCatching { auth.signIn { } }.exceptionOrNull()

        assertTrue("was $failure", failure is IOException)
        assertEquals("Sign-in timed out — please try again", failure?.message)
    }

    @Test fun `a refused sign-in surfaces the reason and exchanges nothing`() = runTest {
        val store = FakeStore()
        val tokens = FakeTokens()
        val auth = SpotifyAuth(store, tokens, nowMs = { now })

        val outcome =
            signIn(auth) { redirect, state -> "$redirect?error=access_denied&state=$state" }

        assertEquals("Sign-in was cancelled", outcome.failure?.message)
        assertEquals(0, tokens.exchanges)
        assertEquals(0, store.saves)
        assertTrue(outcome.page.contains("Sign-in did not finish"))
        assertTrue(outcome.page.contains("Return to Sidetrack and try again."))
    }

    @Test fun `a callback for another state fails and never exchanges a code`() = runTest {
        val tokens = FakeTokens()
        val auth = SpotifyAuth(FakeStore(), tokens, nowMs = { now })

        val outcome = signIn(auth) { redirect, _ -> "$redirect?code=injected&state=not-the-state" }

        assertEquals("Sign-in could not be verified — please try again", outcome.failure?.message)
        assertEquals(0, tokens.exchanges)
    }

    @Test fun `a store that fails to save surfaces a persistence problem`() = runTest {
        val store = FakeStore()
        store.failSave = IllegalStateException("keystore unavailable")
        val auth = SpotifyAuth(
            store,
            FakeTokens(
                next = SpotifyCredentials("fresh", "refresh", now + 3_600_000L, "streaming")
            ),
            nowMs = { now }
        )

        val failure = signIn(auth).failure

        assertTrue("was $failure", failure is CredentialPersistenceException)
        assertEquals(EncryptedJsonCredentialStore.SAVE_FAILED, failure?.message)
    }

    @Test fun `a store's own persistence failure is passed through unchanged`() = runTest {
        val store = FakeStore()
        store.failSave = CredentialPersistenceException("cannot persist")
        val auth = SpotifyAuth(
            store,
            FakeTokens(
                next = SpotifyCredentials("fresh", "refresh", now + 3_600_000L, "streaming")
            ),
            nowMs = { now }
        )

        assertEquals("cannot persist", signIn(auth).failure?.message)
    }

    @Test fun `clear forgets the session`() {
        val store = FakeStore(credentials())
        val auth = SpotifyAuth(store, FakeTokens(), nowMs = { now })

        auth.clear()

        assertNull(store.credentials)
        assertTrue(store.cleared)
        assertFalse(auth.hasCredentials())
    }

    // --- helpers -----------------------------------------------------------------------------

    /** What one sign-in produced: the session or the failure, and the page the browser was served. */
    private class Outcome(
        val credentials: SpotifyCredentials?,
        val failure: Throwable?,
        val page: String,
        val redirect: String,
        val challenge: String
    )

    /**
     * Runs a sign-in where the fake browser makes the one request [request] builds from the redirect
     * URI and the state the app published, then joins that request so nothing races the assertions.
     */
    private suspend fun TestScope.signIn(
        auth: SpotifyAuth,
        request: (redirect: String, state: String) -> String = { redirect, state ->
            "$redirect?code=the-code&state=$state"
        }
    ): Outcome {
        var page = ""
        var url = ""
        var browser: Job? = null
        val result = runCatching {
            auth.signIn { authorize ->
                url = authorize
                browser = launch(Dispatchers.IO) {
                    page = fetch(request(redirectOf(authorize), parameter(authorize, "state")))
                }
            }
        }
        browser?.join()
        return Outcome(
            credentials = result.getOrNull(),
            failure = result.exceptionOrNull(),
            page = page,
            redirect = parameter(url, "redirect_uri"),
            challenge = parameter(url, "code_challenge")
        )
    }

    /** Connects to the listener, retrying only because a freshly bound port takes a moment to show. */
    private suspend fun connect(port: Int): Socket = withContext(Dispatchers.IO) {
        var last: IOException? = null
        repeat(250) {
            try {
                return@withContext Socket("127.0.0.1", port)
            } catch (e: IOException) {
                last = e
            }
            // Real time: Dispatchers.IO has a real scheduler, unlike the test dispatcher.
            delay(20)
        }
        throw last ?: IOException("no listener on port $port")
    }

    /** One `GET` over a plain socket, read to the end: the browser's half of the round trip. */
    private fun fetch(url: String): String {
        val uri = URI(url)
        Socket(uri.host, uri.port).use { socket ->
            val target = uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
            val request = "GET $target HTTP/1.1\r\nHost: ${uri.host}\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().apply {
                write(request.toByteArray())
                flush()
            }
            return socket.getInputStream().readBytes().toString(Charsets.UTF_8)
        }
    }

    private fun redirectOf(authorizeUrl: String): String = parameter(authorizeUrl, "redirect_uri")

    /** One decoded value of the authorize URL's query. */
    private fun parameter(url: String, name: String): String {
        val query = url.substringAfter('?').substringBefore('#')
        return query.split('&')
            .map { it.split('=', limit = 2) }
            .firstOrNull { it.size == 2 && it[0] == name }
            ?.let { URLDecoder.decode(it[1], "UTF-8") }
            .orEmpty()
    }

    private fun String.occurrences(needle: String): Int = split(needle).size - 1

    private fun credentials(
        expiresAtMs: Long = now + 600_000L,
        refreshToken: String? = "refresh"
    ): SpotifyCredentials = SpotifyCredentials("access", refreshToken, expiresAtMs, "streaming")

    private class FakeStore(
        var credentials: SpotifyCredentials? = null,
        var failRead: Boolean = false,
        var failSave: Throwable? = null
    ) : SpotifyCredentialStore {
        var saves = 0
        var cleared = false

        override fun read(): SpotifyCredentials? {
            if (failRead) throw IllegalStateException("keystore unavailable")
            return credentials
        }

        override fun save(credentials: SpotifyCredentials) {
            saves++
            failSave?.let { throw it }
            this.credentials = credentials
        }

        override fun clear() {
            cleared = true
            credentials = null
        }
    }

    private class FakeTokens(var next: SpotifyCredentials? = null, var fail: Boolean = false) :
        SpotifyTokenClient {
        var refreshes = 0
        var exchanges = 0
        var lastCode = ""
        var lastVerifier = ""
        var lastRedirect = ""

        override suspend fun exchange(
            clientId: String,
            code: String,
            verifier: String,
            redirectUri: String
        ): SpotifyCredentials {
            exchanges++
            lastCode = code
            lastVerifier = verifier
            lastRedirect = redirectUri
            return next ?: error("no exchange response")
        }

        override suspend fun refresh(clientId: String, refreshToken: String): SpotifyCredentials {
            refreshes++
            if (fail) throw IOException("Spotify refused the refresh")
            return next ?: error("no refresh response")
        }
    }
}

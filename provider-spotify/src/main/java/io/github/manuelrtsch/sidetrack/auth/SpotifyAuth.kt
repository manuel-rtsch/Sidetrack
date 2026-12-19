package io.github.manuelrtsch.sidetrack.auth

import io.github.manuelrtsch.sidetrack.auth.EncryptedJsonCredentialStore.Companion.SAVE_FAILED
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The desktop client librespot presents at `login5`; a session must carry the same client as its playback. */
internal const val SPOTIFY_CLIENT_ID = "65b708073fc0480ea92a077233ca87bd"

/**
 * What the sign-in asks Spotify to grant, in one space-separated list: remote playback control and
 * streaming for librespot, playlist and library editing for the catalog, plus the profile and
 * history reads the UI shows. Spotify grants them one by one on its consent page.
 */
internal val SPOTIFY_SCOPES: String = listOf(
    "app-remote-control",
    "playlist-modify",
    "playlist-modify-private",
    "playlist-modify-public",
    "playlist-read",
    "playlist-read-collaborative",
    "playlist-read-private",
    "streaming",
    "ugc-image-upload",
    "user-follow-modify",
    "user-follow-read",
    "user-library-modify",
    "user-library-read",
    "user-modify",
    "user-modify-playback-state",
    "user-modify-private",
    "user-personalized",
    "user-read-birthdate",
    "user-read-currently-playing",
    "user-read-email",
    "user-read-play-history",
    "user-read-playback-position",
    "user-read-playback-state",
    "user-read-private",
    "user-top-read"
).joinToString(" ")

/** How long a sign-in waits for the browser before it gives the listener back. */
private const val CALLBACK_TIMEOUT_MS = 5 * 60_000

/** Looping back to the device, never to `localhost`: the listener is bound to this exact address. */
private const val LOOPBACK_ADDRESS = "127.0.0.1"

private const val TIMEOUT_MESSAGE = "Sign-in timed out — please try again"

/**
 * The Spotify session: the browser round trip that creates one, the refresh that keeps it alive, and
 * the store it lives in.
 *
 * The flow is RFC 8252's native-app pattern — a loopback redirect and PKCE, no client secret and no
 * embedded browser: the app hands a URL to the system browser and waits on a socket for the code
 * that browser brings back. Nothing here touches the disk, the network or the clock until a method
 * is called, because the UI builds this while it composes.
 */
class SpotifyAuth(
    private val store: SpotifyCredentialStore,
    private val tokens: SpotifyTokenClient = HttpSpotifyTokenClient(),
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** The app's URL scheme, so the landing page can offer a link back into the app. */
    private val authScheme: String = "sidetrack",
    /**
     * How long the listener waits for the browser. It is a parameter only so a test can wait
     * milliseconds instead of minutes; every caller keeps [CALLBACK_TIMEOUT_MS].
     */
    private val callbackTimeoutMs: Int = CALLBACK_TIMEOUT_MS
) {
    /**
     * One refresh at a time: several callers ask for a token in the same moment (the catalog, the
     * gateway, the now-playing bar), and without this each would spend the same refresh token and
     * all but one could be refused as reused.
     */
    private val refreshLock = Mutex()

    /** True when there is a stored session. Called while the UI composes, so a broken store is false. */
    fun hasCredentials(): Boolean = runCatching { store.read() }.getOrNull() != null

    /**
     * Runs the whole sign-in: listens, opens the browser, reads the redirect, exchanges the code and
     * stores the session.
     *
     * @param openBrowser launches the given URL in the user's browser; the app owns that, because
     *   only it knows how to start an intent.
     * @throws IOException with a message meant for the notice bar when the sign-in does not finish.
     * @throws CredentialPersistenceException when the session was granted but could not be kept.
     */
    suspend fun signIn(openBrowser: suspend (String) -> Unit): SpotifyCredentials {
        val verifier = SpotifyPkce.verifier()
        val state = SpotifyPkce.state()
        // The listener is listening before the browser opens: the redirect URI carries the port the
        // OS picked, so the URL cannot exist before the socket does. A browser that answers the
        // redirect faster than the app can await it would otherwise connect to a closed port.
        val listener =
            withContext(Dispatchers.IO) { CallbackListener(callbackTimeoutMs, authScheme) }
        try {
            openBrowser(
                SpotifyPkce.authorizationUrl(
                    clientId = SPOTIFY_CLIENT_ID,
                    redirectUri = listener.redirectUri,
                    challenge = SpotifyPkce.challenge(verifier),
                    state = state,
                    scopes = SPOTIFY_SCOPES
                )
            )
            val code = awaitCode(listener, state)
            val credentials = tokens.exchange(
                SPOTIFY_CLIENT_ID,
                code,
                verifier,
                listener.redirectUri
            )
            persist(credentials)
            return credentials
        } finally {
            // Every exit path frees the port: success, a refusal, a timeout, a cancellation.
            listener.close()
        }
    }

    /**
     * A usable access token, or null when there is none to be had. A token inside the refresh window
     * is renewed here, so callers never have to think about expiry.
     */
    suspend fun accessToken(): String? = refreshLock.withLock {
        val stored = runCatching { store.read() }.getOrNull() ?: return@withLock null
        if (!stored.isExpired(nowMs())) return@withLock stored.accessToken
        val refreshToken = stored.refreshToken ?: return@withLock null
        val refreshed = try {
            tokens.refresh(SPOTIFY_CLIENT_ID, refreshToken)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Spotify refused the refresh (or the network was down): the store is left exactly as it
            // was, so the next call retries the same refresh token instead of losing it to a
            // half-written session.
            return@withLock null
        }
        // A refresh response need not repeat the granted scopes; keeping the stored ones spares the
        // next sign-in a consent screen it does not need.
        val merged = if (refreshed.scope.isEmpty()) {
            refreshed.copy(
                scope = stored.scope
            )
        } else {
            refreshed
        }
        // A session that cannot be persisted is still valid for this run: returning the token beats
        // failing playback because the keystore was busy.
        ignoreFailure { store.save(merged) }
        merged.accessToken
    }

    /** Forgets the session. Called from sign-out, where a throwing store must not block the exit. */
    fun clear() {
        ignoreFailure { store.clear() }
    }

    /**
     * Waits for the redirect on [listener].
     *
     * The blocking work happens on [Dispatchers.IO], and a cancellation has to end it: closing the
     * sockets underneath `accept()` is the only way out of a blocking call. That close is hooked to
     * the cancellation rather than to the coroutine's completion, because a job that is still
     * cancelling is waiting for this very body — a completion handler would run only afterwards,
     * which is never. Once the coroutine is no longer active the outcome is dropped, so the
     * `IOException` that the close produced never reaches the notice bar as a sign-in failure.
     */
    private suspend fun awaitCode(listener: CallbackListener, expectedState: String): String =
        withContext(Dispatchers.IO) {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { listener.close() }
                val outcome = runCatching { listener.awaitCode(expectedState) }
                if (!continuation.isActive) return@suspendCancellableCoroutine
                outcome.onSuccess { code -> continuation.resume(code) }
                outcome.onFailure { error -> continuation.resumeWithException(error) }
            }
        }

    /**
     * Stores the granted session, keeping the two failure meanings apart: the store's own
     * [CredentialPersistenceException] already carries the user-facing words, while anything else is
     * the same loss and gets [SAVE_FAILED].
     */
    private fun persist(credentials: SpotifyCredentials) {
        try {
            store.save(credentials)
        } catch (e: CredentialPersistenceException) {
            throw e
        } catch (e: Exception) {
            throw CredentialPersistenceException(SAVE_FAILED, e)
        }
    }
}

/**
 * The loopback listener for one sign-in round trip, and the page it serves the browser.
 *
 * The accepted socket is tracked as well as the listener, because closing only the listener leaves a
 * thread blocked reading a connection the browser already opened.
 */
private class CallbackListener(timeoutMs: Int, private val authScheme: String) : Closeable {
    private val server = ServerSocket().apply {
        // Bound only after the timeout is set: a socket that accepts before the timeout applies
        // would wait forever on the first request.
        soTimeout = timeoutMs
        bind(InetSocketAddress(InetAddress.getByName(LOOPBACK_ADDRESS), 0), 1)
    }

    /** The redirect the authorize URL carries; the port is the OS's choice, known only after bind. */
    val redirectUri: String =
        "http://$LOOPBACK_ADDRESS:${server.localPort}${SpotifyPkce.CALLBACK_PATH}"

    @Volatile
    private var live: Socket? = null

    /**
     * Accepts requests until one carries a code or a refusal.
     *
     * Anything else — the waiting page reloaded, a favicon probe, a malformed request line — is
     * answered and then waited past, because a browser asks for more than the redirect and the first
     * request is not necessarily the one that matters.
     */
    fun awaitCode(expectedState: String): String {
        try {
            while (true) {
                val socket = server.accept()
                live = socket
                try {
                    val callback = SpotifyPkce.parseCallback(readTarget(socket), expectedState)
                    respond(socket, callback)
                    when (callback) {
                        is SpotifyPkce.Callback.Code -> return callback.code
                        is SpotifyPkce.Callback.Failure -> throw IOException(callback.message)
                        SpotifyPkce.Callback.Ignored -> Unit
                    }
                } finally {
                    live = null
                    closeQuietly(socket)
                }
            }
        } catch (e: SocketTimeoutException) {
            // No browser arrived within the callback timeout: the user wandered off, and the port
            // has to be freed rather than held for the rest of the process's life.
            throw IOException(TIMEOUT_MESSAGE, e)
        }
    }

    override fun close() {
        closeQuietly(live)
        closeQuietly(server)
    }

    /**
     * The request target from `<method> <target> <version>`, or "" for anything that is not a
     * request line — an unparseable request is simply not the redirect.
     */
    private fun readTarget(socket: Socket): String {
        val line = try {
            socket.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine()
        } catch (e: SocketTimeoutException) {
            // A browser that connected and then said nothing: the callback timeout applies to it too.
            throw e
        } catch (e: IOException) {
            // A probe that hung up mid-request is not a sign-in failure.
            null
        }
        return line?.split(' ')?.getOrNull(1).orEmpty()
    }

    /** Exactly one response per request, one document per response. */
    private fun respond(socket: Socket, callback: SpotifyPkce.Callback) {
        val body = landingPage(callback, authScheme).toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Connection: close\r\n\r\n"
        // Serving the page is the last step of the sign-in's UX, not part of its success: a tab that
        // is already gone must not turn a granted session into a failure.
        ignoreFailure {
            socket.getOutputStream().apply {
                write(head.toByteArray(Charsets.US_ASCII))
                write(body)
                flush()
            }
        }
    }
}

/**
 * The page the browser is left on. It is the last thing the user sees before coming back to the app,
 * so it says what happened in the app's own voice: the dark surface, the status screens' record, one
 * obvious way back.
 */
private fun landingPage(callback: SpotifyPkce.Callback, authScheme: String): String {
    val (title, hint) = when (callback) {
        is SpotifyPkce.Callback.Code ->
            "Welcome to Sidetrack" to "Signed in successfully.<br>You can now close this page."

        is SpotifyPkce.Callback.Failure ->
            "Sign-in did not finish" to
                "Return to Sidetrack and try again."

        SpotifyPkce.Callback.Ignored -> "Waiting for Spotify…" to "Complete sign-in in the browser."
    }
    return """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="color-scheme" content="dark">
        <title>$title · Sidetrack</title>
        <style>
        :root{color-scheme:dark}
        *{box-sizing:border-box}
        html,body{height:100%}
        body{margin:0;display:grid;place-items:center;padding:24px;background:#0b0b0b;color:#fff;
        font:16px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif}
        main{width:100%;max-width:360px;padding:28px 24px 24px;text-align:center;background:#121212;
        border:1px solid #1f1f1f;border-radius:24px}
        svg{display:block;width:clamp(72px,18vh,104px);height:auto;margin:0 auto}
        h1{margin:16px 0 0;font-size:clamp(1.15rem,3.6vh,1.5rem);font-weight:600}
        p{margin:6px 0 0;color:#a3a3a3;font-size:clamp(.9rem,2.6vh,1rem)}
        a{display:block;min-height:48px;margin-top:20px;padding:12px 16px;border-radius:24px;
        background:#f5f5f5;color:#0b0b0b;font-weight:600;text-decoration:none;
        transition:background-color .15s ease}
        a:hover{background:#d6d6d6}
        a:focus-visible{outline:2px solid #f5f5f5;outline-offset:3px}
        @media (prefers-reduced-motion:reduce){a{transition:none}}
        </style>
        </head>
        <body>
        <main>
        <svg viewBox="0 0 96 96" role="img" aria-label="$title">
        <circle cx="48" cy="48" r="46" fill="#1b1b1b"/>
        <circle cx="48" cy="48" r="46" fill="none" stroke="#2a2a2a" stroke-width="1"/>
        <circle cx="48" cy="48" r="41" fill="none" stroke="#242424" stroke-width="1"/>
        <circle cx="48" cy="48" r="38" fill="none" stroke="#242424" stroke-width="1"/>
        <circle cx="48" cy="48" r="34" fill="none" stroke="#242424" stroke-width="1"/>
        <circle cx="48" cy="48" r="31" fill="none" stroke="#242424" stroke-width="1"/>
        <circle cx="48" cy="48" r="27" fill="none" stroke="#242424" stroke-width="1"/>
        <circle cx="48" cy="48" r="16" fill="#e8e8e8"/>
        <circle cx="48" cy="48" r="2.5" fill="#121212"/>
        <path d="M67.8 13.7A39.6 39.6 0 0 1 87 54.9" fill="none" stroke="#fff" stroke-opacity=".18"
        stroke-width="2" stroke-linecap="round"/>
        </svg>
        <h1>$title</h1>
        <p>$hint</p>
        <a href="$authScheme://auth">Open Sidetrack</a>
        </main>
        </body>
        </html>
    """.trimIndent()
}

/** Closes without caring: every close here is best-effort cleanup on the way out. */
private fun closeQuietly(closeable: Closeable?) {
    ignoreFailure { closeable?.close() }
}

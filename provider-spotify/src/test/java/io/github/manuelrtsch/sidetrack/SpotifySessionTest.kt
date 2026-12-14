package io.github.manuelrtsch.sidetrack

import android.content.Context
import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.auth.EncryptedSpotifyCredentialStore
import io.github.manuelrtsch.sidetrack.auth.SpotifyAuth
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentialStore
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentials
import io.github.manuelrtsch.sidetrack.auth.SpotifyTokenClient
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.SpotifyFailure
import io.github.manuelrtsch.sidetrack.data.SpotifyGatewayException
import io.github.manuelrtsch.sidetrack.data.SpotifySession
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import io.github.manuelrtsch.sidetrack.test.ServiceRuntimeContractTest
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The process-wide Spotify identity: who is signed in, what token the catalog gets, and the state
 * that outlives a session. [ServiceRuntimeContractTest] pins the account-scoped state every runtime
 * keeps — queue, history, resume point, settings, sign-out — so this file is the token session, the
 * sign-in refusal, Spotify's own settings profile and the file names existing installs keep.
 * Playback itself is covered by the controller and engine tests; here the native library is absent,
 * which is exactly the degraded path the app ships on non-Spotify builds.
 */
@RunWith(RobolectricTestRunner::class)
class SpotifySessionTest : ServiceRuntimeContractTest() {
    override val storeKey: String = "spotify"
    override val service: ServiceId = ServiceId.Spotify

    /**
     * The app without the native bridge: the catalogue cannot write, so the playlist edits are not
     * offered. That is the capability set this session actually publishes on such a build.
     */
    override val capabilities: ServiceCapabilities = ServiceCapabilities.All.copy(
        supportsPlaylistEdit = false,
        supportsPlaylistRename = false,
        supportsPlaylistDelete = false
    )

    override fun runtime(store: JsonStore): ServiceRuntime = SpotifySession(
        auth = SpotifyAuth(
            EncryptedSpotifyCredentialStore(context, "spotify-contract-test", store),
            FakeTokens(),
            nowMs = { NOW }
        ),
        context = context
    )

    override fun storedCredential(): JSONObject = JSONObject()
        .put("access_token", "access")
        .put("refresh_token", "refresh")
        .put("expires_at_ms", NOW + 600_000L)
        .put("scope", "streaming")
        .put("token_type", "Bearer")

    /**
     * Spotify's queue, history and resume files predate `StoreNames` and keep their unprefixed
     * names, so an install that upgrades does not lose what it had queued.
     */
    override fun stateFile(name: String): File = File(context.filesDir, "sidetracks-$name.bin")

    private lateinit var store: FakeStore
    private lateinit var tokens: FakeTokens

    @Before fun cleanState() {
        store = FakeStore()
        tokens = FakeTokens()
        listOf(
            "sidetracks-queue.bin",
            "sidetracks-history.bin",
            "sidetracks-resume.bin",
            "sidetracks-episode-progress.bin",
            "sidetracks-episode-meta.bin"
        ).forEach { File(context.filesDir, it).delete() }
        File(context.cacheDir, "artwork").deleteRecursively()
        File(context.cacheDir, "spotify-audio").deleteRecursively()
    }

    private fun session(
        now: Long = NOW,
        ctx: Context? = context,
        credentials: SpotifyCredentials? = null
    ): SpotifySession {
        store.credentials = credentials
        return SpotifySession(
            auth = SpotifyAuth(store, tokens, nowMs = { now }),
            context = ctx
        )
    }

    private fun credentials(expiresAtMs: Long = NOW + 600_000L, refreshToken: String? = "refresh") =
        SpotifyCredentials("access", refreshToken, expiresAtMs, "streaming")

    // --- identity and token --------------------------------------------------------------------

    @Test fun `a store that cannot be read starts signed out`() {
        // A keystore that lost its key still opens the app; it must offer sign-in, not crash.
        store.failRead = true

        assertFalse(session(ctx = null).signedIn.value)
    }

    @Test fun `a valid token is handed out without refreshing`() = runBlocking {
        val session = session(credentials = credentials())

        assertEquals("access", session.accessToken())
        assertEquals(0, tokens.refreshCalls)
    }

    @Test fun `an expiring token is refreshed and the rotated session stored`() = runBlocking {
        store.credentials = credentials(expiresAtMs = NOW + 1_000L)
        tokens.next = SpotifyCredentials("fresh", "rotated", NOW + 3_600_000L, "")
        val session = SpotifySession(auth = SpotifyAuth(store, tokens, nowMs = { NOW }))

        assertEquals("fresh", session.accessToken())
        assertEquals(1, tokens.refreshCalls)
        assertEquals("rotated", store.credentials?.refreshToken)
        // A refresh response without a scope keeps the one the original grant asked for.
        assertEquals("streaming", store.credentials?.scope)
    }

    @Test fun `an expired token without a refresh token yields null`() = runBlocking {
        val session =
            session(credentials = credentials(expiresAtMs = NOW - 1L, refreshToken = null))

        assertNull(session.accessToken())
        assertEquals(0, tokens.refreshCalls)
    }

    @Test fun `a failed refresh returns null and keeps the store untouched`() = runBlocking {
        store.credentials = credentials(expiresAtMs = NOW - 1L)
        tokens.fail = true
        val session = SpotifySession(auth = SpotifyAuth(store, tokens, nowMs = { NOW }))

        assertNull(session.accessToken())
        assertEquals("access", store.credentials?.accessToken)
    }

    @Test fun `a refresh the store rejects still yields the new token`() = runBlocking {
        store.credentials = credentials(expiresAtMs = NOW - 1L)
        store.failSave = true
        tokens.next = SpotifyCredentials("fresh", "rotated", NOW + 3_600_000L, "streaming")
        val session = SpotifySession(auth = SpotifyAuth(store, tokens, nowMs = { NOW }))

        assertEquals("fresh", session.accessToken())
    }

    // --- sign in and out -----------------------------------------------------------------------

    @Test fun `password sign-in is rejected before anything changes`() = runBlocking {
        val session = session()

        val error = runCatching {
            session.signIn(AuthInput.Password("http://server", "user", "secret"))
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertFalse(session.signedIn.value)
    }

    // --- settings ------------------------------------------------------------------------------

    @Test fun `the playback settings default to Spotify's normal profile`() {
        val settings = session().settings.value

        assertEquals(AudioQuality.High, settings.audioQuality)
        assertFalse(settings.normalization)
        assertTrue(settings.gapless)
        assertTrue(settings.autoplay)
    }

    @Test fun `setting the same value is a no-op`() {
        val session = session()
        val before = session.settings.value

        session.setAudioQuality(before.audioQuality)
        session.setNormalization(before.normalization)
        session.setGapless(before.gapless)
        session.setAutoplay(before.autoplay)

        assertEquals(before, session.settings.value)
    }

    // --- playback entry points -----------------------------------------------------------------

    @Test fun `without credentials playback fails as an expired session`() = runBlocking {
        val session = session(ctx = null)

        val play = runCatching { session.play(track("a").key, "spotify:track:a") }.exceptionOrNull()
            as SpotifyGatewayException
        assertEquals(SpotifyFailure.AuthenticationExpired, play.failure)

        val resume = runCatching { session.resume() }.exceptionOrNull() as SpotifyGatewayException
        assertEquals(SpotifyFailure.AuthenticationExpired, resume.failure)
    }

    private class FakeStore(
        var credentials: SpotifyCredentials? = null,
        var failRead: Boolean = false,
        var failSave: Boolean = false
    ) : SpotifyCredentialStore {
        override fun read(): SpotifyCredentials? {
            if (failRead) throw IllegalStateException("keystore unavailable")
            return credentials
        }

        override fun save(credentials: SpotifyCredentials) {
            if (failSave) throw CredentialPersistenceException("cannot persist")
            this.credentials = credentials
        }

        override fun clear() {
            credentials = null
        }
    }

    private class FakeTokens : SpotifyTokenClient {
        var next: SpotifyCredentials? = null
        var fail = false
        var refreshCalls = 0

        override suspend fun exchange(
            clientId: String,
            code: String,
            verifier: String,
            redirectUri: String
        ): SpotifyCredentials = error("not used")

        override suspend fun refresh(clientId: String, refreshToken: String): SpotifyCredentials {
            refreshCalls++
            if (fail) throw IllegalStateException("refresh rejected")
            return next ?: error("no refresh response")
        }
    }
}

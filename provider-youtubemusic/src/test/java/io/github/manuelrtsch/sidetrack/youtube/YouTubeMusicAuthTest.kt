package io.github.manuelrtsch.sidetrack.youtube

import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The two sessions this provider can hold: the anonymous marker, and the account the web sign-in
 * leaves behind. The store and the account check are faked because none of this should depend on a
 * keystore or a network.
 */
@RunWith(RobolectricTestRunner::class)
class YouTubeMusicAuthTest {

    private val store = FakeJsonStore()
    private val check = FakeAccountCheck()
    private val auth = YouTubeMusicAuth(store, check)

    private val cookie = "SID=abc; SAPISID=sapisid-secret; __Secure-3PAPISID=secure"

    @Test fun `a fresh install is signed out`() = runTest {
        assertFalse(auth.hasCredentials())
        assertNull(auth.restore())
        assertNull(auth.session())
    }

    @Test fun `using it without an account stores a marker and nothing else`() = runTest {
        val account = auth.signIn(AuthInput.Anonymous)

        assertEquals(YouTubeMusicServiceId, account.service)
        assertEquals("YouTube Music", account.displayName)
        assertEquals("anonymous", account.userId)
        assertTrue(auth.hasCredentials())
        assertFalse(auth.hasAccount())
        assertTrue(store.value.optBoolean("signedIn"))
        // A marker, not a credential: no cookie is written for a session that has none.
        assertFalse(store.value.getJSONObject("session").has("cookie"))
        // Nothing to prove without a cookie, so YouTube is not asked.
        assertEquals(0, check.checks)
    }

    @Test fun `an expired account becomes the anonymous session, not a signed-out app`() = runTest {
        auth.signIn(
            AuthInput.Web(
                cookie,
                mapOf(
                    YouTubePageValues.AUTH_USER to "1",
                    YouTubePageValues.DATA_SYNC_ID to "gaia||page"
                )
            )
        )

        assertTrue(auth.expire())

        // Signed in still, because the visitor session the user could have chosen is the same app.
        assertTrue(auth.hasCredentials())
        assertFalse(auth.hasAccount())
        val session = auth.session()!!
        assertNull(session.cookie)
        assertNull("the visitor data belongs to the account", session.visitorData)
        assertNull(session.accountId)
        // Nothing left to expire: a second failure must not report the same expiry again.
        assertFalse(auth.expire())
    }

    @Test fun `expiring an anonymous session is a no-op`() = runTest {
        auth.signIn(AuthInput.Anonymous)

        assertFalse(auth.expire())
        assertTrue(auth.hasCredentials())
    }

    @Test fun `the anonymous marker survives a launch`() = runTest {
        auth.signIn(AuthInput.Anonymous)

        val reopened = YouTubeMusicAuth(store, check)

        assertTrue(reopened.hasCredentials())
        assertNotNull(reopened.restore())
        assertFalse(reopened.hasAccount())
        assertNull(reopened.session()?.cookie)
    }

    @Test fun `a web session is verified before it is stored and restores as the account`() = runTest {
        check.account = YouTubeAccount(id = "page-1", name = "Fixture channel")

        val account = auth.signIn(webSession())

        assertEquals("page-1", account.userId)
        assertEquals("Fixture channel", account.displayName)
        assertTrue(auth.hasAccount())
        assertEquals(cookie, auth.session()?.cookie)
        assertEquals("1", auth.session()?.authUser)
        assertEquals("sync-token", auth.session()?.dataSyncId)
        assertEquals("visitor", auth.session()?.visitorData)

        val reopened = YouTubeMusicAuth(store, check)
        assertTrue(reopened.hasAccount())
        assertEquals("Fixture channel", reopened.restore()?.displayName)
        // A stored session is not re-proved on every launch: that would need the network to start.
        assertEquals(1, check.checks)
    }

    @Test fun `the cookie is what YouTube is asked about`() = runTest {
        auth.signIn(webSession())

        assertEquals(cookie, check.seen?.cookie)
        assertEquals("1", check.seen?.authUser)
    }

    @Test fun `a refused sign-in stores nothing and says the sign-in did not take`() = runTest {
        check.account = null

        val failure = try {
            auth.signIn(webSession())
            null
        } catch (e: ServiceException) {
            e
        }

        assertEquals(ServiceFailure.AuthenticationExpired, failure?.failure)
        assertFalse(auth.hasCredentials())
        assertFalse(store.value.has("signedIn"))
    }

    @Test fun `a web sign-in with no cookie is refused`() = runTest {
        val failure = try {
            auth.signIn(
                AuthInput.Web(cookie = "", values = mapOf(YouTubePageValues.AUTH_USER to "0"))
            )
            null
        } catch (e: ServiceException) {
            e
        }

        assertEquals(ServiceFailure.NotConnected, failure?.failure)
        assertFalse(auth.hasCredentials())
        assertEquals(0, check.checks)
    }

    @Test fun `signing out clears the account for this device`() = runTest {
        auth.signIn(webSession())

        auth.signOut()

        assertFalse(auth.hasCredentials())
        assertNull(auth.session())
        assertTrue(store.cleared)
        // A new instance reads the cleared store, not a stale process flag.
        assertFalse(YouTubeMusicAuth(store, check).hasCredentials())
    }

    @Test fun `a browser, password or device flow is refused`() = runTest {
        for (input in listOf<AuthInput>(
            AuthInput.Device,
            AuthInput.Password("https://music.example", "someone", "secret"),
            AuthInput.Browser { }
        )) {
            val failure = try {
                auth.signIn(input)
                null
            } catch (e: ServiceException) {
                e
            }
            assertEquals("for $input", ServiceFailure.NotConnected, failure?.failure)
        }
        assertFalse(auth.hasCredentials())
    }

    @Test fun `a store that cannot be written still says the session was not kept`() = runTest {
        store.failWrite = true

        try {
            auth.signIn(webSession())
            fail("expected a CredentialPersistenceException")
        } catch (e: CredentialPersistenceException) {
            assertTrue(e.message.orEmpty().contains("next time"))
        }
    }

    @Test fun `an unreadable store reads as signed out instead of throwing`() {
        store.failRead = true

        assertFalse(auth.hasCredentials())
        assertNull(auth.session())
    }

    private fun webSession() = AuthInput.Web(
        cookie = cookie,
        values = mapOf(
            YouTubePageValues.AUTH_USER to "1",
            YouTubePageValues.DATA_SYNC_ID to "sync-token",
            YouTubePageValues.VISITOR_DATA to "visitor"
        )
    )
}

/** The account check the tests drive: what YouTube would say, without the network. */
private class FakeAccountCheck(
    var account: YouTubeAccount? = YouTubeAccount("page-1", "Fixture channel")
) : YouTubeAccountCheck {
    var checks = 0
    var seen: YouTubeSession? = null

    override suspend fun accountOf(session: YouTubeSession): YouTubeAccount? {
        checks += 1
        seen = session
        return account
    }
}

/** An in-memory stand-in for the encrypted store. */
internal class FakeJsonStore : JsonStore {
    var value: JSONObject = JSONObject()
    var cleared: Boolean = false
        private set
    var failWrite: Boolean = false
    var failRead: Boolean = false

    override fun read(): JSONObject {
        if (failRead) throw IllegalStateException("keystore refused the key")
        return value
    }

    override fun write(value: JSONObject) {
        if (failWrite) throw IllegalStateException("disk full")
        this.value = value
        cleared = false
    }

    override fun clear() {
        value = JSONObject()
        cleared = true
    }
}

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
 * The anonymous session: what it stores, what it refuses, and what a cleared or unreadable store
 * means. The store is faked because none of this should depend on a real keystore.
 */
@RunWith(RobolectricTestRunner::class)
class YouTubeMusicAuthTest {

    private val store = FakeJsonStore()
    private val auth = YouTubeMusicAuth(store)

    @Test fun `a fresh install is signed out`() = runTest {
        assertFalse(auth.hasCredentials())
        assertNull(auth.restore())
    }

    @Test fun `signing in writes one marker and names the service`() = runTest {
        val account = auth.signIn(AuthInput.Anonymous)

        assertEquals(YouTubeMusicServiceId, account.service)
        assertEquals("YouTube Music", account.displayName)
        assertTrue(auth.hasCredentials())
        assertTrue(store.value.optBoolean("signedIn"))
        // A marker, not a credential: nothing else is written.
        assertEquals(1, store.value.length())
    }

    @Test fun `a stored marker restores the session on the next launch`() = runTest {
        auth.signIn(AuthInput.Anonymous)

        val reopened = YouTubeMusicAuth(store)

        assertTrue(reopened.hasCredentials())
        assertNotNull(reopened.restore())
    }

    @Test fun `signing out clears the marker for this device`() = runTest {
        auth.signIn(AuthInput.Anonymous)

        auth.signOut()

        assertFalse(auth.hasCredentials())
        assertTrue(store.cleared)
        // A new instance reads the cleared store, not a stale process flag.
        assertFalse(YouTubeMusicAuth(store).hasCredentials())
    }

    @Test fun `a browser or password flow is refused, because there is no account`() = runTest {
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

    @Test fun `a store that cannot be written still starts the session and says so`() = runTest {
        store.failWrite = true

        try {
            auth.signIn(AuthInput.Anonymous)
            fail("expected a CredentialPersistenceException")
        } catch (e: CredentialPersistenceException) {
            assertTrue(e.message.orEmpty().contains("next time"))
        }
    }

    @Test fun `an unreadable store reads as signed out instead of throwing`() {
        store.failRead = true

        assertFalse(auth.hasCredentials())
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

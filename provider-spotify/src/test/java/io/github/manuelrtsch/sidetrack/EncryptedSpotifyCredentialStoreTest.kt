package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.manuelrtsch.sidetrack.auth.EncryptedSpotifyCredentialStore
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentials
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The session's file format. The keys are a compatibility surface: an install that updated from an
 * older Sidetrack reads its session out of exactly these names, so a rename here signs everyone out.
 */
@RunWith(RobolectricTestRunner::class)
class EncryptedSpotifyCredentialStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val json = FakeJsonStore()

    private fun store() = EncryptedSpotifyCredentialStore(context, "auth-test", json)

    @Test fun `a session round-trips through the store`() {
        val credentials = SpotifyCredentials("access", "refresh", 42L, "streaming", "Bearer")

        store().save(credentials)

        assertEquals(credentials, store().read())
    }

    @Test fun `a session without a refresh token stores it as an empty string and reads it as null`() {
        val credentials = SpotifyCredentials("access", null, 42L, "")

        store().save(credentials)

        assertEquals("", json.document.optString("refresh_token"))
        assertNull(store().read()?.refreshToken)
        assertEquals(credentials, store().read())
    }

    @Test fun `a document without an access token decodes as no session`() {
        json.document = JSONObject().put("refresh_token", "refresh").put("expires_at_ms", 42L)

        assertNull(store().read())
    }

    @Test fun `missing optional keys take their defaults`() {
        json.document = JSONObject().put("access_token", "access")

        val credentials = store().read() ?: error("the access token alone is a session")

        assertEquals(SpotifyCredentials("access", null, 0L, "", "Bearer"), credentials)
    }

    @Test fun `the keys written are exactly the session's five`() {
        store().save(SpotifyCredentials("access", "refresh", 42L, "streaming"))

        assertEquals(
            setOf("access_token", "refresh_token", "expires_at_ms", "scope", "token_type"),
            json.document.keys().asSequence().toSet()
        )
    }

    @Test fun `clearing leaves an empty document`() {
        store().save(SpotifyCredentials("access", "refresh", 42L, "streaming"))

        store().clear()

        assertEquals(0, json.document.length())
        assertNull(store().read())
    }

    /** A [JsonStore] in memory: the encrypted file behind it is :core's subject, not this one's. */
    private class FakeJsonStore : JsonStore {
        var document = JSONObject()

        override fun read(): JSONObject = document

        override fun write(value: JSONObject) {
            document = value
        }

        override fun clear() {
            document = JSONObject()
        }
    }
}

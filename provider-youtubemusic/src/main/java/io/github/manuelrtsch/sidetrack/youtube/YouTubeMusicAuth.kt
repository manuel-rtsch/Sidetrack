package io.github.manuelrtsch.sidetrack.youtube

import android.content.Context
import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.RuntimeAuth
import io.github.manuelrtsch.sidetrack.data.ServiceAccount
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.storage.GuardedEncryptedStore
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import org.json.JSONObject

/**
 * Signing in to YouTube Music is saying "use it": there is no account, no server, no browser and no
 * secret. Search and playback answer anonymously, so the session is a marker rather than a
 * credential — but it is still a marker worth keeping, because a service that asks to be chosen
 * again on every cold start reads as broken.
 *
 * The marker lives in the same encrypted store the other providers keep their tokens in. Losing it
 * costs one keypress, which is why [clear] is the only failure-tolerant path and a write that did
 * not land is still reported.
 */
class YouTubeMusicAuth(private val store: JsonStore) : RuntimeAuth {

    @Volatile
    private var signedOut = false

    override fun hasCredentials(): Boolean = !signedOut && read()

    override suspend fun signIn(input: AuthInput): ServiceAccount {
        if (input !is AuthInput.Anonymous) {
            throw ServiceException(ServiceFailure.NotConnected, "YouTube Music needs no account to start")
        }
        try {
            store.write(JSONObject().put(SIGNED_IN, true))
        } catch (e: Exception) {
            throw CredentialPersistenceException(SAVE_FAILED, e)
        }
        signedOut = false
        return account()
    }

    override suspend fun restore(): ServiceAccount? = account().takeIf { hasCredentials() }

    override suspend fun signOut() = clear()

    override fun clear() {
        signedOut = true
        runCatching { store.clear() }
    }

    private fun read(): Boolean = runCatching { store.read().optBoolean(SIGNED_IN, false) }.getOrDefault(false)

    private fun account() = ServiceAccount(
        service = YouTubeMusicServiceId,
        userId = USER_ID,
        displayName = YouTubeMusicProvider.DISPLAY_NAME
    )

    private companion object {
        const val SIGNED_IN = "signedIn"
        const val USER_ID = "anonymous"
        const val SAVE_FAILED =
            "Started, but this device could not keep the session: YouTube Music will ask again next time."
    }
}

/** The store this provider keeps its marker in; named for the service, like every other session. */
fun defaultYouTubeMusicAuth(context: Context): YouTubeMusicAuth = YouTubeMusicAuth(GuardedEncryptedStore(context.applicationContext, "sidetracks_youtube_music"))

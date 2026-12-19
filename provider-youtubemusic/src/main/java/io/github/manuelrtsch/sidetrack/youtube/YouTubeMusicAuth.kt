package io.github.manuelrtsch.sidetrack.youtube

import android.content.Context
import android.util.Log
import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.RuntimeAuth
import io.github.manuelrtsch.sidetrack.data.ServiceAccount
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.storage.GuardedEncryptedStore
import io.github.manuelrtsch.sidetrack.storage.JsonStore
import org.json.JSONObject

/**
 * The YouTube Music session, with or without an account.
 *
 * There are two ways in and they store different things:
 * - **Anonymous** is saying "use it": search and playback answer without a Google account, so the
 *   session is a marker rather than a credential.
 * - **An account** arrives as the cookies an in-app web sign-in left on `music.youtube.com`. Those
 *   are a credential, so they are verified against YouTube before they are written and they are
 *   only ever kept in the encrypted store.
 *
 * Both are one [YouTubeSession] afterwards: an anonymous one simply carries no cookie, which is
 * what lets the runtime build a client the same way either way.
 *
 * Losing the store costs the account and one keypress back into the anonymous session, so [clear]
 * is still the failure-tolerant path; a write that did not land is reported, because pretending to
 * have kept an account is worse than saying it will ask again.
 */
class YouTubeMusicAuth(
    private val store: JsonStore,
    private val check: YouTubeAccountCheck = InnerTubeAccountCheck()
) : RuntimeAuth {

    @Volatile
    private var signedOut = false

    override fun hasCredentials(): Boolean = !signedOut && stored() != null

    /** The session this device holds, or null while signed out. Never logged. */
    fun session(): YouTubeSession? = if (signedOut) null else stored()

    /** True when the session carries cookies rather than the anonymous visitor. */
    fun hasAccount(): Boolean = session()?.hasAccount == true

    override suspend fun signIn(input: AuthInput): ServiceAccount {
        val captured = when (input) {
            is AuthInput.Anonymous -> YouTubeSession()

            is AuthInput.Web -> sessionOf(input)
                ?: throw ServiceException(ServiceFailure.NotConnected, NO_COOKIE)

            else -> throw ServiceException(ServiceFailure.NotConnected, NEEDS_PAGE)
        }
        // Anonymous needs no proof, but an account is only stored once YouTube agrees it opens one.
        val account = if (captured.hasAccount) {
            check.accountOf(captured)
                ?: throw ServiceException(ServiceFailure.AuthenticationExpired, REFUSED)
        } else {
            null
        }
        val session = captured.copy(accountId = account?.id, accountName = account?.name)
        write(session)
        signedOut = false
        return accountOf(session)
    }

    override suspend fun restore(): ServiceAccount? = session()?.let(::accountOf)

    override suspend fun signOut() = clear()

    override fun clear() {
        signedOut = true
        ignoreFailure { store.clear() }
    }

    /**
     * YouTube refused the stored cookie: keep the session, drop the credential.
     *
     * The app is built to answer a visitor, so an expired account is not a signed-out app — it is the
     * anonymous session the user could have chosen on day one, reached without a round trip through
     * the picker. Everything the cookie carried goes with it, the visitor data included, because that
     * visitor is the account's and not this device's.
     *
     * Returns whether there was an account to forget: false means the caller is looking at a failure
     * that is not an expiry, and the UI should not claim one.
     */
    fun expire(): Boolean {
        val session = session()?.takeIf { it.hasAccount } ?: return false
        val anonymous = session.copy(
            cookie = null,
            dataSyncId = null,
            visitorData = null,
            accountName = null,
            accountId = null
        )
        return try {
            write(anonymous)
            true
        } catch (e: CredentialPersistenceException) {
            // The session is still the anonymous one for this run; only the next launch may ask again.
            Log.w(TAG, "could not forget an expired account: ${e::class.java.simpleName}")
            true
        }
    }

    /** What the store holds, or null when it is empty, unreadable or was written as signed out. */
    private fun stored(): YouTubeSession? {
        val json = runCatching { store.read() }.getOrNull() ?: return null
        if (!json.optBoolean(SIGNED_IN, false)) return null
        val session = json.optJSONObject(SESSION) ?: return null
        val cookie = session.optString(COOKIE).takeIf { it.isNotBlank() } ?: return YouTubeSession()
        return YouTubeSession(
            cookie = cookie,
            authUser = session.optString(AUTH_USER, DEFAULT_ACCOUNT_INDEX),
            // Normalised on read too: a store written before the split holds the compound token.
            dataSyncId = pageIdOf(session.optString(DATA_SYNC_ID)),
            visitorData = session.optString(VISITOR_DATA).takeIf { it.isNotBlank() },
            accountName = session.optString(ACCOUNT_NAME).takeIf { it.isNotBlank() },
            accountId = session.optString(ACCOUNT_ID).takeIf { it.isNotBlank() }
        )
    }

    private fun write(session: YouTubeSession) {
        val fields = JSONObject().put(AUTH_USER, session.authUser)
        session.cookie?.let { fields.put(COOKIE, it) }
        session.dataSyncId?.let { fields.put(DATA_SYNC_ID, it) }
        session.visitorData?.let { fields.put(VISITOR_DATA, it) }
        session.accountName?.let { fields.put(ACCOUNT_NAME, it) }
        session.accountId?.let { fields.put(ACCOUNT_ID, it) }
        val value = JSONObject().put(SIGNED_IN, true).put(SESSION, fields)
        try {
            store.write(value)
        } catch (e: Exception) {
            throw CredentialPersistenceException(SAVE_FAILED, e)
        }
    }

    private fun accountOf(session: YouTubeSession) = ServiceAccount(
        service = YouTubeMusicServiceId,
        userId = session.accountId ?: ANONYMOUS,
        displayName = session.accountName ?: YouTubeMusicProvider.DISPLAY_NAME
    )

    private companion object {
        const val TAG = "SidetrackYouTube"

        const val SIGNED_IN = "signedIn"
        const val SESSION = "session"
        const val COOKIE = "cookie"
        const val AUTH_USER = "authUser"
        const val DATA_SYNC_ID = "dataSyncId"
        const val VISITOR_DATA = "visitorData"
        const val ACCOUNT_NAME = "accountName"
        const val ACCOUNT_ID = "accountId"
        const val ANONYMOUS = "anonymous"
        const val DEFAULT_ACCOUNT_INDEX = "0"

        const val NO_COOKIE =
            "YouTube Music did not hand back a session. Try signing in again."
        const val REFUSED =
            "YouTube Music did not accept that sign-in. Try again, or use it without an account."
        const val NEEDS_PAGE = "YouTube Music signs in on its own sign-in page."

        const val SAVE_FAILED =
            "Signed in, but this device could not keep the session: YouTube Music will ask again next time."
    }
}

/** The store this provider keeps its session in; named for the service, like every other session. */
fun defaultYouTubeMusicAuth(context: Context): YouTubeMusicAuth =
    YouTubeMusicAuth(GuardedEncryptedStore(context.applicationContext, "sidetracks_youtube_music"))

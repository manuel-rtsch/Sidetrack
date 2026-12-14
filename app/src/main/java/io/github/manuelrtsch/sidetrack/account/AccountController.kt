package io.github.manuelrtsch.sidetrack.account

import android.util.Log
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.catalogNotice
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.AuthInput
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.serverAddress
import io.github.manuelrtsch.sidetrack.library.LibraryController
import io.github.manuelrtsch.sidetrack.playback.RadioController
import io.github.manuelrtsch.sidetrack.playlist.SavedHints
import kotlinx.coroutines.CancellationException

/**
 * Sign-in, sign-out and the reset that follows an account change.
 *
 * An account change is not only a flag: the queue, the library pages, both stations, the search
 * results and the optimistic save hints all belong to the old account and have to go together.
 * That reset lives here so no path can forget half of it.
 */
internal class AccountController(
    private val store: UiStateStore,
    private val session: ServiceRuntime?,
    private val openBrowser: (suspend (String) -> Unit)?,
    private val clearArtworkCache: () -> Unit,
    private val queue: QueueRepository,
    private val history: HistoryRepository,
    private val library: LibraryController,
    private val radio: RadioController,
    private val hints: SavedHints,
    /** Keeps the last server address for the sign-in form; never the username or password. */
    private val rememberServerUrl: (String) -> Unit = {},
    private val tasks: TaskRegistry
) {

    fun signOut() {
        // Keep the address for the next form before the credentials that hold it are cleared.
        session?.serverAddress?.let(rememberServerUrl)
        tasks.cancelAll()
        session?.signOut()
        if (session == null) clearArtworkCache()
        queue.stop()
        store.update { SidetrackUiState(signedIn = false, recent = history.items()) }
    }

    fun signIn() {
        val openBrowser = openBrowser
        if (session == null || openBrowser == null) {
            store.update { it.say(UiText.of(R.string.notice_sign_in_unavailable)) }
            return
        }
        startSignIn(AuthInput.Browser(openBrowser))
    }

    /**
     * A device library: the screen has already asked for the media permission, and the provider
     * checks it again here, so a refused grant reports the same way a refused sign-in does.
     */
    fun signInDevice() = startSignIn(AuthInput.Device)

    /**
     * A service with no account behind it: there is nothing to ask for, so the screen only starts
     * the session. Signing out is the same as for every other service.
     */
    fun signInAnonymous() = startSignIn(AuthInput.Anonymous)

    /**
     * A service that signs in on its own page: the screen already completed the login and read the
     * session the page left. The provider verifies it before anything is stored.
     */
    fun signInWeb(cookie: String, values: Map<String, String>) =
        startSignIn(AuthInput.Web(cookie, values))

    /** A self-hosted flow: server URL, username and password instead of a browser. */
    fun signIn(serverUrl: String, username: String, password: String) {
        if (serverUrl.isBlank() || username.isBlank()) {
            store.update { it.say(UiText.of(R.string.notice_enter_server_and_username)) }
            return
        }
        // The password stays out of this check: a service can have accounts without one (the
        // Jellyfin demo does). The provider knows which fields it needs and names the missing one,
        // so the form does not refuse a valid sign-in the provider would accept.
        startSignIn(AuthInput.Password(serverUrl.trim(), username.trim(), password))
    }

    fun startSignIn(input: AuthInput) {
        val session = session ?: run {
            store.update { it.say(UiText.of(R.string.notice_sign_in_unavailable)) }
            return
        }
        store.update { it.copy(notice = null) }
        // A previous attempt can still be waiting on the loopback listener after the user
        // closed the browser. Supersede it so every press opens a fresh sign-in page instead of
        // being ignored until the old listener times out.
        tasks.restart(TaskKey.SignIn) {
            try {
                session.signIn(input)
                rememberPasswordServer(input)
                store.update { it.copy(signedIn = true) }
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: CredentialPersistenceException) {
                // The session is live for this run; only keeping it for the next launch failed.
                rememberPasswordServer(input)
                store.update {
                    it.copy(signedIn = true).say(UiText.of(R.string.notice_credentials_not_stored))
                }
                load()
            } catch (e: Throwable) {
                // Sign-in runs on the main thread and touches the keystore, the browser and the
                // network. Anything that escapes here used to kill the process; report it instead.
                Log.e("SidetrackSignIn", "sign-in threw ${e::class.java.name}", e)
                // A service that named its failure is phrased like every other service failure: a
                // connection that never reached YouTube must not read as a rejected account.
                val notice = if (e is ServiceException) {
                    catalogNotice(e, session.isOnline)
                } else {
                    UiText.of(R.string.notice_sign_in_failed)
                }
                store.update { it.say(notice) }
            }
        }
    }

    /**
     * Remembers only the address a successful password sign-in used. It is not a credential: the
     * next sign-in shows it, and the user still has to type the password.
     */
    private fun rememberPasswordServer(input: AuthInput) {
        if (input is AuthInput.Password && input.serverUrl.isNotBlank()) {
            rememberServerUrl(input.serverUrl.trim())
        }
    }

    fun load() {
        if (!store.value.signedIn) return
        // The server-scoped order can only be chosen once the session can name its server.
        library.reloadOrders()
        store.update {
            // Recently played is local-only: no first-party history endpoint, no Web API quota.
            it.copy(recent = history.items())
        }
    }

    fun clear() {
        tasks.cancelAll()
        queue.stop()
        history.clear()
        library.reset()
        radio.reset()
        hints.clear()
        store.update {
            it.copy(
                recent = emptyList(),
                libraryPages = emptyMap(),
                libraryOrders = emptyMap(),
                librarySections = emptyMap(),
                librarySectionHasMore = emptySet(),
                searchError = null,
                collectionErrors = emptyMap(),
                artistErrors = emptyMap(),
                searchPages = emptyMap(),
                collections = emptyMap(),
                artistAlbumHasMore = emptyMap(),
                artistTrackHasMore = emptyMap(),
                artists = emptyMap(),
                artistAlbums = emptyMap(),
                artistTracks = emptyMap(),
                savedTrackIds = emptySet(),
                savedCollectionKeys = emptySet(),
                followedArtistIds = emptySet(),
                nowPlayingNotice = null,
                radio = null,
                radioSeedId = null,
                radioError = null,
                playlistChoices = emptyList(),
                playlistChoicesLoaded = false,
                playlistChoicesHasMore = false,
                playlistChoicesError = null
            )
        }
    }
}

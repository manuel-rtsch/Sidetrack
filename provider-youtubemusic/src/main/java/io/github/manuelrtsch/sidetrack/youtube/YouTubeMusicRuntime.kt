package io.github.manuelrtsch.sidetrack.youtube

import android.content.Context
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.data.LinkableAccountRuntime
import io.github.manuelrtsch.sidetrack.data.Media3ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.MusicServiceProvider
import io.github.manuelrtsch.sidetrack.data.ServiceAuth
import io.github.manuelrtsch.sidetrack.data.SignInKind
import io.github.manuelrtsch.sidetrack.data.StoreNames
import io.github.manuelrtsch.sidetrack.ignoreFailure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The one sign-in this service has, whether it runs from the picker or from Settings → Account.
 *
 * Google's own sign-in page, told to come back to YouTube Music when it is done. Starting here saves
 * the user a tap through the service's menu on a keypad, and a viewer that is already signed in
 * redirects straight back. [COOKIE_URL] is the page whose cookies are the session; the signed-in one,
 * whichever account is active.
 */
object YouTubeSignIn {
    const val START_URL =
        "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
    const val COOKIE_URL = "https://music.youtube.com"

    val KIND: SignInKind = SignInKind.Web(
        startUrl = START_URL,
        cookieUrl = COOKIE_URL,
        pageValues = YouTubePageValues.expressions
    )
}

/** The id this provider publishes itself under; the picker, stores and queue all key off it. */
val YouTubeMusicServiceId: ServiceId = ServiceId.YouTubeMusic

/**
 * A YouTube Music session.
 *
 * Catalog is [YouTubeMusicCatalog]; playback runs the shared [Media3ServiceRuntime] lifecycle over
 * Media3/ExoPlayer, so the media session, notification, audio focus, queue, history and resume point
 * behave as they do for the other providers. The catalog is also the writer, so `Save to` and the
 * playlist editors are offered wherever the account can perform them.
 *
 * The InnerTube client is built on first use rather than in `init`: it owns an `HttpClient` and a
 * player-config fetch, and a launch that never plays YouTube Music should not pay for either.
 */
class YouTubeMusicRuntime(
    context: Context,
    val auth: YouTubeMusicAuth = defaultYouTubeMusicAuth(context),
    private val createApi: (YouTubeSession?) -> MusicApi = { InnerTubeMusicApi.create(it) }
) : Media3ServiceRuntime(
    context = context,
    service = YouTubeMusicServiceId,
    capabilities = ServiceCapabilities.YouTubeMusic,
    auth = auth,
    stores = StoreNames.forService(YouTubeMusicServiceId.value)
),
    LinkableAccountRuntime {
    @Volatile
    private var musicApi: MusicApi? = null

    /** The one client for this session, or null while signed out. */
    private fun api(): MusicApi? {
        if (!signedIn.value) return null
        musicApi?.let { return it }
        return synchronized(this) {
            musicApi
                ?: runCatching { createApi(auth.session()) }.getOrNull()?.also { musicApi = it }
        }
    }

    override val catalog: YouTubeMusicCatalog = YouTubeMusicCatalog(
        hasAccount = auth::hasAccount,
        api = ::api,
        onAccountExpired = ::forgetAccount,
        audioQuality = { settings.value.audioQuality }
    )

    private val linked = MutableStateFlow(runCatching { auth.hasAccount() }.getOrDefault(false))

    override val accountLinked: StateFlow<Boolean> = linked.asStateFlow()

    /** The picker's own page, so connecting later is the same sign-in under a different heading. */
    override val linkAccountKind: SignInKind = YouTubeSignIn.KIND

    /** A new session gets a new client: the old one carries the previous visitor data. */
    override suspend fun onSignedIn() {
        closeApi()
        linked.value = auth.hasAccount()
    }

    override fun onSignedOut() {
        closeApi()
        linked.value = false
    }

    /**
     * YouTube refused the stored cookie. The session survives as the anonymous one — search and
     * playback still answer — so only the credential goes, and the Settings row can say that
     * connecting it again is one press.
     */
    private fun forgetAccount(): Boolean {
        val cleared = auth.expire()
        if (cleared) closeApi()
        linked.value = auth.hasAccount()
        return cleared
    }

    private fun closeApi() {
        val open = synchronized(this) { musicApi.also { musicApi = null } } ?: return
        ignoreFailure { open.close() }
    }
}

/**
 * YouTube Music as a registered service.
 *
 * Sign-in is [SignInKind.Web]: the service has no OAuth redirect to hand to a browser, so the
 * screen shows YouTube's own sign-in page and keeps the cookies it leaves behind. The screen also
 * offers the anonymous session, because search and playback answer without an account — the
 * account is what the library sections will open (Slice C), not a toll gate.
 *
 * Identity and label live here so the picker and the running session cannot disagree about what
 * was selected.
 */
class YouTubeMusicProvider(private val session: YouTubeMusicRuntime) : MusicServiceProvider {
    override val id: ServiceId = YouTubeMusicServiceId
    override val displayName: String = DISPLAY_NAME
    override val capabilities: ServiceCapabilities = ServiceCapabilities.YouTubeMusic
    override val signInKind: SignInKind = YouTubeSignIn.KIND

    override fun createAuth(): ServiceAuth = session.auth

    companion object {
        const val DISPLAY_NAME = "YouTube Music"
    }
}

package io.github.manuelrtsch.sidetrack.youtube

import android.content.Context
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.data.Media3ServiceRuntime
import io.github.manuelrtsch.sidetrack.data.MusicServiceProvider
import io.github.manuelrtsch.sidetrack.data.ServiceAuth
import io.github.manuelrtsch.sidetrack.data.SignInKind
import io.github.manuelrtsch.sidetrack.data.StoreNames

/** The id this provider publishes itself under; the picker, stores and queue all key off it. */
val YouTubeMusicServiceId: ServiceId = ServiceId.YouTubeMusic

/**
 * A YouTube Music session.
 *
 * Catalog is [YouTubeMusicCatalog]; playback runs the shared [Media3ServiceRuntime] lifecycle over
 * Media3/ExoPlayer, so the media session, notification, audio focus, queue, history and resume point
 * behave as they do for the other providers. There is no writer yet, so the runtime exposes none
 * and no screen offers `Save to`.
 *
 * The InnerTube client is built on first use rather than in `init`: it owns an `HttpClient` and a
 * player-config fetch, and a launch that never plays YouTube Music should not pay for either.
 */
class YouTubeMusicRuntime(
    context: Context,
    val auth: YouTubeMusicAuth = defaultYouTubeMusicAuth(context),
    private val createApi: () -> MusicApi = { InnerTubeMusicApi.create() }
) : Media3ServiceRuntime(
    context = context,
    service = YouTubeMusicServiceId,
    capabilities = ServiceCapabilities.YouTubeMusic,
    auth = auth,
    stores = StoreNames.forService(YouTubeMusicServiceId.value)
) {
    @Volatile
    private var musicApi: MusicApi? = null

    /** The one client for this session, or null while signed out. */
    private fun api(): MusicApi? {
        if (!signedIn.value) return null
        musicApi?.let { return it }
        return synchronized(this) {
            musicApi ?: runCatching { createApi() }.getOrNull()?.also { musicApi = it }
        }
    }

    override val catalog: YouTubeMusicCatalog = YouTubeMusicCatalog(::api)

    /** A new session gets a new client: the old one carries the previous visitor data. */
    override suspend fun onSignedIn() {
        closeApi()
    }

    override fun onSignedOut() {
        closeApi()
    }

    private fun closeApi() {
        val open = synchronized(this) { musicApi.also { musicApi = null } } ?: return
        runCatching { open.close() }
    }
}

/**
 * YouTube Music as a registered service.
 *
 * Sign-in is [SignInKind.Anonymous], so the sign-in screen has nothing to ask for and the picker
 * shows one more row. Identity and label live here so the picker and the running session cannot
 * disagree about what was selected.
 */
class YouTubeMusicProvider(private val session: YouTubeMusicRuntime) : MusicServiceProvider {
    override val id: ServiceId = YouTubeMusicServiceId
    override val displayName: String = DISPLAY_NAME
    override val capabilities: ServiceCapabilities = ServiceCapabilities.YouTubeMusic
    override val signInKind: SignInKind = SignInKind.Anonymous

    override fun createAuth(): ServiceAuth = session.auth

    companion object {
        const val DISPLAY_NAME = "YouTube Music"
    }
}

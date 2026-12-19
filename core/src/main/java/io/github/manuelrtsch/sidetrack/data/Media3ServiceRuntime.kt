package io.github.manuelrtsch.sidetrack.data

import android.content.Context
import hrln.interactive.sidekit.sdk.media.RemoteArtwork
import hrln.interactive.sidekit.sdk.media.Thumbnails
import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.RepeatMode
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.auth.CredentialPersistenceException
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.playback.ExoPlayerMedia3Player
import io.github.manuelrtsch.sidetrack.playback.Media3PlaybackEngine
import io.github.manuelrtsch.sidetrack.playback.PlaybackController
import io.github.manuelrtsch.sidetrack.playback.PlaybackSource
import io.github.manuelrtsch.sidetrack.playback.needsRefresh
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The lifecycle every Media3-backed service shares: settings, queue, history, resume point, the
 * [PlaybackController] over Media3/ExoPlayer, sign-in bookkeeping, transport verbs and the cache
 * surface. A provider supplies its identity, [catalog] and [StoreNames] and nothing more, so the media
 * session, notification, audio focus and resume rules cannot drift between services.
 *
 * What genuinely differs stays in the subclass: client construction per token, a server-side resume
 * seed, playback reporting and artwork headers.
 */
abstract class Media3ServiceRuntime(
    context: Context,
    override val service: ServiceId,
    override val capabilities: ServiceCapabilities,
    private val auth: RuntimeAuth,
    private val stores: StoreNames
) : ServiceRuntime,
    CacheRuntime,
    QualitySettingsRuntime {

    protected val appContext: Context = context.applicationContext

    private val _signedIn =
        MutableStateFlow(runCatching { auth.hasCredentials() }.getOrDefault(false))
    override val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    override val network: NetworkMonitor = NetworkMonitor(appContext)

    /**
     * Whether the service can be reached right now. Open because a device library is reachable with
     * no network at all, and the UI must not report it offline.
     */
    open override val isOnline: Boolean get() = network.isOnline

    /** ExoPlayer reports loading, playing, ended and errors through [PlaybackController.pollEvent]. */
    override val drivesPlaybackEvents: Boolean get() = true

    private val settingsStore = PlaybackSettingsStore(appContext, stores.settings)

    /**
     * Mutable because a catalog reads the current preferences when it builds a request; the rest
     * of the app only sees [settings].
     */
    protected val settingsState = MutableStateFlow(
        runCatching { settingsStore.read() }.getOrDefault(PlaybackSettings())
    )
    override val settings: StateFlow<PlaybackSettings> = settingsState.asStateFlow()

    private val queueStore = FileQueueStore(File(appContext.filesDir, stores.queue))
    private val historyStore = FileHistoryStore(File(appContext.filesDir, stores.history))

    /**
     * Writes the queue, history and resume files off the caller's thread. Every mutation comes
     * from a main-thread callback (a skip, a pause, a track change), and each write is a full
     * serialise plus an fsync; conflation turns a burst into one write of the newest state.
     */
    private val storageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Kept open to the subclass: Jellyfin's server seed writes the same resume point. */
    protected val positionStore = FilePositionStore(File(appContext.filesDir, stores.resume))

    private val resumeSaver = ConflatedSaver<ResumePoint?>(storageScope) { point ->
        positionStore.write(point)
    }

    override val queue = QueueRepository(
        load = { queueStore.read() },
        save = { queueStore.write(it) },
        saveScope = storageScope
    )
    override val history = HistoryRepository(
        load = { historyStore.read() },
        save = { historyStore.write(it) },
        saveScope = storageScope
    )
    override val episodeProgress = EpisodeProgressRepository()
    override val episodeMeta = EpisodeMetaRepository()

    @Volatile
    private var currentResumePoint: ResumePoint? = runCatching { positionStore.read() }.getOrNull()

    override val resumePoint: ResumePoint? get() = currentResumePoint

    protected val playbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Hooks a provider onto the controller exactly once, on first playback. A reporter is attached
     * here rather than in the constructor so the lazy field is fully initialised first.
     */
    protected open fun attachPlaybackFeatures(controller: PlaybackController): PlaybackController =
        controller

    override val playback: PlaybackController by lazy {
        attachPlaybackFeatures(
            PlaybackController(
                engine = Media3PlaybackEngine { ExoPlayerMedia3Player(appContext) },
                scope = playbackScope,
                context = appContext
            )
        )
    }

    init {
        // A queue edit replaces what ExoPlayer has lined up next. Re-preloading here keeps the
        // player's preview and the owner's queue in agreement; it is a no-op for a service without
        // the gapless capability.
        if (capabilities.supportsGapless) {
            queue.onChanged = {
                playbackScope.launch { preloadUpcoming() }
            }
        }
    }

    /** The catalog is the one thing every provider must shape itself. */
    abstract override val catalog: MediaCatalog

    /** A provider that can write to its library exposes it through the catalog. */
    override val writer: MediaLibraryWriter? get() = catalog as? MediaLibraryWriter

    override suspend fun signIn(input: AuthInput) {
        try {
            auth.signIn(input)
        } catch (e: CredentialPersistenceException) {
            // The server accepted the sign-in and the in-memory session works; only the next launch
            // asks again. Provider hooks are skipped: a seed or a client rebuild is not worth doing
            // before the caller even reports the failure.
            _signedIn.value = true
            throw e
        }
        _signedIn.value = true
        onSignedIn()
    }

    override fun signOut() {
        rememberPosition(clear = true)
        queue.stop()
        history.clear()
        playbackScope.launch { ignoreFailure { playback.stop() } }
        auth.clear()
        onSignedOut()
        _signedIn.value = false
    }

    /**
     * A new session means any client keyed by the old token is stale. Providers override this to
     * drop that client; Jellyfin also seeds the resume point from the account here.
     */
    protected open suspend fun onSignedIn() = Unit

    /** The session is gone, so per-token clients must forget it too. */
    protected open fun onSignedOut() = Unit

    override suspend fun play(item: MediaItem, positionMs: Long, gapless: Boolean) {
        // Resolving is the network step, and it fails for reasons the owner already knows how to
        // answer: a transient resolve is retried, a refused item is reported. Swallowing it here
        // left the transport on "Starting" until its 30 s watchdog, with no retry and no reason.
        val source = try {
            catalog.resolvePlaybackSource(item)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            SidetrackDebug.log("media3 resolve failed", error)
            // The previous item must not keep sounding under a title the user just replaced.
            playback.pause()
            throw error
        }
        playback.start(
            item.key,
            source.uri,
            positionMs,
            keepAudioSink = gapless,
            headers = source.headers,
            replayGainDb = normalizationGain(item, source)
        )
        preloadUpcoming(afterUri = source.uri)
    }

    override suspend fun resume(): Boolean {
        val current = playback.current
        // A source the player no longer holds has to be resolved again; so has one whose signed
        // URL has expired, or the resume is answered with a 403 that the owner can only read as a
        // track the service took down.
        if (current != null && playback.engine.state.value.source.needsRefresh()) {
            val source = catalog.resolvePlaybackSource(current)
            playback.start(
                current.key,
                source.uri,
                playback.position,
                headers = source.headers,
                replayGainDb = normalizationGain(current, source)
            )
            preloadUpcoming(afterUri = source.uri)
            return true
        }
        val resumed = playback.resume()
        if (resumed) playback.currentSource?.uri?.let { preloadUpcoming(afterUri = it) }
        return resumed
    }

    /**
     * Lines up the head of the queue behind the item that just started.
     *
     * Only a service that reports gapless does this; the preference alone is not enough, because
     * the HTTP providers share this runtime but repeat-track and the last item have nothing to hand
     * over to. A track that cannot play is left to the ordinary advance path.
     */
    private suspend fun preloadUpcoming(afterUri: String? = playback.currentSource?.uri) {
        if (!capabilities.supportsGapless) return
        if (afterUri == null || !playback.isPlaying) return
        if (!settings.value.gapless) {
            playback.clearPreload()
            return
        }
        val snapshot = queue.snapshot
        val next = snapshot.upcoming.firstOrNull()
            ?.takeIf { snapshot.repeat != RepeatMode.Track && it.playable }
        if (next == null) {
            // A cleared queue must not leave the old preview behind for ExoPlayer to walk into.
            playback.clearPreload()
            return
        }
        val source = runCatching { catalog.resolvePlaybackSource(next) }.getOrNull()
        if (source == null) {
            playback.clearPreload()
            return
        }
        val gain = if (settings.value.normalization) playbackGain(next, source) else null
        playback.preload(
            afterUri = afterUri,
            source = source.copy(id = next.key.encode(), replayGainDb = gain)
        )
    }

    private suspend fun normalizationGain(item: MediaItem, source: PlaybackSource): Float? =
        if (settings.value.normalization) playbackGain(item, source) else null

    /**
     * The file's ReplayGain value, already resolved to a linear multiplier's decibel source.
     *
     * Only a provider whose files carry the tags overrides this; the HTTP family has no local file
     * to read, and Jellyfin and Plex expose no loudness parameter. It runs before the source is
     * prepared, so the gain stage starts on the right value instead of changing mid-track.
     */
    protected open suspend fun playbackGain(item: MediaItem, source: PlaybackSource): Float? = null

    override suspend fun seek(positionMs: Long) = playback.seek(positionMs)

    override fun pause() {
        rememberPosition()
        playback.pause()
    }

    override fun togglePlayback() {
        if (playback.isActive) pause() else playbackScope.launch { ignoreFailure { resume() } }
    }

    override fun stopPlayback() {
        rememberPosition(clear = true)
        queue.stop()
        playbackScope.launch { ignoreFailure { playback.stop() } }
    }

    override fun haltPlayback() {
        rememberPosition()
        playbackScope.launch { ignoreFailure { playback.stop(keepQueue = true) } }
    }

    override fun setAutoplay(enabled: Boolean) = updateSettings { it.copy(autoplay = enabled) }

    override fun setAudioQuality(quality: AudioQuality) = updateSettings {
        it.copy(audioQuality = quality)
    }

    /**
     * A service without a loudness parameter (Jellyfin, by capability) still keeps the preference,
     * so the settings row behaves the same everywhere once the service can use it. For the device
     * library the change applies from the next item: the preview is recomputed with its gain, but
     * the track already sounding is not reloaded.
     */
    override fun setNormalization(enabled: Boolean) {
        updateSettings { it.copy(normalization = enabled) }
        refreshPreview()
    }

    /** Turning gapless off drops the preview, so the next end becomes an ordinary advance again. */
    override fun setGapless(enabled: Boolean) {
        updateSettings { it.copy(gapless = enabled) }
        refreshPreview()
    }

    private fun refreshPreview() {
        if (!capabilities.supportsGapless) return
        if (!settingsState.value.gapless) {
            playbackScope.launch { playback.clearPreload() }
            return
        }
        playbackScope.launch { preloadUpcoming() }
    }

    private fun updateSettings(change: (PlaybackSettings) -> PlaybackSettings) {
        settingsState.update(change)
        settingsStore.write(settingsState.value)
    }

    override fun clearCaches() {
        RemoteArtwork.clear(appContext)
        // Device artwork is a MediaProvider thumbnail, held in memory only: nothing on disk to
        // count, but the bitmaps should still go when the user clears the cache.
        Thumbnails.clear()
    }

    override suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        CacheDirectory.sizeBytes(CacheDirectory.artwork(appContext))
    }

    override suspend fun clearAudioCache() = withContext(Dispatchers.IO) { clearCaches() }

    /** Saves the current position, or forgets it when [clear] is set, and mirrors it in state. */
    protected fun rememberPosition(clear: Boolean = false) {
        recordResumePoint(
            if (clear) {
                null
            } else {
                playback.current?.let { ResumePoint(it.key, playback.position.coerceAtLeast(0L)) }
            }
        )
    }

    /** Stores a resume point the provider learned elsewhere, such as Jellyfin's server seed. */
    protected fun recordResumePoint(point: ResumePoint?) {
        // The in-memory copy is authoritative for this process; only the file write is deferred.
        resumeSaver.submit(point)
        currentResumePoint = point
    }
}

package io.github.manuelrtsch.sidetrack.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import hrln.interactive.sidekit.sdk.media.RemoteArtwork
import io.github.manuelrtsch.sidetrack.AudioQuality
import io.github.manuelrtsch.sidetrack.DemoContent
import io.github.manuelrtsch.sidetrack.Episode
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.ServiceId
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.auth.SpotifyAuth
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentialStore
import io.github.manuelrtsch.sidetrack.auth.SpotifyCredentials
import io.github.manuelrtsch.sidetrack.bridge.NativeBridge
import io.github.manuelrtsch.sidetrack.bridge.SpotifyNative
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.playback.LibrespotPlaybackEngine
import io.github.manuelrtsch.sidetrack.playback.PlaybackController
import io.github.manuelrtsch.sidetrack.playback.PlaybackNotice
import io.github.manuelrtsch.sidetrack.playback.SpotifyAudioSink
import java.io.File
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Process-wide Spotify identity: the credential store and token refresh, not the UI. The ViewModel
 * observes [signedIn] and asks for a token when a gateway is connected.
 */
class SpotifySession(
    private val auth: SpotifyAuth = SpotifyAuth(NoopCredentialStore),
    private val tmpDir: String? = null,
    context: Context? = null,
    /**
     * Fixed catalog for demo builds, injected by :app because only it knows whether this build
     * carries a demo pack. Null in every normal build.
     */
    private val demo: DemoContent? = null,
    /**
     * The JNI bridge, injected so the native paths can be driven without librespot; every normal
     * build uses the real [NativeBridge].
     */
    private val native: SpotifyNative = NativeBridge,
    /**
     * Where [playback] and its transport fallbacks run: main, because the controller owns a platform
     * `MediaSession`. Tests inject a single-threaded dispatcher to drive those paths.
     */
    private val playbackContext: CoroutineContext = Dispatchers.Main.immediate
) : ServiceRuntime,
    NativePlaybackRuntime,
    ReconnectablePlaybackRuntime,
    PlaybackEntitlementRuntime,
    QualitySettingsRuntime,
    CacheRuntime {
    override val service: ServiceId = ServiceId.Spotify

    /**
     * Playlist editing needs the native transport; reads may fall back to the read-only Web API when
     * librespot's access point is unreachable. [writer] then returns null, and the UI must not offer
     * add/remove actions that cannot be sent.
     */
    override val capabilities: ServiceCapabilities
        get() = if (writer == null) {
            ServiceCapabilities.All.copy(
                supportsPlaylistEdit = false,
                supportsPlaylistRename = false,
                supportsPlaylistDelete = false
            )
        } else {
            ServiceCapabilities.All
        }

    // Read while the UI composes, so anything the store cannot answer counts as signed out: a device
    // that lost its keystore key still opens and offers sign-in.
    private val _signedIn =
        MutableStateFlow(runCatching { auth.hasCredentials() }.getOrDefault(false))
    override val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val appContext = context?.applicationContext
    private val audioCacheDir = appContext?.let { File(it.cacheDir, "spotify-audio") }
    private val cache = SpotifyCacheFiles(appContext, audioCacheDir)
    private val settingsStore = appContext?.let { PlaybackSettingsStore(it) }

    /** Null in tests and other context-free sessions; those are treated as online. */
    override val network: NetworkMonitor? = appContext?.let(::NetworkMonitor)
    override val isOnline: Boolean get() = network?.isOnline ?: true

    // Legacy file names: existing installs keep their queue and history.
    private val queueStore = appContext?.let {
        FileQueueStore(File(it.filesDir, "sidetracks-queue.bin"))
    }
    private val historyStore = appContext?.let {
        FileHistoryStore(File(it.filesDir, "sidetracks-history.bin"))
    }
    private val positionStore = appContext?.let {
        FilePositionStore(File(it.filesDir, "sidetracks-resume.bin"))
    }
    private val episodeProgressStore = appContext?.let {
        FileEpisodeProgressStore(File(it.filesDir, "sidetracks-episode-progress.bin"))
    }
    private val episodeMetaStore = appContext?.let {
        FileEpisodeMetaStore(File(it.filesDir, "sidetracks-episode-meta.bin"))
    }

    /** Writes the podcast state files without holding up the main thread. */
    private val storageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Where the last session stopped: the item and the offset, so reopening resumes it. */
    @Volatile override var resumePoint: ResumePoint? = runCatching {
        positionStore?.read()
    }.getOrNull()
        private set

    /** Per-episode podcast offsets, independent of the single-session resume point. */
    override val episodeProgress = EpisodeProgressRepository(
        load = { episodeProgressStore?.read().orEmpty() },
        save = { episodeProgressStore?.write(it) },
        saveScope = storageScope
    )

    /** Notes and identity for the episode a restored session puts back on the player. */
    override val episodeMeta = EpisodeMetaRepository(
        load = { episodeMetaStore?.read().orEmpty() },
        save = { episodeMetaStore?.write(it) },
        saveScope = storageScope
    )
    private val _settings = MutableStateFlow(
        runCatching { settingsStore?.read() }.getOrNull() ?: PlaybackSettings()
    )
    override val settings: StateFlow<PlaybackSettings> = _settings.asStateFlow()

    override val nativeAvailable: Boolean get() = native.isAvailable

    /** librespot is the player only while the bridge is loadable; otherwise Web API control wins. */
    override val drivesPlaybackEvents: Boolean get() = nativeAvailable

    /** One line per failed access-point connection, in a file the user can share. */
    private val connectDiagnostics by lazy { appContext?.let(::ConnectDiagnostics) }

    private val nativeGateway by lazy {
        NativeSpotifyGateway(
            native = native,
            settings = { _settings.value },
            networkAvailable = { isOnline },
            accessToken = { accessToken() },
            onConnectFailure = { reason -> connectDiagnostics?.record(reason) }
        )
    }
    val gateway: SpotifyGateway get() = nativeGateway

    private val webApi by lazy { SpotifyWebApi { accessToken() } }
    private val webCatalog by lazy { SpotifyWebCatalog(webApi) }

    /** Serializes a repair triggered by catalog reads, so parallel pages share one reconnect. */
    private val catalogSessionLock = Mutex()

    private val nativeCatalog by lazy {
        NativeSpotifyCatalog(native) { ensureCatalogSession() }
    }

    /**
     * A catalog read that finds the native session dead while a player is attached has to ask the
     * playback path to rebuild: the old session cannot be repaired in place. The native connect
     * keeps the current player until the replacement handshake succeeds, so a failed attempt does
     * not interrupt buffered audio. Once the network is back, the reconnect succeeds and reloads
     * the current item at its position.
     */
    private suspend fun ensureCatalogSession() {
        try {
            nativeGateway.ensureSession()
            return
        } catch (error: ServiceException) {
            if (error.failure != ServiceFailure.NotConnected || !isOnline) throw error
        }
        catalogSessionLock.withLock {
            // Another read may have repaired the transport while this one waited for the lock.
            try {
                nativeGateway.ensureSession()
                return
            } catch (error: ServiceException) {
                if (error.failure != ServiceFailure.NotConnected || !isOnline) throw error
            }
            repairCatalogSession()
            nativeGateway.ensureSession()
        }
    }

    /**
     * Rebuilds what the dead session owned. While audio is playing that means a forced reconnect
     * and a reload of the current item; if the replacement session cannot be reached the native
     * player is left untouched, so the buffered track keeps playing. While paused or empty there is
     * nothing audible to preserve, so the dead player is dropped and the read reconnects.
     */
    private suspend fun repairCatalogSession() {
        val current = playback.current
        val uri = current?.uri
        if (playback.isPlaying && current != null && uri != null) {
            SidetrackDebug.log("catalog read repairing a dead session; reloading ${current.id}")
            try {
                play(current.key, uri, playback.position.coerceAtLeast(0L), forceReconnect = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The old player is still attached when the connect failed; the read will report
                // the session loss and a later retry can try the replacement again.
                SidetrackDebug.log("catalog session repair could not reconnect", e)
            }
        } else {
            SidetrackDebug.log("catalog read dropping a dead session with no playback")
            nativeGateway.disconnect()
        }
    }

    val spotifyCatalog: SpotifyCatalog by lazy {
        // Demo builds serve a fixed catalog but play through the real account, so only the
        // read/write side is replaced.
        demo?.catalog()
            ?: if (nativeAvailable) {
                // Reads keep working over HTTPS when the network refuses librespot's access point
                // ([ResilientSpotifyCatalog]), but the stand-in is rate-limited: an empty library must
                // read as "browsing degraded", not as an account that lost its playlists.
                ResilientSpotifyCatalog(
                    nativeCatalog,
                    webCatalog,
                    onDegrade = {
                        playback.emitNotice(PlaybackNotice.BrowsingDegraded)
                    },
                    online = { isOnline }
                )
            } else {
                webCatalog
            }
    }

    /**
     * Null while reads are served by the Web API: that transport is read-only here, so the UI hides
     * the library actions instead of failing them one by one.
     */
    val spotifyWriter: SpotifyLibraryWriter? get() {
        val catalog = spotifyCatalog
        if (catalog is ResilientSpotifyCatalog) return catalog.takeUnless { it.degraded }
        return catalog as? SpotifyLibraryWriter
    }

    override val catalog: MediaCatalog by lazy {
        SpotifyMediaCatalog(spotifyCatalog) { capabilities }
    }
    override val writer: MediaLibraryWriter? get() = spotifyWriter?.let(::SpotifyMediaLibraryWriter)

    /** Process-wide queue and history so leaving Sidetrack does not forget what is playing. */
    override val queue = QueueRepository(
        // The queue file holds the whole upcoming list but not an episode's notes and publishing
        // number; the metadata cache has them.
        load = { queueStore?.read()?.let(episodeMeta::hydrate) ?: QueueRepository.Snapshot() },
        save = { queueStore?.write(it) },
        saveScope = storageScope
    )

    /**
     * True between [haltPlayback] and the next start. Native events are polled on a background
     * thread, so a "stopped" event arriving after the close path would clear the queue it keeps.
     */
    @Volatile override var halting = false
        private set

    /**
     * librespot emits one "stopped" event for the halt command itself, and a recreated ViewModel can
     * receive it seconds later, after the app was reopened and resumed. The guard remembers the
     * halted play request so that echo is consumed without swallowing a genuine new stop.
     */
    private val haltStop = HaltStopGuard(HALT_STOP_GRACE_MS)

    @Volatile private var currentPlayRequestId = -1L

    @Volatile private var currentPlayRequestUri: String? = null

    override val history = HistoryRepository(
        load = { historyStore?.read().orEmpty() },
        save = { historyStore?.write(it) },
        saveScope = storageScope
    )

    private val playbackScope = CoroutineScope(SupervisorJob() + playbackContext)
    override val playback: PlaybackController by lazy {
        val sink = SpotifyAudioSink(native, playbackScope)
        val engine = LibrespotPlaybackEngine(
            gateway = nativeGateway,
            audio = sink,
            eventSource = { if (nativeAvailable) native.pollEvent() else null }
        )
        PlaybackController(
            engine = engine,
            scope = playbackScope,
            context = appContext
        ).also { player ->
            // A silent drain cannot repair itself: restarting the native player needs the gateway and
            // a fresh token, which live here.
            player.onStalled = { recovery.recover(it) }
            // Adopt transport actions when no ViewModel is attached; a live ViewModel installs its
            // own and clears them in onCleared().
            player.fallbackNext = { transport.skipNext() }
            player.fallbackPrevious = { transport.skipPrevious() }
            player.fallbackResume = { recovery.startRestoredItem() }
            player.onStopped = { queue.stop() }
        }
    }

    private val recovery by lazy {
        SpotifyStallRecovery(playback, playbackScope, queue, online = network?.online) {
                key,
                uri,
                position,
                reconnect
            ->
            play(key, uri, position, forceReconnect = reconnect)
        }
    }

    private val transport by lazy {
        SpotifyTransportCommands(playback, playbackScope, queue, history, { key, uri, position ->
            play(key, uri, position)
        }) { halting = false }
    }

    /**
     * The account's plan, or null while it is unknown. Read once per session: it decides whether a
     * refusal is about the item or about the account, and it is never the reason to stop playback
     * by itself.
     */
    @Volatile
    private var accountProduct: String? = null

    @Volatile
    private var planRead = false

    override val playbackEntitled: Boolean
        get() = accountProduct?.let { it.equals("premium", ignoreCase = true) } != false

    /**
     * Reads the plan once per session. A failure leaves it unknown rather than counting as free:
     * an unreadable answer must not stop playback that works.
     *
     * The playback transport already knows: librespot parses the `ProductInfo` packet during login
     * and keeps its attributes on the session, so the plan is a local read. `GET /me` is only the
     * fallback for a session that has not received the packet yet, because it is a separate,
     * rate-limited quota — a 429 there used to be the first thing every session logged.
     */
    private suspend fun readAccountPlan() {
        if (planRead) return
        planRead = true
        val nativePlan = if (nativeAvailable) {
            runCatching { native.accountType() }.getOrNull()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        if (nativePlan != null) {
            accountProduct = nativePlan
            SidetrackDebug.log("account plan=$nativePlan (session attributes)")
            connectDiagnostics?.record("account plan=$nativePlan")
            return
        }
        val account = runCatching { webApi.account() }.getOrElse {
            SidetrackDebug.log("account plan unavailable", it)
            return
        }
        accountProduct = account.product
        SidetrackDebug.log("account plan=${account.product ?: "unknown"} (web api)")
        connectDiagnostics?.record(
            "account ${account.displayName ?: account.id.orEmpty()} plan=${account.product ?: "unknown"}"
        )
    }

    /**
     * Rebuilds the access point for a load that was refused. A refusal is very often a connection
     * that died quietly: librespot keeps answering `Unavailable` on it for every track long after
     * the socket stopped working, and only notices much later. The stall path already rebuilds for
     * that reason, so a refusal does the same before it gives up on the item.
     */
    override suspend fun reconnectPlayback() {
        SidetrackDebug.log("reconnectPlayback: rebuilding the access point after a refusal")
        connectForPlayback(forceReconnect = true)
    }

    init {
        demo?.seed(history, queue)
        if (nativeAvailable) {
            tmpDir?.let(native::setTmpDir)
            audioCacheDir?.let { native.setCacheDir(it.absolutePath, AUDIO_CACHE_LIMIT_BYTES) }
            native.initialize()
        }
    }

    override suspend fun signIn(input: AuthInput) {
        val browser = input as? AuthInput.Browser
            ?: throw IllegalArgumentException("Spotify needs a browser sign-in")
        auth.signIn(browser.openBrowser)
        _signedIn.value = true
        // The plan is not read here: it lives on the session, which does not exist until the first
        // start connects one, and asking the Web API before that is the request this replaced.
    }

    override fun signOut() {
        rememberPosition(clear = true)
        queue.stop()
        history.clear()
        episodeProgress.clearAll()
        episodeMeta.clearAll()
        playback.clearSleepTimer()
        if (nativeAvailable) {
            playback.setNowPlaying(null)
            playback.pause()
            // Stop the decoder first: waiting for the coroutine below leaves a window where the track
            // keeps playing after the credentials are gone.
            native.stop()
            playbackScope.launch { ignoreFailure { playback.disconnect() } }
        } else {
            nativeGateway.reset()
            native.disconnect()
        }
        auth.clear()
        clearCaches()
        // The next sign-in is another account, whose plan is not this one's.
        accountProduct = null
        planRead = false
        _signedIn.value = false
    }

    /**
     * Bounded so a stalled access-point handshake cannot leave the play button stuck forever.
     *
     * The wait is bounded, the work is not: [NativeSpotifyGateway.connectPass] owns the blocking
     * native call, so the timeout cancels only this `await`. It used to wrap the whole call, which
     * made `withTimeoutOrNull` wait for its own cancelled child to unwind — a 25 s timeout returned
     * after 31 s, and the retry dialled the access point a second time instead of joining the first
     * attempt. The pass finishes in the background either way, so the recovery that follows finds a
     * connected session.
     */
    private suspend fun connectForPlayback(forceReconnect: Boolean = false): Boolean {
        val pass = nativeGateway.connectPass(forceReconnect)
        val rebuilt = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { pass.await() }
        if (rebuilt == null) {
            SidetrackDebug.log(
                "connectForPlayback timed out after ${CONNECT_TIMEOUT_MS}ms " +
                    "(pass still running=${pass.isActive})"
            )
            if (!isOnline) {
                throw SpotifyGatewayException(
                    SpotifyFailure.Network,
                    "No internet connection"
                )
            }
            throw SpotifyGatewayException(
                SpotifyFailure.NotConnected,
                "Playback connection timed out"
            )
        }
        SidetrackDebug.log("connectForPlayback rebuilt=$rebuilt")
        return rebuilt
    }

    suspend fun play(
        key: MediaKey,
        uri: String,
        positionMs: Long = 0L,
        gapless: Boolean = false,
        forceReconnect: Boolean = false,
        headers: Map<String, String> = emptyMap()
    ) {
        SidetrackDebug.log(
            "session.play begin key=${key.encode()} uri=$uri positionMs=$positionMs gapless=$gapless forceReconnect=$forceReconnect"
        )
        // A new start supersedes the close path, even with the old player's stopped event still queued.
        halting = false
        connectForPlayback(forceReconnect)
        // Once per session, after the connect and before the first load: a restored session never
        // signed in again, and the plan is what tells a refusal about the item from a refusal
        // about the account. It has to follow the connect because the answer is the session's own
        // login attributes; it is awaited rather than fetched in the background so the first
        // refusal cannot arrive while the answer is still on the wire.
        readAccountPlan()
        SidetrackDebug.log("session.play connected; starting playback")
        val keepAudioSink = gapless && _settings.value.gapless && positionMs == 0L
        withContext(playbackContext) {
            playback.start(key, uri, positionMs, keepAudioSink, headers)
        }
        preloadNext()
        SidetrackDebug.log("session.play returned")
    }

    /** [ServiceRuntime] entry point: the catalog resolves the item's playback detail. */
    override suspend fun play(item: MediaItem, positionMs: Long, gapless: Boolean) {
        val source = catalog.resolvePlaybackSource(item)
        play(item.key, source.uri, positionMs, gapless, headers = source.headers)
    }

    /** Warms the next queue item so the automatic transition does not have to fetch it cold. */
    private fun preloadNext() {
        val next = queue.snapshot.upcoming.firstOrNull()?.uri ?: return
        playbackScope.launch {
            runCatching { nativeGateway.preload(next) }
                .onFailure { SidetrackDebug.log("preload failed", it) }
        }
    }

    override suspend fun resume(): Boolean {
        halting = false
        val rebuilt = connectForPlayback()
        // A rebuilt session starts from an empty native player: reload the current item rather than
        // ask it to resume a track it no longer has.
        val current = playback.current
        val uri = current?.uri
        return if (rebuilt && current != null && uri != null) {
            withContext(playbackContext) { playback.start(current.key, uri, playback.position) }
            true
        } else {
            withContext(playbackContext) { playback.resume() }
        }
    }

    override suspend fun seek(positionMs: Long) = playback.seek(positionMs)

    override fun pause() {
        rememberPosition()
        playback.pause()
    }

    suspend fun accessToken(): String? = auth.accessToken()

    override fun setAudioQuality(quality: AudioQuality) {
        if (quality == _settings.value.audioQuality) return
        _settings.update { it.copy(audioQuality = quality) }
        settingsStore?.write(_settings.value)
        applyAudioSettings()
    }

    override fun setNormalization(enabled: Boolean) {
        if (enabled == _settings.value.normalization) return
        _settings.update { it.copy(normalization = enabled) }
        settingsStore?.write(_settings.value)
        applyAudioSettings()
    }

    override fun setGapless(enabled: Boolean) {
        if (enabled == _settings.value.gapless) return
        _settings.update { it.copy(gapless = enabled) }
        settingsStore?.write(_settings.value)
        applyAudioSettings()
    }

    override fun setAutoplay(enabled: Boolean) {
        _settings.update { it.copy(autoplay = enabled) }
        settingsStore?.write(_settings.value)
    }

    /**
     * Audio settings live in librespot's PlayerConfig, so an existing player must be rebuilt. Playback
     * keeps its item, position and pause state; a player never created picks the settings up later.
     */
    private fun applyAudioSettings() {
        if (!nativeAvailable) return
        playbackScope.launch {
            runCatching { playback.reconfigure() }
                .onFailure { SidetrackDebug.log("applyAudioSettings failed", it) }
        }
    }

    override fun togglePlayback() {
        if (playback.isActive) {
            playback.pause()
        } else {
            playbackScope.launch { ignoreFailure { resume() } }
        }
    }

    override fun stopPlayback() {
        halting = false
        rememberEpisodeProgress()
        rememberPosition(clear = true)
        queue.stop()
        playbackScope.launch { ignoreFailure { playback.stop() } }
    }

    /**
     * Writes the resume point: the current item and its offset. [clear] wipes it instead, for the
     * paths that end playback on purpose (sign out, the notification's Stop action).
     */
    private fun rememberPosition(clear: Boolean = false) {
        val point = if (clear) {
            null
        } else {
            playback.current?.let { ResumePoint(it.key, playback.position.coerceAtLeast(0L)) }
        }
        positionStore?.write(point)
        resumePoint = point
    }

    /**
     * Halts the audio and keeps everything else: closing Sidetrack silences the player, while
     * [queue] persists the queue, history and selected track for the next launch. [halting] tells a
     * late "stopped" event not to clear that queue.
     */
    override fun haltPlayback() {
        halting = true
        rememberEpisodeProgress()
        val uri = playback.current?.uri
        // Only trust the id when the events it came from describe this track: a queued event for the
        // previous track must not make the halt echo look like a different generation.
        val id =
            currentPlayRequestId.takeIf {
                uri != null &&
                    uri.equals(currentPlayRequestUri, ignoreCase = true)
            }
                ?: -1L
        haltStop.arm(uri, id, SystemClock.elapsedRealtime())
        rememberPosition()
        playbackScope.launch { ignoreFailure { playback.stop(keepQueue = true) } }
    }

    /** Saves the current podcast offset when the app closes or the notification stops playback. */
    private fun rememberEpisodeProgress() {
        val current = playback.current as? Episode ?: return
        episodeProgress.record(current.id, playback.position, current.durationMs)
    }

    /** Remembers the player generation currently reporting events and, when present, its track. */
    override fun notePlayRequest(id: Long, uri: String?) {
        if (id < 0L) return
        currentPlayRequestId = id
        if (uri != null) currentPlayRequestUri = uri
    }

    /**
     * Consumes the "stopped" event produced by [haltPlayback], returning true when it belongs to that
     * halted player, so the caller can ignore an echo from the generation that was closed.
     */
    override fun consumeHaltStop(uri: String?, playRequestId: Long): Boolean =
        haltStop.consume(uri, playRequestId, SystemClock.elapsedRealtime())

    /** Advances the queue from the notification or lock screen when no ViewModel is attached. */
    fun skipNext() = transport.skipNext()

    /** Restarts the current item past [RESTART_THRESHOLD_MS], otherwise steps back in the history. */
    fun skipPrevious() = transport.skipPrevious()

    /**
     * Drops everything [cacheSizeBytes] counts: librespot's audio and the account's artwork.
     * Clearing only the audio left the Settings action reporting a cache it had just emptied, and
     * every Media3-backed runtime already clears both here.
     */
    override suspend fun clearAudioCache() = withContext(Dispatchers.IO) { cache.clear() }

    /** Artwork and audio bytes currently held on disk. */
    override suspend fun cacheSizeBytes(): Long = withContext(Dispatchers.IO) { cache.sizeBytes() }

    /** Sign-out and the Settings action both drop artwork and audio; credentials are separate. */
    override fun clearCaches() = cache.clear()

    private companion object {
        /** Slightly longer than the native connect timeout, so its specific error wins. */
        const val CONNECT_TIMEOUT_MS = 25_000L

        /** Upper bound for the audio cache; librespot evicts least-recently-used entries. */
        const val AUDIO_CACHE_LIMIT_BYTES = 1L shl 30

        /** How long a close-path "stopped" event may still be waiting in the player queue. */
        const val HALT_STOP_GRACE_MS = 15_000L
    }

    private object NoopCredentialStore : SpotifyCredentialStore {
        override fun read(): SpotifyCredentials? = null
        override fun save(credentials: SpotifyCredentials) = Unit
        override fun clear() = Unit
    }
}

package io.github.manuelrtsch.sidetrack.playback

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.session.MediaSession
import android.os.SystemClock
import io.github.manuelrtsch.sidetrack.ARTWORK_CACHE_PX
import io.github.manuelrtsch.sidetrack.MediaItem
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.data.ArtworkAccess
import io.github.manuelrtsch.sidetrack.data.ArtworkImages
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.mediaTextOrNull
import io.github.manuelrtsch.sidetrack.nextChapterStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-scoped playback owner: the media session, the foreground notification, audio focus and
 * the sleep timer outlive the activity and its screens.
 *
 * The pipeline behind it is replaceable ([PlaybackEngine]), and the notification is app-owned:
 * rather than depending on a concrete service, the controller asks the app-installed
 * [PlaybackNotificationHooks] to refresh or start it. Overridable per instance for tests.
 *
 * Main-thread only, like [MediaSessionOwner]; long-running engine work runs on [scope].
 */
class PlaybackController(
    val engine: PlaybackEngine,
    private val scope: CoroutineScope,
    private val registry: MediaSessionRegistry = MediaSessions,
    private val context: Context? = null,
    /** Monotonic clock seam: the sleep timer's deadline math is the only consumer. */
    private val elapsedTime: () -> Long = { SystemClock.elapsedRealtime() },
    /** Rebuilds the notification for a state-only change, such as a sleep-timer tick. */
    private val notifyRefresh: (
        Context,
        PlaybackController
    ) -> Unit = { c, p -> PlaybackNotificationHooks.refresh(c, p) },
    /** Starts or brings the notification in line with the player. */
    private val notifySync: (
        Context,
        PlaybackController
    ) -> Unit = { c, p -> PlaybackNotificationHooks.sync(c, p) }
) : MediaSessionOwner {
    override val sessionId = "sidetrack"
    override val notificationChannelId = PlaybackNotificationHooks.CHANNEL_ID
    override val notificationId = PlaybackNotificationHooks.NOTIFICATION_ID

    @Volatile
    private var playing = false

    @Volatile
    private var positionMs = 0L

    @Volatile
    var current: MediaItem? = null
        private set

    /** The queue the platform session advertises, so lock-screen transport has a real list. */
    private var queueItems: List<MediaItem> = emptyList()

    /**
     * The resolved source for [current]. HTTP services keep their stream URL and auth headers
     * here; a service's source is just its URI. [reconfigure] reloads this, not the item's URI.
     */
    @Volatile
    var currentSource: PlaybackSource? = null
        private set

    val position: Long get() = positionMs

    /** Whether audio is expected to be coming out of the speaker right now. */
    val isPlaying: Boolean get() = playing

    /**
     * How many transport commands have been issued. A recovery that is waiting for the network
     * captures this and gives up when it moved: pressing pause, play or next, or starting another
     * item, is a decision that a later retry must not override.
     */
    val transportGeneration: Long get() = commands.generation

    private val _notice = MutableStateFlow<PlaybackNotice?>(null)

    /**
     * Transient message the UI should surface about playback upkeep ("Reconnecting…" after a
     * stall). Latest wins; there is nothing to queue.
     */
    val notice: StateFlow<PlaybackNotice?> = _notice.asStateFlow()

    private val _buffering = MutableStateFlow(false)

    /** True while the engine has no audio for the current position. */
    val buffering: StateFlow<Boolean> = _buffering.asStateFlow()

    /**
     * The sleep timer lives on the process-wide player, not the ViewModel, so backing out of
     * Sidetrack cannot silently cancel it. [SleepTimerPlan] owns the countdown and the ramp;
     * the controller keeps the player-touching half.
     */
    private val sleepPlan: SleepTimerPlan = SleepTimerPlan(
        scope = scope,
        applyGain = { engine.setVolume(it) },
        playing = { playing },
        elapsedTime = elapsedTime,
        itemDurationMs = { current?.durationMs },
        positionMs = { positionMs },
        currentChapterEndMs = { currentChapterEndMs() },
        pauseAtSilence = { pauseInternal(abandonFocus = true, restoreFade = false) }
    )

    val sleepTimer: StateFlow<SleepTimerState> = sleepPlan.state

    @Volatile
    var notificationArt: Bitmap? = null
        private set

    override val isActive: Boolean get() = playing

    /**
     * Queue ops live in the ViewModel so its screen state stays in sync; when it is gone,
     * [fallbackNext]/[fallbackPrevious] keep the notification and lock-screen transport working by
     * advancing the process-wide queue.
     *
     * librespot 0.8 has no shuffle/repeat setters: the queue repository owns those.
     */
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null
    var onSeek: ((Long) -> Unit)? = null

    /**
     * A play command arrived with nothing loaded, so there is no source to resume. The owner has
     * to start the current item instead; the player cannot invent one.
     */
    var onResumeWithoutSource: (() -> Unit)? = null
    var fallbackNext: (() -> Unit)? = null
    var fallbackPrevious: (() -> Unit)? = null

    /** [onResumeWithoutSource] for a process with no ViewModel attached. */
    var fallbackResume: (() -> Unit)? = null

    /**
     * Recovery for a pipeline that went silent, installed by the session that owns the native
     * player: only the gateway owner can reconnect a dead librespot session.
     */
    var onStalled: ((Long) -> Unit)? = null

    /** Lets the process owner clear queue state whenever playback is stopped from any control. */
    var onStopped: (() -> Unit)? = null

    private var artJob: Job? = null

    private val sessionBinder = PlaybackSessionBinder(
        context,
        onPlay = { scope.launch { ignoreFailure { resume() } } },
        onPause = { pause() },
        onNext = { requestNext() },
        onPrevious = { requestPrevious() },
        onSeekTo = { requestSeek(it) },
        onStop = { scope.launch { ignoreFailure { stop() } } }
    )

    private val noisy = NoisyAudioGuard(context) { onAudioBecomingNoisy() }

    /** The last play/pause intent, so a stale native event cannot override a fresh command. */
    private val commands: CommandExpectation = CommandExpectation(elapsedTime)

    /** Headphones unplugged: pause rather than play out loud. */
    fun onAudioBecomingNoisy() = pause()

    private val focus = context?.let {
        AudioFocus(
            it,
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
            onPause = { pauseInternal(abandonFocus = false) },
            onResume = { scope.launch { ignoreFailure { resume() } } }
        )
    }

    val sessionToken: MediaSession.Token? get() = sessionBinder.token

    init {
        engine.onFailure = ::onAudioStalled
        scope.launch {
            // A paused player is not loading anything the user waits for: the sink reports a
            // starvation when a seek while paused leaves it with no PCM, and the bar then said
            // "Loading" over a track that was deliberately stopped.
            engine.state.collect { state ->
                _buffering.value = state.isPlaying && state.isBuffering
            }
        }
        // A tick only rebuilds the notification; the refresh path deliberately does not publish().
        if (context != null) {
            scope.launch {
                sleepTimer.collect { notifyRefresh(context, this@PlaybackController) }
            }
        }
    }

    /** Registers once so starting local Music can pause this owner even before the first track. */
    fun register() = registry.register(this)

    /**
     * Takes the session for a transport command: records the intent, registers the owner, asks
     * for focus, then marks the session active. False when focus denies, in which case nothing
     * was claimed.
     */
    private fun claimSession(command: String): Boolean {
        commands.expect(isPlaying = true)
        register()
        if (focus?.request() == false) {
            SidetrackDebug.log("$command aborted: audio focus denied")
            commands.clear()
            return false
        }
        registry.activate(this)
        playing = true
        return true
    }

    /** Gives the session back when a command never reached the player. */
    private fun releaseSession() {
        commands.clear()
        playing = false
        focus?.abandon()
        registry.deactivate(this)
        publish()
    }

    fun emitNotice(notice: PlaybackNotice?) {
        _notice.value = notice
    }

    /**
     * Called by the engine on its drain thread when no PCM arrived for the stall budget; hops to
     * the main thread, which owns the player's state and the media session.
     */
    internal fun onAudioStalled(error: Throwable) {
        SidetrackDebug.log("audio stalled", error)
        scope.launch { handleAudioStalled() }
    }

    /**
     * A silent drain looks like playback in the media session, so the session is marked paused and
     * handed back for a reconnect; otherwise the user sees a running player and hears nothing.
     */
    private fun handleAudioStalled() {
        if (!playing) return
        sleepPlan.cancelFade()
        playing = false
        publish()
        emitNotice(PlaybackNotice.Reconnecting)
        val recover = onStalled
        if (recover != null) {
            recover(positionMs)
        } else {
            scope.launch { ignoreFailure { engine.stop() } }
        }
    }

    fun setSleepTimer(minutes: Int) = sleepPlan.set(minutes)

    fun setSleepTimerEndOfTrack() = sleepPlan.setEndOfTrack()

    fun setSleepTimerEndOfChapter() = sleepPlan.setEndOfChapter()

    /**
     * The end of the chapter [positionMs] sits in: the next chapter's start, or the item's end on
     * the last chapter. Null when the item carries no chapters.
     */
    private fun currentChapterEndMs(): Long? {
        val item = current ?: return null
        val chapters = item.chapters
        if (chapters.isEmpty()) return null
        return chapters.nextChapterStart(positionMs) ?: item.durationMs
    }

    fun clearSleepTimer() = sleepPlan.clear()

    /**
     * Called by the ViewModel when librespot reports the end of a track. Returns true once when
     * the end-of-track mode consumed the event, so normal repeat/advance must not run.
     */
    fun consumeEndOfTrackTimer(): Boolean = sleepPlan.consumeEndOfTrack()

    fun setNowPlaying(item: MediaItem?, position: Long = 0L, source: PlaybackSource? = null) {
        if (item != null &&
            item.id != current?.id
        ) {
            sleepPlan.itemStarted(item.chapters.isNotEmpty())
        }
        current = item
        currentSource = source ?: item?.uri?.let { PlaybackSource(item.key.encode(), it) }
        positionMs = position
        engine.updatePosition(position)
        artJob?.cancel()
        notificationArt = null
        sessionBinder.setQueue(queueItems, current)
        sessionBinder.updateMetadata(current, notificationArt)
        publish()
        val artUrl = item?.artUrl.mediaTextOrNull()
        if (artUrl != null && context != null) {
            artJob = scope.launch {
                val bitmap = try {
                    ArtworkImages.load(
                        context,
                        artUrl,
                        ARTWORK_CACHE_PX,
                        ARTWORK_CACHE_PX,
                        ArtworkAccess.current()
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (current?.id == item?.id) {
                    notificationArt = bitmap
                    sessionBinder.clearMetadataThrottle()
                    sessionBinder.updateMetadata(current, notificationArt)
                    publish()
                }
            }
        }
    }

    /** Mirrors native player events into the media session and notification. */
    fun updateState(isPlaying: Boolean, position: Long) {
        playing = isPlaying
        if (isPlaying) {
            sleepPlan.playbackStarted()
        } else {
            sleepPlan.playbackPaused()
        }
        positionMs = position
        engine.updateState(isPlaying, position)
        sleepPlan.positionChanged()
        publish()
    }

    /**
     * Keeps the owner and the media session on the UI clock's position. Metadata is not re-sent;
     * the binder throttles the state write.
     */
    fun updatePosition(position: Long) {
        positionMs = position
        engine.updatePosition(position)
        sleepPlan.positionChanged()
        sessionBinder.publishPosition(position, playing)
    }

    /**
     * Replaces the queue the platform session shows and marks [current] as its active item. Only
     * a changed queue triggers a state write here; a track change publishes in [setNowPlaying].
     */
    fun setSessionQueue(items: List<MediaItem>, current: MediaItem?) {
        queueItems = items
        if (sessionBinder.setQueue(items, current)) publish()
    }

    /** Whether a native playing/paused event still matches the user's latest intent. */
    fun shouldApplyEvent(isPlaying: Boolean): Boolean = commands.shouldApply(isPlaying)

    /**
     * [keepAudioSink] is set for a gapless automatic transition: librespot has already pre-buffered
     * the track, so tearing down the AudioTrack here would create the gap the setting removes.
     */
    suspend fun start(
        key: MediaKey,
        uri: String,
        positionMs: Long,
        keepAudioSink: Boolean = false,
        headers: Map<String, String> = emptyMap(),
        replayGainDb: Float? = null
    ) {
        SidetrackDebug.log(
            "start key=${key.encode()} uri=$uri positionMs=$positionMs keepAudioSink=$keepAudioSink gainDb=$replayGainDb"
        )
        val source = PlaybackSource(
            id = key.encode(),
            uri = uri,
            headers = headers,
            replayGainDb = replayGainDb
        )
        currentSource = source
        sleepPlan.beginTrack()
        if (!claimSession("start")) return
        this.positionMs = positionMs
        publish()
        try {
            engine.start(source, positionMs, keepAudioSink)
        } catch (t: Throwable) {
            SidetrackDebug.log("start failed", t)
            releaseSession()
            throw t
        }
        sleepPlan.playbackStarted()
    }

    /**
     * Warms the player's next item without touching what is sounding. Called by the runtime after a
     * start, so the gapless seam has something to hand over to.
     */
    suspend fun preload(afterUri: String, source: PlaybackSource) {
        if (!playing) return
        engine.preload(afterUri, source)
    }

    /** Drops the player's preview, used when the queue or the gapless preference stops wanting one. */
    fun clearPreload() = engine.clearPreload()

    suspend fun resume(): Boolean {
        SidetrackDebug.log("resume")
        if (current == null) {
            // A cold process restores the queue but not the native player, so a transport command
            // would resume nothing and deliver silence. Starting the item belongs to the queue
            // owner; this only reports whether anyone could do it.
            val start = onResumeWithoutSource ?: fallbackResume
            SidetrackDebug.log("resume without source restarted=${start != null}")
            start?.invoke()
            return start != null
        }
        // A resume during the timer's ramp is a user decision: cancel the fade at unity first.
        sleepPlan.cancelFade()
        if (!claimSession("resume")) return false
        publish()
        val started = try {
            engine.resume(positionMs)
        } catch (t: Throwable) {
            // A throw means the command never reached the player, so the intent must not linger.
            releaseSession()
            throw t
        }
        if (started) sleepPlan.playbackStarted()
        if (!started) {
            // An engine that cannot deliver audio has not earned the session or the focus request:
            // leaving the registry on a silent owner contradicts what [MediaSessionRegistry.active]
            // means, and holding focus keeps the app that just paused for us paused.
            releaseSession()
            return false
        }
        return true
    }

    fun togglePlayPause() {
        if (playing) pause() else scope.launch { ignoreFailure { resume() } }
    }

    override fun pause() = pauseInternal(abandonFocus = true)

    /**
     * Pauses where the queue ends, keeping whatever the fade left. Restoring unity first would
     * undo the tail it just played: the item is over, so its last buffer must not come back loud.
     */
    fun pauseAtQueueEnd() = pauseInternal(abandonFocus = true, restoreFade = false)

    /**
     * A transient focus loss keeps the request held so [AudioFocus] can resume us; an explicit
     * pause gives it back.
     */
    private fun pauseInternal(abandonFocus: Boolean, restoreFade: Boolean = true) {
        SidetrackDebug.log("pauseInternal abandonFocus=$abandonFocus")
        if (restoreFade) sleepPlan.cancelFade()
        // The UI clock owns the position: the decoder's `paused` event is ahead by the PCM buffer.
        playing = false
        sleepPlan.playbackPaused()
        _buffering.value = false
        commands.expect(isPlaying = false)
        if (abandonFocus) focus?.abandon()
        registry.deactivate(this)
        publish()
        engine.invalidateCommands()
        scope.launch { ignoreFailure { engine.pause() } }
    }

    suspend fun seek(positionMs: Long) {
        sleepPlan.seekMoved()
        this.positionMs = positionMs
        publish()
        engine.seek(positionMs)
    }

    fun requestSeek(positionMs: Long) {
        val callback = onSeek
        if (callback !=
            null
        ) {
            callback(positionMs)
        } else {
            scope.launch { ignoreFailure { seek(positionMs) } }
        }
    }

    fun requestNext() = (onNext ?: fallbackNext)?.invoke()

    fun requestPrevious() = (onPrevious ?: fallbackPrevious)?.invoke()

    /** Rebuilds the player after an audio-setting change, reloading the item where it stood. */
    suspend fun reconfigure() {
        val item = current
        val source = currentSource
            ?: item?.uri?.let { PlaybackSource(id = item.key.encode(), uri = it) }
        val position = positionMs
        val wasPlaying = playing
        SidetrackDebug.log(
            "reconfigure uri=${source?.uri} positionMs=$position wasPlaying=$wasPlaying"
        )
        val rebuilt = engine.reconfigure(source, position, wasPlaying)
        if (!rebuilt) {
            // A bitrate or normalization change that does nothing and says nothing reads as a
            // broken control; it is applied at the next moment the sink is silent.
            if (engine.reconfigureDeferred) {
                SidetrackDebug.log("reconfigure deferred; telling the user")
                emitNotice(PlaybackNotice.ReconfigureDeferred)
            }
            return
        }
        playing = wasPlaying
        publish()
    }

    /**
     * Ends playback. [keepQueue] leaves the queue, history and selected track alone: a close must
     * silence the audio, but the next launch should still find what was playing.
     */
    suspend fun stop(keepQueue: Boolean = false) {
        clearSleepTimer()
        playing = false
        _buffering.value = false
        commands.expect(isPlaying = false)
        focus?.abandon()
        registry.deactivate(this)
        engine.invalidateCommands()
        engine.stop()
        sessionBinder.markStopped()
        current = null
        currentSource = null
        notificationArt = null
        artJob?.cancel()
        if (!keepQueue) onStopped?.invoke()
        publish()
    }

    suspend fun disconnect() {
        stop()
        engine.disconnect()
        sessionBinder.release()
    }

    /** One engine event, or null when nothing has happened since the last poll. */
    suspend fun pollEvent(): PlaybackEvent? = engine.pollEvent()

    /**
     * End-of-track notifications that do not consume [pollEvent], so a provider can report a
     * finished item without competing with the ViewModel for the event queue.
     */
    val ended: Flow<String?> get() = engine.ended

    private fun publish() {
        // HTTP services keep their stream URL on the source and leave the item's uri null, so
        // logging only the item said `current=null` for every Jellyfin and Plex publish.
        SidetrackDebug.log {
            "publish playing=$playing positionMs=$positionMs " +
                "current=${currentSource?.uri ?: current?.uri}"
        }
        sessionBinder.publish(current, playing, positionMs, notificationArt)
        noisy.update(playing)
        context?.let { notifySync(it, this) }
    }
}

package io.github.manuelrtsch.sidetrack.playback

import android.os.Handler
import android.os.Looper
import io.github.manuelrtsch.sidetrack.SidetrackDebug
import io.github.manuelrtsch.sidetrack.ignoreFailure
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The player states [Media3PlaybackEngine] cares about, independent of ExoPlayer's constants. */
enum class Media3PlayerStatus { Idle, Buffering, Ready, Ended }

/**
 * The small slice of a Media3 player the engine needs.
 *
 * Keeping this as an interface does two things: the engine can be unit-tested without an Android
 * audio device, and the ExoPlayer-specific code stays in [ExoPlayerMedia3Player]. Implementations
 * must be used from the thread that created them (the main thread for ExoPlayer).
 */
interface Media3Player {
    var listener: Media3PlayerListener?

    /** Replaces the current item and starts preparing it. */
    fun prepare(source: PlaybackSource, startPositionMs: Long, playWhenReady: Boolean)

    /**
     * Appends [source] behind the item whose URI is [afterUri], replacing any previous preview.
     * Does nothing when that item is no longer the one loaded, which is how a preload that lost a
     * race with a new start is dropped.
     */
    fun preload(afterUri: String, source: PlaybackSource) = Unit

    /** Drops the preview after the current item, for a queue or preference that no longer has one. */
    fun clearPreload() = Unit

    /** Sets the player's output multiplier, 0..1, without touching the item's gain stage. */
    fun setVolume(multiplier: Float) = Unit

    /** The item the player holds now, or null before the first prepare. */
    val currentUri: String? get() = null

    fun play()
    fun pause()
    fun stop()
    fun seekTo(positionMs: Long)
    fun release()

    val isPlaying: Boolean
    val currentPositionMs: Long
    val status: Media3PlayerStatus

    /**
     * Whether the player means to play, which it can while nothing is sounding.
     *
     * ExoPlayer's [isPlaying] is false during a refill after a seek even though it still wants to
     * play, so the engine needs the intent to tell a stall apart from a pause.
     */
    val playWhenReady: Boolean
}

/** Player callbacks, already translated out of ExoPlayer's listener vocabulary. */
interface Media3PlayerListener {
    fun onStatusChanged(status: Media3PlayerStatus)
    fun onIsPlayingChanged(isPlaying: Boolean)
    fun onPositionDiscontinuity(positionMs: Long)
    fun onPlayerError(error: Throwable)

    /**
     * The player moved to [source] by itself at the end of the previous item.
     *
     * This is the gapless seam: the next track is already sounding, so the owner has to move the
     * queue on without preparing anything.
     */
    fun onItemTransition(source: PlaybackSource) = Unit
}

/**
 * [PlaybackEngine] over Media3/ExoPlayer for HTTP music services (Navidrome and friends).
 *
 * The native engine keeps [LibrespotPlaybackEngine]; this engine never sees a native URI and librespot
 * never sees an HTTP stream. The controller, media session, notification, audio focus and sleep
 * timer are shared and unchanged.
 *
 * [PlaybackSource.headers] are applied to every request the player makes, so an authenticated
 * stream URL does not have to carry its token in the query string.
 */
class Media3PlaybackEngine(private val playerFactory: () -> Media3Player) : PlaybackEngine {
    private val _state = MutableStateFlow(PlaybackEngineState())
    override val state: StateFlow<PlaybackEngineState> = _state.asStateFlow()

    /** End-of-track observers; the event queue still belongs to the ViewModel (see [PlaybackEngine]). */
    private val _ended = MutableSharedFlow<String?>(extraBufferCapacity = 1)
    override val ended: Flow<String?> = _ended.asSharedFlow()

    override var onFailure: (Throwable) -> Unit = {}

    /** Serializes rebuilds so two settings toggles cannot install an old player last. */
    private val reconfigureLock = Mutex()

    private val events = ConcurrentLinkedQueue<PlaybackEvent>()

    private var player: Media3Player? = null

    /** Kept here so a player rebuilt during a fade starts on the ramp's current value. */
    @Volatile
    private var volume = 1f

    /** The source the current player was prepared with; events carry its URI. */
    @Volatile
    private var activeSource: PlaybackSource? = null

    /** Guards the single retry in [Media3PlayerListener.onPlayerError]. */
    private var retriedError = false

    private val watchdogHandler = Handler(Looper.getMainLooper())
    private var watchdogRunnable: Runnable? = null

    /**
     * Bumped by every arm/cancel so a callback that was already dispatched cannot report a stall
     * for a player that has since recovered. Both the callback and the cancel run on the main
     * thread, but the check also covers the removeCallbacks race.
     */
    private var watchdogGeneration = 0L

    /**
     * Arms the stall budget while the player is buffering.
     *
     * The budget is cancelled the moment the player reaches `Ready`, resumes playing, ends or
     * errors. Without that, a buffering event that resolved normally still fired the timer later
     * and declared the (now healthy) item unavailable — the queue then skipped a track that was
     * playing, which is exactly the "it skipped by itself" report.
     */
    private fun scheduleStallWatchdog() {
        cancelStallWatchdog()
        val generation = watchdogGeneration
        val runnable = Runnable {
            if (generation != watchdogGeneration) return@Runnable
            // A Ready callback can be queued behind this runnable; only a player that is still
            // buffering is actually stalled.
            if (player?.status != Media3PlayerStatus.Buffering) return@Runnable
            SidetrackDebug.log("media3 stall watchdog fired")
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            // A stall is the connection or the fetch, not the item: reporting it as transient keeps
            // the queue in place instead of walking it.
            events.add(PlaybackEvent.Unavailable(activeSource?.uri, transient = true))
        }
        watchdogRunnable = runnable
        watchdogHandler.postDelayed(runnable, STALL_WATCHDOG_MS)
    }

    private fun cancelStallWatchdog() {
        watchdogGeneration++
        watchdogRunnable?.let { watchdogHandler.removeCallbacks(it) }
        watchdogRunnable = null
    }

    private val listener = object : Media3PlayerListener {
        override fun onStatusChanged(status: Media3PlayerStatus) {
            when (status) {
                Media3PlayerStatus.Buffering -> {
                    _state.update { it.copy(isBuffering = true) }
                    events.add(PlaybackEvent.Loading(activeSource?.uri, _state.value.positionMs))
                    scheduleStallWatchdog()
                }

                Media3PlayerStatus.Ready -> {
                    // Audio can flow again: the buffering budget no longer describes anything.
                    cancelStallWatchdog()
                    _state.update { it.copy(isBuffering = false) }
                }

                Media3PlayerStatus.Ended -> {
                    cancelStallWatchdog()
                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                    events.add(PlaybackEvent.Ended(activeSource?.uri))
                    _ended.tryEmit(activeSource?.uri)
                }

                Media3PlayerStatus.Idle -> {
                    cancelStallWatchdog()
                    _state.update { it.copy(isBuffering = false) }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            // Sound is coming out: whatever was buffering is no longer a stall.
            if (isPlaying) cancelStallWatchdog()
            // A refill is not a pause. ExoPlayer reports isPlaying=false while it buffers even
            // though it still means to play, and the buffering channel already tells the UI it is
            // waiting; a Paused event here would show the play button for the whole refill, once
            // for every seek, which reads as the transport flipping by itself.
            if (!isPlaying && player?.playWhenReady == true) return
            val uri = activeSource?.uri
            val position = _state.value.positionMs
            events.add(
                if (isPlaying) {
                    PlaybackEvent.Playing(uri, position)
                } else {
                    PlaybackEvent.Paused(uri, position)
                }
            )
        }

        override fun onPositionDiscontinuity(positionMs: Long) {
            _state.update { it.copy(positionMs = positionMs) }
            events.add(PlaybackEvent.Seeked(positionMs))
        }

        override fun onPlayerError(error: Throwable) {
            SidetrackDebug.log("media3 player error", error)
            cancelStallWatchdog()
            val source = activeSource
            val current = player
            // Retry where the player actually was, not where the engine last anchored: a failure
            // during playback leaves the anchor at the last discontinuity (often the track start),
            // and retrying there would replay the item from the beginning.
            val retryAt = current?.currentPositionMs?.takeIf { it >= 0L } ?: _state.value.positionMs
            // One retry before giving up: transient network/decoder hiccups should not kill the
            // track. Metrolist does this via RecoveryResourceResult + budget; here we keep it simple.
            if (source != null && current != null && !retriedError) {
                retriedError = true
                SidetrackDebug.log("media3 player error: retrying source ${source.uri} at $retryAt")
                try {
                    current.prepare(source, retryAt, playWhenReady = true)
                    _state.update { it.copy(isPlaying = true, isBuffering = true) }
                    return
                } catch (t: Throwable) {
                    SidetrackDebug.log("media3 retry failed", t)
                }
            }
            retriedError = false
            _state.update { it.copy(isPlaying = false, isBuffering = false) }
            // A refused item is queued as Unavailable so the owner skips it. It must not go through
            // onFailure: that is the librespot drain's reconnect path, and this player has no drain
            // to reconnect — it would stop playback and leave the item in place.
            //
            // The event says which kind of refusal it is, because the owner's answer differs: an
            // item that will not play is skipped, a connection that failed keeps the queue where
            // it is. Every Media3 service shares this mapping, so a dropped download used to read
            // as "this track isn't available" and skip.
            events.add(
                PlaybackEvent.Unavailable(
                    activeSource?.uri,
                    transient = error.isTransientPlaybackFailure()
                )
            )
        }

        override fun onItemTransition(source: PlaybackSource) {
            val previous = activeSource
            // The player is already playing the next item. The owner advances its queue from the
            // Ended event, exactly as it does for a track that finished on its own, and the start
            // command that follows is answered from the player instead of reloading it. The URIs
            // may be equal when the queue repeats a track back to back; the transition still
            // happened.
            activeSource = source
            // A new item gets its own single retry: the previous item's spent one says nothing
            // about this source.
            retriedError = false
            cancelStallWatchdog()
            _state.update { it.copy(source = source, positionMs = 0L, isBuffering = false) }
            events.add(PlaybackEvent.Ended(previous?.uri))
            _ended.tryEmit(previous?.uri)
        }
    }

    override suspend fun start(source: PlaybackSource, positionMs: Long, keepAudioSink: Boolean) {
        SidetrackDebug.log("media3.start uri=${source.uri} positionMs=$positionMs")
        cancelStallWatchdog()
        val previous = activeSource
        activeSource = source
        retriedError = false
        _state.update {
            it.copy(source = source, isPlaying = true, positionMs = positionMs, isBuffering = false)
        }
        // A gapless hand-off: the player is already sounding this item, so preparing it again would
        // create the gap the queue was built to remove. The preloaded item was resolved earlier, so
        // a re-resolve can hand back a different signed URL for the same item (a fresh SABR loopback
        // port, a re-signed googlevideo link); compare the stable item id as well as the URI.
        val currentUri = player?.currentUri
        val alreadyOnItem = currentUri != null &&
            (currentUri == source.uri || (previous?.id == source.id && currentUri == previous.uri))
        if (keepAudioSink && alreadyOnItem) {
            events.add(PlaybackEvent.Playing(source.uri, positionMs))
            return
        }
        try {
            ensurePlayer().prepare(source, positionMs, playWhenReady = true)
        } catch (t: Throwable) {
            SidetrackDebug.log("media3.start failed", t)
            _state.update { it.copy(isPlaying = false) }
            throw t
        }
    }

    override suspend fun resume(positionMs: Long): Boolean {
        val player = player ?: return false
        val source = activeSource ?: return false
        // A player that was stopped, ended or failed reports Idle or Ended, and play() alone does
        // nothing because no source is prepared behind it. Re-prepare the same item: a finished
        // item replays from the start, a stopped one resumes where it was.
        if (player.status == Media3PlayerStatus.Idle || player.status == Media3PlayerStatus.Ended) {
            val at = if (player.status == Media3PlayerStatus.Ended) 0L else positionMs
            return try {
                retriedError = false
                player.prepare(source, at, playWhenReady = true)
                _state.update {
                    it.copy(isPlaying = true, positionMs = at, isBuffering = false)
                }
                true
            } catch (t: Throwable) {
                SidetrackDebug.log("media3.resume could not re-prepare the source", t)
                _state.update { it.copy(isPlaying = false) }
                false
            }
        }
        _state.update { it.copy(isPlaying = true, positionMs = positionMs) }
        player.play()
        return true
    }

    override suspend fun pause() {
        cancelStallWatchdog()
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
        player?.pause()
    }

    override suspend fun stop() {
        cancelStallWatchdog()
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
        player?.stop()
    }

    override suspend fun seek(positionMs: Long) {
        _state.update { it.copy(positionMs = positionMs) }
        player?.seekTo(positionMs)
    }

    /**
     * Puts [source] next in the player's two-item queue, but only while [afterUri] is still the item
     * loaded. A stale call is dropped: appending the old queue's next track behind a new start would
     * make ExoPlayer hand over to a track the owner never queued.
     */
    override suspend fun preload(afterUri: String, source: PlaybackSource) {
        val player = player ?: return
        if (player.currentUri != afterUri) return
        player.preload(afterUri, source)
    }

    override fun clearPreload() {
        player?.clearPreload()
    }

    override fun setVolume(multiplier: Float) {
        volume = multiplier.coerceIn(0f, 1f)
        player?.setVolume(volume)
    }

    override suspend fun reconfigure(
        source: PlaybackSource?,
        positionMs: Long,
        wasPlaying: Boolean
    ): Boolean = reconfigureLock.withLock {
        SidetrackDebug.log(
            "media3.reconfigure uri=${source?.uri} positionMs=$positionMs wasPlaying=$wasPlaying"
        )
        cancelStallWatchdog()
        releasePlayer()
        activeSource = source
        retriedError = false
        _state.update {
            it.copy(
                source = source,
                isPlaying = wasPlaying,
                positionMs = positionMs,
                isBuffering = false
            )
        }
        if (source != null) {
            try {
                ensurePlayer().prepare(source, positionMs, playWhenReady = wasPlaying)
            } catch (t: Throwable) {
                SidetrackDebug.log("media3.reconfigure failed", t)
                _state.update { it.copy(isPlaying = false) }
                throw t
            }
        }
        true
    }

    override suspend fun disconnect() {
        stop()
        releasePlayer()
        activeSource = null
        _state.value = PlaybackEngineState()
    }

    override suspend fun pollEvent(): PlaybackEvent? = events.poll()

    override fun invalidateCommands() {
        cancelStallWatchdog()
        _state.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    override fun updatePosition(positionMs: Long) {
        _state.update { it.copy(positionMs = positionMs) }
    }

    override fun updateState(isPlaying: Boolean, positionMs: Long) {
        _state.update { it.copy(isPlaying = isPlaying, positionMs = positionMs) }
    }

    private fun ensurePlayer(): Media3Player = player ?: playerFactory().also {
        it.listener = listener
        it.setVolume(volume)
        player = it
    }

    private fun releasePlayer() {
        player?.let {
            it.listener = null
            ignoreFailure { it.release() }
        }
        player = null
    }

    private companion object {
        /**
         * How long the player may sit in buffering before the fetch is called dead.
         *
         * Longer than a slow first byte and shorter than the transport's own buffering label, so
         * the engine's report is the one that reaches the owner. It is cancelled the instant the
         * player reaches Ready, resumes playing, ends or errors, so it only ever describes a
         * buffering that never resolved.
         */
        const val STALL_WATCHDOG_MS = 15_000L
    }
}

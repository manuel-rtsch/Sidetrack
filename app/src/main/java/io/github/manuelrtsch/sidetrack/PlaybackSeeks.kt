package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.ServiceRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Every seek entry point — the keypad, the bar, the notification, another client — lands here, so
 * one bundle covers them all and every provider alike: a held key or a dragged bar asks the player
 * for one refill, not a run of them.
 *
 * The bar has already moved by the time the player is asked, so the delay is invisible until the
 * audio does. A seek with nothing loaded on the player is a start instead, at the offset asked
 * for, which is what [PlaybackDriver.togglePlayPause] does for the same reason.
 */
internal class PlaybackSeeks(
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val effects: PlaybackEffects,
    private val session: ServiceRuntime?,
    private val scope: CoroutineScope,
    /** Starts [item] at the offset asked for, resuming when there is an offset to resume from. */
    private val startRemote: (MediaItem, Long) -> Unit
) {

    private val seeks = SeekBundler(scope, SEEK_BUNDLE_WINDOW_MS, dispatch = { target ->
        // The offset that actually reached the provider, which is what a run of presses costs.
        SidetrackDebug.log("seek dispatch target=$target")
        val current = store.value.current
        if (current != null && session?.playback?.current == null &&
            current.service != ServiceId.Local
        ) {
            // Nothing is loaded on the player: a restored queue that nothing has started yet, or a
            // reconnect that has not rebuilt it. The player answers a seek in that state with an
            // error (librespot has no player object at all), so the seek is a start instead, at
            // the offset asked for. It is what [PlaybackDriver.togglePlayPause] does, for the same
            // reason.
            SidetrackDebug.log("seek with no player: starting ${current.key.encode()} at $target")
            startRemote(current, target)
        } else {
            try {
                session?.seek(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A seam in the player's life (a reconnect replacing it, an item being replaced)
                // drops the target rather than the process. The bar is already where the user put
                // it and the next start sends its own position, so the sound catches up.
                SidetrackDebug.log("seek dispatch failed", e)
                store.update { it.say(session.playbackNotice(e)) }
            }
        }
    })

    fun seekTo(positionMs: Long) {
        val current = store.value.current ?: return
        // A duration of zero means "not known yet" (a restored item, a stream without metadata):
        // clamping to it would turn every seek into a jump to the start.
        val target = positionMs.coerceIn(
            0L,
            current.durationMs.takeIf {
                it > 0L
            } ?: Long.MAX_VALUE
        )
        SidetrackDebug.log("viewModel.seekTo target=$target current=${clock.value}")
        clock.beginSeek(target)
        effects.recordEpisodeProgress(force = true)
        if (session != null && current.service != ServiceId.Local) {
            // Bundled rather than sent: a held key or a dragged bar asks for one refill, not a run
            // of them. The bar has already moved, so the delay is invisible until the audio does.
            seeks.request(target)
        }
    }

    /** Podcast rewind. [seekTo] clamps to the item's duration and never goes below zero. */
    fun skipBack(milliseconds: Long) = seekTo(clock.value - milliseconds)

    /** Podcast fast-forward. [seekTo] clamps to the item's duration. */
    fun skipForward(milliseconds: Long) = seekTo(clock.value + milliseconds)

    /**
     * The queue cannot move back, so the item restarts where it is: the bar goes to the top and a
     * remote player is asked to seek there too.
     */
    fun rewind() {
        val current = store.value.current ?: return
        clock.set(0L)
        if (current.service != ServiceId.Local) {
            session?.let { session ->
                scope.launch { runCatching { session.seek(0L) } }
            }
        }
    }

    /** Delivers any collected seek now, before a command that must not be overtaken by it. */
    suspend fun flush() = seeks.flush()

    /** Drops a collected seek that belongs to an item being replaced. */
    fun cancel() = seeks.cancel()
}

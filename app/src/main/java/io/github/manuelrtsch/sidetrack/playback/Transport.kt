package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the transport is doing, not just whether it claims to play.
 *
 * `isPlaying` could not say "the source is still resolving": the UI drew a pause button and
 * "now playing" while the service had not produced a single sample. [Starting] is that window.
 * [Failed] carries the reason a start ended without audio, so the surface can show it instead of
 * falling back to a pause that never happened.
 */
sealed interface Transport {
    data object Idle : Transport
    data object Starting : Transport
    data object Buffering : Transport
    data object Playing : Transport
    data object Paused : Transport
    data class Failed(val message: UiText) : Transport
}

/** Whether audio exists or is on its way. The old `isPlaying` flag, now derivable. */
val Transport.isPlaying: Boolean
    get() = this == Transport.Playing || this == Transport.Buffering || this == Transport.Starting

/**
 * Writes [Transport] to the record and owns the one transition that is not an event: a start that
 * neither becomes audio nor throws.
 *
 * Every other phase comes from a player event. A start that never settles has no event to wait
 * for, so it gets a watchdog: after [START_WATCHDOG_MS] the phase is [Transport.Failed] and the
 * caller's timeout action runs (the seek bar releases its hold, the bar says why). Settling any
 * phase cancels the watchdog, so a slow network that did start in time is never blamed.
 */
internal class TransportState(
    private val store: UiStateStore,
    private val scope: CoroutineScope,
    private val watchdogMs: Long = START_WATCHDOG_MS
) {

    private var watchdog: Job? = null

    /** A start is in flight; nothing is audible yet. */
    fun starting(onTimeout: () -> Unit) {
        set(Transport.Starting)
        arm(Transport.Starting, watchdogMs, onTimeout)
    }

    fun playing() = settle(Transport.Playing)

    fun paused() = settle(Transport.Paused)

    fun idle() = settle(Transport.Idle)

    fun failed(message: UiText) = settle(Transport.Failed(message))

    /**
     * A buffering report is only meaningful while an item is being fetched to play. A paused item
     * that reports buffering is the player's memory of the generation before the pause.
     *
     * Entering buffering hands the start's watchdog to a longer one instead of disarming it. The
     * field reports showed the old shape's cost: the first buffering report cancelled the only
     * bound there was, so a fetch that never arrived left the screen on "Buffering…" with no
     * timeout, no message and a play button that still offered to pause.
     */
    fun buffering(active: Boolean, onTimeout: () -> Unit = {}) {
        val current = store.value.transport
        if (active) {
            if (current == Transport.Starting || current == Transport.Playing ||
                current == Transport.Buffering
            ) {
                set(Transport.Buffering)
                arm(Transport.Buffering, BUFFERING_WATCHDOG_MS, onTimeout)
            }
        } else if (current == Transport.Buffering) {
            settle(Transport.Playing)
        }
    }

    /** Adopts what the live player is already doing after the screen was recreated. */
    fun restored(playing: Boolean) = settle(if (playing) Transport.Playing else Transport.Idle)

    /** A queue write that also states whether playback should be running; null leaves it alone. */
    fun intent(playing: Boolean?) {
        when (playing) {
            true -> settle(Transport.Playing)
            false -> settle(Transport.Idle)
            null -> Unit
        }
    }

    private fun settle(phase: Transport) {
        watchdog?.cancel()
        watchdog = null
        set(phase)
    }

    /**
     * Ends [phase] in [Transport.Failed] if it is still current after its budget.
     *
     * Arming replaces any budget already running, because the phase that is being waited for has
     * changed. The phase is checked again after the delay: an event that arrived in between settled
     * the state, and a settled state is never overwritten by a timer.
     */
    private fun arm(phase: Transport, budgetMs: Long, onTimeout: () -> Unit) {
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(budgetMs)
            if (store.value.transport != phase) return@launch
            onTimeout()
            set(
                Transport.Failed(
                    UiText.of(
                        if (phase == Transport.Buffering) {
                            R.string.notice_playback_stalled
                        } else {
                            R.string.notice_start_failed
                        }
                    )
                )
            )
        }
    }

    private fun set(phase: Transport) = store.update { it.copy(transport = phase) }

    companion object {
        /**
         * How long a start may take before it is called a failure. Longer than the slowest
         * provider connect (Spotify's native handshake), so that provider's specific error wins.
         */
        const val START_WATCHDOG_MS = 30_000L

        /**
         * How long a fetch may report buffering before the UI stops claiming it is on its way.
         *
         * Deliberately longer than [START_WATCHDOG_MS]: a start that reports buffering has a known
         * failure path behind it (the connect budget, then the stall recovery), and the label must
         * not change while that path is still allowed to succeed. A player that does start later
         * settles the phase itself, so a false alarm costs one label, not a track.
         */
        const val BUFFERING_WATCHDOG_MS = 45_000L
    }
}

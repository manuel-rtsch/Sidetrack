package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.SidetrackDebug
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * The sleep timer's audible plan: when the ramp runs, when the countdown runs, and the one fade
 * the end-of-track mode may spend on the current item.
 *
 * [SleepTimerRunner] owns the countdown and [SleepFade] the ramp; this class owns the decisions
 * about when each may run — arming a timer during a ramp means the user wants music, not a pause,
 * a different item has its own tail, a seek moves the boundary the tail is timed to, and a pause
 * freezes the clock instead of spending it. The player itself stays outside: the pause that ends
 * a ramp is [pauseAtSilence], the controller's hand, not this class's.
 */
internal class SleepTimerPlan(
    scope: CoroutineScope,
    applyGain: (Float) -> Unit,
    private val playing: () -> Boolean,
    private val elapsedTime: () -> Long,
    private val itemDurationMs: () -> Long?,
    private val positionMs: () -> Long,
    private val pauseAtSilence: () -> Unit
) {
    private val fade = SleepFade(scope, applyGain = applyGain)

    private val timers: SleepTimerRunner = SleepTimerRunner(
        scope = scope,
        playing = playing,
        elapsedTime = elapsedTime,
        onExpire = { beginFade() }
    )

    /**
     * Whether the end-of-track mode has spent its one fade on the current item. A user pause or
     * seek during it cancels the ramp and restores unity, and that is a decision to keep hearing
     * the item; re-arming would fade it again a second later and pause it after all.
     */
    private var endOfTrackFadeUsed = false

    /** The published countdown, so the controller's `sleepTimer` and the notification agree. */
    val state: StateFlow<SleepTimerState> = timers.state

    /**
     * A new track is starting. A start after a completed ramp must restore unity, but an
     * automatic advance can land inside the ramp: that one keeps fading and must not clear the
     * finished notice.
     */
    fun beginTrack() {
        if (!fade.isRunning) fade.cancel()
    }

    /** Stops the ramp and puts the output back at unity, whether or not one was running. */
    fun cancelFade() = fade.cancel()

    /**
     * Playback began: end the finished notice and let a held countdown run again. A track
     * advancing mid-ramp is not a user decision to keep listening, so a ramp still in flight
     * keeps the notice.
     */
    fun playbackStarted() {
        if (!fade.isRunning) timers.onPlaybackStarted()
    }

    /** No audio is playing: freeze a running countdown so a paused night does not spend it. */
    fun playbackPaused() = timers.hold()

    /**
     * The position moved. Once the item enters its last [SleepFade.DEFAULT_DURATION_MS], the
     * end-of-track mode fades to silence so the boundary is heard as an ending rather than a cut.
     *
     * It deliberately does not pause. The item's own end is the pause point, and pausing first
     * would let the end event advance the queue instead of parking at it. A start that arrives
     * after the fade (the user picked something else) restores unity, so a cancelled tail cannot
     * leave the next track quiet.
     */
    fun positionChanged() {
        if (endOfTrackFadeUsed || !playing() || fade.isRunning) return
        if (timers.state.value != SleepTimerState.EndOfTrack) return
        val duration = itemDurationMs() ?: return
        if (duration <= 0L) return
        val remaining = duration - positionMs()
        if (remaining <= 0L || remaining > SleepFade.DEFAULT_DURATION_MS) return
        endOfTrackFadeUsed = true
        SidetrackDebug.log { "end-of-track fade remainingMs=$remaining" }
        fade.start(durationMs = remaining, silenceHoldMs = 0L) {
            SidetrackDebug.log { "end-of-track fade reached silence" }
        }
    }

    /**
     * A different item started: it has its own tail, and the previous item's spent fade says
     * nothing about this one.
     */
    fun itemStarted() {
        endOfTrackFadeUsed = false
        if (!fade.isRunning) timers.clearFinished()
    }

    /** A seek moves the boundary the end-of-track fade was timed to; let it re-arm there. */
    fun seekMoved() {
        if (timers.state.value == SleepTimerState.EndOfTrack) {
            endOfTrackFadeUsed = false
            fade.cancel()
        }
    }

    /**
     * Arms a fresh countdown. Arming a new timer during a ramp means the user wants music, not
     * a pause.
     */
    fun set(minutes: Int) {
        cancelRamp()
        timers.set(minutes)
    }

    /** Stops when the current track ends instead of advancing the queue. */
    fun setEndOfTrack() {
        cancelRamp()
        timers.setEndOfTrack()
        // Armed in the item's last seconds, the tail still has a fade left to spend.
        positionChanged()
    }

    /** Stops the timer and the ramp with it. */
    fun clear() {
        cancelRamp()
        timers.clear()
    }

    /**
     * Returns true once when the end-of-track mode consumed the track-end event, so normal
     * repeat/advance must not run.
     */
    fun consumeEndOfTrack(): Boolean = timers.consumeEndOfTrack()

    private fun cancelRamp() {
        fade.cancel()
        endOfTrackFadeUsed = false
    }

    /**
     * The countdown reached zero. The runner already reports [SleepTimerState.Finished]; this
     * owns the audible part, so the state model stays untouched.
     */
    private fun beginFade() {
        if (!playing()) {
            fade.cancel()
            return
        }
        fade.start {
            // The ramp has already reached zero; restoring here would un-fade the tail.
            pauseAtSilence()
        }
    }
}

package io.github.manuelrtsch.sidetrack.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ramps the engine's output gain from unity to silence for the sleep timer.
 *
 * The curve is linear in decibels, so every second of the ramp sounds like the same amount of
 * fading, with a short ease-in so it does not begin with a corner. It runs to a floor rather than
 * to zero and lands from there: a fade is over where the ear stops following it, and ramping past
 * that point only spends seconds of silence with the ramp still, invisibly, running. The engine applies it as a
 * volume multiplier, separate from the per-item ReplayGain stage, so the two multiply rather than
 * replace each other.
 *
 * The ramp runs on the process scope, not a screen's, because the timer outlives the activity. It
 * is deliberately owned by [PlaybackController] rather than [SleepTimerRunner]: the runner owns the
 * countdown, but only the controller may touch the player.
 *
 * The countdown uses [DEFAULT_DURATION_MS] and waits [DEFAULT_SILENCE_HOLD_MS] at zero before
 * reporting, so the pause that follows is inaudible rather than the last thing heard. The
 * end-of-track mode passes the item's remaining time instead and holds nothing: its pause is the
 * item's own end, not a deadline this class is allowed to move.
 */
internal class SleepFade(
    private val scope: CoroutineScope,
    private val applyGain: (Float) -> Unit,
    private val stepMs: Long = DEFAULT_STEP_MS,
    private val durationMs: Long = DEFAULT_DURATION_MS,
    private val silenceHoldMs: Long = DEFAULT_SILENCE_HOLD_MS
) {
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    /**
     * Starts a fresh ramp that reaches silence after [durationMs] and calls [onDone] after
     * [silenceHoldMs] of it. A caller that needs the silence to land on a boundary, such as the
     * end of an item, passes the remaining time and a zero hold.
     */
    fun start(
        durationMs: Long = this.durationMs,
        silenceHoldMs: Long = this.silenceHoldMs,
        onDone: () -> Unit
    ) {
        cancel()
        job = scope.launch {
            val steps = ((durationMs.coerceAtLeast(stepMs) + stepMs - 1) / stepMs).coerceAtLeast(1L)
            for (step in 1..steps) {
                delay(stepMs)
                applyGain(gainAt(step.toFloat() / steps))
            }
            applyGain(0f)
            // Still cancellable: a clear or a pause during the hold must beat the pause.
            if (silenceHoldMs > 0L) delay(silenceHoldMs)
            job = null
            onDone()
        }
    }

    /** Stops the ramp and puts the output back at unity, whether or not one was running. */
    fun cancel() {
        job?.cancel()
        job = null
        applyGain(1f)
    }

    companion object {
        /**
         * Fifteen seconds: long enough to read as going to sleep rather than as a dropout, short
         * enough that the deadline still leaves most of the last minute sounding like music.
         */
        const val DEFAULT_DURATION_MS = 15_000L

        /** Silence is held briefly so the pause that follows is not the click the fade avoids. */
        const val DEFAULT_SILENCE_HOLD_MS = 1_000L

        /** A fine enough step for the sink's volume changes to sound continuous. */
        const val DEFAULT_STEP_MS = 50L

        /**
         * The floor the audible ramp stops at, and the share of the ramp it lands from.
         *
         * A fade does not have to reach zero to be over: below about -40 dB a phone speaker has
         * nothing left that an ear can hold on to. Ramping further anyway means seconds of silence
         * during which the fade is still, silently, running — which is what a -60 dB floor did. The
         * ramp now spends its whole length inside the audible range and lands from [FLOOR_DB] to
         * zero over [LANDING_FRACTION] of it, a landing quiet enough that the step cannot be heard.
         */
        const val FLOOR_DB = 40f

        const val LANDING_FRACTION = 0.02f

        /**
         * The share of the ramp spent easing in. A linear-in-dB ramp would start at its full rate,
         * and that corner is what makes a fade sound like it began without the listener noticing.
         */
        const val EASE_FRACTION = 0.15f

        /**
         * The multiplier at [progress] from 0 (unity) to 1 (silence).
         *
         * Linear in decibels, not in amplitude: equal loudness change per second is how a fader
         * moves and what an ear hears as an even fade, whereas an amplitude curve spends its first
         * half a handful of dB down and then vanishes. The quadratic ease-in over [EASE_FRACTION]
         * gives the start a zero slope, and the cosine landing over the last [LANDING_FRACTION]
         * takes the floor to zero without a step.
         */
        fun gainAt(progress: Float): Float {
            val p = progress.coerceIn(0f, 1f)
            val audible = 1f - LANDING_FRACTION
            if (p >= audible) {
                val landing = (p - audible) / LANDING_FRACTION
                return (floorGain() * ((cos(PI * landing.toDouble()) + 1.0) / 2.0)).toFloat()
            }
            val q = p / audible
            val eased = if (q <
                EASE_FRACTION
            ) {
                q * q / (2f * EASE_FRACTION)
            } else {
                q - EASE_FRACTION / 2f
            }
            val even = eased / (1f - EASE_FRACTION / 2f)
            return 10.0.pow((-FLOOR_DB * even / 20f).toDouble()).toFloat()
        }

        /** The multiplier [FLOOR_DB] down, where the landing begins. */
        private fun floorGain(): Float = 10.0.pow((-FLOOR_DB / 20f).toDouble()).toFloat()
    }
}

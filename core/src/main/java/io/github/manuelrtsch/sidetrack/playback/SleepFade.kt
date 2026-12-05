package io.github.manuelrtsch.sidetrack.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ramps the engine's output gain from unity to silence for the sleep timer.
 *
 * The curve is a raised cosine: it leaves unity and arrives at silence with a zero slope, so the
 * fade has no audible corner at either end. The engine applies it as a volume multiplier, separate
 * from the per-item ReplayGain stage, so the two multiply rather than replace each other.
 *
 * The ramp runs on the process scope, not a screen's, because the timer outlives the activity. It
 * is deliberately owned by [PlaybackController] rather than [SleepTimerRunner]: the runner owns the
 * countdown, but only the controller may touch the player.
 */
internal class SleepFade(
    private val scope: CoroutineScope,
    private val applyGain: (Float) -> Unit,
    private val stepMs: Long = DEFAULT_STEP_MS,
    private val durationMs: Long = DEFAULT_DURATION_MS
) {
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    /** Starts a fresh ramp and calls [onDone] after the last step reaches silence. */
    fun start(onDone: () -> Unit) {
        cancel()
        job = scope.launch {
            val steps = ((durationMs + stepMs - 1) / stepMs).coerceAtLeast(1L)
            for (step in 1..steps) {
                delay(stepMs)
                applyGain(gainAt(step.toFloat() / steps))
            }
            job = null
            applyGain(0f)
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
        /** Long enough to feel intentional, short enough that the last minute still reads as music. */
        const val DEFAULT_DURATION_MS = 5_000L

        /** A fine enough step for the sink's volume changes to sound continuous. */
        const val DEFAULT_STEP_MS = 50L

        /** The multiplier at [progress] from 0 (unity) to 1 (silence). */
        fun gainAt(progress: Float): Float = ((1.0 + cos(PI * progress.coerceIn(0f, 1f))) / 2.0).toFloat().coerceIn(0f, 1f)
    }
}

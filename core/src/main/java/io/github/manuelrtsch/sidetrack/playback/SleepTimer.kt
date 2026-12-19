package io.github.manuelrtsch.sidetrack.playback

/** The durations the Sleep timer picker offers, in minutes. */
val SleepTimerDurations = listOf(5, 15, 30, 45, 60, 90)

internal const val MINUTE_MS = 60_000L

/**
 * The process-wide sleep timer. It is deliberately a small, pure state model: the deadline is an
 * elapsed-realtime value so clock changes cannot move it, and `EndOfTrack` is a mode rather than a
 * computed position so seeking never desynchronises it.
 */
sealed interface SleepTimerState {
    data object Off : SleepTimerState

    data class Countdown(
        /** The duration the user picked, kept so the picker can label the active row. */
        val minutes: Int,
        val deadlineElapsedMs: Long,
        /** Whole minutes still on the clock, rounded up. Updated once per minute. */
        val remainingMinutes: Int = minutes,
        /**
         * Exact time left when playback paused. While set the clock is stopped: the deadline is
         * stale and [remainingMinutes] is held until playback resumes and rebases the deadline.
         */
        val heldMs: Long? = null
    ) : SleepTimerState

    data object EndOfTrack : SleepTimerState

    /**
     * Stops at the end of the current chapter instead of the track's. Only meaningful for an item
     * that carries chapters; a chapterless item falls the mode back to [EndOfTrack].
     */
    data object EndOfChapter : SleepTimerState

    /**
     * Playback was stopped by the timer. It stays visible, explaining the pause, until playback
     * starts again or the process that holds the timer ends.
     */
    data object Finished : SleepTimerState

    val active: Boolean
        get() = this == EndOfTrack || this == EndOfChapter || this is Countdown
}

/** Whole minutes left, rounded up so the first minute still reads as the chosen duration. */
fun sleepTimerRemainingMinutes(deadlineElapsedMs: Long, nowElapsedMs: Long): Int =
    sleepTimerRemainingMinutes(deadlineElapsedMs - nowElapsedMs)

/** Whole minutes left in an already-computed remainder, rounded up. */
fun sleepTimerRemainingMinutes(remainingMs: Long): Int {
    if (remainingMs <= 0L) return 0
    return ((remainingMs + MINUTE_MS - 1) / MINUTE_MS).toInt()
}

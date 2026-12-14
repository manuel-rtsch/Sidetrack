package io.github.manuelrtsch.sidetrack.playback

import io.github.manuelrtsch.sidetrack.SidetrackDebug

/**
 * The last play/pause intent: librespot events arrive out of order after rapid taps, and one
 * that belongs to a superseded command must be ignored.
 *
 * The controller keeps the player; this class keeps the memory of what the user asked for, so a
 * stale native event can be told apart from a real state change. [elapsedTime] is the controller's
 * monotonic clock seam.
 */
internal class CommandExpectation(private val elapsedTime: () -> Long) {

    @Volatile
    private var lastCommandWasPause = false

    @Volatile
    private var lastCommandAt = 0L

    /**
     * Play/pause state a transport command asked for but that no native event has confirmed yet,
     * or null when there is nothing outstanding. A contradicting event inside the confirmation
     * deadline is stale, not news: librespot reports `paused` when a silent rebuild finishes
     * loading, and that can land seconds after the user already pressed play.
     */
    @Volatile
    private var awaitingState: Boolean? = null

    /** When an unconfirmed [awaitingState] stops being trusted, on the [elapsedTime] clock. */
    @Volatile
    private var awaitingUntil = 0L

    /**
     * How many transport commands have been issued. A recovery that is waiting for the network
     * captures this and gives up when it moved: pressing pause, play or next, or starting another
     * item, is a decision that a later retry must not override.
     */
    @Volatile
    var generation = 0L
        private set

    /**
     * Records what a transport command asked for, so [shouldApply] can tell a stale native
     * event from a real one. Every command path must come through here.
     */
    fun expect(isPlaying: Boolean) {
        val now = elapsedTime()
        generation += 1
        lastCommandWasPause = !isPlaying
        lastCommandAt = now
        awaitingState = isPlaying
        awaitingUntil = now + COMMAND_CONFIRM_TIMEOUT_MS
    }

    /** A command that never reached the player must not keep filtering events. */
    fun clear() {
        awaitingState = null
    }

    /**
     * Whether a native playing/paused event still matches the user's latest intent.
     *
     * Two rules, in order. A command that no event has confirmed yet owns the state: a
     * contradicting event is dropped until the deadline, because it can only be a stale report
     * of what the player was doing before the command landed (a rebuild's `paused` arriving
     * while a resume is still fetching, for instance). A confirming event clears the intent.
     * Once nothing is outstanding, the short command window still absorbs rapid taps, and after
     * that events from other clients are accepted again.
     */
    fun shouldApply(isPlaying: Boolean): Boolean {
        val now = elapsedTime()
        val awaiting = awaitingState
        if (awaiting != null) {
            if (isPlaying == awaiting) {
                awaitingState = null
                SidetrackDebug.log {
                    "command confirmed: isPlaying=$isPlaying after ${now - lastCommandAt}ms"
                }
                return true
            }
            val remaining = awaitingUntil - now
            if (remaining > 0) {
                SidetrackDebug.log {
                    "stale event dropped: isPlaying=$isPlaying, command asked for $awaiting " +
                        "(${remaining}ms of confirmation left)"
                }
                return false
            }
            // Nothing the player reports will be attributed to the command after this, so a
            // command the player never honoured leaves no other trace: say so while we still can.
            SidetrackDebug.log {
                "command unconfirmed after ${now - lastCommandAt}ms: asked for $awaiting"
            }
            awaitingState = null
        }
        val age = now - lastCommandAt
        if (age > COMMAND_EVENT_WINDOW_MS) return true
        return if (isPlaying) !lastCommandWasPause else lastCommandWasPause
    }

    private companion object {
        /** How long after a command a contradicting native event is treated as stale. */
        const val COMMAND_EVENT_WINDOW_MS = 2_000L

        /**
         * How long an unconfirmed command may keep silencing contradicting events. librespot
         * queues transport commands behind an in-flight load, so a resume that follows a silent
         * rebuild can take several seconds to report `playing`; the field log shows 8.5 s.
         */
        const val COMMAND_CONFIRM_TIMEOUT_MS = 12_000L
    }
}

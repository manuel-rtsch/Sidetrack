package io.github.manuelrtsch.sidetrack.core

import io.github.manuelrtsch.sidetrack.app.with

/**
 * How many times a refused load may be retried before the queue moves on.
 *
 * librespot reports a load it could not complete as `Unavailable`, and the same item usually plays
 * on a second attempt: the refusal that produced one of these came from the audio fetch, not from
 * the item's availability, which does not change between two presses. So the first refusal for an
 * item is answered by reloading it, and a second refusal ends the attempt.
 *
 * One per attempt, not one per item: [reset] is called when the player confirms an item started,
 * which is the point where the reload worked and a later refusal is a new problem rather than the
 * same one repeating. Without that, a reload the stall detector already treats as a dead
 * connection could loop with the detector, each side reloading what the other gave up on.
 */
internal class UnavailableRetries {
    private var spent: String? = null

    /**
     * Claims the one retry for [key], answering whether this refusal should be reloaded rather
     * than skipped. An item without a key cannot be re-addressed, so it is never retried.
     */
    fun claim(key: String?): Boolean {
        if (key == null || spent == key) return false
        spent = key
        return true
    }

    /** A start was confirmed: the next refusal belongs to a fresh attempt. */
    fun reset() {
        spent = null
    }
}

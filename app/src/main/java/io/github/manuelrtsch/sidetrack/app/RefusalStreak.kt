package io.github.manuelrtsch.sidetrack.app

import io.github.manuelrtsch.sidetrack.core.UnavailableRetries
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.more

/**
 * How many tracks a service may refuse in a row before the queue stops asking.
 *
 * A single refusal is about one item: a regional restriction or a removed track says nothing about
 * the track behind it, so that item is skipped and the queue keeps going. A run of them says the
 * opposite — the account, the connection or the session is refusing everything — and continuing
 * turns one failure into the endless skip the field reports describe: every refused item costs two
 * loads and one skip, and at the end of the queue Autoplay fetches more of the same.
 *
 * Counting a run rather than any single refusal is what keeps a queue of mostly-unavailable items
 * playing, and a dead session stopping to say so instead of walking off the end of the library.
 * [reset] is called on the same confirmed start that releases [UnavailableRetries]: a track the
 * player proved it could play ends the run, whatever came before it.
 */
internal class RefusalStreak(private val limit: Int = LIMIT) {
    private var count = 0

    /** Records one refusal and answers whether the queue may still move on to the next item. */
    fun allow(): Boolean {
        count += 1
        return count < limit
    }

    fun reset() {
        count = 0
    }

    companion object {
        /** Three refused tracks in a row is a session playing nothing, not a badly tagged album. */
        const val LIMIT = 3
    }
}

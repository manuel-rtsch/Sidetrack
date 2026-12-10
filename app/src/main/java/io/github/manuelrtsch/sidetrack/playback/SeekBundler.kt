package io.github.manuelrtsch.sidetrack.playback

import android.os.SystemClock
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.library.collapsed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Bundles a run of seeks into the last one.
 *
 * A player answers a seek by throwing away what it buffered and fetching again, which costs a
 * second or two of audio. Ten presses of a seek key therefore ask for ten refills and the sound
 * arrives long after the finger stopped. Every entry point — the keypad, a drag on the bar, the
 * notification, another client — ends in the same place, so the waiting happens there rather than
 * in each screen: the target is kept and the player is asked once the requests have been quiet.
 *
 * The first seek of a quiet spell goes out at once, so a single press still responds; only the
 * ones that follow it within [windowMs] are collapsed. A burst of five presses costs two seeks,
 * not five, and the trailing one is the offset the user stopped on.
 */
internal class SeekBundler(
    private val scope: CoroutineScope,
    private val windowMs: Long,
    private val dispatch: suspend (Long) -> Unit,
    private val now: () -> Long = { SystemClock.elapsedRealtime() }
) {
    /** The offset the user stopped on, until it is sent. */
    private var pending: Long? = null

    private var timer: Job? = null

    private var lastDispatchAt = Long.MIN_VALUE / 2

    /** Keeps [targetMs] and asks the player for it once the requests stop. */
    fun request(targetMs: Long) {
        val at = now()
        val lone = timer?.isActive != true && at - lastDispatchAt >= windowMs
        pending = targetMs
        timer?.cancel()
        timer = scope.launch {
            // A lone seek still travels through the same job, so it can never be sent twice.
            if (!lone) delay(windowMs)
            deliver()
        }
    }

    /**
     * Sends the offset that is still waiting, in the caller's coroutine.
     *
     * A pause or a resume must not overtake a seek the user already made: the player would then
     * pause, or resume, somewhere other than the offset the bar is showing.
     */
    suspend fun flush() {
        timer?.cancel()
        timer = null
        deliver()
    }

    /** Drops a target that belongs to an item this is not: an item change is not a seek. */
    fun cancel() {
        timer?.cancel()
        timer = null
        pending = null
    }

    private suspend fun deliver() {
        timer = null
        val target = pending ?: return
        pending = null
        lastDispatchAt = now()
        dispatch(target)
    }
}

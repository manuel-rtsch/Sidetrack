package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.data.QueueRepository

/**
 * The queue the last page Play replaced, and the few seconds the bar has to offer it back.
 *
 * A page's Play tile replaces what is queued; [undo] puts the outgoing queue back and resumes the
 * item that was playing. [playingId] is the item that play started, so a stale snapshot can never
 * undo a newer choice, and the offer is withdrawn once something else started, so a late restore
 * cannot cut off a choice the user made on purpose.
 */
internal class QueueReplaceOffer(
    private val store: UiStateStore,
    private val clock: PlaybackClock,
    private val effects: PlaybackEffects,
    private val queue: QueueRepository
) {

    /** The outgoing queue, the position it had reached, and the item that play started. */
    private data class Replaced(
        val snapshot: QueueRepository.Snapshot,
        val positionMs: Long,
        val playingId: String
    )

    private var replaced: Replaced? = null

    /**
     * Starts [next] through [begin] and keeps [before] for a few seconds when it had rows to
     * lose. A first play has nothing to lose, and neither has a replay, so neither raises the
     * offer; [begin] is told whether one did ([offered]) so it can hold back its own confirmation.
     */
    fun replace(
        before: QueueRepository.Snapshot,
        next: QueueRepository.Snapshot,
        begin: (QueueRepository.Snapshot, MediaItem, Boolean) -> Unit
    ) {
        val playing = next.current ?: return
        if (next == before) return
        discard()
        val lost = before.upcoming.isNotEmpty() || before.history.isNotEmpty()
        if (lost) {
            replaced = Replaced(before, clock.value, playing.id)
            // The bar's own timer drops the offered queue when it expires.
            effects.showQueueReplaced { replaced = null }
        }
        begin(next, playing, lost)
    }

    /** Withdraws the offer without putting anything back. */
    fun discard() {
        if (replaced == null) return
        replaced = null
        effects.dismissQueueReplaced()
    }

    /**
     * Puts back the queue [replace] kept and resumes the item that was playing through [restart].
     *
     * The album track stays in the history it earned. A restore with nothing to resume only
     * re-states the queue; the position comes back with it.
     */
    fun undo(restart: (MediaItem, Long) -> Unit) {
        val replaced = replaced ?: return
        if (store.value.current?.id != replaced.playingId) {
            discard()
            return
        }
        discard()
        val restored = queue.restore(replaced.snapshot)
        val previous = restored.current
        if (previous == null) {
            effects.applyQueue(restored, positionMs = 0L, playing = false)
            return
        }
        effects.applyQueue(restored, positionMs = replaced.positionMs, playing = true)
        restart(previous, replaced.positionMs)
    }
}

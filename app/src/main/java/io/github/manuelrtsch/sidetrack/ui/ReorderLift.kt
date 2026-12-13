package io.github.manuelrtsch.sidetrack.ui

/**
 * What a reorder was started against: the item that was playing, and the upcoming rows that existed
 * then, by occurrence key.
 *
 * The lift must not survive the queue moving underneath it -- the slot it names would hold another
 * row, and cancelling would move a stranger. Appending a page is the one change that leaves those
 * slots alone: "Load more" adds keys past them, so the lift stays. Comparing the captured keys
 * rather than the tail's length is what tells the two apart.
 */
internal data class ReorderLift(
    /** The id of the item that was playing, or null when nothing was. */
    val currentId: String?,
    /** The upcoming rows the lift was started on, by occurrence key. */
    val keys: Set<String>
) {
    /**
     * Whether [upcomingKeys] still holds this lift. A removal, an insert above the lift or a new
     * current item all move a slot and end it; a reorder of the same rows does not.
     */
    fun stillHolds(currentId: String?, upcomingKeys: List<String>): Boolean =
        currentId == this.currentId && upcomingKeys.take(keys.size).toSet() == keys

    companion object {
        fun of(currentId: String?, upcomingKeys: List<String>) =
            ReorderLift(currentId, upcomingKeys.toSet())
    }
}

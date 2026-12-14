package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.QueueScreen
import io.github.manuelrtsch.sidetrack.ui.ReorderLift
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When a keypad reorder may keep going (`QueueScreen`, `ui/QueueReorder.kt`): the mode ends if the
 * slot it names comes to hold another row, because cancelling would then move that row back
 * instead of the lifted one. Appending a page is the change that must *not* end it, which is why
 * the rule reads the rows and not the tail's length.
 */
class ReorderLiftTest {

    private val tail = listOf("a#0", "b#0", "c#0")

    private fun liftOf(keys: List<String> = tail, currentId: String? = "now") =
        ReorderLift.of(currentId, keys)

    @Test
    fun anAppendedPageLeavesTheLiftAlone() {
        val lift = liftOf()

        assertTrue(lift.stillHolds("now", tail + listOf("d#0", "e#0")))
    }

    @Test
    fun aRemovalAboveTheLiftEndsIt() {
        val lift = liftOf()

        // The rows the lift works in now sit one slot higher: the captured prefix no longer matches.
        assertFalse(lift.stillHolds("now", listOf("b#0", "c#0", "d#0")))
    }

    @Test
    fun anInsertAboveTheLiftEndsIt() {
        val lift = liftOf()

        assertFalse(lift.stillHolds("now", listOf("new#0") + tail))
    }

    @Test
    fun aNewCurrentItemEndsIt() {
        val lift = liftOf()

        assertFalse(lift.stillHolds("other", tail))
        assertFalse(lift.stillHolds(null, tail))
    }

    @Test
    fun theSameRowsInAnotherOrderKeepIt() {
        // The lift commits every slot it crosses, so the rows are permuted while it runs.
        val lift = liftOf()

        assertTrue(lift.stillHolds("now", listOf("c#0", "a#0", "b#0")))
    }

    @Test
    fun aListWithoutAPlaybackIdentityGuardsOnlyItsRows() {
        val lift = ReorderLift.forRows(tail)

        assertTrue(lift.stillHolds(null, tail + listOf("d#0")))
        assertFalse(lift.stillHolds("now", tail))
    }

    @Test
    fun aDuplicateRowIsItsOwnSlot() {
        // Same track twice: the occurrence key is what makes the second one a different row, so
        // removing the first leaves a tail whose prefix does not match.
        val lift = liftOf(listOf("a#0", "a#1", "b#0"))

        assertTrue(lift.stillHolds("now", listOf("a#1", "a#0", "b#0")))
        assertFalse(lift.stillHolds("now", listOf("a#1", "b#0")))
    }
}

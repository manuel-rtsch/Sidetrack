package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.returnRowKey
import io.github.manuelrtsch.sidetrack.core.visibleReturnRowKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The two answers a restored reading position gives: which row takes the cursor, and what happens
 * when that row left the list while the user was away.
 */
class ReturnPositionTest {

    private val keys = listOf("trackA", "trackB", "trackC", "trackD")

    @Test
    fun `the remembered row keeps the cursor even when the rows above it changed`() {
        // The slot says 4, the row itself only matters: two rows were added above it while away.
        assertEquals("trackB", returnRowKey("trackB", index = 4, rowKeys = keys, firstRowIndex = 2))
    }

    @Test
    fun `a row that is no longer in the list hands the cursor to the row in its slot`() {
        // The remembered row was removed elsewhere; that slot now holds trackC, which is the
        // nearest thing to the line the user was reading.
        assertEquals("trackC", returnRowKey("trackZ", index = 4, rowKeys = keys, firstRowIndex = 2))
    }

    @Test
    fun `the slot is counted from the first row, not from the top of the list`() {
        // Index 2 is the first row: the tiles and the credit line sit above it.
        assertEquals(
            "trackA",
            returnRowKey(remembered = null, index = 2, rowKeys = keys, firstRowIndex = 2)
        )
        assertEquals(
            "trackC",
            returnRowKey(remembered = null, index = 4, rowKeys = keys, firstRowIndex = 2)
        )
    }

    @Test
    fun `a slot below the last row stays on the last row`() {
        assertEquals(
            "trackD",
            returnRowKey(remembered = null, index = 60, rowKeys = keys, firstRowIndex = 2)
        )
    }

    @Test
    fun `a list with no rows names no row`() {
        assertNull(returnRowKey("trackA", index = 3, rowKeys = emptyList(), firstRowIndex = 2))
    }

    @Test
    fun `the first visible row skips the header above the rows`() {
        assertEquals(
            "trackB",
            visibleReturnRowKey(
                visibleIndices = listOf(0, 1, 3, 4),
                rowKeys = keys,
                firstRowIndex = 2
            )
        )
    }

    @Test
    fun `a window showing only header rows names no row`() {
        assertNull(
            visibleReturnRowKey(visibleIndices = listOf(0, 1), rowKeys = keys, firstRowIndex = 2)
        )
    }

    @Test
    fun `a paged list names the row the window starts at`() {
        // Rows only past the second page have loaded, so the named row is gone but the slot holds
        // a real row: the cursor stays in the part of the list the user can see.
        assertEquals(
            "trackC",
            visibleReturnRowKey(visibleIndices = listOf(4, 5), rowKeys = keys, firstRowIndex = 2)
        )
    }
}

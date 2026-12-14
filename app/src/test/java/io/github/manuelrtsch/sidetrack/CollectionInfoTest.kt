package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.ui.infoDetails
import io.github.manuelrtsch.sidetrack.ui.infoLineStacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The facts half of a page's info line has one order everywhere: the year when there is one,
 * then the count. The count's noun is resolved by the caller, so this stays a pure function.
 */
class CollectionInfoTest {
    @Test
    fun `year comes before the count`() {
        assertEquals("1982 · 10 tracks", infoDetails(1982, "10 tracks"))
    }

    @Test
    fun `a missing year leaves the count alone`() {
        assertEquals("10 tracks", infoDetails(0, "10 tracks"))
    }

    @Test
    fun `a missing count leaves the year alone`() {
        assertEquals("1982", infoDetails(1982, null))
    }

    @Test
    fun `no facts is an empty string`() {
        assertEquals("", infoDetails(0, null))
    }

    @Test
    fun `a running time is the third fact`() {
        assertEquals("1982 · 10 tracks · 44m", infoDetails(1982, "10 tracks", "44m"))
        assertEquals("17 tracks · 1h 44m", infoDetails(0, "17 tracks", "1h 44m"))
    }

    @Test
    fun `a page that names no running time keeps the line it had`() {
        assertEquals("17 tracks", infoDetails(0, "17 tracks", null))
    }

    @Test
    fun `a credit that would ellipsise stacks instead`() {
        assertTrue(
            infoLineStacks(
                creditWidth = 120,
                detailsWidth = 80,
                availableWidth = 200,
                trailing = 28
            )
        )
        assertFalse(
            infoLineStacks(creditWidth = 90, detailsWidth = 80, availableWidth = 200, trailing = 28)
        )
    }

    @Test
    fun `one label never stacks`() {
        assertFalse(
            infoLineStacks(creditWidth = 0, detailsWidth = 80, availableWidth = 40, trailing = 0)
        )
        assertFalse(
            infoLineStacks(creditWidth = 120, detailsWidth = 0, availableWidth = 40, trailing = 0)
        )
    }
}

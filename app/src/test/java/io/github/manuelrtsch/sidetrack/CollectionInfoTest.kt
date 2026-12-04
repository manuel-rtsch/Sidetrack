package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.ui.infoDetails
import org.junit.Assert.assertEquals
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
}

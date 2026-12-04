package io.github.manuelrtsch.sidetrack

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue lets Sidekit animate a deliberate Up/Down and only parks the row in the measure pass
 * when the animation cannot follow. These pin the two cases that must not wait.
 */
class QueueRowBandTest {
    @Test
    fun `a single step lets the list animate the row into its slot`() {
        assertFalse(parkImmediately(inBand = false, composed = true, sinceLastFocusMs = HOLD_WINDOW_MS + 1))
    }

    @Test
    fun `a key that is still repeating parks the row immediately`() {
        assertTrue(parkImmediately(inBand = false, composed = true, sinceLastFocusMs = HOLD_WINDOW_MS - 1))
    }

    @Test
    fun `a row the viewport has not built parks even for a single step`() {
        assertTrue(parkImmediately(inBand = false, composed = false, sinceLastFocusMs = Long.MAX_VALUE))
    }

    @Test
    fun `a row already in the slot is left alone`() {
        assertFalse(parkImmediately(inBand = true, composed = true, sinceLastFocusMs = 0))
    }
}

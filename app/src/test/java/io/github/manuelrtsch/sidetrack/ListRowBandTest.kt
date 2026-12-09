package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.parkImmediately
import io.github.manuelrtsch.sidetrack.ui.HOLD_WINDOW_MS
import io.github.manuelrtsch.sidetrack.ui.parkImmediately
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The queue glides a deliberate Up/Down and only parks the row in the measure pass when the glide
 * cannot follow. These pin the two cases that must not wait.
 */
class ListRowBandTest {
    @Test
    fun `a single step glides the row into its slot`() {
        assertFalse(parkImmediately(composed = true, sinceLastFocusMs = HOLD_WINDOW_MS + 1))
    }

    @Test
    fun `a key that is still repeating parks the row immediately`() {
        assertTrue(parkImmediately(composed = true, sinceLastFocusMs = HOLD_WINDOW_MS - 1))
    }

    @Test
    fun `a row the viewport has not built parks even for a single step`() {
        assertTrue(parkImmediately(composed = false, sinceLastFocusMs = Long.MAX_VALUE))
    }
}

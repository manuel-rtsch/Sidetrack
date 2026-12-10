package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading
import io.github.manuelrtsch.sidetrack.library.ArtworkLoadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The artwork screen's retry is the only way back from a failed cover fetch, and the loader behind
 * it is an object with no seam a test could fail through. The state the retry drives is tested
 * directly, which is the half a run of the screen would only re-assert.
 */
class ArtworkLoadStateTest {
    @Test
    fun `a fresh page offers no retry`() {
        val load = ArtworkLoadState()

        assertFalse(load.failed)
        assertEquals(0, load.reloadKey)
    }

    @Test
    fun `a fetch that came back empty offers the retry`() {
        val load = ArtworkLoadState()

        load.failedToLoad()

        assertTrue(load.failed)
    }

    @Test
    fun `the retry goes back to loading and restarts the same address`() {
        val load = ArtworkLoadState()
        load.failedToLoad()

        load.retry()

        // The page shows the record again rather than the block, which is what a retry looks like
        // before the answer arrives.
        assertFalse(load.failed)
        // The URL is unchanged, so the key is the only reason the fetch effect re-runs at all.
        assertEquals(1, load.reloadKey)
    }

    @Test
    fun `a second failure after a retry moves the key again`() {
        val load = ArtworkLoadState()
        load.failedToLoad()
        load.retry()

        load.failedToLoad()
        assertTrue(load.failed)

        load.retry()
        assertEquals(2, load.reloadKey)
    }
}

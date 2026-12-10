package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.RefusalStreak
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.more
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A single refused track is the queue's business; a run of them is the session's.
 *
 * The first is skipped, because a region-locked track says nothing about the one behind it. The
 * run is what the field reports described: with nothing to stop it, every refusal costs two loads
 * and a skip, and the end of the queue only fetches more of the same.
 */
class RefusalStreakTest {

    @Test
    fun `the first refusals are skipped`() {
        val streak = RefusalStreak()

        assertTrue(streak.allow())
        assertTrue(streak.allow())
    }

    @Test
    fun `the run stops the queue`() {
        val streak = RefusalStreak()

        repeat(RefusalStreak.LIMIT - 1) { assertTrue(streak.allow()) }

        assertFalse(streak.allow())
    }

    @Test
    fun `a confirmed start ends the run`() {
        val streak = RefusalStreak()
        repeat(RefusalStreak.LIMIT - 1) { streak.allow() }

        // A track the player proved it could play: the next refusal is a new problem, not the
        // same one continuing.
        streak.reset()

        assertTrue(streak.allow())
    }
}

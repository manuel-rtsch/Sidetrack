package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.core.UnavailableRetries
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A refused load is reloaded once, and a second refusal ends the attempt.
 *
 * The refusal that matters is the one librespot answers when the audio could not be fetched: the
 * same item plays on the next press, so skipping on the first `Unavailable` throws away a track
 * that was never unplayable. A second refusal is the item or the service saying no, and reloading
 * it again is what lets the stall detector and the player take turns giving up.
 */
class UnavailableRetriesTest {

    @Test
    fun theFirstRefusalIsReloaded() {
        val retries = UnavailableRetries()

        assertTrue(retries.claim("spotify:track:first"))
    }

    @Test
    fun aSecondRefusalForTheSameAttemptIsNot() {
        val retries = UnavailableRetries()
        retries.claim("spotify:track:first")

        assertFalse(retries.claim("spotify:track:first"))
    }

    @Test
    fun aRefusalForAnotherItemIsItsOwnAttempt() {
        // The queue moved on, so this item has not spent anything yet.
        val retries = UnavailableRetries()
        retries.claim("spotify:track:first")

        assertTrue(retries.claim("spotify:track:second"))
    }

    @Test
    fun aConfirmedStartReleasesTheNextAttempt() {
        val retries = UnavailableRetries()
        retries.claim("spotify:track:first")
        retries.claim("spotify:track:first")

        // The retry worked, so the later refusal of that same item is a fresh problem.
        retries.reset()

        assertTrue(retries.claim("spotify:track:first"))
    }

    @Test
    fun anItemWithoutAKeyIsNeverReloaded() {
        // Nothing to re-address means nothing to reload: skipping is the only way on.
        val retries = UnavailableRetries()

        assertFalse(retries.claim(null))
    }
}

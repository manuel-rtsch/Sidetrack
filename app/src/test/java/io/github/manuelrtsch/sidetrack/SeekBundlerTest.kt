package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.cancel
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.SEEK_BUNDLE_WINDOW_MS
import io.github.manuelrtsch.sidetrack.playback.SeekBundler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the player is asked for when seeks arrive faster than it can answer them.
 *
 * A refill costs a second or two of audio, so the contract is about how many refills a run of
 * presses costs, and whether the offset that survives is the one the user stopped on.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeekBundlerTest {
    private val sent = mutableListOf<Long>()

    private fun TestScope.bundler() = SeekBundler(
        scope = this,
        windowMs = SEEK_BUNDLE_WINDOW_MS,
        dispatch = { sent.add(it) },
        now = { testScheduler.currentTime }
    )

    @Test fun `a lone seek is asked for at once`() = runTest {
        val bundler = bundler()

        bundler.request(30_000L)
        runCurrent()

        assertEquals(listOf(30_000L), sent)
    }

    @Test fun `a run of seeks costs the first and the last`() = runTest {
        val bundler = bundler()

        bundler.request(10_000L)
        advanceTimeBy(100L)
        bundler.request(20_000L)
        advanceTimeBy(100L)
        bundler.request(30_000L)
        advanceTimeBy(100L)
        bundler.request(40_000L)
        advanceTimeBy(SEEK_BUNDLE_WINDOW_MS + 1)
        runCurrent()

        assertEquals("the offset it stopped on, not every step", listOf(10_000L, 40_000L), sent)
    }

    @Test fun `the run is not sent until it has been quiet for the window`() = runTest {
        val bundler = bundler()

        bundler.request(10_000L)
        runCurrent()
        bundler.request(20_000L)
        advanceTimeBy(SEEK_BUNDLE_WINDOW_MS - 1)
        runCurrent()

        assertEquals("a press inside the window restarts it", listOf(10_000L), sent)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(10_000L, 20_000L), sent)
    }

    @Test fun `a seek after a quiet spell goes out at once again`() = runTest {
        val bundler = bundler()

        bundler.request(10_000L)
        advanceTimeBy(SEEK_BUNDLE_WINDOW_MS * 4)
        runCurrent()
        bundler.request(50_000L)
        runCurrent()

        assertEquals(listOf(10_000L, 50_000L), sent)
    }

    @Test fun `a flush sends the waiting offset now`() = runTest {
        val bundler = bundler()

        bundler.request(10_000L)
        runCurrent()
        bundler.request(20_000L)
        bundler.flush()

        assertEquals("a pause must not overtake the seek", listOf(10_000L, 20_000L), sent)

        // And the timer that was cancelled does not send it a second time.
        advanceTimeBy(SEEK_BUNDLE_WINDOW_MS * 2)
        runCurrent()
        assertEquals(listOf(10_000L, 20_000L), sent)
    }

    @Test fun `a flush with nothing waiting sends nothing`() = runTest {
        val bundler = bundler()

        bundler.flush()

        assertEquals(emptyList<Long>(), sent)
    }

    @Test fun `a cancel drops the offset and the timer`() = runTest {
        val bundler = bundler()

        bundler.request(10_000L)
        runCurrent()
        bundler.request(20_000L)
        bundler.cancel()
        advanceTimeBy(SEEK_BUNDLE_WINDOW_MS * 2)
        runCurrent()

        assertEquals("the seek belonged to the item that was replaced", listOf(10_000L), sent)
    }
}

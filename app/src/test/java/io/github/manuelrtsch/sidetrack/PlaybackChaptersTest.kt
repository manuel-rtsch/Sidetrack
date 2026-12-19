package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.Notifier
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.EpisodeMetaRepository
import io.github.manuelrtsch.sidetrack.data.EpisodeProgressRepository
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.playback.PlaybackClock
import io.github.manuelrtsch.sidetrack.playback.PlaybackDriver
import io.github.manuelrtsch.sidetrack.playback.PlaybackEffects
import io.github.manuelrtsch.sidetrack.playback.SEEK_BUNDLE_WINDOW_MS
import io.github.manuelrtsch.sidetrack.playback.TransportState
import io.github.manuelrtsch.sidetrack.test.SilentServiceRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Previous/Next do on an item that carries chapters: a step inside the item, and the usual
 * track behaviour at the first and last chapter. The buttons keep their place either way; nothing
 * here is an Android playback feature.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackChaptersTest {

    /** The test book: four chapters, and a plain track on each side of it in the queue. */
    private val book = Track(
        id = "book",
        title = "A book",
        artist = "Author",
        artistId = "artist",
        albumId = "book",
        artRes = 0,
        durationMs = 400_000L,
        chapters = listOf(
            Chapter(0L, "One"),
            Chapter(100_000L, "Two"),
            Chapter(200_000L, "Three"),
            Chapter(300_000L, "Four")
        ),
        service = ServiceId.Jellyfin
    )
    private val trackA =
        Track("a", "A", "Artist", "artist", "album", 0, 180_000L, service = ServiceId.Jellyfin)
    private val trackB =
        Track("b", "B", "Artist", "artist", "album", 0, 180_000L, service = ServiceId.Jellyfin)

    @Test fun `next steps to the next chapter start`() = runTest(UnconfinedTestDispatcher()) {
        val h = harness(this)
        h.start(book, 0L)

        h.driver.next()
        advanceUntilIdle()

        assertEquals(listOf(100_000L), h.seeks)
        assertEquals(book.id, h.store.value.current?.id)
    }

    @Test fun `next on the last chapter takes the queue's next track`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(this)
            h.start(book, 350_000L)

            h.driver.next()
            advanceUntilIdle()

            assertTrue(h.seeks.isEmpty())
            assertEquals(trackB.id, h.store.value.current?.id)
        }

    @Test fun `previous steps back one chapter`() = runTest(UnconfinedTestDispatcher()) {
        val h = harness(this)
        h.start(book, 250_000L)

        h.driver.previous()
        advanceUntilIdle()

        // 250_000 sits in chapter Three; the chapter before it is Two, at 100_000.
        assertEquals(listOf(100_000L), h.seeks)
        assertEquals(book.id, h.store.value.current?.id)
    }

    @Test fun `previous on the first chapter restarts the item like any other`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(this)
            h.start(book, 50_000L)

            h.driver.previous()
            advanceUntilIdle()

            // No chapter to step back to: past the restart threshold the item restarts, and a
            // chapter is never a reason to leave the first chapter's item.
            assertEquals(listOf(0L), h.seeks)
            assertEquals(book.id, h.store.value.current?.id)
            assertEquals(0L, h.clock.value)
        }

    @Test fun `previous at the very start of the first chapter takes the previous track`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(this)
            h.start(book, 0L)

            h.driver.previous()
            advanceUntilIdle()

            assertTrue(h.seeks.isEmpty())
            assertEquals(trackA.id, h.store.value.current?.id)
        }

    @Test fun `an item without chapters keeps the usual transport`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(this)
            h.start(book.copy(chapters = emptyList()), 50_000L)

            h.driver.previous()
            advanceUntilIdle()

            // No chapters: past the restart threshold Previous restarts the item, as always.
            assertEquals(listOf(0L), h.seeks)
            assertEquals(book.id, h.store.value.current?.id)
            assertEquals(0L, h.clock.value)
        }

    @Test fun `a queue of chapters steps chapter by chapter, then track by track`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = harness(this)
            h.start(book, 0L)

            // Every step is a seek, and the bundler lets them travel one by one: after the first,
            // each wait clears the quiet window so the queued seek goes out.
            fun step() {
                h.driver.next()
                advanceTimeBy(SEEK_BUNDLE_WINDOW_MS + 1)
                advanceUntilIdle()
            }
            step()
            step()
            step()
            // The last chapter has nothing to step to: the queue's next takes over.
            step()

            assertEquals(listOf(100_000L, 200_000L, 300_000L), h.seeks)
            assertEquals(trackB.id, h.store.value.current?.id)
        }

    // A stand-in for the player: records what the driver asked it to seek to.
    private class RecordingSession : SilentServiceRuntime(ServiceId.Jellyfin) {
        val seeks = mutableListOf<Long>()
        override suspend fun seek(positionMs: Long) {
            seeks += positionMs
        }
    }

    private class Harness(
        val store: UiStateStore,
        val queue: QueueRepository,
        val session: RecordingSession,
        val clock: PlaybackClock,
        val driver: PlaybackDriver,
        private val before: Track,
        private val after: Track
    ) {
        val seeks get() = session.seeks

        /**
         * Plays [item] from [positionMs] the way a page Play does, with [trackA] before and
         * [trackB] after it so both fall-throughs have somewhere to go.
         */
        fun start(item: MediaItem, positionMs: Long) {
            session.playback.setNowPlaying(item, positionMs)
            driver.beginPlayback(queue.play(listOf(before, item, after), 1), item, notify = false)
            // The start anchors the clock at the item's resume point; the test wants the bar where
            // the item actually is.
            clock.set(positionMs)
        }
    }

    private fun harness(scope: TestScope): Harness {
        val store = UiStateStore(SidetrackUiState())
        val coroutineScope: CoroutineScope = scope.backgroundScope
        val queue = QueueRepository()
        val session = RecordingSession()
        val clock = PlaybackClock(
            snapshot = { store.value },
            onPosition = {},
            onPlaying = {},
            onEpisodeProgress = {}
        )
        val transport = TransportState(store, coroutineScope)
        val effects = PlaybackEffects(
            store = store,
            queue = queue,
            history = HistoryRepository(),
            episodes = EpisodeProgressRepository(),
            episodeMeta = EpisodeMetaRepository(),
            clock = clock,
            transport = transport,
            playback = { null },
            resumePoint = { null },
            scope = coroutineScope
        )
        val driver = PlaybackDriver(
            store = store,
            clock = clock,
            transport = transport,
            effects = effects,
            notifier = Notifier(store),
            queue = queue,
            session = session,
            catalog = session.catalog,
            mediaKeys = MediaKeys(ServiceId.Jellyfin),
            ensureTrackSaved = {},
            scope = coroutineScope
        )
        return Harness(store, queue, session, clock, driver, trackA, trackB)
    }
}

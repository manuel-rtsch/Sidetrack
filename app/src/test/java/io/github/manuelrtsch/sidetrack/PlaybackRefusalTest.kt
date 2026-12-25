package io.github.manuelrtsch.sidetrack

import io.github.manuelrtsch.sidetrack.app.Notifier
import io.github.manuelrtsch.sidetrack.app.RefusalStreak
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.MediaKeys
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.EpisodeMetaRepository
import io.github.manuelrtsch.sidetrack.data.EpisodeProgressRepository
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.PlaybackEntitlementRuntime
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ReconnectablePlaybackRuntime
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import io.github.manuelrtsch.sidetrack.playback.PlaybackClock
import io.github.manuelrtsch.sidetrack.playback.PlaybackController
import io.github.manuelrtsch.sidetrack.playback.PlaybackDriver
import io.github.manuelrtsch.sidetrack.playback.PlaybackEffects
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import io.github.manuelrtsch.sidetrack.playback.Transport
import io.github.manuelrtsch.sidetrack.playback.TransportState
import io.github.manuelrtsch.sidetrack.test.SilentMediaCatalog
import io.github.manuelrtsch.sidetrack.test.SilentServiceRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the queue does when the service refuses an item.
 *
 * The field reports behind this suite: every track skipped on its own after a while, and a seek
 * pressed before anything had started taking the process down. The two share a cause — a player
 * that is not there — and the fixes share a rule: a refusal is not evidence about the item until
 * the connection has been rebuilt and the item has been asked for again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackRefusalTest {

    @Test
    fun `a refusal is retried on a rebuilt connection, not on the one that refused`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.start()

            harness.driver.onPlaybackUnavailable(transient = false)
            advanceUntilIdle()

            // The reload has to reach a live access point: a second load on the dead one is the bug.
            assertEquals(listOf("reconnect"), harness.session.reconnects)
            assertEquals(T1.id to 0L, harness.session.loads.last())
            assertEquals(T1.id, harness.store.value.current?.id)
        }

    @Test
    fun `a second refusal skips the item without filing it as played`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.start()

            harness.driver.onPlaybackUnavailable(transient = false)
            advanceUntilIdle()
            harness.driver.onPlaybackUnavailable(transient = false)
            advanceUntilIdle()

            assertEquals(T2.id, harness.store.value.current?.id)
            // It never sounded, so it is not a track the user played.
            assertTrue(harness.store.value.recent.isEmpty())
            assertTrue(harness.history.items().isEmpty())
            assertEquals(UiText.of(R.string.notice_skipped_unavailable), harness.store.value.notice)
        }

    @Test
    fun `a run of refusals stops the queue instead of walking it`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.start()

            // Two loads and a skip per item: the queue would otherwise reach the end of the library
            // and Autoplay's fresh tracks after it.
            repeat(RefusalStreak.LIMIT * 2) {
                harness.driver.onPlaybackUnavailable(transient = false)
                advanceUntilIdle()
            }

            assertEquals(T3.id, harness.store.value.current?.id)
            assertEquals(Transport.Idle, harness.store.value.transport)
            assertEquals(UiText.of(R.string.notice_playback_stopped), harness.store.value.notice)
        }

    @Test
    fun `a refusal streak stops without rewinding the failed player`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = SilentServiceRuntime(ServiceId.Spotify).playback
            val seeks = mutableListOf<Long>()
            controller.onSeek = { seeks += it }
            val harness = harness(this, controller)
            harness.start()

            repeat(RefusalStreak.LIMIT * 2) {
                harness.driver.onPlaybackUnavailable(transient = false)
                advanceUntilIdle()
            }

            assertEquals(Transport.Idle, harness.store.value.transport)
            // A seek into librespot's Loading state reloads the refused item, endlessly.
            assertTrue("the failed player was rewound", seeks.isEmpty())
        }

    @Test
    fun `a refused last item stops without rewinding the failed player`() =
        runTest(UnconfinedTestDispatcher()) {
            val controller = SilentServiceRuntime(ServiceId.Spotify).playback
            val seeks = mutableListOf<Long>()
            controller.onSeek = { seeks += it }
            val harness = harness(this, controller, listOf(T1))
            harness.store.update { it.copy(autoplay = false) }
            harness.start()

            repeat(2) {
                harness.driver.onPlaybackUnavailable(transient = false)
                advanceUntilIdle()
            }

            assertEquals(Transport.Idle, harness.store.value.transport)
            assertTrue("the failed player was rewound", seeks.isEmpty())
        }

    @Test
    fun `a finished item at the queue end still rewinds`() = runTest(UnconfinedTestDispatcher()) {
        val controller = SilentServiceRuntime(ServiceId.Spotify).playback
        val seeks = mutableListOf<Long>()
        controller.onSeek = { seeks += it }
        val harness = harness(this, controller, listOf(T1))
        harness.store.update { it.copy(autoplay = false) }
        harness.start()

        harness.driver.onPlaybackEnded()
        advanceUntilIdle()

        assertEquals(listOf(0L), seeks)
    }

    @Test
    fun `an audio key refusal stops at once and says why`() = runTest(UnconfinedTestDispatcher()) {
        val controller = SilentServiceRuntime(ServiceId.Spotify).playback
        val seeks = mutableListOf<Long>()
        controller.onSeek = { seeks += it }
        val harness = harness(this, controller)
        harness.start()

        harness.driver.onPlaybackUnavailable(
            transient = false,
            reason = PlaybackEvent.REASON_AUDIO_KEY
        )
        advanceUntilIdle()

        // An account-level key refusal cannot be fixed by reconnecting or skipping another item.
        assertEquals(T1.id, harness.store.value.current?.id)
        assertEquals(Transport.Idle, harness.store.value.transport)
        assertEquals(
            UiText.of(R.string.notice_playback_audio_key_refused),
            harness.store.value.notice
        )
        assertTrue("the refused connection was rebuilt", harness.session.reconnects.isEmpty())
        assertTrue("the failed player was rewound", seeks.isEmpty())
    }

    @Test
    fun `a transient failure keeps the queue where it is`() = runTest(UnconfinedTestDispatcher()) {
        val harness = harness(this)
        harness.start()

        harness.driver.onPlaybackUnavailable(transient = true)
        advanceUntilIdle()
        harness.driver.onPlaybackUnavailable(transient = true)
        advanceUntilIdle()

        // The item did not refuse; the connection did. Skipping would step over tracks that were
        // never the problem.
        assertEquals(T1.id, harness.store.value.current?.id)
        assertEquals(UiText.of(R.string.notice_playback_stopped), harness.store.value.notice)
    }

    @Test
    fun `an account that cannot stream stops the queue with that reason`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.session.playbackEntitled = false
            harness.start()

            harness.driver.onPlaybackUnavailable(transient = false)
            advanceUntilIdle()
            harness.driver.onPlaybackUnavailable(transient = false)
            advanceUntilIdle()

            assertEquals(T1.id, harness.store.value.current?.id)
            assertEquals(
                UiText.of(R.string.notice_playback_needs_premium),
                harness.store.value.notice
            )
        }

    @Test
    fun `a start the service refuses is retried on a rebuilt connection`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.session.refusePlays = 1

            harness.driver.play(listOf(T1, T2, T3), 0)
            advanceUntilIdle()

            // Pressing play is where most users meet a dead access point, and the start used to be the
            // one refusal that was final.
            assertEquals(listOf("reconnect"), harness.session.reconnects)
            assertEquals(listOf(T1.id to 0L), harness.session.loads)
            assertTrue(harness.store.value.transport !is Transport.Failed)
        }

    @Test
    fun `a start refused twice says why instead of only Couldn't play`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.session.refusePlays = 2

            harness.driver.play(listOf(T1, T2, T3), 0)
            advanceUntilIdle()

            val failed = harness.store.value.transport as Transport.Failed
            assertEquals(UiText.of(R.string.service_track_unavailable), failed.message)
            assertEquals(UiText.of(R.string.service_track_unavailable), harness.store.value.notice)
            // The budget is spent, and the queue stays on the item the user asked for.
            assertEquals(T1.id, harness.store.value.current?.id)
        }

    @Test
    fun `a start refused for an account that cannot stream says Premium`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.session.playbackEntitled = false
            harness.session.refusePlays = 2

            harness.driver.play(listOf(T1, T2, T3), 0)
            advanceUntilIdle()

            assertEquals(
                UiText.of(R.string.notice_playback_needs_premium),
                harness.store.value.notice
            )
        }

    @Test
    fun `a start refused without a connection is not retried`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.session.refusePlays = 5
            harness.session.playFailure = ServiceFailure.Network

            harness.driver.play(listOf(T1, T2, T3), 0)
            advanceUntilIdle()

            // Nothing about a rebuild helps a radio that is off, and the retry would cost a walk
            // through every access point.
            assertTrue(harness.session.reconnects.isEmpty())
            assertEquals(UiText.of(R.string.service_unreachable), harness.store.value.notice)
        }

    @Test
    fun `a seek before anything is loaded starts the item at the offset`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            // A restored queue: the store has an item, the player has none — the state the process
            // used to die in.
            harness.store.update { it.copy(current = T1, upcoming = listOf(T2)) }
            assertNull(harness.session.playback.current)

            harness.driver.seekTo(10_000L)
            advanceUntilIdle()

            assertEquals(listOf(T1.id to 10_000L), harness.session.loads)
            assertTrue(harness.session.seeks.isEmpty())
        }

    @Test
    fun `a seek the player refuses is a notice, not a crash`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            harness.store.update { it.copy(current = T1) }
            harness.session.playback.setNowPlaying(T1, 0L)
            harness.session.refuseSeeks = true

            harness.driver.seekTo(10_000L)
            advanceUntilIdle()

            assertNotNull(harness.store.value.notice)
            assertEquals(Transport.Idle, harness.store.value.transport)
        }

    @Test
    fun `a seek on an item of unknown length is not a rewind`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = harness(this)
            // An item restored from disk carries no duration until the service reports one; clamping
            // to it used to send every seek to the start.
            harness.store.update { it.copy(current = T1.copy(durationMs = 0L)) }
            harness.session.playback.setNowPlaying(T1, 0L)

            harness.driver.seekTo(30_000L)
            advanceUntilIdle()

            assertEquals(listOf(30_000L), harness.session.seeks)
        }

    // A stand-in for the player: it records the calls the driver makes and refuses a seek the way
    // librespot does when nothing is loaded.
    private class FailingSession :
        SilentServiceRuntime(ServiceId.Spotify),
        ReconnectablePlaybackRuntime,
        PlaybackEntitlementRuntime {

        val reconnects = mutableListOf<String>()
        val loads = mutableListOf<Pair<String, Long>>()
        val seeks = mutableListOf<Long>()
        var refuseSeeks = false

        /** How many starts to refuse before one is allowed to load, and how it is refused. */
        var refusePlays = 0
        var playFailure = ServiceFailure.TrackUnavailable

        /** What /me said; true until a plan is known. */
        override var playbackEntitled: Boolean = true

        override suspend fun reconnectPlayback() {
            reconnects += "reconnect"
        }

        override suspend fun play(item: MediaItem, positionMs: Long, gapless: Boolean) {
            if (refusePlays > 0) {
                refusePlays--
                throw ServiceException(playFailure, "refused")
            }
            loads += item.id to positionMs
        }

        override suspend fun seek(positionMs: Long) {
            if (refuseSeeks) {
                throw ServiceException(
                    ServiceFailure.NotConnected,
                    "Playback is not ready"
                )
            }
            seeks += positionMs
        }
    }

    private class Harness(
        val store: UiStateStore,
        val queue: QueueRepository,
        val history: HistoryRepository,
        val session: FailingSession,
        val driver: PlaybackDriver,
        private val items: List<Track>
    ) {
        /** Puts the queue on its first item the way a page Play does. */
        fun start() {
            driver.beginPlayback(queue.play(items, 0), items.first(), notify = false)
        }
    }

    private fun harness(
        scope: TestScope,
        controller: PlaybackController? = null,
        items: List<Track> = listOf(T1, T2, T3)
    ): Harness {
        val store = UiStateStore(SidetrackUiState())
        val coroutineScope: CoroutineScope = scope.backgroundScope
        val queue = QueueRepository()
        val history = HistoryRepository()
        val session = FailingSession()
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
            history = history,
            episodes = EpisodeProgressRepository(),
            episodeMeta = EpisodeMetaRepository(),
            clock = clock,
            transport = transport,
            // Most refusal paths are about the queue and the store; the tests that check the
            // player's transport attach a controller instead.
            playback = { controller },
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
            catalog = SilentMediaCatalog(),
            mediaKeys = MediaKeys(ServiceId.Spotify),
            ensureTrackSaved = {},
            scope = coroutineScope
        )
        return Harness(store, queue, history, session, driver, items)
    }

    private companion object {
        fun track(id: String) = Track(
            id = id,
            title = id,
            artist = "Artist",
            artistId = "artist",
            albumId = "album",
            artRes = 0,
            durationMs = 180_000L,
            service = ServiceId.Spotify
        )

        val T1 = track("t1")
        val T2 = track("t2")
        val T3 = track("t3")
    }
}

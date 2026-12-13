package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.data.EpisodeProgressRepository
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.data.ResumePoint
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.data.SpotifySession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The playhead half of the Spotify view-model events: seeks, loading/position/playing corrections
 * and the queue restore offsets. Queue progression lives in [SpotifyViewModelEventTest].
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyViewModelPositionTest : SpotifyViewModelTestBase() {
    @Test fun `an episode resumes at its saved local offset`() = runTest(dispatcher) {
        val progress = EpisodeProgressRepository(now = { 1_000L })
        progress.record("lw5", 1_200_000L, 2_529_000L)
        val vm = SidetrackViewModel(
            SpotifyMediaCatalog(MockSpotifyDataSource),
            episodeProgressRepository = progress,
            simulatePlayback = false
        ).also { viewModels += it }
        val episode = MockSpotifyDataSource.shows.first().episodes.last { it.id == "lw5" }

        vm.playItem(episode)

        assertEquals(1_200_000L, vm.playbackPositionMs.value)
    }

    @Test fun `seeking an episode saves the new local offset`() = runTest(dispatcher) {
        val progress = EpisodeProgressRepository(now = { 1_000L })
        val vm = SidetrackViewModel(
            SpotifyMediaCatalog(MockSpotifyDataSource),
            episodeProgressRepository = progress,
            simulatePlayback = false
        ).also { viewModels += it }
        val episode = MockSpotifyDataSource.shows.first().episodes.last { it.id == "lw5" }
        vm.playItem(episode)

        vm.seekTo(900_000L)

        assertEquals(900_000L, progress.resumePosition("lw5"))
    }

    @Test fun `a stale loading event after a seek does not move the bar back`() = runTest(
        dispatcher
    ) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:seek1")
        vm.playItem(track)
        vm.seekTo(120_000L)

        vm.handlePlaybackEvent(
            event("""{"type":"loading","uri":"spotify:track:seek1","positionMs":10000}""")
        )

        assertEquals(120_000L, vm.playbackPositionMs.value)
        assertEquals(track.id, vm.state.value.current?.id)
    }

    @Test fun `a seeked event confirms and adopts the new offset`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:seek2")
        vm.playItem(track)
        vm.seekTo(120_000L)

        vm.handlePlaybackEvent(event("""{"type":"seeked","positionMs":120000}"""))

        assertEquals(120_000L, vm.playbackPositionMs.value)
    }

    @Test fun `a regular position event cannot cancel a pending seek`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:seek4")
        vm.playItem(track)
        vm.seekTo(120_000L)

        vm.handlePlaybackEvent(event("""{"type":"position","positionMs":121500}"""))

        assertEquals(120_000L, vm.playbackPositionMs.value)
    }

    @Test fun `a position event from the old clock is ignored after a seek`() = runTest(
        dispatcher
    ) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:seek3")
        vm.playItem(track)
        vm.seekTo(120_000L)

        vm.handlePlaybackEvent(event("""{"type":"position","positionMs":10000}"""))

        assertEquals(120_000L, vm.playbackPositionMs.value)
    }

    @Test fun `loading event adopts the position the player will start at`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:load1")
        vm.playItem(track)

        vm.handlePlaybackEvent(
            event("""{"type":"loading","uri":"spotify:track:load1","positionMs":5000}""")
        )

        assertEquals(5_000L, vm.playbackPositionMs.value)
        assertTrue(vm.state.value.isPlaying)
    }

    @Test fun `loading event for another item is ignored`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:load2")
        vm.playItem(track)

        vm.handlePlaybackEvent(
            event("""{"type":"loading","uri":"spotify:track:other","positionMs":5000}""")
        )

        assertEquals(0L, vm.playbackPositionMs.value)
    }

    @Test fun `playing event keeps the UI clock instead of the decoder lead`() = runTest(
        dispatcher
    ) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:play1")
        vm.playItem(track)
        vm.seekTo(120_000L)

        vm.handlePlaybackEvent(
            event("""{"type":"playing","uri":"spotify:track:play1","positionMs":150000}""")
        )

        assertEquals(120_000L, vm.playbackPositionMs.value)
        assertTrue(vm.state.value.isPlaying)
    }

    @Test fun `paused event stops the transport`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:pause1")
        vm.playItem(track)

        vm.handlePlaybackEvent(event("""{"type":"paused","uri":"spotify:track:pause1"}"""))

        assertFalse(vm.state.value.isPlaying)
    }

    @Test fun `positionCorrection adopts the confirmed position`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(
            uri = "spotify:track:correction1"
        )
        vm.playItem(track)

        vm.handlePlaybackEvent(event("""{"type":"positionCorrection","positionMs":42000}"""))

        assertEquals(42_000L, vm.playbackPositionMs.value)
    }

    @Test fun `a distant position event is adopted as a seek from another client`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val track = MockSpotifyDataSource.recentlyPlayed.first().copy(
                uri = "spotify:track:jump1"
            )
            vm.playItem(track)

            vm.handlePlaybackEvent(event("""{"type":"position","positionMs":90000}"""))

            assertEquals(90_000L, vm.playbackPositionMs.value)
        }

    @Test fun `a nearby position event does not move the bar`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:jump2")
        vm.playItem(track)

        vm.handlePlaybackEvent(event("""{"type":"position","positionMs":2000}"""))

        assertEquals(0L, vm.playbackPositionMs.value)
    }

    @Test fun `a restored queue resumes the matching track at its saved offset`() = runTest(
        dispatcher
    ) {
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(
            id = "resume-a",
            uri = "spotify:track:resume-a"
        )
        val session = SpotifySession()
        SpotifySession::class.java.getDeclaredField("resumePoint").apply {
            isAccessible = true
            set(session, ResumePoint(track.key, 42_000L))
        }
        val queue = QueueRepository(load = { QueueRepository.Snapshot(current = track) })

        val vm = SidetrackViewModel(
            SpotifyMediaCatalog(MockSpotifyDataSource),
            queue = queue,
            session = session,
            simulatePlayback = false
        ).also { viewModels += it }

        assertEquals(track.id, vm.state.value.current?.id)
        assertEquals(42_000L, vm.playbackPositionMs.value)
    }

    @Test fun `a resume point for another track does not move the restored item`() = runTest(
        dispatcher
    ) {
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(
            id = "resume-b",
            uri = "spotify:track:resume-b"
        )
        val session = SpotifySession()
        SpotifySession::class.java.getDeclaredField("resumePoint").apply {
            isAccessible = true
            set(
                session,
                ResumePoint(MediaKey(ServiceId.Spotify, MediaType.Track, "someone-else"), 42_000L)
            )
        }
        val queue = QueueRepository(load = { QueueRepository.Snapshot(current = track) })

        val vm = SidetrackViewModel(
            SpotifyMediaCatalog(MockSpotifyDataSource),
            queue = queue,
            session = session,
            simulatePlayback = false
        ).also { viewModels += it }

        assertEquals(track.id, vm.state.value.current?.id)
        assertEquals(0L, vm.playbackPositionMs.value)
    }
}

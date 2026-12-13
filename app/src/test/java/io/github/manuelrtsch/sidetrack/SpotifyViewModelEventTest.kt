package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.data.SpotifySession
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The queue-progression half of the Spotify view-model events: stopped/unavailable/ended, the
 * recently-played history, the now-playing notice and shuffle/repeat adoption. The playhead
 * events live in [SpotifyViewModelPositionTest].
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyViewModelEventTest : SpotifyViewModelTestBase() {
    @Test fun `stopped event clears the current item and queue`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first()
        vm.playItem(track)
        assertTrue(vm.state.value.current != null)

        vm.handlePlaybackEvent(event("""{"type":"stopped"}"""))

        assertNull(vm.state.value.current)
        assertTrue(vm.state.value.upcoming.isEmpty())
        assertFalse(vm.state.value.isPlaying)
    }

    /**
     * A refusal buys the item one reload, because the refusal that reaches the player is usually a
     * failed fetch rather than an unplayable item. Staying on a second refusal is what would let
     * the stall detector recover a track that can never load, so that one moves the queue on.
     */
    @Test fun `unavailable event reloads once before skipping`() = runTest(dispatcher) {
        val vm = viewModel()
        val items = MockSpotifyDataSource.recentlyPlayed.take(2)
        vm.play(items, 0)

        vm.handlePlaybackEvent(event("""{"type":"unavailable"}"""))

        // The reload attempt: still the refused item, and nothing announced, because the user did
        // not lose the track.
        assertEquals(items[0].id, vm.state.value.current?.id)
        assertNull(vm.state.value.notice)

        vm.handlePlaybackEvent(event("""{"type":"unavailable"}"""))

        assertEquals(items[1].id, vm.state.value.current?.id)
        assertEquals(UiText.of(R.string.notice_skipped_unavailable), vm.state.value.notice)
    }

    @Test fun `shuffle and repeat events are adopted from the native player`() = runTest(
        dispatcher
    ) {
        val vm = viewModel()

        vm.handlePlaybackEvent(event("""{"type":"shuffle","shuffle":true}"""))
        vm.handlePlaybackEvent(event("""{"type":"repeat","track":true}"""))

        assertTrue(vm.state.value.shuffle)
        assertEquals(RepeatMode.Track, vm.state.value.repeat)
    }

    @Test fun `ended event advances to the next queued track`() = runTest(dispatcher) {
        val vm = viewModel()
        val items = MockSpotifyDataSource.recentlyPlayed.take(2)
        vm.play(items, 0)

        vm.handlePlaybackEvent(event("""{"type":"ended"}"""))

        assertEquals(items[1].id, vm.state.value.current?.id)
    }

    @Test fun `end of track timer stops before advancing`() = runTest(dispatcher) {
        val session = SpotifySession()
        val vm = SidetrackViewModel(
            SpotifyMediaCatalog(MockSpotifyDataSource),
            session = session,
            simulatePlayback = false
        ).also { viewModels += it }
        val items = MockSpotifyDataSource.recentlyPlayed.take(2)
        vm.play(items, 0)
        vm.setSleepTimerEndOfTrack()

        vm.handlePlaybackEvent(event("""{"type":"ended"}"""))

        assertEquals(items[0].id, vm.state.value.current?.id)
        assertFalse(vm.state.value.isPlaying)
        assertEquals(SleepTimerState.Finished, vm.sleepTimer.value)
    }

    @Test fun `starting a new item shows the now-playing notice`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first()

        vm.playItem(track)

        assertEquals(track.id, vm.state.value.nowPlayingNotice?.id)
    }

    @Test fun `dismissing the now-playing notice clears it`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.playItem(MockSpotifyDataSource.recentlyPlayed.first())

        vm.dismissNowPlayingNotice()

        assertNull(vm.state.value.nowPlayingNotice)
    }

    @Test fun `resuming the current item does not show the now-playing notice`() = runTest(
        dispatcher
    ) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first()
        vm.playItem(track)
        vm.dismissNowPlayingNotice()
        vm.togglePlayPause()

        vm.playItem(track)

        assertNull(vm.state.value.nowPlayingNotice)
    }

    @Test fun `the now-playing notice clears after its timeout`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.playItem(MockSpotifyDataSource.recentlyPlayed.first())

        advanceTimeBy(NOW_PLAYING_NOTICE_MS + 1)
        runCurrent()

        assertNull(vm.state.value.nowPlayingNotice)
    }

    @Test fun `a started item enters recently played only after switching away from it`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val items = MockSpotifyDataSource.recentlyPlayed.take(2)

            vm.play(items, 0)

            // The now-playing row and the first recently played row must not be the same item.
            assertTrue(vm.state.value.recent.isEmpty())

            vm.handlePlaybackEvent(event("""{"type":"ended"}"""))

            assertEquals(items[0].id, vm.state.value.recent.firstOrNull()?.id)
            assertEquals(items[1].id, vm.state.value.current?.id)
        }

    @Test fun `replaying an item from recently played takes it back out of the list`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val items = MockSpotifyDataSource.recentlyPlayed.take(2)
            vm.play(items, 0)
            vm.next()
            assertEquals(listOf(items[0].id), vm.state.value.recent.map { it.id })

            vm.playNow(items[0])

            // The item is playing now, so it belongs to Now Playing until the user switches away.
            assertEquals(items[0].id, vm.state.value.current?.id)
            assertEquals(listOf(items[1].id), vm.state.value.recent.map { it.id })
        }

    @Test fun `stopping playback does not add the stopped item to recently played`() =
        runTest(dispatcher) {
            val vm = viewModel()
            vm.playItem(MockSpotifyDataSource.recentlyPlayed.first())

            vm.handlePlaybackEvent(event("""{"type":"stopped"}"""))

            assertTrue(vm.state.value.recent.isEmpty())
        }

    @Test fun `a show episode plays alone and ends on itself`() = runTest(dispatcher) {
        val vm = viewModel()
        val episode = MockSpotifyDataSource.shows.first().episodes.first()

        vm.playEpisode(episode)

        assertEquals(episode.id, vm.state.value.current?.id)
        // A show's list is newest-first, so the row after this one is an older episode: queueing the
        // list would autoplay backwards through the archive. Lining up more is Add to queue.
        assertTrue(vm.state.value.upcoming.isEmpty())

        vm.handlePlaybackEvent(event("""{"type":"ended"}"""))

        // Autoplay only extends a track's queue, so nothing else is pulled in behind an episode.
        assertEquals(episode.id, vm.state.value.current?.id)
        assertTrue(vm.state.value.upcoming.isEmpty())
        assertFalse(vm.state.value.isPlaying)
    }

    @Test fun `a repeat mode left over from songs does not loop a finished episode`() =
        runTest(dispatcher) {
            val vm = viewModel()
            val episode = MockSpotifyDataSource.shows.first().episodes.first()
            vm.playEpisode(episode)
            vm.cycleRepeat()
            assertEquals(RepeatMode.Context, vm.state.value.repeat)

            vm.handlePlaybackEvent(event("""{"type":"ended"}"""))

            // Episodes have no repeat control, so the leftover mode must not replay it forever.
            assertFalse(vm.state.value.isPlaying)
            assertEquals(episode.id, vm.state.value.current?.id)
        }

    @Test fun `event for another uri does not change the current item`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(uri = "spotify:track:ns1")
        vm.playItem(track)

        vm.handlePlaybackEvent(event("""{"type":"stopped","uri":"spotify:track:someone-else"}"""))

        assertEquals(track.id, vm.state.value.current?.id)
    }

    @Test fun `repeat events adopt context and off`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.handlePlaybackEvent(event("""{"type":"repeat","context":true}"""))
        assertEquals(RepeatMode.Context, vm.state.value.repeat)

        vm.handlePlaybackEvent(event("""{"type":"repeat"}"""))
        assertEquals(RepeatMode.Off, vm.state.value.repeat)
    }

    @Test fun `shuffle off event turns shuffle off`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.toggleShuffle()
        assertTrue(vm.state.value.shuffle)

        vm.handlePlaybackEvent(event("""{"type":"shuffle","shuffle":false}"""))

        assertFalse(vm.state.value.shuffle)
    }

    @Test fun `ended event for another item does not advance the queue`() = runTest(dispatcher) {
        val vm = viewModel()
        val items = MockSpotifyDataSource.recentlyPlayed.take(2)
            .mapIndexed { index, item -> item.copy(uri = "spotify:track:ended$index") }
        vm.play(items, 0)

        vm.handlePlaybackEvent(event("""{"type":"ended","uri":"spotify:track:someone-else"}"""))

        assertEquals(items[0].id, vm.state.value.current?.id)
    }

    @Test fun `unavailable event for another item does not pause`() = runTest(dispatcher) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first().copy(
            uri = "spotify:track:unavailable1"
        )
        vm.playItem(track)

        vm.handlePlaybackEvent(
            event("""{"type":"unavailable","uri":"spotify:track:someone-else"}""")
        )

        assertTrue(vm.state.value.isPlaying)
        assertNull(vm.state.value.notice)
    }

    @Test fun `next at the end of the queue says so instead of doing nothing`() = runTest(
        dispatcher
    ) {
        val vm = viewModel()
        val track = MockSpotifyDataSource.recentlyPlayed.first()
        vm.playItem(track)

        vm.next()

        assertEquals(track.id, vm.state.value.current?.id)
        assertEquals(UiText.of(R.string.notice_end_of_queue), vm.state.value.notice)
    }
}

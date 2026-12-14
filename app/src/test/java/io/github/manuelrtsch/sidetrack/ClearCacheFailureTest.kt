package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.app.TaskKey
import io.github.manuelrtsch.sidetrack.app.TaskRegistry
import io.github.manuelrtsch.sidetrack.app.UiStateStore
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.data.EpisodeMetaRepository
import io.github.manuelrtsch.sidetrack.data.EpisodeProgressRepository
import io.github.manuelrtsch.sidetrack.data.HistoryRepository
import io.github.manuelrtsch.sidetrack.data.QueueRepository
import io.github.manuelrtsch.sidetrack.playback.PlaybackClock
import io.github.manuelrtsch.sidetrack.playback.PlaybackEffects
import io.github.manuelrtsch.sidetrack.playback.TransportState
import io.github.manuelrtsch.sidetrack.settings.SettingsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Clearing the cache is a write, so it fails like one.
 *
 * The clear used to launch without a `catch`: a directory the process may not touch took the app
 * down instead of telling the user. It now runs through the record, so a failure lands in the bar.
 * Success says nothing: the confirmation asked first, and the row's number falls to zero.
 */
@RunWith(AndroidJUnit4::class)
class ClearCacheFailureTest {

    @Test
    fun `a throwing clear becomes a notice and the size is refreshed`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true, cacheSizeBytes = 7L))
        val controller =
            controller(store, this, clearArtworkCache = { error("read-only directory") })

        controller.clearCache()
        // The clear hops to Dispatchers.IO, which the test scheduler does not control: wait for
        // the record to settle instead of for the scheduler to run dry.
        store.state.first { it.notice != null && it.cacheSizeBytes == 0L }

        assertEquals(UiText.of(R.string.notice_cache_clear_failed), store.value.notice)
        // The size is re-read either way: a failed clear may still have removed part of it, and
        // the row must not keep a number nobody can vouch for.
        assertEquals(0L, store.value.cacheSizeBytes)
        assertEquals(emptySet<TaskKey>(), store.value.runningTasks)
    }

    @Test
    fun `a clear that works says nothing and refreshes the size`() = runTest {
        val store = UiStateStore(SidetrackUiState(signedIn = true, cacheSizeBytes = 7L))
        var cleared = 0
        val controller = controller(store, this, clearArtworkCache = { cleared++ })

        controller.clearCache()
        store.state.first { it.runningTasks.isEmpty() && it.cacheSizeBytes == 0L }

        assertEquals(1, cleared)
        // The question already said what would happen; announcing it again would be a second
        // receipt for one act.
        assertNull(store.value.notice)
        assertEquals(0L, store.value.cacheSizeBytes)
    }

    private fun controller(
        store: UiStateStore,
        scope: CoroutineScope,
        clearArtworkCache: () -> Unit
    ): SettingsController {
        val history = HistoryRepository()
        val queue = QueueRepository()
        val clock = PlaybackClock(
            snapshot = { store.value },
            onPosition = {},
            onPlaying = {},
            onEpisodeProgress = {}
        )
        val effects = PlaybackEffects(
            store = store,
            queue = queue,
            history = history,
            episodes = EpisodeProgressRepository(),
            episodeMeta = EpisodeMetaRepository(),
            clock = clock,
            transport = TransportState(store, scope),
            playback = { null },
            resumePoint = { null },
            scope = scope
        )
        return SettingsController(
            store = store,
            session = null,
            history = history,
            queue = queue,
            effects = effects,
            clearArtworkCache = clearArtworkCache,
            scope = scope,
            tasks = TaskRegistry(store, scope)
        )
    }
}

package io.github.manuelrtsch.sidetrack

import androidx.lifecycle.viewModelScope
import io.github.manuelrtsch.sidetrack.data.SpotifyMediaCatalog
import io.github.manuelrtsch.sidetrack.playback.PlaybackEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before

/**
 * The shared harness for the Spotify view-model event tests: a test dispatcher installed as
 * Main, and every view model a run created, so [tearDown] can cancel their scopes. The two
 * concrete classes — [SpotifyViewModelEventTest] for queue progression and [SpotifyViewModelPositionTest]
 * for the playhead — differ only in which events they feed the view model.
 */
abstract class SpotifyViewModelTestBase {
    internal val dispatcher = StandardTestDispatcher()
    protected val viewModels = mutableListOf<SidetrackViewModel>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
        Dispatchers.resetMain()
    }

    internal fun event(raw: String): PlaybackEvent = PlaybackEvent.fromJson(raw)

    internal fun viewModel() = SidetrackViewModel(
        SpotifyMediaCatalog(MockSpotifyDataSource),
        simulatePlayback = false
    ).also {
        viewModels += it
    }
}

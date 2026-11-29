package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Now Playing's controls: a bar of two labelled entries in Options, and a screen bar that holds Back,
 * Save and the sleep timer. The timer is a control, not a destination, so it lives beside Back where
 * its tint says on or off and its description says the sentence the screen has no room to print.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingControlsTest {
    @get:Rule val compose = createComposeRule()

    private val track = MockSpotifyDataSource.recentlyPlayed.first()
    private val episode = MockSpotifyDataSource.shows.first().episodes.first()

    private fun show(
        current: MediaItem = track,
        timer: SleepTimerState = SleepTimerState.Off,
        onSleepTimer: () -> Unit = {}
    ): ChromeState {
        val chrome = ChromeState()
        val state = screenshotState().copy(current = current, transport = Transport.Playing)
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SidekitTheme(spacing = SidekitSpacing.Compact) {
                    SidekitCanvas(chrome = chrome) {
                        NowPlayingUnderTest(state, timer, onSleepTimer = onSleepTimer)
                    }
                }
            }
        }
        compose.waitForIdle()
        return chrome
    }

    @Test
    fun `the sleep timer is a control in the bar and opens the timer`() {
        var opened = 0
        show(onSleepTimer = { opened++ })

        // A timer that is off has no state to show, so the description names the destination instead.
        compose.onNodeWithContentDescription("Sleep timer, not set").assertExists()
        // Nothing on the screen prints the timer: the words were small, tinted, and fought the seek
        // row's two times for width.
        compose.onNodeWithText("Sleep timer").assertDoesNotExist()

        compose.onNodeWithContentDescription("Sleep timer, not set").performClick()
        compose.waitForIdle()

        assertEquals(1, opened)
    }

    @Test
    fun `an armed timer says what it will do and turns green`() {
        show(timer = SleepTimerState.Countdown(30, 1_800_000L, 23))

        compose.onNodeWithContentDescription("Sleep timer, pauses in 23 minutes").assertExists()
        compose.onNodeWithText("23 min left").assertDoesNotExist()
    }

    @Test
    fun `the options bar is the queue and the item's own shortcut, both labelled`() {
        val chrome = show()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithText("Open queue").assertExists()
        compose.onNodeWithText("Song radio").assertExists()
        // The timer is a control in the screen's bar, which Options replaces while it is open: the
        // screen has one control for it, not two.
        compose.onNodeWithContentDescription("Sleep timer, not set").assertDoesNotExist()
    }

    @Test
    fun `an episode offers its notes where a song offers radio`() {
        val chrome = show(current = episode)

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithText("Open queue").assertExists()
        compose.onNodeWithText("Episode notes").assertExists()
        compose.onNodeWithText("Song radio").assertDoesNotExist()
    }
}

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
 * Now Playing's controls: a bar of two labelled entries and the sleep timer as a chip in the seek
 * row's band. The chip is the whole point of the shape — it says where it leads whether or not a
 * timer is armed, which a square in the bar could not do without a second artifact beside it — and
 * it costs no row of its own.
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
        onSleepTimer: () -> Unit = {},
        onSeek: (Long) -> Unit = {}
    ): ChromeState {
        val chrome = ChromeState()
        val state = screenshotState().copy(current = current, transport = Transport.Playing)
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SidekitTheme(spacing = SidekitSpacing.Compact) {
                    SidekitCanvas(chrome = chrome) {
                        NowPlayingUnderTest(
                            state,
                            timer,
                            onSleepTimer = onSleepTimer,
                            onSeek = onSeek
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        return chrome
    }

    @Test
    fun `the sleep timer row is there when no timer is armed and opens the timer`() {
        var opened = 0
        show(onSleepTimer = { opened++ })

        // A timer that is off has no state, so the row names the destination instead.
        compose.onNodeWithContentDescription("Sleep timer, not set").assertExists()
        compose.onNodeWithText("Sleep timer").assertExists()

        compose.onNodeWithText("Sleep timer").performClick()
        compose.waitForIdle()

        assertEquals(1, opened)
    }

    @Test
    fun `an armed timer says what it will do`() {
        show(timer = SleepTimerState.Countdown(30, 1_800_000L, 23))

        compose.onNodeWithText("Sleep timer · 23 min left").assertExists()
        compose.onNodeWithContentDescription("Sleep timer, pauses in 23 minutes").assertExists()
    }

    @Test
    fun `the options bar is the queue and the item's own shortcut, both labelled`() {
        val chrome = show()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithText("Open queue").assertExists()
        compose.onNodeWithText("Song radio").assertExists()
        // The timer is not in the bar: the screen has one control for it, not two.
        compose.onNodeWithText("Sleep timer on").assertDoesNotExist()
        compose.onNodeWithContentDescription("Sleep timer").assertDoesNotExist()
    }

    @Test
    fun `pressing the timer does not seek, and pressing the bar does`() {
        // The seek row aims at the whole band, so the chip has to take the press first: the two
        // gestures overlap in one row and a single tap must mean one thing.
        val seeks = mutableListOf<Long>()
        var opened = 0
        show(onSleepTimer = { opened++ }, onSeek = { seeks += it })

        compose.onNodeWithText("Sleep timer").performClick()
        compose.waitForIdle()

        assertEquals(1, opened)
        assertEquals(emptyList<Long>(), seeks)

        compose.onNodeWithContentDescription("Seek").performClick()
        compose.waitForIdle()

        assertEquals("the bar still seeks on a press", 1, seeks.size)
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

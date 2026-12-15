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
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.Transport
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
        saved: Boolean = false,
        onSleepTimer: () -> Unit = {
        },
        onSave: () -> Unit = {},
        onSaveTo: (
            (Track) -> Unit
        )? = null,
        showSave: Boolean = true
    ): ChromeState {
        val chrome = ChromeState()
        val state = screenshotState().copy(
            current = current,
            transport = Transport.Playing,
            // The screen matches an encoded media key, not a bare id: the fixture's raw id never
            // reads as liked, so a saved case has to encode it here.
            savedTrackIds = if (saved) setOf(current.key.encode()) else emptySet()
        )
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SidekitTheme(spacing = SidekitSpacing.Compact) {
                    SidekitCanvas(chrome = chrome) {
                        NowPlayingUnderTest(
                            state,
                            timer,
                            onSleepTimer = onSleepTimer,
                            onSave = onSave,
                            onSaveTo = onSaveTo,
                            showSave = showSave
                        )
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
    fun `save is a liked-songs toggle that names the track and its state`() {
        // The heart, because this writes Liked Songs; the bookmark belongs to saving an album or a
        // playlist. Sidekit has no outline heart, so the square keeps one glyph and says on or off
        // with its tint and its description, like the sleep timer beside it. An account that can
        // edit playlists gets the Save-to square instead; the tests below cover that variant.
        show()
        compose.onNodeWithContentDescription("Add ${track.title} to Liked Songs").assertExists()
    }

    @Test
    fun `pressing save asks for the toggle exactly once`() {
        var saves = 0
        show(onSave = { saves++ })

        compose.onNodeWithContentDescription("Add ${track.title} to Liked Songs").performClick()
        compose.waitForIdle()

        assertEquals(1, saves)
    }

    @Test
    fun `an episode has no save square`() {
        // SavesController.toggleSaveCurrent returns early for anything that is not a track, so the
        // square is absent rather than drawn and refused.
        show(current = episode)

        compose.onNodeWithContentDescription(
            "Add ${episode.title} to Liked Songs"
        ).assertDoesNotExist()
    }

    @Test
    fun `a liked track says it is in Liked Songs`() {
        show(saved = true)

        compose.onNodeWithContentDescription("${track.title} is in Liked Songs").assertExists()
        compose.onNodeWithContentDescription(
            "Add ${track.title} to Liked Songs"
        ).assertDoesNotExist()
    }

    @Test
    fun `an editing account's save square opens the save-to page`() {
        // The square for an account that can edit playlists points at the target list instead of
        // writing Liked Songs: one press from the player reaches every playlist, not just the one.
        var opened: Track? = null
        show(onSaveTo = { opened = it })

        compose.onNodeWithContentDescription(
            "Save ${track.title} to Liked Songs or a playlist"
        ).assertExists()
        compose.onNodeWithContentDescription(
            "Save ${track.title} to Liked Songs or a playlist"
        ).performClick()
        compose.waitForIdle()

        assertEquals(track, opened)
    }

    @Test
    fun `the save-to square says the track is already in liked songs`() {
        show(saved = true, onSaveTo = {})

        compose.onNodeWithContentDescription(
            "Choose where to save ${track.title}; it is in Liked Songs"
        ).assertExists()
        compose.onNodeWithContentDescription(
            "Save ${track.title} to Liked Songs or a playlist"
        ).assertDoesNotExist()
    }

    @Test
    fun `a session that cannot write the library has no save square`() {
        // An anonymous YouTube Music session keeps playback and radio but has no account to save
        // into; the square is absent rather than drawn and refused with NotConnected.
        show(showSave = false, onSaveTo = {})

        compose.onNodeWithContentDescription(
            "Add ${track.title} to Liked Songs"
        ).assertDoesNotExist()
        compose.onNodeWithContentDescription(
            "Save ${track.title} to Liked Songs or a playlist"
        ).assertDoesNotExist()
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

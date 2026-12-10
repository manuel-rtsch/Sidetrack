package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.SidetrackUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.Transport
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * The experimental song layout is behind a persisted setting, so the wiring is what can break:
 * the setting has to swap the layout, and the Options bar must stay at three squares in either
 * layout.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtworkBackdropTest {
    @get:Rule val compose = createComposeRule()

    private val settings by lazy { SidetrackLocalSettings(RuntimeEnvironment.getApplication()) }
    private val track = MockSpotifyDataSource.recentlyPlayed.first()
    private val cover = "${track.title} artwork"

    @After
    fun resetSetting() {
        settings.nowPlayingBackdrop = false
    }

    private fun showNowPlaying(chrome: ChromeState, onAlbum: () -> Unit = {}) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SidekitTheme(spacing = SidekitSpacing.Compact) {
                    SidekitCanvas(chrome = chrome) {
                        NowPlayingUnderTest(
                            SidetrackUiState(current = track, transport = Transport.Playing),
                            onAlbum = onAlbum
                        )
                    }
                }
            }
        }
    }

    @Test
    fun theSettingSwitchesTheSongLayout() {
        settings.nowPlayingBackdrop = false
        showNowPlaying(ChromeState())
        // The old layout: the cover is a tile and a focus target.
        compose.onNodeWithContentDescription(cover).assertExists()

        compose.runOnIdle { settings.nowPlayingBackdrop = true }
        compose.waitForIdle()

        // The tiled cover is gone; the title now sits on the artwork itself.
        compose.onNodeWithContentDescription(cover).assertDoesNotExist()
        compose.onNodeWithText(track.title).assertExists()
    }

    @Test
    fun theNormalOptionsBarHoldsTwoLabelledEntries() {
        settings.nowPlayingBackdrop = false
        val chrome = ChromeState()
        showNowPlaying(chrome)

        // The timer is a control in the screen's bar, beside Back and Save, not an Options entry.
        compose.onNodeWithContentDescription("Sleep timer, not set").assertExists()

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        compose.onNodeWithText("Open queue").assertExists()
        compose.onNodeWithText("Song radio").assertExists()
        // The backdrop toggle lives in Settings.
        compose.onNodeWithText("Backdrop off").assertDoesNotExist()
    }

    @Test
    fun theBackdropOptionsKeepSongRadio() {
        settings.nowPlayingBackdrop = true
        val chrome = ChromeState()
        showNowPlaying(chrome)

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        // The artwork itself opens the album, so Song radio stays the item's shortcut in both
        // layouts, and the album row is the keypad's way to it here.
        compose.onNodeWithText("Open queue").assertExists()
        compose.onNodeWithText("Song radio").assertExists()
        compose.onNodeWithText("Album").assertExists()
        compose.onNodeWithText("Backdrop on").assertDoesNotExist()
    }

    @Test
    fun theBackdropLayoutGivesTheAlbumAFocusTarget() {
        settings.nowPlayingBackdrop = true
        var albums = 0
        showNowPlaying(ChromeState(), onAlbum = { albums++ })

        // The cover is spent on the background and the backdrop is pointer-only, so the album is a
        // row here: a keypad user lands on it and Enter opens the album, as a tap would.
        val album = compose.onNodeWithText("Album")
        album.assertExists()
        album.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.RequestFocus))
        album.performClick()

        assertEquals(1, albums)
    }

    @Test
    fun theCoverLayoutLeavesTheAlbumToTheCoverItself() {
        settings.nowPlayingBackdrop = false
        showNowPlaying(ChromeState())

        // The tile is the album there, and it is a focus target, so a second row would be a second
        // way to the same page in the tightest layout of the app.
        compose.onNodeWithContentDescription(cover).assertExists()
        compose.onNodeWithText("Album").assertDoesNotExist()
    }
}

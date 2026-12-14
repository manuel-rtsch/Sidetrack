package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.ui.ListCursorState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Up from the first row reaches the page's header tiles.
 *
 * The header is the list's first item, so its place is index 0 — a value it must be given, not the
 * running counter the list builder walks. A counter read inside an item lambda names wherever the
 * builder finished, which binds the header's [ListCursorState] requester to a place nothing stands
 * on: the keypad then steps onto the header and finds nobody to hand the focus to, and the tiles
 * are unreachable from the rows below them.
 *
 * The labels and the credit line between the header and the rows are decorative, so a step skips
 * them instead of stopping there.
 */
@RunWith(AndroidJUnit4::class)
class HeaderCursorReachTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private val state = screenshotState()

    /** A playlist page: its credit line names the owner and leads nowhere. */
    private val playlist: Collection =
        runBlocking { MockSpotifyDataSource.collection(CollectionType.Playlist, "late_night") }!!

    /** An album page: its credit line is the artist, so it is a place of its own. */
    private val album: Collection = runBlocking {
        MockSpotifyDataSource.collection(
            CollectionType.Album,
            MockSpotifyDataSource.albums.first().id
        )
    }!!

    private var page by mutableStateOf(Page.Playlist)

    private enum class Page { Playlist, Album, Artist }

    private fun show() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing()) {
                SidekitCanvas {
                    when (page) {
                        Page.Playlist -> CollectionShot(playlist, state)
                        Page.Album -> CollectionShot(album, state)
                        Page.Artist -> ArtistShot(state)
                    }
                }
            }
        }
        settle()
    }

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    /** What the element holding the key announces, as a row's text or a tile's description. */
    private fun focusedLabels(): List<String> =
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().map { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                ?: ""
        }

    /** Puts the key on [title]'s row and steps once with [key]. */
    private fun stepFrom(title: String, key: Key) {
        compose.onNodeWithText(title).requestFocus()
        settle()
        compose.onNodeWithText(title).assertIsFocused()
        compose.onNodeWithText(title).performKeyInput { pressKey(key) }
        settle()
    }

    private fun assertClimbedOntoTheHeader(rowTitle: String) {
        compose.onAllNodes(isFocused()).assertCountEquals(1)
        assertNotEquals(
            "the key must leave the first row for the header, not stay on it",
            rowTitle,
            focusedLabels().single()
        )
        compose.onNodeWithText(rowTitle).assertIsNotFocused()
    }

    @Test
    fun upFromTheFirstPlaylistRowReachesTheTiles() {
        page = Page.Playlist
        show()
        val first = playlist.items.first()
        stepFrom(first.title, Key.DirectionUp)
        assertClimbedOntoTheHeader(first.title)
    }

    @Test
    fun upFromTheFirstAlbumRowReachesTheCreditLineAndThenTheTiles() {
        page = Page.Album
        show()
        val first = album.items.first()
        stepFrom(first.title, Key.DirectionUp)
        // The album's credit line is the artist, so it is a place: one step lands on it.
        compose.onNodeWithText(first.title).assertIsNotFocused()
        val onCredit = focusedLabels().single()
        assertNotEquals(first.title, onCredit)
        // The header is one more step up.
        compose.onAllNodes(isFocused())[0].performKeyInput { pressKey(Key.DirectionUp) }
        settle()
        assertClimbedOntoTheHeader(first.title)
    }

    @Test
    fun upFromTheFirstArtistTrackReachesTheTiles() {
        page = Page.Artist
        show()
        val first = runBlocking {
            MockSpotifyDataSource.topTracks(MockSpotifyDataSource.artists.first()).items
        }.first()
        stepFrom(first.title, Key.DirectionUp)
        assertClimbedOntoTheHeader(first.title)
    }

    @Test
    fun downFromTheHeaderReturnsToTheFirstRow() {
        page = Page.Playlist
        show()
        val first = playlist.items.first()
        stepFrom(first.title, Key.DirectionUp)
        assertClimbedOntoTheHeader(first.title)
        compose.onAllNodes(isFocused())[0].performKeyInput { pressKey(Key.DirectionDown) }
        settle()
        compose.onNodeWithText(first.title).assertIsFocused()
    }
}

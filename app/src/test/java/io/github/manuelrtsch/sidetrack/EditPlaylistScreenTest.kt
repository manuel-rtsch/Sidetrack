package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.delete
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.playlist.EditPlaylistScreen
import io.github.manuelrtsch.sidetrack.playlist.PlaylistEdits
import io.github.manuelrtsch.sidetrack.playlist.PlaylistRemoval
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The playlist editor is the one management surface for a playlist the account owns: the page it
 * came from plays, this one changes. These tests pin the three things it owns — the name, the rows
 * and the deletion — and that neither a name nor a row is written before Save.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditPlaylistScreenTest {
    @get:Rule val compose = createComposeRule()

    private val playlist = runBlocking {
        MockSpotifyDataSource.collection(CollectionType.Playlist, "late_night")
    }!!.copy(playlistActions = PlaylistActions.All)

    private val chrome = ChromeState()

    private fun show(
        onSave: (suspend (PlaylistEdits) -> Boolean)? = {
            true
        },
        canRename: Boolean = true,
        canRemoveItems: Boolean = true,
        canAddItems: Boolean = true,
        onAddSongs: (() -> Unit)? = {
        },
        onDelete: (suspend () -> Boolean)? = {
            true
        },
        onDeleteInBackground: (() -> Unit)? = null,
        onDeleted: () -> Unit = {}
    ) {
        compose.setContent {
            SidekitTheme {
                SidekitCanvas(chrome = chrome) {
                    EditPlaylistScreen(
                        playlist,
                        ChromeUiState(),
                        onBack = {},
                        onSave = onSave,
                        canRename = canRename,
                        canRemoveItems = canRemoveItems,
                        canAddItems = canAddItems,
                        onAddSongs = onAddSongs,
                        onDelete = onDelete,
                        onDeleteInBackground = onDeleteInBackground,
                        onDeleted = onDeleted,
                        onDismissNotice = {},
                        onDismissNowPlaying = {}
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the editor shows the name, the rows and how many there are`() {
        show()

        compose.onNodeWithText("Edit playlist").assertExists()
        compose.onNodeWithContentDescription("Playlist name").assertExists()
        compose.onNodeWithText("TRACKS · ${playlist.totalItems}").assertExists()
        compose.onNodeWithText(playlist.items.first().title).assertExists()
        // Nothing is written until Save, and nothing differs yet.
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `the editor opens at the top without focusing the name`() {
        show()

        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun `Add songs opens the picker where the playlist accepts items`() {
        var opened = 0
        show(canAddItems = true, onAddSongs = { opened++ })

        compose.onNodeWithText("Add songs").assertExists().performClick()

        assertEquals(1, opened)
    }

    @Test
    fun `Add songs is absent where the playlist refuses items`() {
        show(canAddItems = false)

        compose.onNodeWithText("Add songs").assertDoesNotExist()
    }

    @Test
    fun `Done leaves the field while the bar's Save writes the name`() {
        var saved: PlaylistEdits? = null
        show(onSave = { edits ->
            saved = edits
            true
        })

        // Nothing to save until the text differs from the current name.
        compose.onNodeWithText("Save").assertDoesNotExist()

        compose.onNodeWithContentDescription("Playlist name").performTextReplacement("Night Drive")
        compose.waitForIdle()
        assertNull(saved)

        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()

        assertEquals("Night Drive", saved?.name)
        assertTrue(saved?.removals.isNullOrEmpty())
        // The save is the commit, so the old name is not offered back.
        compose.onNodeWithText("Restore old name").assertDoesNotExist()
    }

    @Test
    fun `a row's delete gutter asks before it leaves the draft, and Save writes it`() {
        var saved: PlaylistEdits? = null
        show(onSave = { edits ->
            saved = edits
            true
        })

        val first = playlist.items.first()
        compose.onNodeWithText(first.title).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Remove ${first.title}").performClick()
        compose.waitForIdle()

        // The question is red and the bar's close square is the way out of it.
        compose.onNodeWithContentDescription(
            "Remove ${first.title} from this playlist"
        ).assertExists()
        compose.onNodeWithContentDescription("Cancel").assertExists()
        assertNull(saved)

        compose.onNodeWithContentDescription(
            "Remove ${first.title} from this playlist"
        ).performClick()
        compose.waitForIdle()

        // A confirmed row leaves the draft, not the playlist: nothing is written before Save.
        assertNull(saved)
        compose.onNodeWithText(first.title).assertDoesNotExist()

        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()

        assertEquals(PlaylistEdits(playlist.title, listOf(PlaylistRemoval(first, 0))), saved)
    }

    @Test
    fun `a playlist that cannot remove items shows no rows`() {
        show(canRemoveItems = false, canAddItems = false)

        compose.onNodeWithText(playlist.items.first().title).assertDoesNotExist()
        compose.onNodeWithText("TRACKS · ${playlist.totalItems}").assertDoesNotExist()
    }

    @Test
    fun `Delete lives in Options and the offer waits out its window`() {
        var deletedInBackground = 0
        var closed = 0
        var deleted = false
        show(
            onDelete = {
                deleted = true
                true
            },
            onDeleteInBackground = { deletedInBackground++ },
            onDeleted = { closed++ }
        )

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        compose.onNodeWithText("Delete playlist").performClick()
        compose.waitForIdle()

        // The offer owns the bar: nothing is written until it is refused or its window runs out.
        compose.onNodeWithText("Restore playlist").assertExists()
        assertEquals(false, deleted)

        // The close square accepts the deletion: it commits in the background, and the editor
        // leaves with the page it belongs to.
        compose.onNodeWithContentDescription("Dismiss").performClick()
        compose.waitForIdle()

        assertEquals(1, deletedInBackground)
        assertEquals(1, closed)
        assertEquals(false, deleted)
    }

    @Test
    fun `a save that the service refuses keeps the draft`() {
        var saved: PlaylistEdits? = null
        show(onSave = { edits ->
            saved = edits
            false
        })

        compose.onNodeWithContentDescription("Playlist name").performTextReplacement("Night Drive")
        compose.waitForIdle()
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()

        assertEquals("Night Drive", saved?.name)
        compose.onNodeWithText("Save").assertExists()
    }
}

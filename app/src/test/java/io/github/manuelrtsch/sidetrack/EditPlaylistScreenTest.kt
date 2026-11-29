package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The playlist editor is the one management surface for a playlist the account owns: the page it
 * came from plays, this one changes. These tests pin the three things it owns — the name, the rows
 * and the deletion — and that a removal still asks before it writes.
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
        onRename: (suspend (String) -> Boolean)? = { true },
        onDelete: (suspend () -> Boolean)? = { true },
        onDeleteInBackground: (() -> Unit)? = null,
        onDeleted: () -> Unit = {},
        onRemoveItem: ((MediaItem, Int) -> Unit)? = { _, _ -> }
    ) {
        compose.setContent {
            SidekitTheme {
                SidekitCanvas(chrome = chrome) {
                    EditPlaylistScreen(
                        playlist,
                        ChromeUiState(),
                        onBack = {},
                        onRename = onRename,
                        onDelete = onDelete,
                        onDeleteInBackground = onDeleteInBackground,
                        onDeleted = onDeleted,
                        onRemoveItem = onRemoveItem,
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
    }

    @Test
    fun `Done leaves the field while the bar's Rename writes the name`() {
        var renamed: String? = null
        show(onRename = { name ->
            renamed = name
            true
        })

        // Nothing to rename until the text differs from the current name.
        compose.onNodeWithText("Rename").assertDoesNotExist()

        compose.onNodeWithContentDescription("Playlist name").performTextReplacement("Night Drive")
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()

        assertEquals("Night Drive", renamed)
        // A rename destroys the name it replaced, so the page offers it back.
        compose.onNodeWithText("Restore old name").assertExists()
    }

    @Test
    fun `a row asks before it leaves the playlist and names its index`() {
        var removed: Pair<MediaItem, Int>? = null
        show(onRemoveItem = { item, index -> removed = item to index })

        val first = playlist.items.first()
        compose.onNodeWithText(first.title).performClick()
        compose.waitForIdle()

        // The question is red and the bar's close square is the way out of it.
        compose.onNodeWithContentDescription("Remove ${first.title} from this playlist").assertExists()
        compose.onNodeWithContentDescription("Cancel").assertExists()

        compose.onNodeWithContentDescription("Remove ${first.title} from this playlist").performClick()
        compose.waitForIdle()

        assertEquals(first, removed?.first)
        assertEquals(0, removed?.second)
    }

    @Test
    fun `a playlist that cannot remove items shows no rows`() {
        show(onRemoveItem = null)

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
    fun `a rename that the service refuses keeps the offer away`() {
        var renamed: String? = null
        show(onRename = { name ->
            renamed = name
            false
        })

        compose.onNodeWithContentDescription("Playlist name").performTextReplacement("Night Drive")
        compose.onNodeWithText("Rename").performClick()
        compose.waitForIdle()

        assertEquals("Night Drive", renamed)
        compose.onNodeWithText("Restore old name").assertDoesNotExist()
    }
}

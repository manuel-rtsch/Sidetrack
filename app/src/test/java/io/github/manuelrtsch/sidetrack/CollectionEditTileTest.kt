package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The playlist page's third tile is Edit where the page can change something, and Save everywhere
 * else. The edit page owns the name, the rows and the deletion, so the page itself is a playback
 * surface with a two-entry Options bar instead of a three-entry one.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CollectionEditTileTest {
    @get:Rule val compose = createComposeRule()

    private val state = screenshotState()

    private fun show(collection: Collection, onEdit: (() -> Unit)?) {
        compose.setContent {
            SidekitTheme {
                SidekitCanvas(chrome = ChromeState()) {
                    CollectionScreen(
                        collection,
                        state.saved,
                        state.playback,
                        state.chrome,
                        onBack = {},
                        onPlay = {},
                        onPlayPause = {},
                        onItem = {},
                        onSave = {},
                        onArtist = {},
                        onAddToQueue = {},
                        onAddItemToQueue = {},
                        onEnsureSavedTrack = {},
                        onNowPlaying = {},
                        onArtwork = {},
                        onLoadMore = {},
                        loadingMore = false,
                        onDismissNotice = {},
                        onDismissNowPlaying = {},
                        onEdit = onEdit
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun playlist(actions: PlaylistActions) = runBlocking {
        MockSpotifyDataSource.collection(CollectionType.Playlist, "late_night")
    }!!.copy(playlistActions = actions)

    @Test
    fun `an editable playlist trades its Save tile for Edit`() {
        show(playlist(PlaylistActions.All), onEdit = {})

        compose.onNodeWithContentDescription("Edit").assertExists()
        compose.onNodeWithContentDescription("Save").assertDoesNotExist()
        compose.onNodeWithContentDescription("Saved").assertDoesNotExist()
    }

    @Test
    fun `a read-only playlist keeps Save`() {
        show(playlist(PlaylistActions.None), onEdit = null)

        compose.onNodeWithContentDescription("Save").assertExists()
        compose.onNodeWithContentDescription("Edit").assertDoesNotExist()
    }

    @Test
    fun `an album has nothing to edit`() {
        val album = runBlocking { MockSpotifyDataSource.collection(CollectionType.Album, "night_signals") }!!
        show(album, onEdit = null)

        compose.onNodeWithContentDescription("Save").assertExists()
        compose.onNodeWithContentDescription("Edit").assertDoesNotExist()
        compose.onNodeWithText(album.title).assertExists()
    }
}

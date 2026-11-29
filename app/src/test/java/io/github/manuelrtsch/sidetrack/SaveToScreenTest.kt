package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The Add-to page puts the Liked Songs toggle beside the cover, above the playlists. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SaveToScreenTest {
    @get:Rule val compose = createComposeRule()

    private val track = MockSpotifyDataSource.albums.first().tracks.first()
    private val playlist = MockSpotifyDataSource.playlists.first()

    private fun show(
        saved: Boolean = false,
        playlists: PlaylistUiState = PlaylistUiState(
            choices = listOf(playlist),
            loaded = true
        ),
        onLike: () -> Unit = {},
        onAdd: suspend (Playlist) -> Int? = { null },
        onRemove: suspend (Playlist, Int) -> Boolean = { _, _ -> false }
    ) {
        compose.setContent {
            SidekitTheme {
                SidekitCanvas {
                    SaveToScreen(
                        track,
                        playlists,
                        saved,
                        ChromeUiState(),
                        onBack = {},
                        onLoadMore = {},
                        onRetry = {},
                        onLike = onLike,
                        onAdd = onAdd,
                        onRemove = onRemove,
                        onDismissNotice = {},
                        onDismissNowPlaying = {}
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the two-tile header sits above the playlist heading`() {
        show()

        compose.onNodeWithText("Save track to…").assertExists()
        compose.onNodeWithContentDescription("${track.title} artwork").assertExists()
        compose.onNodeWithContentDescription("Add to liked songs").assertExists()
        compose.onNodeWithText("ADD TO PLAYLIST").assertExists()
        compose.onNodeWithText(playlist.name).assertExists()
    }

    @Test
    fun `an unsaved track is liked from the header tile`() {
        var likes = 0
        show(onLike = { likes++ })

        compose.onNodeWithContentDescription("Add to liked songs").performClick()
        compose.waitForIdle()

        assertEquals(1, likes)
    }

    @Test
    fun `a saved track shows a filled liked tile and can be unliked here`() {
        var likes = 0
        show(saved = true, onLike = { likes++ })

        compose.onNodeWithContentDescription("Liked").assertExists()
        compose.onNodeWithContentDescription("Liked").performClick()
        compose.waitForIdle()

        assertEquals(1, likes)
    }

    @Test
    fun `unliking a saved track offers it back`() {
        show(saved = true)

        compose.onNodeWithContentDescription("Liked").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Restore track").assertExists()
        compose.onNodeWithContentDescription("Restore ${track.title} to Liked Songs").assertExists()
    }

    @Test
    fun `a playlist row marks itself added after the write lands`() {
        show(onAdd = { 7 })

        compose.onNodeWithText(playlist.name).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Added").assertExists()
    }

    @Test
    fun `pressing an added playlist again undoes that add`() {
        var removedIndex: Int? = null
        show(
            onAdd = { 7 },
            onRemove = { _, index ->
                removedIndex = index
                true
            }
        )

        compose.onNodeWithText(playlist.name).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Added").assertExists()

        compose.onNodeWithText(playlist.name).performClick()
        compose.waitForIdle()

        assertEquals(7, removedIndex)
        compose.onNodeWithText("Added").assertDoesNotExist()
    }

    @Test
    fun `an empty account still shows the liked tile`() {
        show(playlists = PlaylistUiState(loaded = true))

        compose.onNodeWithContentDescription("Add to liked songs").assertExists()
        compose.onNodeWithText("No playlists you can add to").assertExists()
    }
}

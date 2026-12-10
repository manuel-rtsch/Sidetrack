package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.PlaylistUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddResult
import io.github.manuelrtsch.sidetrack.playlist.SaveToScreen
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
        canCreate: Boolean = false,
        onCreate: () -> Unit = {},
        onLike: () -> Unit = {},
        /** Read inside composition, so a test can flip the mark between taps and recompose. */
        contained: () -> Set<String> = { emptySet() },
        onAdd: suspend (Playlist) -> PlaylistAddResult = { PlaylistAddResult.Failed },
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
                        canCreatePlaylist = canCreate,
                        onBack = {},
                        onLoadMore = {},
                        onRetry = {},
                        onLike = onLike,
                        onCreatePlaylist = onCreate,
                        contained = contained(),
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
        show(onAdd = { PlaylistAddResult.Added(7) })

        compose.onNodeWithText(playlist.name).performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Added").assertExists()
    }

    @Test
    fun `pressing an added playlist again undoes that add`() {
        var removedIndex: Int? = null
        show(
            onAdd = { PlaylistAddResult.Added(7) },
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
    fun `a playlist that already holds the track shows the checkmark and writes nothing`() {
        var adds = 0
        show(
            contained = { setOf(playlist.key.encode()) },
            onAdd = {
                adds++
                PlaylistAddResult.Added(1)
            }
        )

        compose.onNodeWithText("Already added").assertExists()
        compose.onNodeWithText(playlist.name).performClick()
        compose.waitForIdle()

        assertEquals(0, adds)
        compose.onNodeWithText("Already added").assertExists()
    }

    @Test
    fun `an add the controller also marks as membership stays undoable`() {
        // The real pair: a landed add marks the membership, which feeds this page the same row as
        // a pre-tap "Already added". The second tap must still undo this visit's add — the mark
        // is the check's answer for later visits, not a lock on the row just written.
        val membership = mutableStateOf(emptySet<String>())
        var removedIndex: Int? = null
        show(
            contained = { membership.value },
            onAdd = {
                membership.value = setOf(playlist.key.encode())
                PlaylistAddResult.Added(7)
            },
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
    }

    @Test
    fun `an empty account still shows the liked tile`() {
        show(playlists = PlaylistUiState(loaded = true))

        compose.onNodeWithContentDescription("Add to liked songs").assertExists()
        compose.onNodeWithText("No playlists you can add to").assertExists()
    }

    @Test
    fun `an account that can create gets a New playlist row above its playlists`() {
        var creates = 0
        show(canCreate = true, onCreate = { creates++ })

        compose.onNodeWithText("New playlist").assertExists()
        compose.onNodeWithText("New playlist").performClick()
        compose.waitForIdle()

        assertEquals(1, creates)
    }

    @Test
    fun `an empty page offers to create the first playlist`() {
        show(playlists = PlaylistUiState(loaded = true), canCreate = true)

        compose.onNodeWithText("New playlist").assertExists()
        compose.onNodeWithText("Create one with New playlist").assertExists()
    }

    @Test
    fun `an account that cannot create points at the Library instead`() {
        show(playlists = PlaylistUiState(loaded = true))

        compose.onNodeWithText("New playlist").assertDoesNotExist()
        compose.onNodeWithText("Create one in Library").assertExists()
    }
}

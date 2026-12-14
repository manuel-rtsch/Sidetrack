package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddResult
import io.github.manuelrtsch.sidetrack.playlist.PlaylistAddSongsScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaylistAddSongsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val playlist = runBlocking {
        MockSpotifyDataSource.collection(CollectionType.Playlist, "late_night")
    }!!.copy(playlistActions = PlaylistActions.All)

    private val first = playlist.items.filterIsInstance<Track>()[0]
    private val second = playlist.items.filterIsInstance<Track>()[1]

    private fun show(
        collection: Collection = playlist.copy(items = emptyList()),
        recent: List<Track> = listOf(first, second),
        onAdd: suspend (Track) -> PlaylistAddResult = {
            PlaylistAddResult.Added(0)
        }
    ) {
        val chrome = ChromeState()
        compose.setContent {
            SidekitTheme {
                SidekitCanvas(chrome = chrome) {
                    PlaylistAddSongsScreen(
                        collection,
                        recent,
                        ChromeUiState(),
                        onBack = {},
                        onAdd = onAdd,
                        onDismissNotice = {},
                        onDismissNowPlaying = {}
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a recent track adds on press and takes the added mark`() {
        val added = mutableListOf<Track>()
        show(onAdd = { track ->
            added += track
            PlaylistAddResult.Added(added.size - 1)
        })

        compose.onNodeWithText(second.title).performClick()
        compose.waitForIdle()

        assertEquals(listOf(second), added)
        compose.onNodeWithText("Added").assertExists()
    }

    @Test
    fun `a track the playlist already holds writes nothing`() {
        var calls = 0
        show(
            collection = playlist.copy(items = listOf(first)),
            recent = listOf(first),
            onAdd = {
                calls++
                PlaylistAddResult.Added(0)
            }
        )

        compose.onNodeWithText("Already added").assertExists()
        compose.onNodeWithText(first.title).performClick()
        compose.waitForIdle()

        assertEquals(0, calls)
    }

    @Test
    fun `an empty history keeps the picker on the page`() {
        show(recent = emptyList())

        compose.onNodeWithText("No recently played tracks").assertExists()
    }
}

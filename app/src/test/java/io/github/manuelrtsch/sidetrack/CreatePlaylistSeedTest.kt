package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.playlist.CreatePlaylistScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** A playlist made from the Save-to picker is made with the track that sent the user there. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CreatePlaylistSeedTest {
    @get:Rule val compose = createComposeRule()

    private val seeded = MockSpotifyDataSource.albums.first().tracks.first()
    private val recent = MockSpotifyDataSource.albums.last().tracks.first()

    @Test
    fun `the caller's seed is created into the playlist without a second tap`() {
        var submitted: List<MediaKey>? = null
        compose.setContent {
            SidekitTheme {
                SidekitCanvas {
                    CreatePlaylistScreen(
                        ChromeUiState(),
                        recentTracks = listOf(recent),
                        seedTracks = listOf(seeded),
                        onBack = {},
                        onSubmit = { _, seed -> submitted = seed },
                        onDismissNotice = {},
                        onDismissNowPlaying = {}
                    )
                }
            }
        }
        compose.waitForIdle()

        // Both tracks are offered; the seed is already chosen, the recent one is not.
        compose.onNodeWithText(seeded.title).assertExists()
        compose.onNodeWithText(recent.title).assertExists()
        compose.onNodeWithText("START WITH · 1 SELECTED").assertExists()

        compose.onNodeWithContentDescription("Playlist name").performTextInput("Late night")
        compose.onNodeWithText("Create").performClick()
        compose.waitForIdle()

        assertEquals(listOf(seeded.key), submitted)
    }

    @Test
    fun `a seed can be taken back out before the playlist is made`() {
        var submitted: List<MediaKey>? = null
        compose.setContent {
            SidekitTheme {
                SidekitCanvas {
                    CreatePlaylistScreen(
                        ChromeUiState(),
                        seedTracks = listOf(seeded),
                        onBack = {},
                        onSubmit = { _, seed -> submitted = seed },
                        onDismissNotice = {},
                        onDismissNowPlaying = {}
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(seeded.title).performClick()
        compose.onNodeWithContentDescription("Playlist name").performTextInput("Empty")
        compose.onNodeWithText("Create").performClick()
        compose.waitForIdle()

        assertEquals(emptyList<MediaKey>(), submitted)
    }
}

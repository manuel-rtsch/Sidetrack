package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.components.SidekitText
import io.github.manuelrtsch.sidetrack.ui.AlbumRowContext
import io.github.manuelrtsch.sidetrack.ui.RowSubtextText
import io.github.manuelrtsch.sidetrack.ui.albumRowSubtext
import io.github.manuelrtsch.sidetrack.ui.artistRowSubtext
import io.github.manuelrtsch.sidetrack.ui.playlistRowSubtext
import io.github.manuelrtsch.sidetrack.ui.rowSubtext
import io.github.manuelrtsch.sidetrack.ui.showRowSubtext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RowSubtextTest {
    @get:Rule val compose = createComposeRule()

    private val album = Album(
        id = "night_signals",
        title = "Night Signals",
        artist = "Aurora Vale",
        artistId = "aurora",
        year = 2024,
        artRes = 0,
        tracks = emptyList(),
        trackCount = 10
    )

    private val artist = Artist(
        id = "aurora",
        name = "Aurora Vale",
        artRes = 0,
        albumIds = List(3) { "album-$it" }
    )

    private val playlist = Playlist(
        id = "road",
        name = "Road",
        owner = "You",
        ownerId = null,
        artRes = 0,
        tracks = emptyList(),
        trackCount = 8
    )

    private val show = Show(
        id = "northline",
        name = "Northline Audio",
        publisher = "Northline",
        artRes = 0,
        episodes = emptyList(),
        episodeCount = 5
    )

    private fun assertRendered(expected: String, content: @Composable () -> String) {
        compose.setContent {
            SidekitPreviewFrame {
                SidekitText(content())
            }
        }
        compose.onNodeWithText(expected).assertExists()
    }

    @Test
    fun `a list album names the artist before the year`() {
        assertRendered("Aurora Vale · 2024") { albumRowSubtext(album).text }
    }

    @Test
    fun `an artist page drops the artist it already names`() {
        assertRendered("2024 · 10 tracks") {
            albumRowSubtext(album, AlbumRowContext.ArtistPage).text
        }
    }

    @Test
    fun `an artist names how many albums it has`() {
        assertRendered("3 albums") { artistRowSubtext(artist).text }
    }

    @Test
    fun `one album is singular`() {
        assertRendered("1 album") {
            artistRowSubtext(
                Artist(id = "solo", name = "Solo", artRes = 0, albumIds = listOf("album"))
            ).text
        }
    }

    @Test
    fun `a playlist names its owner before the count`() {
        assertRendered("You · 8 tracks") { playlistRowSubtext(playlist).text }
    }

    @Test
    fun `a show names its publisher before the episode count`() {
        assertRendered("Northline · 5 episodes") { showRowSubtext(show).text }
    }

    @Test
    fun `at most two facts survive, in the order they matter`() {
        assertEquals(RowSubtextText("first", "second"), rowSubtext("", "first", "second", "third"))
    }

    @Test
    fun `one fact has no separator`() {
        assertEquals("Aurora Vale", rowSubtext("Aurora Vale").text)
    }
}

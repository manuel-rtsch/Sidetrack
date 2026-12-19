package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.core.BadgeCorner
import io.github.manuelrtsch.sidetrack.core.LibraryRow
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.SAVED_BADGE_TAG
import io.github.manuelrtsch.sidetrack.core.SavedBadge
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.likeGlyph
import io.github.manuelrtsch.sidetrack.core.rowBadgeShape
import io.github.manuelrtsch.sidetrack.core.savedBadge
import io.github.manuelrtsch.sidetrack.playback.ROW_CHIP_TAG
import io.github.manuelrtsch.sidetrack.playback.RowAudio
import io.github.manuelrtsch.sidetrack.ui.rowSubtext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * A row's saved/followed mark: the corner chip on a cover, an info-line chip on a numbered row,
 * and never a decoration — the row's state description carries the word.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SavedBadgeTest {
    @get:Rule val compose = createComposeRule()

    private val track = MockSpotifyDataSource.track("ns1")!!
    private val saved = SavedBadge(SidekitIcon.FavoriteFill, R.string.a11y_saved)
    private val followed = SavedBadge(likeGlyph, R.string.a11y_following)

    private fun stateDescription(value: String) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

    private fun savedChip() = compose.onNodeWithTag(SAVED_BADGE_TAG, useUnmergedTree = true)

    @Test
    fun `a saved track wears the mark on the cover and the row says Saved`() {
        compose.setContent {
            SidekitPreviewFrame { MediaRow(track, savedBadge = saved, onClick = {}) }
        }
        compose.waitForIdle()

        savedChip().assertExists()
        compose.onNodeWithText("Afterglow").assert(stateDescription("Saved"))

        // On the cover, not in the text column: the chip ends where the title begins.
        val chip = savedChip().fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Afterglow", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("the mark belongs to the cover", chip.right <= title.left)
    }

    @Test
    fun `a numbered row without artwork puts the mark on the info line`() {
        compose.setContent {
            SidekitPreviewFrame {
                MediaRow(track, index = 2, showArt = false, savedBadge = saved, onClick = {})
            }
        }
        compose.waitForIdle()

        savedChip().assertExists()
        compose.onNodeWithText("Afterglow").assert(stateDescription("Saved"))

        // With no cover the chip stands in the text column, ahead of the artist.
        val chip = savedChip().fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Afterglow", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("the mark belongs to the info line", chip.left >= title.left)
    }

    @Test
    fun `a followed artist says Following, not Saved`() {
        compose.setContent {
            SidekitPreviewFrame {
                LibraryRow(
                    artRes = 0,
                    title = "Aurora Vale",
                    subtext = rowSubtext("3 albums"),
                    savedBadge = followed,
                    onClick = {}
                )
            }
        }
        compose.waitForIdle()

        savedChip().assertExists()
        compose.onNodeWithText("Aurora Vale").assert(stateDescription("Following"))
    }

    @Test
    fun `a row that plays and is saved says both, and the chips keep their corners`() {
        compose.setContent {
            SidekitPreviewFrame {
                LibraryRow(
                    artRes = 0,
                    title = "Night Signals",
                    subtext = rowSubtext("Aurora Vale · 2024"),
                    audio = RowAudio(playing = true, position = MutableStateFlow(0L)),
                    savedBadge = saved,
                    onClick = {}
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Night Signals").assert(stateDescription("Playing, Saved"))
        val playing = compose.onNodeWithTag(ROW_CHIP_TAG, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val membership = savedChip().fetchSemanticsNode().boundsInRoot
        assertTrue("one meaning per corner", membership.left > playing.right)
    }

    @Test
    fun `a cover chip rounds only the corner facing the artwork's center`() {
        val size = 32.dp
        val radius = size * 0.3f
        val square = CornerSize(0.dp)

        // The lower-left chip faces the artwork's center with its top-right corner.
        val playback = rowBadgeShape(size, BadgeCorner.LowerLeft)
        assertEquals(CornerSize(radius), playback.topEnd)
        assertEquals(square, playback.topStart)
        assertEquals(square, playback.bottomStart)
        assertEquals(square, playback.bottomEnd)

        // The lower-right mark faces it with its top-left corner.
        val membership = rowBadgeShape(size, BadgeCorner.LowerRight)
        assertEquals(CornerSize(radius), membership.topStart)
        assertEquals(square, membership.topEnd)
        assertEquals(square, membership.bottomStart)
        assertEquals(square, membership.bottomEnd)

        // The info-line chip has no center to face, so it keeps the uniform rounding.
        val inline = rowBadgeShape(size, BadgeCorner.None)
        assertEquals(CornerSize(radius), inline.topStart)
        assertEquals(CornerSize(radius), inline.topEnd)
        assertEquals(CornerSize(radius), inline.bottomStart)
        assertEquals(CornerSize(radius), inline.bottomEnd)
    }

    @Test
    fun `a row without the fact wears nothing`() {
        compose.setContent {
            SidekitPreviewFrame { MediaRow(track, onClick = {}) }
        }
        compose.waitForIdle()

        savedChip().assertDoesNotExist()
        compose.onNodeWithText(
            "Afterglow"
        ).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    @Test
    fun `a search result wears the mark its page cannot carry`() {
        val results = runBlocking {
            MockSpotifyDataSource.search("night", setOf(SearchScope.Tracks), 0, 100)
        }
        val liked = results.tracks.first()

        // The results page is the one list whose rows must speak for themselves: nothing above the
        // rows says whether a result is already liked, so the row has to wear it.
        compose.showSearchResults(
            scopes = setOf(SearchScope.Tracks),
            saved = SavedUiState(savedTrackIds = setOf(liked.key.encode()))
        )

        savedChip().assertExists()
        compose.onNodeWithText(liked.title).assert(stateDescription("Saved"))
    }

    @Test
    fun `the mark reads the same sets the gutter writes`() {
        val album = Album(
            id = track.albumId,
            title = "Night Signals",
            artist = track.artist,
            artistId = track.artistId,
            year = 2024,
            artRes = 0,
            tracks = listOf(track)
        )
        val artist =
            Artist(id = track.artistId, name = track.artist, artRes = 0, albumIds = emptyList())
        val savedState = SavedUiState(
            savedTrackIds = setOf(track.key.encode()),
            savedCollectionKeys = setOf(album.key.encode()),
            followedArtistIds = setOf(artist.key.encode())
        )

        assertEquals(
            SavedBadge(SidekitIcon.FavoriteFill, R.string.a11y_saved),
            savedBadge(track, savedState)
        )
        assertEquals(
            SavedBadge(SidekitIcon.BookmarkFill, R.string.a11y_saved),
            savedBadge(album, savedState)
        )
        assertEquals(
            SavedBadge(SidekitIcon.ArtistFill, R.string.a11y_following),
            savedBadge(artist, savedState)
        )

        assertNull(savedBadge(track.copy(id = "other"), savedState))
        assertNull(savedBadge(album.copy(id = "other"), savedState))
        assertNull(savedBadge(artist.copy(id = "other"), savedState))
    }
}

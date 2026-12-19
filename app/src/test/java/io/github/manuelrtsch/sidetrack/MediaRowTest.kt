package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.SavedUiState
import io.github.manuelrtsch.sidetrack.core.TrackRow
import io.github.manuelrtsch.sidetrack.core.rememberTrackRows
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** The media row's list-specific pieces: compact long durations and the explicit-content chip. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaRowTest {
    @get:Rule val compose = createComposeRule()

    private fun showRow(item: MediaItem, index: Int? = null, showArt: Boolean = true) {
        compose.setContent {
            SidekitPreviewFrame {
                MediaRow(item, index = index, showArt = showArt, onClick = {})
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `a duration past 99 minutes drops seconds in the list`() {
        val track = MockSpotifyDataSource.track("ns1")!!.copy(durationMs = 6_000_000)
        showRow(track)

        // The hour form is two words and the widest trailing value a row shows, so it is stacked:
        // the title keeps the width and the row that needs it spends a second line instead.
        compose.onNodeWithText("1h\n40m").assertExists()
        compose.onNodeWithText("1h 40m").assertDoesNotExist()
        compose.onNodeWithText("1:40:00").assertDoesNotExist()

        val layout = mutableListOf<TextLayoutResult>()
        val handled = compose.onNodeWithText("1h\n40m", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layout)
        assertTrue(handled)
        assertEquals(2, layout.single().lineCount)
    }

    @Test
    fun `a duration below 99 minutes keeps minutes and seconds`() {
        val track = MockSpotifyDataSource.track("ns1")!!.copy(durationMs = 4_530_000)
        showRow(track)

        compose.onNodeWithText("75:30").assertExists()
        compose.onNodeWithText("1h 15m").assertDoesNotExist()
    }

    @Test
    fun `a track row can hide the duration where it is not needed`() {
        val track = MockSpotifyDataSource.track("ns1")!!
        compose.setContent {
            SidekitPreviewFrame {
                val rows = rememberTrackRows(SavedUiState(), {}, {}, {})
                TrackRow("row", track, rows, showDuration = false, onClick = {})
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Afterglow").assertExists()
        compose.onNodeWithText("3:47").assertDoesNotExist()
    }

    @Test
    fun `an explicit track marks the info line beside the artist, not the cover`() {
        val track = MockSpotifyDataSource.track("ns5")!!
        showRow(track)

        // The chip opens the artist line: same vertical centre as the subtext and to the left of
        // it. Both are read from the unmerged tree, because the row merges its children.
        val badge = compose.onNodeWithContentDescription("Explicit", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val artist = compose.onNodeWithText("Aurora Vale", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Low Tide", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "the chip should share the artist line",
            abs(badge.center.y - artist.center.y) < 2f
        )
        assertTrue("the chip should start the line", badge.right <= artist.left + 2f)
        assertTrue(
            "the chip should sit in the text column, not on the cover",
            badge.left >= title.left - 2f
        )
        compose.onNodeWithText("Aurora Vale · E").assertDoesNotExist()
    }

    @Test
    fun `a numbered row without artwork marks the info line the same way`() {
        val track = MockSpotifyDataSource.track("rw3")!!
        showRow(track, index = 2, showArt = false)

        val badge = compose.onNodeWithContentDescription("Explicit", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val artist = compose.onNodeWithText("The Static Coast", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "the chip should share the artist line",
            abs(badge.center.y - artist.center.y) < 2f
        )
        assertTrue("the chip should start the line", badge.right <= artist.left + 2f)
        compose.onNodeWithText("The Static Coast · E").assertDoesNotExist()
    }
}

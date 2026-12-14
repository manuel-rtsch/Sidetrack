package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.PlaybackUiState
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.QueueScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The head of the queue is a track row, not a second Now Playing screen: it names the artist, lets
 * the progress line carry playback, and spends no width on the total duration.
 */
@RunWith(AndroidJUnit4::class)
class QueueCurrentRowTest {
    @get:Rule val compose = createComposeRule()

    private val state = screenshotState()
    private val current = state.playback.current!!

    private fun queue(playback: PlaybackUiState = state.playback.at(80_000L)) {
        compose.setContent {
            SidekitPreviewFrame {
                QueueScreen(
                    playback,
                    state.chrome,
                    onBack = {},
                    onNowPlaying = {},
                    onSleepTimer = {},
                    onJump = {},
                    onMoveUpcoming = { _, _ -> },
                    onCommitReorder = {},
                    onRemove = { -1 },
                    onRestoreRemoved = { _, _ -> },
                    onClearUpcoming = { emptyList() },
                    onRestoreUpcoming = {},
                    onShuffle = {},
                    onDismissNotice = {},
                    onDismissNowPlaying = {}
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `the current row shows the artist and not the total duration`() {
        queue()

        compose.onNodeWithText(current.title).assertIsDisplayed()
        compose.onNodeWithText(current.creator).assertIsDisplayed()
        // The upcoming rows keep their durations; only the current row gives that width to the title.
        compose.onNodeWithText("3:47").assertDoesNotExist()
    }

    @Test
    fun `tapping the current row is spoken as opening Now Playing`() {
        queue()

        val onClick = compose.onNodeWithText(current.title)
            .fetchSemanticsNode()
            .config[SemanticsActions.OnClick]
        assertEquals("Now Playing", onClick.label)
    }

    @Test
    fun `a queue with no current item starts at Up next`() {
        queue(state.playback.copy(current = null).at(0L))

        compose.onNodeWithText(current.title).assertDoesNotExist()
        compose.onNodeWithText("UP NEXT · 8 TRACKS").assertIsDisplayed()
    }
}

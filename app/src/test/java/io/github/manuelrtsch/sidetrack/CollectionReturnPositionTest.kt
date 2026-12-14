package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A long collection page taken away from and brought back the way the back stack does it: the
 * destination is disposed (its saveable state kept by a holder, as `NavHost` keeps it) and composed
 * again on the way back.
 *
 * The assertions are all made through the screen, not through a hoisted list state: what the user
 * sees is the claim, and a state read from the test can be an instance the composition left behind.
 */
@RunWith(AndroidJUnit4::class)
class CollectionReturnPositionTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private val state = screenshotState()

    // The fixture's album, repeated until the page is long enough to have a middle to come back to.
    private val collection: Collection = run {
        val album = MockSpotifyDataSource.albums.first()
        val page = runBlocking {
            MockSpotifyDataSource.collection(CollectionType.Album, album.id, 0, 100)
        }!!
        page.copy(
            title = "Long Player",
            totalItems = 30,
            hasMore = false,
            items = List(30) { index ->
                (page.items[index % page.items.size] as Track).copy(
                    id = "row$index",
                    title = "row $index"
                )
            }
        )
    }

    /** Outside the composition, so the test can take the page away and put it back. */
    private var elsewhere by mutableStateOf(false)

    private fun show() {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    val holder = rememberSaveableStateHolder()
                    if (elsewhere) {
                        // The row's own page: this destination is not composed while it is open.
                        holder.SaveableStateProvider("elsewhere") { }
                    } else {
                        holder.SaveableStateProvider("collection") {
                            CollectionShot(collection, state)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("row 0").assertIsDisplayed()
    }

    private fun settle() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test
    fun comingBackFromAnotherPageKeepsTheRowAndTheSlot() {
        show()
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(14)
        compose.onNodeWithText("row 14").requestFocus()
        settle()
        compose.onNodeWithText("row 14").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("row 0").assertDoesNotExist()

        // Away to another destination and back: a dispose, then a fresh composition.
        elsewhere = true
        settle()
        elsewhere = false
        settle()

        compose.onNodeWithText("row 14").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("row 0").assertDoesNotExist()
    }

    @Test
    fun aPageReachedForTheFirstTimeStartsAtTheTop() {
        show()
        settle()
        compose.onNodeWithText("row 0").assertIsDisplayed()
        compose.onNodeWithText("row 14").assertDoesNotExist()
    }
}

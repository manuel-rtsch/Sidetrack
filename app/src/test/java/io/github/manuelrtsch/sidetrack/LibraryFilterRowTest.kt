package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.saved
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The category row is part of the list: it scrolls away and Up returns to the selected button. */
@RunWith(AndroidJUnit4::class)
class LibraryFilterRowTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    /** What Navidrome can fill: no Shows, because the Subsonic podcast endpoints are stubs. */
    private val navidromeFilters: Set<LibraryFilter> =
        ServiceCapabilities.Subsonic.availableLibraryFilters

    private fun show(
        filter: LibraryFilter,
        supportedFilters: Set<LibraryFilter> = LibraryFilter.entries.toSet(),
        onFilter: (LibraryFilter) -> Unit = {
        }
    ) = compose.showLibrary(filter, supportedFilters, onFilter)

    @Test
    fun rowScrollsAwayWithTheList() {
        show(LibraryFilter.Albums)
        compose.onNodeWithText("Night Signals").requestFocus()
        compose.waitForIdle()
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(4)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Albums").assertIsNotDisplayed()
    }

    @Test
    fun aCategoryTheServiceCannotFillIsMutedAndSkipped() {
        var picked: LibraryFilter? = null
        show(LibraryFilter.Artists, navidromeFilters) { picked = it }
        // Navidrome has no Shows section: the button keeps its slot but says why it is dead.
        compose.onNodeWithContentDescription("Shows, Not available").assertExists()
        compose.onNodeWithContentDescription("Shows").assertDoesNotExist()
        // Right from the last available category has nowhere to go: the muted button is skipped
        // instead of taking focus, so no press can select a category that would load nothing.
        compose.onNodeWithContentDescription("Followed artists").assertIsFocused()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Followed artists").assertIsFocused()
        assertEquals(null, picked)
    }

    @Test
    fun steppingAwayAndBackKeepsTheCursorOnTheRow() {
        show(LibraryFilter.Albums)
        // Read the last album so the category has a cursor worth remembering.
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(6)
        compose.waitForIdle()
        compose.onNodeWithText("Soft Focus").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()

        // Climb back to the category row and step away and back. Albums was visited, so it has a
        // saved row; stepping through it must still keep the cursor up on the row instead of
        // diving into the restored content.
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Albums").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Followed artists").assertIsFocused()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Albums").assertIsSelected()
        compose.onNodeWithContentDescription("Albums").assertIsFocused()
    }

    @Test
    fun upFromFirstRowReturnsToTheRowWhenItHadScrolledAway() {
        show(LibraryFilter.Albums)
        // Put the first album at the top of the viewport, so the category row above it is no
        // longer composed.
        compose.onAllNodes(hasScrollAction())[0].performScrollToIndex(1)
        compose.waitForIdle()
        compose.onNodeWithText("Night Signals").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Albums").assertIsFocused()
    }

    @Test
    fun upFromFirstRowReturnsToTheSelectedRow() {
        show(LibraryFilter.Shows)
        compose.onNodeWithContentDescription("Shows").assertIsSelected()
        compose.onNodeWithText("The Long Way Home").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("The Long Way Home").assertIsFocused()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Shows").assertIsFocused()
    }
}

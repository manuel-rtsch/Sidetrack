package io.github.manuelrtsch.sidetrack

import android.os.Looper
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.input.KeypadTiming
import java.time.Duration
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Where the search cursor lands when a scope swap happens from the category row. */
@RunWith(AndroidJUnit4::class)
class SearchCategorySwitchFocusTest {
    // 1.13's parameterless rule starts tests in touch mode; D-pad traversal needs keyboard.
    @get:Rule val compose = createComposeRule(ComposeUiTestConfig(inputMode = InputMode.Keyboard))

    private fun show(
        query: String = "night",
        scopes: Set<SearchScope> = SearchScope.entries.toSet(),
        supportedScopes: Set<SearchScope> = SearchScope.entries.toSet()
    ) = compose.showSearchResults(query, scopes, supportedScopes)

    /** Selecting a category from the row keeps the cursor on the row so Left/Right can keep stepping. */
    @Test
    fun selectingACategoryKeepsTheCursorOnTheRow() {
        show()
        // Tracks leads the row and Playlists is its neighbour (the order is Tracks, Playlists,
        // Albums, Artists, Shows); "night" finds Late Night Drive there.
        compose.onNodeWithContentDescription("Tracks").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Playlists").assertIsSelected()
        compose.onNodeWithContentDescription("Playlists").assertIsFocused()
        compose.onNodeWithText("Late Night Drive").assertExists()
    }

    /** Down from the query line lands on the category row, not the first result below it. */
    @Test
    fun downFromTheInfoLineLandsOnTheCategoryRow() {
        show(scopes = SearchScope.entries.toSet() - SearchScope.Shows)
        compose.onNodeWithText("night").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("night").assertIsFocused()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Tracks").assertIsFocused()
    }

    /** Up from the category row returns to the query line above it. */
    @Test
    fun upFromTheCategoryRowReturnsToTheInfoLine() {
        show(scopes = SearchScope.entries.toSet() - SearchScope.Shows)
        compose.onNodeWithContentDescription("Tracks").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithText("night").assertIsFocused()
    }

    /** Up from the category row reaches the line even when there is no filter summary. */
    @Test
    fun upFromTheCategoryRowReturnsToTheInfoLineWithoutAFilterSummary() {
        // Every scope is queried, so there is no second row; the line is a stop either way.
        show()
        compose.onNodeWithContentDescription("Tracks").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithText("night").assertIsFocused()
    }

    /**
     * The line is a focus stop only while something in the list holds the key. Before the first
     * press — and again once focus has left the list — the platform's landing has to stay on the
     * first enabled category, and a focusable line above the row would take that landing instead.
     */
    @Test
    fun theInfoLineIsNotALandingTargetWhileNothingInTheListHoldsTheKey() {
        compose.showSearchResults()
        compose.onNodeWithContentDescription("Tracks").requestFocus()
        compose.waitForIdle()
        // The list is live: the line can take the key.
        compose.onNodeWithText("night").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("night").assertIsFocused()
        // Focus left the list for the action bar: the line refuses the key again, so the platform's
        // first-press landing stays on the first enabled category.
        compose.onNodeWithContentDescription("Back").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("night").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("night").assertIsNotFocused()
    }

    /** Tapping the line opens the field, the same destination the bar's Edit action opens. */
    @Test
    fun tappingTheInfoLineOpensTheEdit() {
        var opened = false
        compose.showSearchResults(onEditSearch = { opened = true })
        compose.onNodeWithText("night").performClick()
        compose.waitForIdle()
        assertTrue("the line should open the search field", opened)
    }

    /** Up from the first result returns to the selected category row. */
    @Test
    fun upFromFirstResultReturnsToTheSelectedCategoryRow() {
        show()
        compose.onNodeWithContentDescription("Albums").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Night Signals").requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Albums").assertIsFocused()
    }

    /** A category dropped from the queried set moves the selection (and the cursor) with it. */
    @Test
    fun aCategoryNoLongerIncludedMovesTheSelectionAndCursor() {
        // Tracks, Playlists and Artists are no longer queried, so the only answerable result is
        // Albums.
        val scopes = SearchScope.entries.toSet() -
            setOf(SearchScope.Tracks, SearchScope.Playlists, SearchScope.Artists)
        show(scopes = scopes)
        // The selection leaves its default (Tracks) for the first included category that can
        // answer, and the cursor follows it onto the row rather than leaving it behind.
        compose.onNodeWithContentDescription("Albums").assertIsSelected()
        compose.onNodeWithContentDescription("Albums").assertIsFocused()
        compose.onNodeWithText("Night Signals").assertExists()
    }

    /** Holds [key] on the row named [from], waiting out the keypad long-press threshold. */
    private fun hold(key: Key, from: String) {
        compose.onNodeWithText(from).requestFocus()
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { keyDown(key) }
        shadowOf(
            Looper.getMainLooper()
        ).idleFor(Duration.ofMillis(KeypadTiming.LONG_PRESS_MS + 100))
        compose.waitForIdle()
        compose.onNode(isFocused()).performKeyInput { keyUp(key) }
        compose.waitForIdle()
    }

    /** A held Right on a result row switches to the next queryable scope. */
    @Test
    fun holdingRightOnAResultRowSwitchesToTheAdjacentScope() {
        show(query = "night")
        // A held Right on a track row moves to the category beside Tracks, which is Playlists, and
        // "night" finds Late Night Drive there.
        hold(Key.DirectionRight, "Midnight Radio")
        compose.onNodeWithContentDescription("Playlists").assertIsSelected()
        // A category never visited has no position to restore, so the cursor stays on its row.
        compose.onNodeWithContentDescription("Playlists").assertIsFocused()
        compose.onNodeWithText("Late Night Drive").assertExists()
    }

    /** A held Right skips a category that the user turned off, landing on the next queryable one. */
    @Test
    fun holdingRightSkipsScopesThatAreNotQueried() {
        // Turning Playlists off makes the row's second cell dead, so a held Right from Tracks has to
        // walk past it to Albums.
        val scopes = SearchScope.entries.toSet() - SearchScope.Playlists
        show(query = "night", scopes = scopes)
        hold(Key.DirectionRight, "Midnight Radio")
        compose.onNodeWithContentDescription("Albums").assertIsSelected()
        compose.onNodeWithContentDescription("Albums").assertIsFocused()
        compose.onNodeWithText("Night Signals").assertExists()
    }

    /** A held arrow back into a visited scope restores its deeper position rather than its row. */
    @Test
    fun heldArrowRestoresTheSettledListPositionOfTheReturnedScope() {
        // Only Tracks and Artists answer, so the held Right lands on the artist row even though
        // Artists sits two cells further along the row than it used to.
        show(query = "aurora", scopes = setOf(SearchScope.Tracks, SearchScope.Artists))
        // Settle Tracks partway down its list so the category keeps a deeper viewport.
        // The search field above the list also scrolls, so target the lazy list by its
        // scroll-to-index action rather than any scrollable node.
        compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(3)
        compose.waitForIdle()
        compose.onNodeWithText("Midnight Radio").requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_200)
        compose.waitForIdle()
        // A held Right leaves from the settled track row, so Tracks keeps that deeper position.
        hold(Key.DirectionRight, "Midnight Radio")
        compose.onNodeWithContentDescription("Artists").assertIsSelected()
        // A held Left from the artist row lands back inside the settled Tracks list, at the deeper
        // scroll position, so the category row is scrolled out of composition.
        hold(Key.DirectionLeft, "Aurora Vale")
        compose.onNodeWithContentDescription("Tracks").assertDoesNotExist()
        compose.onNodeWithText("Midnight Radio").assertExists()
    }
}

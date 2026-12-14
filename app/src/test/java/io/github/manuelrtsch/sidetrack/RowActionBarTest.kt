package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.MAX_ROW_ACTIONS
import io.github.manuelrtsch.sidetrack.core.PROMPT_CLOSE_KEY
import io.github.manuelrtsch.sidetrack.core.PendingRestore
import io.github.manuelrtsch.sidetrack.core.RowAction
import io.github.manuelrtsch.sidetrack.core.RowActionBarState
import io.github.manuelrtsch.sidetrack.core.RowActionSelection
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.addToQueueRowAction
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.dismissRowActionsOnVerticalKey
import io.github.manuelrtsch.sidetrack.core.followRowAction
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.likeGlyph
import io.github.manuelrtsch.sidetrack.core.moveRowAction
import io.github.manuelrtsch.sidetrack.core.rememberRowActionBarState
import io.github.manuelrtsch.sidetrack.core.removeFromQueueRowAction
import io.github.manuelrtsch.sidetrack.core.resolve
import io.github.manuelrtsch.sidetrack.core.rowActionBarActions
import io.github.manuelrtsch.sidetrack.core.rowActions
import io.github.manuelrtsch.sidetrack.core.saveRowAction
import io.github.manuelrtsch.sidetrack.core.saveToRowAction
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.savedCollectionGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The Options bar and the contextual row bar both own the action bar. They must dismiss each
 * other instead of stacking, and a row selection must not survive hidden behind Options.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RowActionBarTest {
    @get:Rule val compose = createComposeRule()

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private val selection = RowActionSelection(
        key = "row",
        title = "Row",
        actions = listOf(
            RowAction(
                key = "addToQueue",
                label = UiText.of(R.string.action_queue),
                icon = SidekitIcon.QueueMusic,
                onClick = {}
            )
        )
    )

    private fun showHost(chrome: ChromeState, onState: (RowActionBarState) -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SidekitTheme(spacing = SidekitSpacing.Compact) {
                    SidekitCanvas(chrome = chrome) {
                        Host(onState)
                    }
                }
            }
        }
    }

    @Test
    fun openingRowActionsClosesOptions() {
        val chrome = ChromeState()
        lateinit var state: RowActionBarState
        showHost(chrome) { state = it }

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()
        assertTrue(chrome.optionsOpen)

        compose.runOnIdle { state.show(selection) }
        compose.waitForIdle()

        assertFalse(chrome.optionsOpen)
        assertEquals("row", state.selection?.key)
    }

    @Test
    fun theRestoreOfferNamesWhatComesBack() {
        val chrome = ChromeState()
        lateinit var state: RowActionBarState
        showHost(chrome) { state = it }

        compose.runOnIdle {
            state.showRestore(
                PendingRestore(
                    label = UiText.of(R.string.action_restore_noun, "Night Signals"),
                    description = UiText.of(
                        R.string.a11y_restore_title_to_library,
                        "Night Signals"
                    ),
                    onClick = {}
                )
            )
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Restore Night Signals to your library").assertExists()
        compose.onNodeWithText("Restore Night Signals").assertExists()
    }

    @Test
    fun aConfirmedRemovalLeavesTheCursorARowToLandOn() {
        val state = RowActionBarState()
        state.show(
            RowActionSelection(
                key = "night",
                title = "Remove Night Signals?",
                confirm = true,
                neighbourKey = "aurora",
                actions = rowActions(removeQuestion("Night Signals"))
            )
        )

        // The question lands on the shared close square, so Enter cancels.
        assertEquals(
            PROMPT_CLOSE_KEY,
            rowActionBarActions(state, emptyList(), resources).last().key
        )

        state.close()
        // The row is gone once the answer is yes: the neighbour is what the cursor can reach.
        assertEquals("aurora", state.pendingReturn?.neighbour)
    }

    @Test
    fun refusingARestoreHandsTheCursorToTheNeighbour() {
        val state = RowActionBarState()
        state.showRestore(
            PendingRestore(
                label = UiText.of(R.string.action_restore_track),
                description = UiText.of(R.string.a11y_restore_title_to_history, "Night Signals"),
                onClick = {},
                returnKey = "night",
                neighbourKey = "aurora"
            )
        )

        state.clearRestore()

        assertEquals("night", state.pendingReturn?.key)
        assertEquals("aurora", state.pendingReturn?.neighbour)
    }

    @Test
    fun rowActionsPutTheDestructiveButtonLastAndDropWhatTheRowCannotOffer() {
        val actions = rowActions(
            addToQueueRowAction("A") {},
            if (false) moveRowAction("A") {} else null,
            removeFromQueueRowAction("A") {}
        )

        assertEquals(listOf("addToQueue", "remove"), actions.map { it.key })
        assertEquals(ActionTone.Primary, actions.first().tone)
        assertEquals(ActionTone.Destructive, actions.last().tone)
        // A removal may not lead: the focus ring would land on it before anything else.
        val error = runCatching {
            rowActions(removeFromQueueRowAction("A") {}, addToQueueRowAction("A") {})
        }
            .exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun aRowBarHoldsAtMostTwoActions() {
        // One Membership, one Local. A third verb moves to the page or the list's Options; it never
        // earns a slot, a sub-level or a "More" entry.
        val two = rowActions(
            saveToRowAction("A") {},
            addToQueueRowAction("A") {}
        )
        assertEquals(MAX_ROW_ACTIONS, two.size)

        val error = runCatching {
            rowActions(
                saveToRowAction("A") {},
                addToQueueRowAction("A") {},
                saveRowAction("A", saved = false) {}
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun aRowPublishesOneMembershipVerb() {
        // The guard keeps a row from growing both track verbs, which would fit the two-slot bar
        // and pass every other assertion here.
        val error = runCatching {
            rowActions(saveToRowAction("A") {}, saveRowAction("A", saved = false) {})
        }.exceptionOrNull()
        assertTrue("a row publishes one Membership action", error is IllegalArgumentException)
    }

    @Test
    fun theListsOwnVerbComesFirstThenMembership() {
        // Album, playlist and show rows: the queue first, then Save to. An editable playlist is not
        // the exception it used to be: its removal lives in the playlist editor, so its rows carry
        // the same two verbs as every other list.
        val playlist = rowActions(
            addToQueueRowAction("A") {},
            saveToRowAction("A") {}
        )
        assertEquals(listOf("addToQueue", "saveTo"), playlist.map { it.key })

        val artist = rowActions(followRowAction("A", followed = false) {})
        assertEquals(listOf("follow"), artist.map { it.key })
    }

    @Test
    fun aRowBarIsAlwaysLabelled() {
        val state = RowActionBarState()
        state.show(
            RowActionSelection(
                key = "a",
                title = "A",
                actions = rowActions(
                    saveToRowAction("A") {},
                    addToQueueRowAction("A") {}
                )
            )
        )

        val bar = rowActionBarActions(state, emptyList(), resources)
        // Two destinations plus the close square; neither destination may become an icon.
        assertTrue(bar.dropLast(1).all { !it.square && it.label != null })
        assertEquals(listOf("Save to", "Queue"), bar.dropLast(1).map { it.label })
    }

    @Test
    fun saveToIsTheTracksOneMembershipEntry() {
        val saveTo = saveToRowAction("Night Signals") {}

        assertEquals("Save to", saveTo.label.resolve(resources))
        assertEquals(
            "Save Night Signals to Liked Songs or a playlist",
            saveTo.contentDescription.resolve(resources)
        )
    }

    @Test
    fun saveToStaysAccentAndSaysTheLikedStateInWords() {
        // It opens a page instead of writing on the press, so it has no direction to colour by: it
        // is accent in both states and the state travels in the description, as every toggle's does.
        val unsaved = saveToRowAction("Night Signals") {}
        val saved = saveToRowAction("Night Signals", saved = true) {}

        assertEquals(ActionTone.Primary, unsaved.tone)
        assertEquals(ActionTone.Primary, saved.tone)
        assertEquals(
            "Choose where to save Night Signals; it is in Liked Songs",
            saved.contentDescription.resolve(resources)
        )
    }

    @Test
    fun membershipTogglesColourThePressNotTheState() {
        val saved = saveRowAction("A", saved = true) {}
        val unsaved = saveRowAction("A", saved = false) {}
        val followed = followRowAction("A", followed = true) {}
        val unfollowed = followRowAction("A", followed = false) {}

        assertEquals(
            listOf("Unsave", "Save"),
            listOf(saved.label.resolve(resources), unsaved.label.resolve(resources))
        )
        // One rule for every membership: green while the press adds, red while it removes. Unsave
        // and Unfollow are the same act on different kinds of thing, so they share the colour.
        assertEquals(ActionTone.Destructive, saved.tone)
        assertEquals(ActionTone.Secondary, unsaved.tone)
        assertEquals(
            listOf("Unfollow", "Follow"),
            listOf(followed.label.resolve(resources), unfollowed.label.resolve(resources))
        )
        assertEquals(ActionTone.Destructive, followed.tone)
        assertEquals(ActionTone.Secondary, unfollowed.tone)
    }

    @Test
    fun aRowActionIsLiveByDefaultAndARemovalIsRed() {
        val menu = rowActions(
            saveToRowAction("A") {},
            removeFromQueueRowAction("A") {}
        )

        assertEquals(ActionTone.Primary, menu.first { it.key == "saveTo" }.tone)
        assertEquals(ActionTone.Destructive, menu.last().tone)
        // A question is not a menu: the unsafe entry is the only one, and the bar's own close
        // square is the way out of it.
        val question = rowActions(removeQuestion("A"))
        assertEquals(listOf("confirmRemove"), question.map { it.key })
    }

    @Test
    fun aConfirmationOffersTheActionAndTheCloseSquareOnly() {
        // Removing from a playlist cannot be taken back at its old position, so the bar asks; the
        // close square is the "no" and no second Cancel button is needed.
        val chrome = ChromeState()
        lateinit var state: RowActionBarState
        showHost(chrome) { state = it }

        compose.runOnIdle {
            state.show(
                RowActionSelection(
                    key = "row",
                    title = "Remove Night Signals?",
                    confirm = true,
                    actions = listOf(removeQuestion("Night Signals"))
                )
            )
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription(
            "Remove Night Signals from this playlist"
        ).assertExists()
        compose.onNodeWithContentDescription(
            "Close actions for Remove Night Signals?"
        ).assertExists()
        compose.onNodeWithContentDescription("Cancel").assertDoesNotExist()
    }

    @Test
    fun openingOptionsClosesRowActions() {
        val chrome = ChromeState()
        lateinit var state: RowActionBarState
        showHost(chrome) { state = it }

        compose.runOnIdle { state.show(selection) }
        compose.waitForIdle()
        assertEquals("row", state.selection?.key)

        compose.runOnIdle { chrome.toggleOptions() }
        compose.waitForIdle()

        assertTrue(chrome.optionsOpen)
        assertNull(state.selection)
    }

    @Test
    fun aVerticalKeyClosesTheSelectionThatCarriesTheBorder() {
        // The selected row wears the narrow border while the bar holds its actions. A key that
        // walks the cursor off the row must drop the selection with the bar - not leave the border
        // around a row whose actions are gone - while the key itself still moves the focus on.
        val chrome = ChromeState()
        lateinit var state: RowActionBarState
        showHost(chrome) { state = it }

        compose.runOnIdle { state.show(selection) }
        compose.waitForIdle()
        assertEquals("row", state.selection?.key)

        // Down travels: the bar closes on the same key that hands the cursor to the next row.
        compose.onNodeWithTag("host").performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        assertNull("the bar and its selection close on the same key", state.selection)

        // The other direction closes just the same.
        compose.runOnIdle { state.show(selection) }
        compose.waitForIdle()
        compose.onNodeWithTag("host").performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        assertNull(state.selection)
    }

    @Test
    fun otherKeysLeaveTheSelectionAlone() {
        // Left/Right move inside the bar's own buttons and Enter acts; none of them may close it.
        val chrome = ChromeState()
        lateinit var state: RowActionBarState
        showHost(chrome) { state = it }

        compose.runOnIdle { state.show(selection) }
        compose.waitForIdle()

        compose.onNodeWithTag("host").performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        assertEquals("row", state.selection?.key)

        compose.onNodeWithTag("host").performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals("row", state.selection?.key)
    }

    @Test
    fun `a like never wears the library's bookmark`() {
        // Two memberships, two glyphs: the heart is Liked Songs, the bookmark is a saved library
        // object. Every call site reads Glyphs.kt, so the compiler holds the rest of the relation;
        // a like must never end up wearing the library glyph, which is the bug this guards.
        assertNotEquals(likeGlyph, savedCollectionGlyph(saved = true))
        assertNotEquals(likeGlyph, savedCollectionGlyph(saved = false))
    }
}

@Composable
private fun Host(onState: (RowActionBarState) -> Unit) {
    val state = rememberRowActionBarState()
    val hostFocus = remember { FocusRequester() }
    // The key event only travels while the view gives focus to something; this probe holds it.
    LaunchedEffect(Unit) { hostFocus.requestFocus() }
    SideEffect { onState(state) }
    SidekitScaffold(
        title = "Test",
        actions = rowActionBarActions(
            state,
            listOf(SideAction("normal", "Normal", onClick = {})),
            androidx.compose.ui.platform.LocalContext.current.resources
        ),
        options = listOf(SideAction("option", "Option", onClick = {}))
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("host")
                .focusRequester(hostFocus)
                .focusTarget()
                .dismissRowActionsOnVerticalKey(state)
        )
    }
}

/** The row bar's red question, with the label every removal uses. */
private fun removeQuestion(title: String) = RowAction(
    key = "confirmRemove",
    label = UiText.of(R.string.action_remove),
    contentDescription = UiText.of(R.string.a11y_remove_from_playlist, title),
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive
) {}

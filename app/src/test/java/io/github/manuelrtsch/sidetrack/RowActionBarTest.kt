package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.ChromeState
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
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

    private val selection = RowActionSelection(
        key = "row",
        title = "Row",
        actions = listOf(
            RowAction(
                key = "addToQueue",
                label = "Queue",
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
    fun likedListUnsaveNamesTheCollectionItLeaves() {
        val action = unsaveFromLikedRowAction("Sultans of Swing") {}
        assertEquals("Unsave", action.label)
        assertEquals("Remove Sultans of Swing from Liked Songs", action.contentDescription)
        // Removing the track is a removal; the bar offers it back through the undo window.
        assertEquals(ActionTone.Destructive, action.tone)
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
                    label = "Restore Night Signals",
                    description = "Restore Night Signals to Liked Songs",
                    onClick = {}
                )
            )
        }
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Restore Night Signals to Liked Songs").assertExists()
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
        assertEquals(PROMPT_CLOSE_KEY, rowActionBarActions(state, emptyList()).last().key)

        state.close()
        // The row is gone once the answer is yes: the neighbour is what the cursor can reach.
        assertEquals("aurora", state.pendingReturn?.neighbour)
    }

    @Test
    fun refusingARestoreHandsTheCursorToTheNeighbour() {
        val state = RowActionBarState()
        state.showRestore(
            PendingRestore(
                label = "Restore track",
                description = "Restore Night Signals to history",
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
        val error = runCatching { rowActions(removeFromQueueRowAction("A") {}, addToQueueRowAction("A") {}) }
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
    fun aLikedSongsRowOffersUnsaveAndNeverASecondMembershipVerb() {
        // The liked list is the membership target, so its rows can only write membership one way:
        // out. The rule lives in TrackRow, but only this guard keeps a row from growing both verbs,
        // which would fit the two-slot bar and pass every other assertion here.
        val liked = rowActions(
            addToQueueRowAction("A") {},
            unsaveFromLikedRowAction("A") {}
        )
        assertEquals(listOf("addToQueue", "unsave"), liked.map { it.key })

        val error = runCatching {
            rowActions(saveToRowAction("A") {}, unsaveFromLikedRowAction("A") {})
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

        val bar = rowActionBarActions(state, emptyList())
        // Two destinations plus the close square; neither destination may become an icon.
        assertTrue(bar.dropLast(1).all { !it.square && it.label != null })
        assertEquals(listOf("Save to", "Queue"), bar.dropLast(1).map { it.label })
    }

    @Test
    fun saveToIsTheTracksOneMembershipEntry() {
        val saveTo = saveToRowAction("Night Signals") {}

        assertEquals("Save to", saveTo.label)
        assertEquals("Save Night Signals to Liked Songs or a playlist", saveTo.contentDescription)
    }

    @Test
    fun membershipTogglesSayTheirStateInWordsAndTone() {
        val saved = saveRowAction("A", saved = true) {}
        val unsaved = saveRowAction("A", saved = false) {}
        val followed = followRowAction("A", followed = true) {}
        val unfollowed = followRowAction("A", followed = false) {}

        assertEquals(listOf("Unsave", "Save"), listOf(saved.label, unsaved.label))
        // Unsave removes the item from the library, so it is the removal, not the on-state.
        assertEquals(ActionTone.Destructive, saved.tone)
        assertEquals(ActionTone.Primary, unsaved.tone)
        assertEquals(listOf("Unfollow", "Follow"), listOf(followed.label, unfollowed.label))
        assertEquals(ActionTone.Secondary, followed.tone)
        assertEquals(ActionTone.Primary, unfollowed.tone)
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

        compose.onNodeWithContentDescription("Remove Night Signals from this playlist").assertExists()
        compose.onNodeWithContentDescription("Close actions for Remove Night Signals?").assertExists()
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
    SideEffect { onState(state) }
    SidekitScaffold(
        title = "Test",
        actions = rowActionBarActions(
            state,
            listOf(SideAction("normal", "Normal", onClick = {}))
        ),
        options = listOf(SideAction("option", "Option", onClick = {}))
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding))
    }
}

/** The row bar's red question, with the label every removal uses. */
private fun removeQuestion(title: String) = RowAction(
    key = "confirmRemove",
    label = "Remove",
    contentDescription = "Remove $title from this playlist",
    icon = SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive
) {}

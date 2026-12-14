package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.NoticeKind
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.PROMPT_CLOSE_KEY
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.confirmAction
import io.github.manuelrtsch.sidetrack.core.confirmBar
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.noticeBar
import io.github.manuelrtsch.sidetrack.core.restoreAction
import io.github.manuelrtsch.sidetrack.core.restoreBar
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every prompt is one bar — a decision on the left, a close square on the right — so the shapes are
 * pinned in one place: the three tones, the label that states the act, the close square that never
 * changes the world, and the cursor that lands on it.
 */
@RunWith(AndroidJUnit4::class)
class PromptBarTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun offering(label: UiText = UiText.of(R.string.prompt_restore_queue)) = restoreAction(
        key = "restoreQueue",
        label = label,
        description = UiText.of(R.string.a11y_restore_queue_description),
        resources = resources,
        onClick = {}
    )

    @Test
    fun `the restore names the act, leads in the accent and rises in place`() {
        val restore = offering()

        assertEquals("Restore queue", restore.label)
        assertEquals("Restore the queue this tap replaced", restore.contentDescription)
        assertEquals(SidekitIcon.Undo, restore.icon)
        assertEquals(ActionTone.Primary, restore.tone)
        assertEquals(ActionMotion.Up, restore.motion)
    }

    @Test
    fun `the restore bar leads with the restore and closes with a square`() {
        val actions = restoreBar(offering(), resources) {}

        assertEquals(listOf("restoreQueue", PROMPT_CLOSE_KEY), actions.map { it.key })
        assertEquals(SidekitIcon.Close, actions.last().icon)
        assertEquals("Dismiss", actions.last().contentDescription)
        assertEquals(ActionTone.Muted, actions.last().tone)
    }

    @Test
    fun `a confirmation is red, asks a question, and its square cancels`() {
        val actions = confirmBar(
            confirm = confirmAction(
                "clearCache",
                UiText.of(R.string.prompt_clear_cache),
                UiText.of(R.string.prompt_clear_cache_description),
                resources
            ) {
            },
            resources = resources,
            onCancel = {}
        )

        assertEquals(listOf("clearCache", PROMPT_CLOSE_KEY), actions.map { it.key })
        assertEquals(ActionTone.Destructive, actions.first().tone)
        assertTrue("The question mark carries the warning", actions.first().label!!.endsWith("?"))
        assertEquals(SidekitIcon.Close, actions.last().icon)
        assertEquals("Cancel", actions.last().contentDescription)
    }

    @Test
    fun `a notice is one message and a square that only shortens the wait`() {
        val normal = listOf(offering())

        assertEquals(normal, noticeBar(null, {}, normal, resources = resources))
        val actions =
            noticeBar(UiText.of(R.string.notice_added_track_to_playlist), {
            }, normal, NoticeKind.Success, resources)
        assertEquals(listOf("notice", PROMPT_CLOSE_KEY), actions.map { it.key })
        assertEquals("Added track to playlist", actions.first().label)
        assertEquals(ActionTone.Muted, actions.first().tone)
        assertEquals("Dismiss the notice", actions.last().contentDescription)
    }

    @Test
    fun `a notice outranks a restore, and the restore is still there afterwards`() {
        // The failure is what the user has to read; the offer it hid is not consumed by it.
        val bar = sidetrackActions(
            chrome = ChromeUiState(
                notice = UiText.of(R.string.service_unreachable),
                queueReplaced = true
            ),
            onDismissNotice = {},
            onOpenNowPlaying = {},
            onDismissNowPlaying = {},
            actions = listOf(offering()),
            onUndoQueueReplace = {},
            resources = resources
        )

        assertEquals(listOf("notice", PROMPT_CLOSE_KEY), bar.map { it.key })
        assertNull(bar.firstOrNull { it.key == "restoreQueue" })
    }
}

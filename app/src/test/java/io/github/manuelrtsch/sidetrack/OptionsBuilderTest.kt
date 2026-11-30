package io.github.manuelrtsch.sidetrack

import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Options menu is assembled in one place (`ActionBars.kt`). These tests pin the two rules in
 * `docs/dev/menus.md`, so a later screen cannot reintroduce the drift they exist to prevent: shape
 * belongs to the entry (a destination is labelled; only a list-wide toggle, Now Playing's
 * playback shortcuts and a playlist edit squeezed by the queue destination are squares) and colour
 * belongs to what an option does
 * (accent for every live option, as Sidekit's own apps paint their Options bars; green for a toggle
 * that is on; red for destroy).
 */
class OptionsBuilderTest {

    @Test
    fun nowPlayingIsLastAndAccented() {
        val options = sidetrackOptions(sleepTimerOption(active = false, onClick = {}), onNowPlaying = {})

        assertEquals(listOf("sleepTimer", "nowPlaying"), options.map { it.key })
        assertEquals("Now playing", options.last().label)
        assertEquals(ActionTone.Primary, options.last().tone)
        assertFalse("Now playing is a destination, not a square", options.last().square)
    }

    @Test
    fun nowPlayingIsKeptOnlyWhereItIsTheFastestWayIn() {
        assertTrue("a browsing screen has no one-tap route", keepsNowPlayingOption())
        assertFalse(
            "song radio's Back and artwork already open Now Playing",
            keepsNowPlayingOption(oneTapAway = true)
        )
    }

    @Test
    fun anEntryTheScreenCannotOfferLeavesNoGap() {
        val withoutPlaylist = sidetrackOptions(
            if (false) newPlaylistOption({}) else null,
            onNowPlaying = {}
        )
        val withPlaylist = sidetrackOptions(newPlaylistOption({}), onNowPlaying = {})

        assertEquals(listOf("nowPlaying"), withoutPlaylist.map { it.key })
        assertEquals(listOf("createPlaylist", "nowPlaying"), withPlaylist.map { it.key })
        assertTrue("Creating a playlist writes something, so it is the accent action", withPlaylist.first().tone == ActionTone.Primary)
    }

    @Test
    fun destinationsAreWideAndLabeled() {
        val destinations = listOf(
            nowPlayingOption {},
            settingsOption {},
            aboutOption {},
            newPlaylistOption {},
            addToQueueOption {},
            artistRadioOption {},
            sleepTimerOption(active = false) {}
        )

        destinations.forEach { option ->
            assertFalse("${option.key} must keep its label", option.square)
            assertTrue("${option.key} needs a label", option.label != null)
            assertTrue("${option.key} needs a glyph", option.icon != null)
        }
    }

    @Test
    fun addToQueueWearsTheQueueGlyph() {
        // PlaylistAdd is reserved for playlist membership, so the queue entry cannot borrow it:
        // the two sat next to each other on album and radio rows.
        assertEquals(SidekitIcon.QueueMusic, addToQueueOption {}.icon)
    }

    @Test
    fun sleepTimerSaysItsStateInWordsAndColorOnEveryScreen() {
        val idle = sleepTimerOption(active = false, onClick = {})
        val armed = sleepTimerOption(active = true, onClick = {})
        val queue = sidetrackOptions(
            openQueueOption({}),
            sleepTimerOption(active = true, onClick = {})
        )

        assertEquals("Sleep timer", idle.label)
        assertEquals("Sleep timer on", armed.label)
        assertEquals(ActionTone.Primary, idle.tone)
        assertEquals(ActionTone.Secondary, armed.tone)
        assertTrue("The queue's bar has room for the words", queue.last().label != null)
        assertEquals(armed.tone, queue.last().tone)
    }

    @Test
    fun nowPlayingKeepsTwoLabelledEntriesAndTheTimerInItsOwnBar() {
        // The timer used to be a third square here, because three squares and the close square left
        // no width for a label. It is a control beside Back now, so the bar holds the queue and the
        // item's own shortcut — both labelled, like every other screen's Options.
        val song = sidetrackOptions(openQueueOption({}), songRadioOption({}))
        val episode = sidetrackOptions(openQueueOption({}), episodeNotesOption({}))

        assertEquals(listOf("queue", "songRadio"), song.map { it.key })
        assertEquals(listOf("queue", "notes"), episode.map { it.key })
        assertEquals(listOf("Open queue", "Song radio"), song.map { it.label })
        assertEquals(listOf("Open queue", "Episode notes"), episode.map { it.label })
        assertEquals("No option is a square any more", listOf(false, false), song.map { it.square })
    }

    @Test
    fun theSleepTimerIsAControlBesideBackAndSpellsItsStateOut() {
        val off = sleepTimerButton(SleepTimerState.Off, {})
        val armed = sleepTimerButton(SleepTimerState.Countdown(30, 1_800_000L, 23), {})

        // A square, because it is a control and not a choice: the words it used to draw on the screen
        // are too small to read there, and they competed with the seek row's two times for width.
        assertTrue("A bar control is icon-only", off.square)
        assertEquals(ActionTone.Primary, off.tone)
        assertEquals(ActionTone.Secondary, armed.tone)
        // Colour is never the only signal: the description is the sentence the screen dropped.
        assertEquals("Sleep timer, not set", off.contentDescription)
        assertEquals("Sleep timer, pauses in 23 minutes", armed.contentDescription)
    }

    @Test
    fun aToggleInTheBarIsSquareAndNamesItsState() {
        val on = toggleAction("shuffle", SidekitIcon.Shuffle, "Shuffle off", "Shuffle on", on = true, onClick = {})
        val off = toggleAction("shuffle", SidekitIcon.Shuffle, "Shuffle off", "Shuffle on", on = false, onClick = {})

        assertTrue("A bar toggle is icon-only", on.square)
        assertEquals(ActionTone.Secondary, on.tone)
        assertEquals(ActionTone.Primary, off.tone)
        assertEquals("Shuffle on", on.contentDescription)
        assertEquals("Shuffle off", off.contentDescription)
    }

    @Test
    fun saveAndShuffleAreTheSameControl() {
        val save = toggleAction(
            "save",
            SidekitIcon.Favorite,
            "Add Afterglow to Liked Songs",
            "Afterglow is in Liked Songs",
            true,
            onClick = {}
        )
        val shuffle = toggleAction("shuffle", SidekitIcon.Shuffle, "Shuffle off", "Shuffle on", on = true, onClick = {})

        assertEquals("A toggle in an action bar looks the same everywhere", save.square, shuffle.square)
        assertEquals(save.tone, shuffle.tone)
        assertEquals(SidekitIcon.Shuffle, shuffle.icon)
    }

    @Test
    fun theHeartIsTheLikeGlyphAndTheBookmarkIsNot() {
        // Now Playing's Save writes Liked Songs, so it carries the heart the Save-to tile and both
        // row actions carry. The bookmark stays the glyph for saving an album, playlist or show.
        val nowPlaying = toggleAction("save", SidekitIcon.Favorite, "Save", "Saved", false, {})

        assertEquals(SidekitIcon.Favorite, nowPlaying.icon)
        assertEquals(SidekitIcon.Favorite, saveToRowAction("Afterglow") {}.icon)
        assertEquals(SidekitIcon.Bookmark, saveRowAction("Afterglow", saved = true) {}.icon)
        assertEquals(SidekitIcon.BookmarkBorder, saveRowAction("Afterglow", saved = false) {}.icon)
    }

    @Test
    fun aPlaylistPageKeepsItsTwoEntriesAndTheEditorOwnsTheRest() {
        // The page is a playback surface: Queue and Now playing fit, so nothing trades the label
        // any more. The name, the rows and the deletion moved to the playlist editor, whose bar
        // holds that one destructive entry.
        val page = sidetrackOptions(addToQueueOption {}, onNowPlaying = {})
        assertEquals(listOf("addToQueue", "nowPlaying"), page.map { it.key })
        assertFalse("Queue keeps its label", page[0].square)

        val editor = sidetrackOptions(deletePlaylistOption("Road trip") {})
        assertEquals(listOf("deletePlaylist"), editor.map { it.key })
        assertEquals("Delete playlist", editor.single().label)
        assertEquals("Delete Road trip", editor.single().contentDescription)
        assertEquals(ActionTone.Destructive, editor.single().tone)
    }

    @Test
    fun aDestructiveOptionIsAlwaysLast() {
        val options = sidetrackOptions(
            artistRadioOption {},
            sleepTimerOption(active = false) {},
            SideAction("clearUpcoming", "Clear", SidekitIcon.DeleteForever, tone = ActionTone.Destructive) {}
        )

        assertEquals("clearUpcoming", options.last().key)
        assertEquals(ActionTone.Destructive, options.last().tone)
    }

    @Test
    fun aToggleIsTheOnlySquareTheBarShowsAndNeverAnOption() {
        // Squares are toggles beside Back (Save, Shuffle); an option is a word. Now Playing was the
        // last screen that needed the exception and no longer does.
        val nowPlaying = sidetrackOptions(openQueueOption({}), songRadioOption({}))
        val contentScreen = sidetrackOptions(artistRadioOption({}), onNowPlaying = {})

        assertEquals(listOf(false, false), nowPlaying.map { it.square })
        assertEquals(listOf(false, false), contentScreen.map { it.square })
        assertTrue(toggleAction("save", SidekitIcon.Favorite, "Save", "Saved", false, {}).square)
    }

    @Test
    fun everyLiveOptionCarriesTheAccent() {
        // Sidekit's own apps paint their Options bars entirely in the theme accent, and so does
        // Sidetrack: an option is live wherever it leads, so tone says what it does, not how far it
        // travels. Grey is left to the close square, notices and undo.
        val live = listOf(
            nowPlayingOption {},
            settingsOption {},
            aboutOption {},
            newPlaylistOption {},
            addToQueueOption {},
            artistRadioOption {},
            openQueueOption {},
            songRadioOption {},
            episodeNotesOption {},
            sleepTimerOption(active = false) {}
        )

        live.forEach { assertEquals("${it.key} is a live option", ActionTone.Primary, it.tone) }
        assertEquals(ActionTone.Secondary, sleepTimerOption(active = true) {}.tone)
    }

    @Test
    fun everyPageQueuesUnderOneLabel() {
        // A show queues its latest episode rather than the page it opens, and still says `Queue`:
        // what landed is the notice's job ("Added episode to queue"), not a second verb's.
        assertEquals("Queue", addToQueueOption {}.label)
    }
}

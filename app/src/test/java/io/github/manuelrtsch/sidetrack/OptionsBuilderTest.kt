package io.github.manuelrtsch.sidetrack

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.core.aboutOption
import io.github.manuelrtsch.sidetrack.core.addToQueueOption
import io.github.manuelrtsch.sidetrack.core.artistRadioAction
import io.github.manuelrtsch.sidetrack.core.deletePlaylistOption
import io.github.manuelrtsch.sidetrack.core.editSearchAction
import io.github.manuelrtsch.sidetrack.core.episodeNotesOption
import io.github.manuelrtsch.sidetrack.core.followRowAction
import io.github.manuelrtsch.sidetrack.core.keypadGuideAction
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.likeGlyph
import io.github.manuelrtsch.sidetrack.core.newPlaylistOption
import io.github.manuelrtsch.sidetrack.core.nowPlayingOption
import io.github.manuelrtsch.sidetrack.core.openQueueOption
import io.github.manuelrtsch.sidetrack.core.playShuffledOption
import io.github.manuelrtsch.sidetrack.core.playlistCreateOption
import io.github.manuelrtsch.sidetrack.core.reorderOption
import io.github.manuelrtsch.sidetrack.core.resetOrderOption
import io.github.manuelrtsch.sidetrack.core.saveRowAction
import io.github.manuelrtsch.sidetrack.core.saveToButton
import io.github.manuelrtsch.sidetrack.core.settingsOption
import io.github.manuelrtsch.sidetrack.core.showNotesAction
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions
import io.github.manuelrtsch.sidetrack.core.sleepTimerButton
import io.github.manuelrtsch.sidetrack.core.sleepTimerOption
import io.github.manuelrtsch.sidetrack.core.songRadioOption
import io.github.manuelrtsch.sidetrack.core.toggleAction
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Options menu is assembled in one place (`ActionBars.kt`). These tests pin the two rules in
 * `docs/dev/menus.md`, so a later screen cannot reintroduce the drift they exist to prevent: shape
 * belongs to the entry (a destination is labelled; only a list-wide toggle, Now Playing's
 * playback shortcuts and a playlist edit squeezed by the queue destination are squares) and colour
 * belongs to what an option does
 * (accent for every live option, as Sidekit's own apps paint their Options bars; green for a toggle
 * that is on; red for destroy).
 */
@RunWith(AndroidJUnit4::class)
class OptionsBuilderTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun nowPlayingIsLastAndAccented() {
        val options =
            sidetrackOptions(
                resources,
                sleepTimerOption(active = false, resources, onClick = {
                }),
                onNowPlaying = {}
            )

        assertEquals(listOf("sleepTimer", "nowPlaying"), options.map { it.key })
        assertEquals("Now Playing", options.last().label)
        assertEquals(ActionTone.Primary, options.last().tone)
        assertFalse("Now Playing is a destination, not a square", options.last().square)
    }

    @Test
    fun anEntryTheScreenCannotOfferLeavesNoGap() {
        // Driven from the real capability tables, through the rule the screen applies: Spotify has no
        // playlist transport yet, Device writes locally, and only the playlists category could show
        // the result. A missing entry is absent from the bar, not a dead button or an empty slot.
        val playlistPage = { caps: ServiceCapabilities ->
            sidetrackOptions(
                resources,
                playlistCreateOption(
                    caps.supportsPlaylistCreate,
                    LibraryFilter.Playlists,
                    resources
                ) {
                },
                onNowPlaying = {}
            )
        }

        assertEquals(listOf("nowPlaying"), playlistPage(ServiceCapabilities.All).map { it.key })
        assertEquals(
            listOf("createPlaylist", "nowPlaying"),
            playlistPage(ServiceCapabilities.Device).map {
                it.key
            }
        )
        assertNull(
            "Albums would create a playlist nowhere in sight",
            playlistCreateOption(true, LibraryFilter.Albums, resources) {
            }
        )
        assertTrue(
            "Creating a playlist writes something, so it is the accent action",
            playlistPage(ServiceCapabilities.Device).first().tone == ActionTone.Primary
        )
    }

    @Test
    fun orderNeedsTwoRowsAndResetNamesItsCategory() {
        assertNull("a single row has no order to set", reorderOption(1, resources) {})
        val reorder = reorderOption(2, resources) {}!!
        assertEquals("Order", reorder.label)
        assertEquals(ActionTone.Primary, reorder.tone)

        val reset = resetOrderOption(LibraryFilter.Albums, resources) {}
        assertEquals("Reset order", reset.label)
        assertEquals("Reset Albums order", reset.contentDescription)
    }

    @Test
    fun destinationsAreWideAndLabeled() {
        val destinations = listOf(
            nowPlayingOption(resources) {},
            settingsOption(resources) {},
            aboutOption(resources) {},
            newPlaylistOption(resources) {},
            addToQueueOption(resources) {},
            sleepTimerOption(active = false, resources) {}
        )

        destinations.forEach { option ->
            assertFalse("${option.key} must keep its label", option.square)
            assertTrue("${option.key} needs a label", option.label != null)
            assertTrue("${option.key} needs a glyph", option.icon != null)
            assertFalse("${option.key} leads with its glyph", option.iconAtEnd)
        }
    }

    @Test
    fun labelledIconsLeadUnlessTheActionMovesForwardOrCommits() {
        val leading =
            listOf(
                nowPlayingOption(resources) {},
                reorderOption(2, resources) {}!!,
                resetOrderOption(LibraryFilter.Albums, resources) {},
                settingsOption(resources) {},
                aboutOption(resources) {},
                newPlaylistOption(resources) {},
                addToQueueOption(resources) {},
                playShuffledOption(12, offered = true, resources) {}!!,
                openQueueOption(resources) {},
                songRadioOption(resources) {},
                episodeNotesOption(resources) {},
                sleepTimerOption(active = false, resources) {},
                artistRadioAction(resources) {},
                keypadGuideAction(resources) {},
                showNotesAction(resources) {},
                editSearchAction(resources) {}
            )
        leading.forEach { action ->
            assertTrue("${action.key} needs a glyph", action.icon != null)
            assertFalse("${action.key} keeps its glyph before the label", action.iconAtEnd)
        }

        val back = SideAction.back("back", "Back") {}
        assertEquals(SidekitIcon.ArrowLeftAlt, back.icon)
        assertFalse("Back points at the start of the label", back.iconAtEnd)

        val forward = SideAction.forward("continue", "Continue", onClick = {})
        assertEquals(SidekitIcon.ArrowRightAlt, forward.icon)
        assertTrue("Forward points past the label", forward.iconAtEnd)
    }

    @Test
    fun sleepTimerSaysItsStateInWordsAndColorOnEveryScreen() {
        val idle = sleepTimerOption(active = false, resources, onClick = {})
        val armed = sleepTimerOption(active = true, resources, onClick = {})
        val queue = sidetrackOptions(
            resources,
            openQueueOption(resources, {}),
            sleepTimerOption(active = true, resources, onClick = {})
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
        val song =
            sidetrackOptions(
                resources,
                openQueueOption(resources, {
                }),
                songRadioOption(resources, {})
            )
        val episode =
            sidetrackOptions(
                resources,
                openQueueOption(resources, {
                }),
                episodeNotesOption(resources, {})
            )

        assertEquals(listOf("queue", "songRadio"), song.map { it.key })
        assertEquals(listOf("queue", "notes"), episode.map { it.key })
        assertEquals(listOf("Open queue", "Song radio"), song.map { it.label })
        assertEquals(listOf("Open queue", "Episode notes"), episode.map { it.label })
        assertEquals("No option is a square any more", listOf(false, false), song.map { it.square })
    }

    @Test
    fun aPlaylistPageSpendsItsSecondEntryOnShufflePlay() {
        // The page is a playback surface: Queue and Play shuffled fit, so nothing trades the label.
        // Play shuffled replaced Now playing, whose navigation the page already offers in one press
        // (Back, artwork, the now-playing notice), with a start the queue control cannot express.
        // The name, the rows and the deletion moved to the playlist editor, whose bar holds that
        // one destructive entry.
        val page =
            sidetrackOptions(
                resources,
                addToQueueOption(resources) {
                },
                playShuffledOption(12, offered = true, resources) {}
            )
        assertEquals(listOf("addToQueue", "playShuffled"), page.map { it.key })
        assertEquals(listOf("Queue", "Play shuffled"), page.map { it.label })
        assertFalse("Queue keeps its label", page[0].square)
        assertEquals("Shuffle Play starts a page, so it is live", ActionTone.Primary, page[1].tone)

        val editor = sidetrackOptions(resources, deletePlaylistOption("Road trip", resources) {})
        assertEquals(listOf("deletePlaylist"), editor.map { it.key })
        assertEquals("Delete playlist", editor.single().label)
        assertEquals("Delete Road trip", editor.single().contentDescription)
        assertEquals(ActionTone.Destructive, editor.single().tone)
    }

    @Test
    fun shufflePlayIsAbsentWhereThereIsNothingToShuffle() {
        val page =
            sidetrackOptions(
                resources,
                addToQueueOption(resources) {
                },
                playShuffledOption(12, offered = true, resources) {}
            )

        assertEquals(listOf("addToQueue", "playShuffled"), page.map { it.key })
        assertNull(
            "a one-row page has nothing to shuffle",
            playShuffledOption(1, offered = true, resources) {
            }
        )
        assertNull(
            "a station's rows are already a mix",
            playShuffledOption(12, offered = false, resources) {
            }
        )
    }

    @Test
    fun aDestructiveOptionIsAlwaysLast() {
        val options = sidetrackOptions(
            resources,
            songRadioOption(resources) {},
            sleepTimerOption(active = false, resources) {},
            SideAction(
                "clearUpcoming",
                "Clear",
                SidekitIcon.DeleteForever,
                tone = ActionTone.Destructive
            ) {
            }
        )

        assertEquals("clearUpcoming", options.last().key)
        assertEquals(ActionTone.Destructive, options.last().tone)
    }

    @Test
    fun everyLiveOptionCarriesTheAccent() {
        // Sidekit's own apps paint their Options bars entirely in the theme accent, and so does
        // Sidetrack: an option is live wherever it leads, so tone says what it does, not how far it
        // travels. Grey is left to the close square, notices and undo.
        val live = listOf(
            nowPlayingOption(resources) {},
            settingsOption(resources) {},
            aboutOption(resources) {},
            newPlaylistOption(resources) {},
            addToQueueOption(resources) {},
            openQueueOption(resources) {},
            songRadioOption(resources) {},
            episodeNotesOption(resources) {},
            playShuffledOption(12, offered = true, resources) {}!!,
            sleepTimerOption(active = false, resources) {}
        )

        live.forEach { assertEquals("${it.key} is a live option", ActionTone.Primary, it.tone) }
        assertEquals(ActionTone.Secondary, sleepTimerOption(active = true, resources) {}.tone)
    }

    @Test
    fun aBarDestinationIsWideLabelledAndLeadsForward() {
        // The destinations a screen carries in its own bar (rather than in Options) share one shape:
        // a wide labelled button that enters from the right, so the bar reads as "this goes on"
        // beside the Back button that goes off.
        val destinations = listOf(
            artistRadioAction(resources) {},
            keypadGuideAction(resources) {},
            showNotesAction(resources) {},
            editSearchAction(resources) {}
        )

        destinations.forEach { option ->
            assertFalse("${option.key} must not be a square", option.square)
            assertTrue("${option.key} needs a label", option.label != null)
            assertTrue("${option.key} needs a glyph", option.icon != null)
            assertFalse("${option.key} leads with its glyph", option.iconAtEnd)
            assertEquals("${option.key} is a live destination", ActionTone.Primary, option.tone)
            assertEquals("${option.key} leads deeper", ActionMotion.Forward, option.motion)
        }
    }

    @Test
    fun aControlIsASquareAndAnOptionIsNotWhileToneNamesTheState() {
        // One screen's bar of controls beside Back and one screen's Options list. Shape is decided
        // by which of the two an action belongs to, and a toggle's tone says on or off — never
        // which screen happened to draw it. This is the rule the three scattered assertions used to
        // restate one factory at a time.
        val controls = listOf(
            toggleAction(
                key = "save",
                icon = likeGlyph,
                offLabel = "Add Afterglow to Liked Songs",
                onLabel = "Afterglow is in Liked Songs",
                on = true,
                onClick = {}
            ),
            toggleAction(
                "shuffle",
                SidekitIcon.Shuffle,
                "Shuffle off",
                "Shuffle on",
                on = false,
                onClick = {}
            ),
            sleepTimerButton(SleepTimerState.Off, resources) {},
            sleepTimerButton(SleepTimerState.Countdown(30, 1_800_000L, 23), resources) {}
        )
        val options = sidetrackOptions(
            resources,
            openQueueOption(resources) {},
            songRadioOption(resources) {},
            sleepTimerOption(active = false, resources) {},
            onNowPlaying = {}
        )

        assertTrue("every control in the bar is icon-only", controls.all { it.square })
        assertFalse("no option is ever a square", options.any { it.square })
        assertTrue("an option keeps its label", options.all { it.label != null })
        assertEquals(
            listOf(
                ActionTone.Secondary,
                ActionTone.Primary,
                ActionTone.Primary,
                ActionTone.Secondary
            ),
            controls.map { it.tone }
        )
        // Colour is never the only signal: the description is the sentence the screen dropped.
        assertEquals(
            listOf(
                "Afterglow is in Liked Songs",
                "Shuffle off",
                "Sleep timer, not set",
                "Sleep timer, pauses in 23 minutes"
            ),
            controls.map { it.contentDescription }
        )
    }

    @Test
    fun aSaveToSquareStaysAccentAndSaysWhetherTheTrackIsSaved() {
        // Now Playing's Save square for an account that can edit playlists: its press opens the
        // Save-to page instead of writing Liked Songs, so — like the row's Save-to action — there
        // is no direction to colour by. The state is said in the heart's glyph and in words, the
        // app's rule for every toggle; an account without playlist edit keeps the one-press like,
        // green while liked.
        val unsaved = saveToButton(false, "Afterglow", resources) {}
        val saved = saveToButton(true, "Afterglow", resources) {}

        assertTrue("the square is icon-only", unsaved.square && saved.square)
        assertEquals("an opening square takes no direction", ActionTone.Primary, unsaved.tone)
        assertEquals("an opening square takes no direction", ActionTone.Primary, saved.tone)
        assertEquals("Save Afterglow to Liked Songs or a playlist", unsaved.contentDescription)
        assertEquals(
            "Choose where to save Afterglow; it is in Liked Songs",
            saved.contentDescription
        )
    }

    @Test
    fun aStatefulGlyphIsOutlinedWhileOffAndFilledWhileOn() {
        // The toggle rule the app states everywhere: the icon says the state — outlined while off,
        // filled while on — beside the tone and the words. Where the design system has no filled
        // variant (shuffle, repeat), the single glyph carries both states and tone carries the state.
        assertEquals(SidekitIcon.Favorite, saveToButton(false, "Afterglow", resources) {}.icon)
        assertEquals(SidekitIcon.FavoriteFill, saveToButton(true, "Afterglow", resources) {}.icon)
        assertEquals(SidekitIcon.Bedtime, sleepTimerButton(SleepTimerState.Off, resources) {}.icon)
        assertEquals(
            SidekitIcon.BedtimeFill,
            sleepTimerButton(SleepTimerState.Countdown(30, 1_800_000L, 23), resources) {}.icon
        )
        assertEquals(SidekitIcon.Bedtime, sleepTimerOption(active = false, resources) {}.icon)
        assertEquals(SidekitIcon.BedtimeFill, sleepTimerOption(active = true, resources) {}.icon)
        assertEquals(SidekitIcon.Bookmark, saveRowAction("Gravel", saved = false) {}.icon)
        assertEquals(SidekitIcon.BookmarkFill, saveRowAction("Gravel", saved = true) {}.icon)
        assertEquals(SidekitIcon.Artist, followRowAction("Vas", followed = false) {}.icon)
        assertEquals(SidekitIcon.ArtistFill, followRowAction("Vas", followed = true) {}.icon)
    }
}

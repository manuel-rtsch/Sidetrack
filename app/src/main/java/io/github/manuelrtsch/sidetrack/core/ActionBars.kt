package io.github.manuelrtsch.sidetrack.core

import android.content.res.Resources
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.LibraryFilter
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.playback.nowPlayingNoticeActions
import io.github.manuelrtsch.sidetrack.playback.statusDescription

/**
 * The bar while a replaced queue can still be taken back. It is the offer's usual shape: the
 * inverse leads and a close square accepts the change, because the replaced queue is nowhere on
 * screen to name itself.
 */
internal fun queueReplacedActions(
    onDismiss: () -> Unit,
    onUndo: () -> Unit,
    resources: Resources
): List<SideAction> = restoreBar(
    restore = restoreAction(
        "restoreQueue",
        UiText.of(R.string.prompt_restore_queue),
        UiText.of(R.string.a11y_restore_queue_description),
        resources,
        onUndo
    ),
    resources = resources,
    onDismiss = onDismiss
)

/**
 * The screen's action bar, with transient confirmations taking precedence over the normal actions: a
 * real notice wins over the queue-replaced offer, which wins over the now-playing confirmation, since
 * the offer has a deadline and the confirmation is decoration.
 */
fun sidetrackActions(
    chrome: ChromeUiState,
    onDismissNotice: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    actions: List<SideAction>,
    onUndoQueueReplace: () -> Unit,
    resources: Resources,
    showNowPlayingNotice: Boolean = true
): List<SideAction> = when {
    chrome.notice != null ->
        noticeBar(chrome.notice, onDismissNotice, actions, chrome.noticeKind, resources)

    chrome.queueReplaced -> queueReplacedActions(onDismissNotice, onUndoQueueReplace, resources)

    showNowPlayingNotice && chrome.nowPlayingNotice != null ->
        nowPlayingNoticeActions(
            chrome.nowPlayingNotice,
            onOpenNowPlaying,
            onDismissNowPlaying,
            resources
        )

    else -> actions
}

fun sidetrackBack(label: String, onBack: () -> Unit) =
    listOf(SideAction.back("back", label, onBack))

/** The second action on a failed page: the screen keeps its Back, and the retry sits beside it. */
fun retryAction(onRetry: () -> Unit, resources: android.content.res.Resources) = SideAction(
    key = "retry",
    label = UiText.of(R.string.action_try_again).resolve(resources),
    // A fresh attempt, not an undo: Refresh says "try again", Undo stays reserved for undo.
    icon = SidekitIcon.Refresh,
    tone = ActionTone.Primary,
    onClick = onRetry
)

/** The action bar for screens that can change saved state, plus any important notice. */
fun sidetrackBar(
    chrome: ChromeUiState,
    onDismissNotice: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    continueWith: SideAction,
    extra: List<SideAction> = emptyList(),
    onUndoQueueReplace: () -> Unit,
    resources: Resources,
    showNowPlayingNotice: Boolean = true
): List<SideAction> = sidetrackActions(
    chrome,
    onDismissNotice,
    onOpenNowPlaying,
    onDismissNowPlaying,
    listOf(continueWith) + extra,
    onUndoQueueReplace,
    resources,
    showNowPlayingNotice
)

/**
 * The screen's Options menu, built in one place so a shared entry cannot drift in wording, glyph,
 * shape or colour from one screen to the next. The rules live in `docs/dev/menus.md`.
 *
 * - Shape: a destination is a wide labelled button, so pressing Options never asks the user to read
 *   a row of icons. No option in the app is a square. A stateful control is not an option either:
 *   [toggleAction] and [sleepTimerButton] put those beside Back.
 * - Colour: [ActionTone.Primary] for every option, wherever it leads; [ActionTone.Secondary] marks a
 *   toggle that is on; [ActionTone.Destructive] destroys something. Grey is left to the close
 *   square and to notices, which are not choices.
 *
 * Order is destinations, then list-wide controls, with Now playing last and a destructive entry
 * always last of all. Pass `null` for an entry the state or service cannot offer: it disappears.
 * Whether a screen offers Now playing at all is the screen's decision: the music pages that lead
 * there in one tap, and the collection pages, which spend the slot on Shuffle Play instead, pass
 * no `onNowPlaying`.
 */
fun sidetrackOptions(
    resources: android.content.res.Resources,
    vararg entries: SideAction?,
    onNowPlaying: (() -> Unit)? = null
): List<SideAction> = buildList {
    entries.forEach { entry -> if (entry != null) add(entry) }
    if (onNowPlaying != null) add(nowPlayingOption(resources, onNowPlaying))
    // Destructive last whatever order the caller gave: the bar must never open on that button.
    sortBy { if (it.tone == ActionTone.Destructive) 1 else 0 }
}

/**
 * A destination on this screen: wide, labelled and in the theme accent. Tone marks what an option
 * does to the world (nothing here), never how far it travels.
 */
internal fun nowPlayingOption(resources: android.content.res.Resources, onClick: () -> Unit) =
    SideAction(
        "nowPlaying",
        UiText.of(R.string.now_playing).resolve(resources),
        SidekitIcon.MusicNote2,
        onClick = onClick
    )

/**
 * The Library's Order entry. A category needs two rows before an order means anything, and the
 * entry is a list mode rather than a row verb, so it lives in Options beside the page's own
 * destinations.
 */
internal fun reorderOption(rows: Int, resources: Resources, onClick: () -> Unit): SideAction? =
    if (rows >
        1
    ) {
        SideAction(
            "reorder",
            UiText.of(R.string.action_order).resolve(resources),
            SidekitIcon.SwapVert,
            onClick = onClick
        )
    } else {
        null
    }

/**
 * The reorder mode's own maintenance action: drops the draft back to provider order. Done then
 * clears the saved order rather than saving the provider order as a hand-picked one.
 */
internal fun resetOrderOption(
    filter: LibraryFilter,
    resources: Resources,
    onClick: () -> Unit
): SideAction = SideAction(
    "resetOrder",
    UiText.of(R.string.action_reset_order).resolve(resources),
    SidekitIcon.Refresh,
    contentDescription = resources.getString(
        R.string.a11y_reset_order_for,
        filter.label.resolve(resources)
    ),
    onClick = onClick
)

fun settingsOption(resources: android.content.res.Resources, onClick: () -> Unit) = SideAction(
    "settings",
    UiText.of(R.string.settings_title).resolve(resources),
    SidekitIcon.Settings,
    onClick = onClick
)

fun aboutOption(resources: android.content.res.Resources, onClick: () -> Unit) = SideAction(
    "about",
    UiText.of(R.string.option_about).resolve(resources),
    SidekitIcon.Info,
    onClick = onClick
)

/** Creating a playlist writes something new, so it is stated (and coloured) like the other actions. */
internal fun newPlaylistOption(resources: android.content.res.Resources, onClick: () -> Unit) =
    SideAction(
        "createPlaylist",
        UiText.of(R.string.option_new_playlist).resolve(resources),
        SidekitIcon.PlaylistAdd,
        tone = ActionTone.Primary,
        onClick = onClick
    )

/**
 * The playlists page's create entry, or null where the service cannot write and on every other
 * category. Both halves matter: Plex needs a non-empty item URI to create, and Spotify has no
 * playlist transport yet, so the entry is *absent* rather than dead or a gap in the bar — while on
 * Albums it would create a playlist nowhere in sight.
 */
internal fun playlistCreateOption(
    canCreate: Boolean,
    filter: LibraryFilter,
    resources: android.content.res.Resources,
    onClick: () -> Unit
): SideAction? = if (canCreate &&
    filter == LibraryFilter.Playlists
) {
    newPlaylistOption(resources, onClick)
} else {
    null
}

/**
 * The search entry, on every page that can reach the search screen. It is a destination, not a
 * verb on a row: the bar offers it only when the page's own row verbs are done, and it carries the
 * same forward motion the library entry uses.
 */
fun searchAction(onClick: () -> Unit, resources: android.content.res.Resources) = SideAction(
    "search",
    UiText.of(R.string.action_search).resolve(resources),
    SidekitIcon.Search,
    motion = ActionMotion.Forward,
    onClick = onClick
)

/**
 * Queue what this page holds: the whole page, or the one episode a show holds. The entry reads
 * `Queue` on every page, and the notice says what landed: "Added 12 tracks to queue", "Added
 * episode to queue". A second verb for the show case only asked the reader to learn it.
 */
fun addToQueueOption(resources: android.content.res.Resources, onClick: () -> Unit) = SideAction(
    "addToQueue",
    UiText.of(R.string.action_queue).resolve(resources),
    SidekitIcon.QueueMusic,
    tone = ActionTone.Primary,
    onClick = onClick
)

/**
 * The page's Shuffle Play: starts this album or playlist on one of its rows, with the rest shuffled
 * behind it, instead of only continuing what is already queued. It replaces the queue like the Play
 * tile and is offered back the same way; it is the one page action the tinted, stateful Shuffle
 * control cannot express, because that control describes the queue, not the page.
 *
 * A page with one row has nothing to shuffle, and a station's rows are already a generated mix, so
 * both leave the slot empty rather than showing a button that cannot do what it says.
 */
internal fun playShuffledOption(
    rows: Int,
    offered: Boolean,
    resources: android.content.res.Resources,
    onClick: () -> Unit
): SideAction? = if (offered &&
    rows > 1
) {
    SideAction(
        "playShuffled",
        UiText.of(R.string.option_play_shuffled).resolve(resources),
        SidekitIcon.Shuffle,
        tone = ActionTone.Primary,
        onClick = onClick
    )
} else {
    null
}

/**
 * The artist's radio, in the screen's own bar rather than in Options: both artist pages offer it
 * in one press, so the keypad reaches the common next step without opening a menu.
 */
fun artistRadioAction(resources: Resources, onClick: () -> Unit) = SideAction(
    "artistRadio",
    UiText.of(R.string.action_artist_radio).resolve(resources),
    SidekitIcon.Explore,
    motion = ActionMotion.Forward,
    onClick = onClick
)

/**
 * The keypad's key reference, beside Back on the layout picker: a listener who has just changed
 * the module is one press from what its keys do, without walking back through Settings.
 */
fun keypadGuideAction(resources: Resources, onClick: () -> Unit) = SideAction(
    "keypadGuide",
    UiText.of(R.string.onboarding_keypad_guide).resolve(resources),
    SidekitIcon.Checklist,
    motion = ActionMotion.Forward,
    onClick = onClick
)

/**
 * The show's whole notes, beside Back on the podcast page: the notes preview sits at the top of a
 * long episode list, and this is the one press that reaches the reader from anywhere in it.
 */
fun showNotesAction(resources: Resources, onClick: () -> Unit) = SideAction(
    "showNotes",
    UiText.of(R.string.notes_show).resolve(resources),
    SidekitIcon.Docs,
    motion = ActionMotion.Forward,
    onClick = onClick
)

/**
 * Back to the field that holds the query, from the results page: the results are read-only, so the
 * one thing a listener changes here is the term itself.
 */
fun editSearchAction(resources: Resources, onClick: () -> Unit) = SideAction(
    "editSearch",
    UiText.of(R.string.action_edit_search).resolve(resources),
    SidekitIcon.Search,
    motion = ActionMotion.Forward,
    onClick = onClick
)

/**
 * The playlist editor's one entry. It needs no square: the editor publishes nothing else, so the
 * bar holds this label and Sidekit's close square. Delete stays in the destructive red and sorts
 * last, as every delete in the app does.
 */
fun deletePlaylistOption(
    title: String,
    resources: android.content.res.Resources,
    onClick: () -> Unit
) = SideAction(
    key = "deletePlaylist",
    label = UiText.of(R.string.option_delete_playlist).resolve(resources),
    icon = SidekitIcon.DeleteForever,
    contentDescription = UiText.of(R.string.a11y_delete_title, title).resolve(resources),
    onClick = onClick,
    tone = ActionTone.Destructive
)

/**
 * Now Playing's two entries, and the reason the app has no icon-only option left. The queue is the
 * same destination every content screen labels "Queue", but here it opens the queue instead of
 * appending to it, so it says which verb it is.
 */
fun openQueueOption(resources: android.content.res.Resources, onClick: () -> Unit) = SideAction(
    "queue",
    UiText.of(R.string.option_open_queue).resolve(resources),
    SidekitIcon.QueueMusic,
    onClick = onClick
)

fun songRadioOption(resources: android.content.res.Resources, onClick: () -> Unit) = SideAction(
    "songRadio",
    UiText.of(R.string.option_song_radio).resolve(resources),
    SidekitIcon.Explore,
    onClick = onClick
)

fun episodeNotesOption(resources: android.content.res.Resources, onClick: () -> Unit) = SideAction(
    "notes",
    UiText.of(R.string.option_episode_notes).resolve(resources),
    SidekitIcon.Docs,
    onClick = onClick
)

/**
 * The sleep timer is a destination with a state, so it keeps its label where there is room: the armed
 * state is written into the words, the colour and the glyph as well.
 */
fun sleepTimerOption(
    active: Boolean,
    resources: android.content.res.Resources,
    onClick: () -> Unit
) = SideAction(
    key = "sleepTimer",
    label = UiText.of(
        if (active) R.string.option_sleep_timer_on else R.string.sleep_timer
    ).resolve(resources),
    icon = if (active) SidekitIcon.BedtimeFill else SidekitIcon.Bedtime,
    tone = if (active) ActionTone.Secondary else ActionTone.Primary,
    onClick = onClick
)

/**
 * Now Playing's sleep timer: a control beside Back, not an entry in Options. Its words cannot live in
 * the bar — a square has none — so the description carries the sentence the old row used to print
 * ("Sleep timer, pauses in 23 minutes") and the armed state is said three ways: the filled glyph,
 * the tint and the words. The countdown itself is on the timer screen and on Home's overline; the
 * player only has to say that one is running.
 */
fun sleepTimerButton(timer: SleepTimerState, resources: Resources, onClick: () -> Unit) =
    SideAction.square(
        key = "sleepTimer",
        icon = if (timer.active) SidekitIcon.BedtimeFill else SidekitIcon.Bedtime,
        contentDescription = timer.statusDescription().resolve(resources),
        onClick = onClick,
        tone = if (timer.active) ActionTone.Secondary else ActionTone.Primary
    )

/**
 * A stateful control in the screen's own action bar, beside its Back: Now Playing's Save, the queue's
 * Shuffle. Green while on, accent while off, and the announcement names the state, so colour is never
 * the only signal.
 */
fun toggleAction(
    key: String,
    icon: SidekitIcon,
    offLabel: String,
    onLabel: String,
    on: Boolean,
    onClick: () -> Unit,
    onIcon: SidekitIcon = icon
) = SideAction.square(
    key = key,
    icon = if (on) onIcon else icon,
    contentDescription = if (on) onLabel else offLabel,
    onClick = onClick,
    tone = if (on) ActionTone.Secondary else ActionTone.Primary
)

/**
 * Now Playing's Save square for an account that can edit playlists: the press opens the Save-to page
 * instead of writing Liked Songs. It opens a page rather than writing, so it has no direction to
 * colour by: the tone stays accent in both states, while the heart itself follows the app's toggle
 * rule — filled while the track is liked — and the description says it in words too. An account
 * without playlist edit keeps [toggleAction]'s one-press like, green while liked.
 */
fun saveToButton(
    saved: Boolean,
    title: String,
    resources: Resources,
    onClick: () -> Unit
): SideAction {
    val description = when {
        saved -> R.string.a11y_save_to_description_saved
        else -> R.string.a11y_save_to_description
    }
    return SideAction.square(
        key = "saveTo",
        icon = likedGlyph(saved),
        contentDescription = resources.getString(description, title),
        tone = ActionTone.Primary,
        onClick = onClick
    )
}

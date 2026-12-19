package io.github.manuelrtsch.sidetrack.playlist

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.Track
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.FormField
import io.github.manuelrtsch.sidetrack.core.MediaRow
import io.github.manuelrtsch.sidetrack.core.SectionLabel
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.ui.RowLinkArrowSize

/**
 * The cap on a playlist name: long enough for a record title, short enough that a pasted paragraph
 * does not become the name of a menu row.
 */
internal const val PLAYLIST_NAME_MAX = 100

/** How many recently played tracks the form offers as seeds; enough to build a short playlist. */
internal const val RECENT_SEED_LIMIT = 8

/**
 * The name box shared by the create and edit forms. Both pages label it the same way, so the copy
 * and the keypad rules live in one place instead of two identical forms.
 */
@Composable
internal fun PlaylistNameField(
    name: String,
    onNameChange: (String) -> Unit,
    modifier: Modifier,
    /** False opens the page at the top instead of putting the cursor in this field. */
    autoFocus: Boolean = true,
    /** False keeps the focus on the title while the keypad still walks the rows. */
    startTypingOnFocus: Boolean = true,
    onDone: () -> Unit
) {
    FormField(
        name,
        onNameChange,
        label = stringResource(R.string.playlist_name),
        placeholder = stringResource(R.string.playlist_name_placeholder),
        modifier = modifier,
        fieldDescription = stringResource(R.string.playlist_name),
        // autoFocus gives the field the entry focus; after Up / Down the keypad navigates the
        // form and a letter must not pull focus back into the name. A screen that opens on other
        // work (the editor) starts at the top and leaves the typing strip closed until the field
        // is typed in.
        focusOnKeypad = false,
        autoFocus = autoFocus,
        startTypingOnFocus = startTypingOnFocus,
        imeAction = ImeAction.Done,
        // Done finishes the name, it does not submit: the bar's button does that deliberately.
        onDone = onDone,
        maxLength = PLAYLIST_NAME_MAX
    )
}

/**
 * Names a new playlist for the active service and optionally seeds it from [recentTracks]. The
 * newest [RECENT_SEED_LIMIT] distinct tracks are offered; nothing is selected until tapped. Tapping
 * a row toggles its membership and the checkmark takes the place of the duration, so a selected
 * track stays visibly selected even after the list scrolls.
 *
 * [seedTracks] are the tracks the caller insists on: the Save-to picker opens this form with the
 * track it is adding, already selected and pinned to the top of the list, so creating from there
 * puts it in the new playlist without a second trip. They count against nothing but themselves.
 *
 * [onSubmit] receives the trimmed name and the seed keys in the order the tracks are shown. The
 * name is the boxed FormField the sign-in form uses. Create lives in the action bar next to Back
 * and only joins it once a name is typed; Done leaves the field without creating.
 *
 * [creating] is the write in flight: the button says so and stops accepting presses, because a
 * second create would otherwise make a second playlist with the same name.
 */
@Composable
fun CreatePlaylistScreen(
    chrome: ChromeUiState,
    recentTracks: List<Track> = emptyList(),
    seedTracks: List<Track> = emptyList(),
    creating: Boolean = false,
    onBack: () -> Unit,
    onSubmit: (String, List<MediaKey>) -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    var name by rememberSaveable { mutableStateOf("") }
    // Keys, not indices: the recent list can change while the form is open, and a key is what the
    // writer needs anyway. The caller's seeds start selected; the list stays a toggle, so one of
    // them can be taken back out before the playlist is made.
    var selected by rememberSaveable { mutableStateOf(seedTracks.map { it.key.encode() }) }
    val focusManager = LocalFocusManager.current
    val canCreate = name.trim().isNotEmpty()
    val seeds = remember(recentTracks, seedTracks) {
        // The caller's seeds come first and are never squeezed out by the recent cap.
        (seedTracks + recentTracks).distinctBy {
            it.key.encode()
        }.take(RECENT_SEED_LIMIT + seedTracks.size)
    }
    val submit = {
        if (canCreate && !creating) {
            val seed = seeds.filter { it.key.encode() in selected }.map { it.key }
            onSubmit(name.trim(), seed)
        }
    }
    val resources = LocalContext.current.resources
    val actions = sidetrackActions(
        chrome,
        onDismissNotice,
        onOpenNowPlaying = {},
        onDismissNowPlaying = onDismissNowPlaying,
        onUndoQueueReplace = onUndoQueueReplace,
        resources = LocalContext.current.resources,
        // The form has nowhere to open Now Playing, so the confirmation's leading button would do
        // nothing while hiding Back. The Queue screen drops it for the same reason.
        showNowPlayingNotice = false,
        actions = buildList {
            add(SideAction.back("back", resources.getString(R.string.action_library), onBack))
            if (canCreate) {
                add(
                    SideAction.forward(
                        "create",
                        if (creating) {
                            resources.getString(
                                R.string.playlist_creating
                            )
                        } else {
                            resources.getString(R.string.action_create)
                        },
                        submit,
                        // Same grammar as Save: a commit wears the design system's check.
                        SidekitIcon.Check
                    )
                )
            }
        }
    )
    SidekitScaffold(
        title = resources.getString(R.string.option_new_playlist),
        actions = actions
    ) { padding ->
        val listState = rememberLazyListState()
        SidekitList(padding, state = listState) {
            item(key = "name") {
                PlaylistNameField(
                    name,
                    { typed -> name = typed },
                    Modifier.listFade(listState, 0)
                ) { focusManager.clearFocus() }
            }
            if (seeds.isNotEmpty()) {
                item(key = "seedHeader") {
                    SectionLabel(
                        if (selected.isEmpty()) {
                            resources.getString(
                                R.string.playlist_start_with
                            )
                        } else {
                            resources.getString(
                                R.string.playlist_start_with_selected,
                                selected.size
                            )
                        },
                        Modifier.listFade(listState, 1)
                    )
                }
                itemsIndexed(
                    seeds,
                    key = { _, track -> "seed:${track.key.encode()}" },
                    contentType = { _, _ -> "seed" }
                ) { index, track ->
                    val key = track.key.encode()
                    val chosen = key in selected
                    MediaRow(
                        track,
                        Modifier.listFade(listState, index + 2),
                        trailingContent = if (chosen) {
                            {
                                // The row's arrow slot size, the one the Save-to page's mark uses.
                                SidekitIconImage(
                                    SidekitIcon.Check,
                                    size = RowLinkArrowSize,
                                    tint = SidekitTheme.colors.successA1
                                )
                            }
                        } else {
                            null
                        },
                        checked = chosen,
                        onClick = {
                            selected = if (chosen) selected - key else selected + key
                        }
                    )
                }
            }
        }
    }
}

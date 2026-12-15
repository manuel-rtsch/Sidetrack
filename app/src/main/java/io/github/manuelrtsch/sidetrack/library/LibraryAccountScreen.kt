package io.github.manuelrtsch.sidetrack.library

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.sidetrackActions
import io.github.manuelrtsch.sidetrack.core.sidetrackBack

/**
 * The Library of a linkable session that has no account.
 *
 * YouTube Music answers search, playback and radio as a visitor, but liked songs, saved albums and
 * playlists are the account's own lists. Drawing four empty categories would read as an account
 * with nothing in it; this page says what is missing and puts the one fix beside it. The account is
 * optional, so Back and Search stay available and the hint says both still work.
 */
@Composable
internal fun LibraryAccountScreen(
    chrome: ChromeUiState,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onConnectAccount: () -> Unit,
    onNowPlaying: () -> Unit,
    onDismissNotice: () -> Unit,
    onDismissNowPlaying: () -> Unit,
    onUndoQueueReplace: () -> Unit = {}
) {
    val resources = LocalContext.current.resources
    val baseActions = remember(onBack, onSearch, onConnectAccount) {
        listOf(
            sidetrackBack(resources.getString(R.string.action_home), onBack).first(),
            SideAction(
                "connectAccount",
                resources.getString(R.string.settings_connect_account),
                SidekitIcon.Artist,
                motion = ActionMotion.Forward,
                onClick = onConnectAccount
            ),
            SideAction(
                "search",
                resources.getString(R.string.action_search),
                SidekitIcon.Search,
                motion = ActionMotion.Forward,
                onClick = onSearch
            )
        )
    }
    SidekitScaffold(
        title = resources.getString(R.string.action_library),
        actions = sidetrackActions(
            chrome,
            onDismissNotice,
            onNowPlaying,
            onDismissNowPlaying,
            baseActions,
            onUndoQueueReplace,
            resources = resources
        )
    ) { padding ->
        StatusScreen(
            resources.getString(R.string.library_account_required),
            Modifier.fillMaxSize().padding(padding),
            hint = resources.getString(R.string.library_account_required_hint)
        )
    }
}

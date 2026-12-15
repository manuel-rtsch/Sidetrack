package io.github.manuelrtsch.sidetrack.account

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.ItemColour
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.AccountUiState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.PromptBack
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.confirmAction
import io.github.manuelrtsch.sidetrack.core.confirmBar
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.noticeBar
import io.github.manuelrtsch.sidetrack.settings.rememberScreenRows

/**
 * The account behind the session: which service it is, the way to add an account, and — because it
 * cannot be taken back — signing out.
 *
 * The page exists so the Settings list stays a list of preferences: a destructive exit does not
 * belong in a row beside the settings entries, and connecting an account is a second step of the same
 * subject rather than a second meaning for the Account row. There is no status row: the page is
 * only reachable while signed in, and the connect row and sign-out row already describe the two
 * states that can differ.
 */
@Composable
fun AccountScreen(
    account: AccountUiState,
    chrome: ChromeUiState,
    serviceName: String = "",
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    onDismissNotice: () -> Unit,
    onConnectAccount: (() -> Unit)? = null,
    backLabel: String = ""
) {
    var confirmingSignOut by remember { mutableStateOf(false) }
    val resources = LocalContext.current.resources
    val label = backLabel.ifEmpty { resources.getString(R.string.settings_title) }
    val baseActions = remember(label, onBack) {
        listOf(SideAction.back("back", label, onBack))
    }
    val normal =
        noticeBar(chrome.notice, onDismissNotice, baseActions, chrome.noticeKind, resources)
    // A question takes the Back key: Back answers "no" and stays on the account page.
    PromptBack(live = confirmingSignOut, onDismiss = { confirmingSignOut = false })
    val actions = if (confirmingSignOut) {
        confirmBar(
            confirm = confirmAction(
                "confirmSignOut",
                UiText.of(R.string.prompt_sign_out),
                UiText.of(R.string.prompt_sign_out_description),
                resources
            ) {
                confirmingSignOut = false
                onSignOut()
            },
            resources = resources,
            onCancel = { confirmingSignOut = false }
        )
    } else {
        normal
    }
    SidekitScaffold(
        title = resources.getString(R.string.settings_account),
        actions = actions
    ) { padding ->
        val rows = rememberScreenRows()
        SidekitList(padding, state = rows.state) {
            with(rows) {
                row("service") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_service),
                        modifier.focusRequester(rows.first),
                        secondary = serviceName.ifEmpty {
                            resources.getString(R.string.settings_not_signed_in)
                        },
                        secondaryToEnd = true
                    )
                }
                if (onConnectAccount != null) {
                    row("account-link") { modifier ->
                        // The row's label is the whole instruction. A sentence in the trailing
                        // value's slot competed with it for the row's width instead of sitting
                        // beside it, and the label lost: an end-aligned value keeps its slot.
                        SidetrackItem(
                            resources.getString(R.string.settings_connect_account),
                            modifier,
                            onClick = onConnectAccount
                        )
                    }
                }
                if (account.signedIn) {
                    row("sign-out") { modifier ->
                        // The page's own subject, and its only action: a full-width destructive row
                        // rather than an Options entry, which touch users would have to discover.
                        SidetrackItem(
                            resources.getString(R.string.action_sign_out),
                            modifier,
                            colour = ItemColour.Destructive,
                            onClick = { confirmingSignOut = true }
                        )
                    }
                }
            }
        }
    }
}

package io.github.manuelrtsch.sidetrack.settings

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.ActionMotion
import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.icons.SidekitIcon
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.say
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
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.sidetrackBack
import io.github.manuelrtsch.sidetrack.core.sidetrackOptions

@Composable
fun SettingsScreen(
    account: AccountUiState,
    chrome: ChromeUiState,
    serviceName: String = "",
    capabilities: ServiceCapabilities = ServiceCapabilities.All,
    /** The clear is still running: the option says so and a second press does nothing. */
    clearingCache: Boolean = false,
    onBack: () -> Unit,
    onPlayback: () -> Unit,
    onClearCache: () -> Unit,
    onAccount: () -> Unit,
    onDismissNotice: () -> Unit,
    onAppearance: () -> Unit,
    onKeyboard: (() -> Unit)? = null,
    onTutorial: () -> Unit = {},
    onAbout: () -> Unit = {}
) {
    var confirmingClearCache by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val resources = LocalContext.current.resources
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    val baseActions =
        remember(back) {
            listOf(
                back,
                SideAction(
                    "about",
                    resources.getString(R.string.about_title),
                    // The bar's About wears the same leading glyph as its Options twin.
                    SidekitIcon.Info,
                    motion = ActionMotion.Forward,
                    onClick = onAbout
                )
            )
        }
    val normal =
        noticeBar(
            chrome.notice,
            onDismissNotice,
            baseActions,
            chrome.noticeKind,
            LocalContext.current.resources
        )
    // A question takes the Back key: Back answers "no" and stays in Settings.
    PromptBack(live = confirmingClearCache, onDismiss = { confirmingClearCache = false })
    val actions = if (confirmingClearCache) {
        confirmBar(
            confirm = confirmAction(
                "confirmClearCache",
                UiText.of(R.string.prompt_clear_cache),
                UiText.of(R.string.prompt_clear_cache_description),
                LocalContext.current.resources
            ) {
                confirmingClearCache = false
                onClearCache()
            },
            resources = LocalContext.current.resources,
            onCancel = { confirmingClearCache = false }
        )
    } else {
        normal
    }
    // Clearing the cache is an edit to the whole app, not a setting with a value, so it lives in
    // Options with the size it would remove rather than in the list beside the preferences.
    val clearCacheOption = SideAction(
        key = "clearCache",
        label = if (clearingCache) {
            resources.getString(R.string.settings_clearing)
        } else {
            resources.getString(
                R.string.settings_clear_cache_size,
                Formatter.formatShortFileSize(context, account.cacheSizeBytes)
            )
        },
        icon = SidekitIcon.DeleteForever,
        tone = ActionTone.Destructive,
        onClick = { if (!clearingCache) confirmingClearCache = true }
    )
    SidekitScaffold(
        title = resources.getString(R.string.settings_title),
        actions = actions,
        options = sidetrackOptions(resources, clearCacheOption)
    ) { padding ->
        val rows = rememberScreenRows()
        SidekitList(padding, state = rows.state) {
            with(rows) {
                row("account") { modifier ->
                    // The account has its own page now: sign-out is destructive (so it lives in that
                    // page's Options) and connecting an account is a second step, not a second meaning
                    // for this row. The value stays to say which service the page would leave.
                    SidetrackItem(
                        resources.getString(R.string.settings_account),
                        modifier.focusRequester(rows.first),
                        secondary = when {
                            !account.signedIn -> resources.getString(
                                R.string.settings_not_signed_in
                            )

                            // A session without the account is the visitor one, not a broken sign-in.
                            account.linkable && !account.linked -> resources.getString(
                                R.string.signin_without_account
                            )

                            else -> serviceName.ifEmpty {
                                resources.getString(R.string.settings_signed_in)
                            }
                        },
                        secondaryToEnd = true,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onAccount
                    )
                }
                // Playback is one page of its own: audio quality and the three toggles that decide
                // how the next track starts belong together, and the list keeps the way in rather
                // than four rows that push Appearance further down for services that support them.
                row("playback") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_playback),
                        modifier,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onPlayback
                    )
                }
                row("appearance") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_appearance),
                        modifier,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onAppearance
                    )
                }
                if (onKeyboard != null) {
                    row("keyboard") { modifier ->
                        SidetrackItem(
                            resources.getString(R.string.settings_keypad),
                            modifier,
                            showLinkArrow = true,
                            showLinkArrowWithSecondary = true,
                            onClick = onKeyboard
                        )
                    }
                }
                // The Welcome page is useful after setup too: reopening it re-reads the attached
                // keypad and lets a listener revise the module without clearing app data.
                row("tutorial") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_tutorial),
                        modifier,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onTutorial
                    )
                }
            }
        }
    }
}

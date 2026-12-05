package io.github.manuelrtsch.sidetrack

import android.text.format.Formatter
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade

private enum class SettingsConfirmation { SignOut, ClearCache }

@Composable
fun SettingsScreen(
    account: AccountUiState,
    chrome: ChromeUiState,
    serviceName: String = "",
    capabilities: ServiceCapabilities = ServiceCapabilities.All,
    /** The clear is still running: the row says so and a second press does nothing. */
    clearingCache: Boolean = false,
    onBack: () -> Unit,
    onAudioQuality: () -> Unit,
    onNormalization: () -> Unit,
    onGapless: () -> Unit,
    onAutoplay: () -> Unit,
    onClearCache: () -> Unit,
    onSignOut: () -> Unit,
    onDismissNotice: () -> Unit,
    onAppearance: () -> Unit,
    onKeyboard: (() -> Unit)? = null,
    onTutorial: () -> Unit = {},
    onAbout: () -> Unit = {},
    /**
     * Opens the service's own page to connect an account to a live session. Null when this service
     * cannot add one later, which is every service whose sign-in *is* the account.
     */
    onConnectAccount: (() -> Unit)? = null
) {
    var confirmation by remember { mutableStateOf<SettingsConfirmation?>(null) }
    val context = LocalContext.current
    val resources = LocalContext.current.resources
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    val baseActions = remember(back) { listOf(back, SideAction.forward("about", resources.getString(R.string.about_title), onClick = onAbout)) }
    val normal = noticeBar(chrome.notice, onDismissNotice, baseActions, chrome.noticeKind, LocalContext.current.resources)
    // A question takes the Back key: Back answers "no" and stays in Settings.
    PromptBack(live = confirmation != null, onDismiss = { confirmation = null })
    val actions = when {
        confirmation == SettingsConfirmation.ClearCache -> confirmBar(
            confirm = confirmAction(
                "confirmClearCache",
                UiText.of(R.string.prompt_clear_cache),
                UiText.of(R.string.prompt_clear_cache_description),
                LocalContext.current.resources
            ) {
                confirmation = null
                onClearCache()
            },
            resources = LocalContext.current.resources,
            onCancel = { confirmation = null }
        )

        confirmation == SettingsConfirmation.SignOut -> confirmBar(
            confirm = confirmAction(
                "confirmSignOut",
                UiText.of(R.string.prompt_sign_out),
                UiText.of(R.string.prompt_sign_out_description),
                LocalContext.current.resources
            ) {
                confirmation = null
                onSignOut()
            },
            resources = LocalContext.current.resources,
            onCancel = { confirmation = null }
        )

        else -> normal
    }
    SidekitScaffold(
        title = resources.getString(R.string.settings_title),
        actions = actions
    ) { padding ->
        val listState = rememberLazyListState()
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        SidekitList(padding, state = listState) {
            // listFade keys off the row's real index in the list. Conditional rows (quality,
            // normalization, gapless, keyboard) shift every index after them, so advance a counter
            // as each row is registered instead of hard-coding slots.
            var rowIndex = 0
            fun LazyListScope.row(key: String, content: @Composable (Modifier) -> Unit) {
                val index = rowIndex++
                item(key = key) { content(Modifier.listFade(listState, index)) }
            }

            row("account") { modifier ->
                // One row for the whole account: which service this is, and the sign-out it leads
                // to. A service is chosen once, before sign-in, so there is nothing to switch here;
                // naming it on the account row says which one signing out would leave.
                SidetrackItem(
                    resources.getString(R.string.settings_account),
                    modifier.focusRequester(first),
                    secondary = when {
                        !account.signedIn -> resources.getString(R.string.settings_not_signed_in)

                        // A session without the account is the visitor one, not a broken sign-in.
                        account.linkable && !account.linked -> resources.getString(R.string.signin_without_account)

                        else -> serviceName.ifEmpty { resources.getString(R.string.settings_signed_in) }
                    },
                    secondaryToEnd = true,
                    onClick = if (account.signedIn) {
                        { confirmation = SettingsConfirmation.SignOut }
                    } else {
                        null
                    }
                )
            }
            if (account.signedIn && account.linkable && !account.linked && onConnectAccount != null) {
                row("account-link") { modifier ->
                    // A second row rather than a second meaning for the first one: the account row is
                    // the way out of the session, and this is the way to give it the account it lacks.
                    SidetrackItem(
                        resources.getString(R.string.settings_connect_account),
                        modifier,
                        secondary = resources.getString(R.string.settings_connect_account_hint),
                        secondaryToEnd = true,
                        onClick = onConnectAccount
                    )
                }
            }
            if (capabilities.supportsQualitySelection) {
                row("quality") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_audio_quality),
                        modifier,
                        secondary = account.audioQuality.label.asString(),
                        secondaryToEnd = true,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onAudioQuality
                    )
                }
            }
            row("autoplay") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.settings_autoplay),
                    modifier,
                    secondary = resources.getString(if (account.autoplay) R.string.toggle_on else R.string.toggle_off),
                    secondaryToEnd = true,
                    toggleable = account.autoplay,
                    onClick = onAutoplay
                )
            }
            if (capabilities.supportsNormalization) {
                row("normalization") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_normalize_volume),
                        modifier,
                        secondary = resources.getString(if (account.normalization) R.string.toggle_on else R.string.toggle_off),
                        secondaryToEnd = true,
                        toggleable = account.normalization,
                        onClick = onNormalization
                    )
                }
            }
            if (capabilities.supportsGapless) {
                row("gapless") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_gapless),
                        modifier,
                        secondary = resources.getString(if (account.gapless) R.string.toggle_on else R.string.toggle_off),
                        secondaryToEnd = true,
                        toggleable = account.gapless,
                        onClick = onGapless
                    )
                }
            }
            row("cache") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.settings_clear_cache),
                    modifier,
                    secondary = if (clearingCache) {
                        resources.getString(R.string.settings_clearing)
                    } else {
                        Formatter.formatShortFileSize(context, account.cacheSizeBytes)
                    },
                    secondaryToEnd = true,
                    onClick = { if (!clearingCache) confirmation = SettingsConfirmation.ClearCache }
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

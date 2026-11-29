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
import hrln.interactive.sidekit.sdk.ui.UndoWindowLifecycle
import hrln.interactive.sidekit.sdk.ui.rememberUndoWindow

private enum class SettingsConfirmation { SignOut, ClearCache }

@Composable
fun SettingsScreen(
    account: AccountUiState,
    chrome: ChromeUiState,
    recentCount: Int,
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
    onClearHistory: () -> Boolean,
    onUndoClearHistory: () -> Unit,
    onSignOut: () -> Unit,
    onDismissNotice: () -> Unit,
    onAppearance: () -> Unit,
    onKeyboard: (() -> Unit)? = null,
    onTutorial: () -> Unit = {},
    onAbout: () -> Unit = {},
    /**
     * Debug builds only: the YouTube Music spike. Null on every build a screenshot test renders,
     * so the row exists on a phone and nowhere else.
     */
    onYouTubeSpike: (() -> Unit)? = null
) {
    var confirmation by remember { mutableStateOf<SettingsConfirmation?>(null) }
    // Clearing a list is immediate and reversible, so it offers Undo instead of a second press.
    var historyCleared by remember { mutableStateOf(false) }
    // The Undo offer is measured in visible time: leaving Settings commits the clear instead of
    // burning the window in the background.
    val undoWindow = rememberUndoWindow { historyCleared = false }
    UndoWindowLifecycle(undoWindow) { historyCleared = false }
    val context = LocalContext.current
    val resources = LocalContext.current.resources
    val back = remember { sidetrackBack(resources.getString(R.string.action_back), onBack).first() }
    val baseActions = remember(back) { listOf(back, SideAction.forward("about", resources.getString(R.string.about_title), onClick = onAbout)) }
    val normal = noticeBar(chrome.notice, onDismissNotice, baseActions, chrome.noticeKind, LocalContext.current.resources)
    val undo = if (historyCleared) {
        restoreAction(
            "restoreHistory",
            UiText.of(R.string.action_restore_history),
            UiText.of(R.string.action_restore_history_description),
            LocalContext.current.resources
        ) {
            undoWindow.cancel()
            historyCleared = false
            onUndoClearHistory()
        }
    } else {
        null
    }
    // Refusing the offer ends its window; the clear it offered to take back stays.
    val dismissUndo = {
        undoWindow.cancel()
        historyCleared = false
    }
    PromptBack(live = historyCleared, onDismiss = dismissUndo)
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

        undo != null -> restoreBar(undo, LocalContext.current.resources, dismissUndo)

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
                    secondary = if (account.signedIn) {
                        serviceName.ifEmpty { resources.getString(R.string.settings_signed_in) }
                    } else {
                        resources.getString(R.string.settings_not_signed_in)
                    },
                    secondaryToEnd = true,
                    onClick = if (account.signedIn) {
                        { confirmation = SettingsConfirmation.SignOut }
                    } else {
                        null
                    }
                )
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
            row("history") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.settings_clear_history),
                    modifier,
                    secondary = recentCount.toString(),
                    secondaryToEnd = true,
                    onClick = {
                        historyCleared = onClearHistory()
                        if (historyCleared) undoWindow.start()
                    }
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
            if (onYouTubeSpike != null) {
                row("youtube") { modifier ->
                    SidetrackItem(
                        "YouTube Music",
                        modifier,
                        secondary = "Spike",
                        secondaryToEnd = true,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onYouTubeSpike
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

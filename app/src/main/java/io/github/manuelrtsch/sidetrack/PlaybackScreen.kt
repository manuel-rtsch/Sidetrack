package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade

/**
 * What playback sounds like and how it carries on: the audio quality streamed, then autoplay,
 * loudness normalization and gapless playback. They are preferences, not destinations, so they sit
 * on their own page rather than in the Settings list, which keeps one row per section. A service
 * that cannot answer a question does not get a dead row: the toggle is absent, exactly as it was
 * in the list.
 */
@Composable
fun PlaybackScreen(
    account: AccountUiState,
    chrome: ChromeUiState,
    capabilities: ServiceCapabilities = ServiceCapabilities.All,
    onBack: () -> Unit,
    onAudioQuality: () -> Unit,
    onAutoplay: () -> Unit,
    onNormalization: () -> Unit,
    onGapless: () -> Unit,
    onDismissNotice: () -> Unit,
    backLabel: String = ""
) {
    val resources = LocalContext.current.resources
    val label = backLabel.ifEmpty { resources.getString(R.string.settings_title) }
    val baseActions = remember(label, onBack) {
        listOf(SideAction.back("back", label, onBack))
    }
    val actions = noticeBar(chrome.notice, onDismissNotice, baseActions, chrome.noticeKind, LocalContext.current.resources)
    SidekitScaffold(
        title = resources.getString(R.string.settings_playback),
        actions = actions
    ) { padding ->
        val listState = rememberLazyListState()
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        SidekitList(padding, state = listState) {
            // listFade keys off the row's real index, and the capability-gated toggles shift every
            // index after them, so advance a counter as each row is registered.
            var rowIndex = 0
            fun LazyListScope.row(key: String, content: @Composable (Modifier) -> Unit) {
                val index = rowIndex++
                item(key = key) { content(Modifier.listFade(listState, index)) }
            }

            fun toggleRow(key: String, label: Int, checked: Boolean, isFirst: Boolean = false, onToggle: () -> Unit) {
                row(key) { modifier ->
                    SidetrackItem(
                        resources.getString(label),
                        if (isFirst) modifier.focusRequester(first) else modifier,
                        secondary = resources.getString(if (checked) R.string.toggle_on else R.string.toggle_off),
                        secondaryToEnd = true,
                        toggleable = checked,
                        onClick = onToggle
                    )
                }
            }

            // Quality leads the page: it is the one choice here that changes the stream itself,
            // not how a track ends, and it used to sit alone in the Settings list.
            if (capabilities.supportsQualitySelection) {
                row("quality") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.settings_audio_quality),
                        modifier.focusRequester(first),
                        secondary = account.audioQuality.label.asString(),
                        secondaryToEnd = true,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onAudioQuality
                    )
                }
            }
            toggleRow(
                "autoplay",
                R.string.settings_autoplay,
                account.autoplay,
                isFirst = !capabilities.supportsQualitySelection,
                onToggle = onAutoplay
            )
            if (capabilities.supportsNormalization) {
                toggleRow("normalization", R.string.settings_normalize_volume, account.normalization, onToggle = onNormalization)
            }
            if (capabilities.supportsGapless) {
                toggleRow("gapless", R.string.settings_gapless, account.gapless, onToggle = onGapless)
            }
        }
    }
}

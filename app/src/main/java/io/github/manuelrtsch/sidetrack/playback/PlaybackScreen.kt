package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.components.SidekitList
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.ServiceCapabilities
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.AccountUiState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.asString
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.section
import io.github.manuelrtsch.sidetrack.settings.SettingsPage
import io.github.manuelrtsch.sidetrack.settings.rememberScreenRows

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
    SettingsPage(
        R.string.settings_playback,
        chrome,
        onBack,
        onDismissNotice,
        backLabel = backLabel
    ) { padding ->
        val resources = LocalContext.current.resources
        val rows = rememberScreenRows()
        SidekitList(padding, state = rows.state) {
            fun toggleRow(
                key: String,
                label: Int,
                checked: Boolean,
                isFirst: Boolean = false,
                onToggle: () -> Unit
            ) {
                with(rows) {
                    row(key) { modifier ->
                        SidetrackItem(
                            resources.getString(label),
                            if (isFirst) modifier.focusRequester(rows.first) else modifier,
                            secondary = resources.getString(
                                if (checked) R.string.toggle_on else R.string.toggle_off
                            ),
                            secondaryToEnd = true,
                            toggleable = checked,
                            onClick = onToggle
                        )
                    }
                }
            }

            // Quality leads the page: it is the one choice here that changes the stream itself,
            // not how a track ends, and it used to sit alone in the Settings list.
            if (capabilities.supportsQualitySelection) {
                with(rows) {
                    row("quality") { modifier ->
                        SidetrackItem(
                            resources.getString(R.string.settings_audio_quality),
                            modifier.focusRequester(rows.first),
                            secondary = account.audioQuality.label.asString(),
                            secondaryToEnd = true,
                            showLinkArrow = true,
                            showLinkArrowWithSecondary = true,
                            onClick = onAudioQuality
                        )
                    }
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
                toggleRow(
                    "normalization",
                    R.string.settings_normalize_volume,
                    account.normalization,
                    onToggle = onNormalization
                )
            }
            if (capabilities.supportsGapless) {
                toggleRow(
                    "gapless",
                    R.string.settings_gapless,
                    account.gapless,
                    onToggle = onGapless
                )
            }
        }
    }
}

package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.sdk.theme.SharedPreferencesSidekitThemeStore
import hrln.interactive.sidekit.sdk.theme.caseColourChoices
import hrln.interactive.sidekit.sdk.theme.rememberSidekitThemeConfig

/**
 * Sidetrack's appearance, in both of the shapes it can take.
 *
 * With no compatible Sidekit host installed it is the whole screen: the case colour, the compact
 * layout and Sidetrack's own rows. With a host installed Sidekit owns the theme — it reads
 * `sidekit_settings` and a host-backed theme store ignores writes — so those rows disappear and
 * what remains is what no host can hold: the media-row density, the header fade and the Now
 * Playing backdrop.
 *
 * The two variants are one screen on purpose. They differ only in which rows exist, and the shell
 * they share (the scaffold, the back action, the list and its focus) is the part a second screen
 * would duplicate and then let drift. It is a duplicated screen, not a shared one, that made a
 * Sidetrack-only setting vanish behind the host in the first place: the row was bundled with rows
 * the host really does own.
 */
@Composable
fun SidetrackAppearanceScreen(
    hostBacked: Boolean,
    onBack: () -> Unit,
    backLabel: String? = null
) {
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val compactRows = rememberCompactRows()
    val headerFade = rememberHeaderFade()
    val backdrop = rememberNowPlayingBackdropSetting()
    val list = rememberLazyListState()
    // The store is Sidetrack's local copy either way; only a standalone install edits it, and only
    // a standalone install seeds it with the compact-layout default. A host-backed install must
    // not write that seed, or a later uninstall would look like a choice the user never made.
    val store = remember(context, hostBacked) {
        if (!hostBacked) SidetrackLocalSettings(context).applyStandaloneThemeDefaults()
        SharedPreferencesSidekitThemeStore(context, SidetrackLocalSettings.FILE)
    }
    // An idle reader when hosted: the rows that would show the theme are not composed, and this
    // keeps the write path (`store.writeCompact`) off the screen entirely in that case.
    val theme = rememberSidekitThemeConfig(store)

    SidekitScaffold(
        resources.getString(R.string.settings_appearance),
        actions = listOf(SideAction.back("back", backLabel ?: resources.getString(R.string.settings_title), onBack))
    ) { padding ->
        SidekitList(padding, state = list) {
            if (!hostBacked) {
                item {
                    SidetrackItem(
                        resources.getString(R.string.appearance_compact_layout),
                        secondary = resources.getString(if (theme.compact) R.string.toggle_on else R.string.toggle_off),
                        secondaryToEnd = true,
                        toggleable = theme.compact,
                        onClick = { store.writeCompact(!theme.compact) }
                    )
                }
            }
            item {
                SidetrackItem(
                    resources.getString(R.string.appearance_compact_rows),
                    secondary = resources.getString(if (compactRows) R.string.toggle_on else R.string.toggle_off),
                    secondaryToEnd = true,
                    toggleable = compactRows,
                    onClick = { SidetrackLocalSettings(context).compactRows = !compactRows }
                )
            }
            item {
                SidetrackItem(
                    resources.getString(R.string.appearance_header_fade),
                    secondary = resources.getString(if (headerFade) R.string.toggle_on else R.string.toggle_off),
                    secondaryToEnd = true,
                    toggleable = headerFade,
                    onClick = { SidetrackLocalSettings(context).headerFade = !headerFade }
                )
            }
            item {
                SidetrackItem(
                    // Short on purpose: the Sidephone's row has room for a label and its On/Off,
                    // and "Now Playing backdrop" pushed the value off the edge.
                    resources.getString(R.string.appearance_backdrop),
                    secondary = resources.getString(if (backdrop.enabled) R.string.toggle_on else R.string.toggle_off),
                    secondaryToEnd = true,
                    toggleable = backdrop.enabled,
                    onClick = backdrop::toggle
                )
            }
            if (!hostBacked) {
                caseColourChoices(theme.caseColour) { store.writeCaseColour(it) }
            }
        }
    }
}

/** Reads the saved header-fade choice and observes later changes. */
@Composable
internal fun rememberHeaderFade(): Boolean {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { SidetrackLocalSettings(context) }
    var enabled by remember(settings) { mutableStateOf(settings.headerFade) }
    DisposableEffect(settings) {
        val stop = settings.observeHeaderFade { enabled = settings.headerFade }
        onDispose(stop)
    }
    return enabled
}

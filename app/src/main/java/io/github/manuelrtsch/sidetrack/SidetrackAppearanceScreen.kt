package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.theme.CaseColour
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
 *
 * The case colour is a page of its own, reached from the first row, which names the active theme as
 * its value. A 3×3 swatch grid is a chooser, and a chooser belongs on its own page: in the list it
 * pushed every setting below it off the first screen.
 */
@Composable
fun SidetrackAppearanceScreen(
    hostBacked: Boolean,
    onBack: () -> Unit,
    backLabel: String? = null,
    onTheme: (() -> Unit)? = null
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
    val store = remember(context, hostBacked) { themeStore(context, hostBacked) }
    // An idle reader when hosted: the rows that would show the theme are not composed, and this
    // keeps the write path (`store.writeCompact`) off the screen entirely in that case.
    val theme = rememberSidekitThemeConfig(store)

    SidekitScaffold(
        resources.getString(R.string.settings_appearance),
        actions = listOf(SideAction.back("back", backLabel ?: resources.getString(R.string.settings_title), onBack))
    ) { padding ->
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        // The page's first row takes focus on entry, as on every settings page: which row that is
        // depends on the theme rows a host removes.
        val firstKey = when {
            !hostBacked && onTheme != null -> "theme"
            !hostBacked -> "compact"
            else -> "compactRows"
        }
        var row = 0
        fun LazyListScope.appearanceRow(key: String, content: @Composable (Modifier) -> Unit) {
            val index = row++
            item(key = key) {
                content(Modifier.listFade(list, index).then(if (key == firstKey) Modifier.focusRequester(first) else Modifier))
            }
        }
        SidekitList(padding, state = list) {
            if (!hostBacked && onTheme != null) {
                appearanceRow("theme") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.appearance_theme),
                        modifier,
                        secondary = themeCaseColourLabel(theme.caseColour, context),
                        secondaryToEnd = true,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onTheme
                    )
                }
            }
            if (!hostBacked) {
                appearanceRow("compact") { modifier ->
                    SidetrackItem(
                        resources.getString(R.string.appearance_compact_layout),
                        modifier,
                        secondary = resources.getString(if (theme.compact) R.string.toggle_on else R.string.toggle_off),
                        secondaryToEnd = true,
                        toggleable = theme.compact,
                        onClick = { store.writeCompact(!theme.compact) }
                    )
                }
            }
            appearanceRow("compactRows") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.appearance_compact_rows),
                    modifier,
                    secondary = resources.getString(if (compactRows) R.string.toggle_on else R.string.toggle_off),
                    secondaryToEnd = true,
                    toggleable = compactRows,
                    onClick = { SidetrackLocalSettings(context).compactRows = !compactRows }
                )
            }
            appearanceRow("headerFade") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.appearance_header_fade),
                    modifier,
                    secondary = resources.getString(if (headerFade) R.string.toggle_on else R.string.toggle_off),
                    secondaryToEnd = true,
                    toggleable = headerFade,
                    onClick = { SidetrackLocalSettings(context).headerFade = !headerFade }
                )
            }
            appearanceRow("nowPlaying") { modifier ->
                // A choice of two layouts, not an on/off: the row says which one the page uses.
                SidetrackItem(
                    resources.getString(R.string.appearance_now_playing),
                    modifier,
                    secondary = resources.getString(
                        if (backdrop.enabled) R.string.appearance_now_playing_backdrop else R.string.appearance_now_playing_classic
                    ),
                    secondaryToEnd = true,
                    toggleable = backdrop.enabled,
                    onClick = backdrop::toggle
                )
            }
        }
    }
}

/**
 * The case colour, on its own page: the 3×3 swatch grid, its intro and the line naming the active
 * colour. Back returns to Appearance, which shows the same colour as its first row's value.
 */
@Composable
fun SidetrackThemeScreen(
    hostBacked: Boolean,
    onBack: () -> Unit,
    backLabel: String? = null
) {
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val list = rememberLazyListState()
    val store = remember(context, hostBacked) { themeStore(context, hostBacked) }
    val theme = rememberSidekitThemeConfig(store)

    SidekitScaffold(
        resources.getString(R.string.appearance_theme),
        actions = listOf(SideAction.back("back", backLabel ?: resources.getString(R.string.settings_appearance), onBack))
    ) { padding ->
        SidekitList(padding, state = list) {
            caseColourChoices(theme.caseColour) { store.writeCaseColour(it) }
        }
    }
}

/** Sidetrack's theme store: writable standalone, read-only when a host owns the theme. */
private fun themeStore(context: android.content.Context, hostBacked: Boolean) = if (hostBacked) {
    SharedPreferencesSidekitThemeStore(context, SidetrackLocalSettings.FILE)
} else {
    SidetrackLocalSettings(context).applyStandaloneThemeDefaults()
    SharedPreferencesSidekitThemeStore(context, SidetrackLocalSettings.FILE)
}

/** The active case colour's name, or Original for Sidekit's own blue. */
internal fun themeCaseColourLabel(colour: CaseColour?, context: android.content.Context): String = colour?.label(context) ?: context.getString(R.string.appearance_theme_original)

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

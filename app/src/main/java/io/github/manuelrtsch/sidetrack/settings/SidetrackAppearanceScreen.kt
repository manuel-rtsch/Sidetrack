package io.github.manuelrtsch.sidetrack.settings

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
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.label
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.saved
import io.github.manuelrtsch.sidetrack.core.writes
import io.github.manuelrtsch.sidetrack.playback.rememberNowPlayingBackdropSetting

/**
 * Sidetrack's appearance, in both of the shapes it can take.
 *
 * With no compatible Sidekit host installed it is the whole screen: the case colour, the layout and
 * Sidetrack's own rows. With a host installed Sidekit owns the theme — it reads `sidekit_settings`
 * and a host-backed theme store ignores writes — so the theme row disappears and what remains is
 * what no host can hold: the layout page (row height and bar height), the header fade, and the
 * Now Playing choice.
 *
 * The two variants are one screen on purpose. They differ only in which rows exist, and the shell
 * they share (the scaffold, the back action, the list and its focus) is the part a second screen
 * would duplicate and then let drift. It is a duplicated screen, not a shared one, that made a
 * Sidetrack-only setting vanish behind the host in the first place: the row was bundled with rows
 * the host really does own.
 *
 * Two pairs of choices are pages of their own, reached from a row that names what it holds. The
 * case colour is a 3×3 swatch grid, which is a chooser and pushed every setting below it off the
 * first screen; the layout page names its two subjects instead of calling both "compact".
 */
@Composable
fun SidetrackAppearanceScreen(
    hostBacked: Boolean,
    onBack: () -> Unit,
    backLabel: String? = null,
    onTheme: (() -> Unit)? = null,
    onLayout: (() -> Unit)? = null
) {
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val headerFade = rememberHeaderFade()
    val backdrop = rememberNowPlayingBackdropSetting()
    val list = rememberLazyListState()
    // The store is Sidetrack's local copy either way; only a standalone install edits it.
    val store = remember(context) { themeStore(context) }
    // An idle reader when hosted: the theme row is not composed, so nothing offers a write.
    val theme = rememberSidekitThemeConfig(store)

    SidekitScaffold(
        resources.getString(R.string.settings_appearance),
        actions = listOf(
            SideAction.back(
                "back",
                backLabel ?: resources.getString(R.string.settings_title),
                onBack
            )
        )
    ) { padding ->
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        // The page's first row takes focus on entry, as on every settings page: which row that is
        // depends on the theme row a host removes.
        // The layout row is last, so the first row is the theme on a standalone install and the
        // header fade everywhere else.
        val firstKey = if (!hostBacked && onTheme != null) "theme" else "headerFade"
        var row = 0
        fun LazyListScope.appearanceRow(key: String, content: @Composable (Modifier) -> Unit) {
            val index = row++
            item(key = key) {
                content(
                    Modifier.listFade(list, index).then(
                        if (key ==
                            firstKey
                        ) {
                            Modifier.focusRequester(first)
                        } else {
                            Modifier
                        }
                    )
                )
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
            appearanceRow("headerFade") { modifier ->
                SidetrackItem(
                    resources.getString(R.string.appearance_header_fade),
                    modifier,
                    secondary = resources.getString(
                        if (headerFade) R.string.toggle_on else R.string.toggle_off
                    ),
                    secondaryToEnd = true,
                    toggleable = headerFade,
                    onClick = { SidetrackLocalSettings(context).headerFade = !headerFade }
                )
            }
            appearanceRow("nowPlaying") { modifier ->
                // A choice of two layouts, not an on/off: the row says which one the page uses.
                // It lives here, below the header fade, rather than on the layout page: it decides
                // how much of the Now Playing screen the cover spends, not how dense a list is.
                SidetrackItem(
                    resources.getString(R.string.now_playing),
                    modifier,
                    secondary = resources.getString(
                        if (backdrop.enabled) {
                            R.string.appearance_now_playing_backdrop
                        } else {
                            R.string.appearance_now_playing_classic
                        }
                    ),
                    secondaryToEnd = true,
                    toggleable = backdrop.enabled,
                    onClick = backdrop::toggle
                )
            }
            if (onLayout != null) {
                appearanceRow("layout") { modifier ->
                    // Row height and bar height share one page, and the row that opens it does
                    // not try to summarise them: a value here would be two words that read as one
                    // setting. It comes last: the page opens with the toggles, and the one page
                    // link is where the eye reaches for it last.
                    SidetrackItem(
                        resources.getString(R.string.layout),
                        modifier,
                        showLinkArrow = true,
                        showLinkArrowWithSecondary = true,
                        onClick = onLayout
                    )
                }
            }
        }
    }
}

/**
 * The case colour, on its own page: the 3×3 swatch grid, its intro and the line naming the active
 * colour. Back returns to Appearance, which shows the same colour as its first row's value.
 */
@Composable
fun SidetrackThemeScreen(onBack: () -> Unit, backLabel: String? = null) {
    val context = LocalContext.current.applicationContext
    val resources = context.resources
    val list = rememberLazyListState()
    val store = remember(context) { themeStore(context) }
    val theme = rememberSidekitThemeConfig(store)

    SidekitScaffold(
        resources.getString(R.string.appearance_theme),
        actions = listOf(
            SideAction.back(
                "back",
                backLabel ?: resources.getString(R.string.settings_appearance),
                onBack
            )
        )
    ) { padding ->
        SidekitList(padding, state = list) {
            caseColourChoices(theme.caseColour) { store.writeCaseColour(it) }
        }
    }
}

/**
 * Sidetrack's local theme store. The case colour is the only theme choice left, and a host owns it:
 * the row that would edit it is not composed on a host-backed install, so the read side is all
 * that runs there.
 */
internal fun themeStore(context: android.content.Context) =
    SharedPreferencesSidekitThemeStore(context, SidetrackLocalSettings.FILE)

/** The active case colour's name, or Original for Sidekit's own blue. */
internal fun themeCaseColourLabel(colour: CaseColour?, context: android.content.Context): String =
    colour?.label(context) ?: context.getString(R.string.appearance_theme_original)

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

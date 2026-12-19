package io.github.manuelrtsch.sidetrack.keypad

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.components.listFade
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.core.keypadGuideAction
import io.github.manuelrtsch.sidetrack.ignoreFailure

/**
 * The four keypad layouts Sidekit understands, as a one-list picker: choosing a row applies it and
 * leaves the page open so the check mark moves where the press landed.
 *
 * The guide is the bar's second button: a listener who has just chosen a layout is one press from
 * what its keys do, and the picker itself has no guide of its own to read.
 */
@Composable
internal fun SidetrackKeypadModuleScreen(
    module: KeypadModule,
    onBack: () -> Unit,
    onSelect: (KeypadModule) -> Unit,
    backLabel: String? = null,
    onGuide: (() -> Unit)? = null
) {
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val back = stringResource(R.string.action_back)
    val actions = remember(backLabel, resources, onBack, onGuide) {
        buildList {
            add(SideAction.back("back", backLabel ?: back, onBack))
            if (onGuide != null) add(keypadGuideAction(resources, onGuide))
        }
    }
    SidekitScaffold(
        title = stringResource(R.string.keyboard_layout_title),
        actions = actions
    ) { padding ->
        val listState = rememberLazyListState()
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { ignoreFailure { first.requestFocus() } }
        SidekitList(padding, modifier = Modifier.selectableGroup(), state = listState) {
            KeypadModule.entries.forEachIndexed { index, option ->
                val selected = option == module
                item(key = option.name) {
                    SidetrackItem(
                        keypadModuleLabel(option, resources),
                        Modifier.listFade(listState, index).then(
                            if (index == 0) Modifier.focusRequester(first) else Modifier
                        ),
                        icon = if (selected) SidekitIcon.Check else null,
                        containerColor = if (selected) SidekitTheme.colors.successA1 else null,
                        selected = selected,
                        selectionRole = Role.RadioButton,
                        onClick = { onSelect(option) }
                    )
                }
            }
        }
    }
}

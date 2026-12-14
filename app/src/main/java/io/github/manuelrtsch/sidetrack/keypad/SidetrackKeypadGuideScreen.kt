package io.github.manuelrtsch.sidetrack.keypad

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.input.LocalKeypad
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.input.SharedPreferencesKeypadPreferences
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings

/**
 * The key reference as a page of its own: the Keyboard settings row links here, and the layout
 * picker's guide action lands here directly instead of on a Keyboard page whose guide still needed
 * opening. The setup step renders the same items with its own progress badge and intro, so the
 * reference itself is written once (see [keypadGuideItems]).
 */
@Composable
fun SidetrackKeypadGuideScreen(onBack: () -> Unit, backLabel: String? = null) {
    val context = LocalContext.current.applicationContext
    val keypad = LocalKeypad.current
    val keypadPrefs = remember(context) {
        SharedPreferencesKeypadPreferences(context, SidetrackLocalSettings.KEYPAD_FILE)
    }
    // The same module the Keyboard page names in its Layout row, so the guide answers for the
    // keypad actually attached rather than the one last printed on it.
    val custom = keypad?.mapper?.customModule
    val module = keypad?.module ?: keypadPrefs.module() ?: KeypadModule.T9
    val resources = LocalContext.current.resources
    val list = rememberLazyListState()
    // Read in the page's composition: the guide items are added from the list scope, not a composable.
    val noteStyle = SidekitTheme.typography.small
    SidekitScaffold(
        resources.getString(R.string.onboarding_keypad_guide),
        actions = listOf(
            SideAction.back(
                "back",
                backLabel ?: resources.getString(R.string.settings_title),
                onBack
            )
        )
    ) { padding ->
        SidekitList(padding, state = list) {
            keypadGuideItems(module, custom != null, noteStyle)
        }
    }
}

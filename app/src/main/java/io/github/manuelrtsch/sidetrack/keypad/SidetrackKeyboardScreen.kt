package io.github.manuelrtsch.sidetrack.keypad

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.components.SidekitList
import hrln.interactive.sidekit.design.components.SidekitScaffold
import hrln.interactive.sidekit.design.input.KeypadControl
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.input.LocalKeypad
import hrln.interactive.sidekit.design.input.T9Mode
import hrln.interactive.sidekit.sdk.input.SharedPreferencesKeypadPreferences
import hrln.interactive.sidekit.sdk.input.applyInputMode
import hrln.interactive.sidekit.sdk.settings.KeyCaptureScreen
import hrln.interactive.sidekit.sdk.settings.KeyTesterScreen
import hrln.interactive.sidekit.sdk.settings.KeypadMappingScreen
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.app.SidetrackItem
import io.github.manuelrtsch.sidetrack.app.keypadBack
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.ignoreFailure
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings

private enum class KeyboardPage { Main, Mapping, Capture, Tester }

/** Sidetrack's keypad choice, input mode, mapping and guide, separate from theme settings. */
@Composable
fun SidetrackKeyboardScreen(
    onBack: () -> Unit,
    backLabel: String? = null,
    keypadAccessAvailable: Boolean = true,
    onOpenModulePicker: (() -> Unit)? = null,
    onOpenGuide: (() -> Unit)? = null
) {
    val context = LocalContext.current.applicationContext
    val local = remember(context) { SidetrackLocalSettings(context) }
    val keypadPrefs = remember(context) {
        SharedPreferencesKeypadPreferences(context, SidetrackLocalSettings.KEYPAD_FILE)
    }
    val keypad = LocalKeypad.current
    var page by remember { mutableStateOf(KeyboardPage.Main) }
    var capture by remember { mutableStateOf<Pair<KeypadModule, KeypadControl>?>(null) }
    var inputMode by remember { mutableStateOf(local.inputMode) }
    var accessRevision by remember { mutableIntStateOf(0) }
    val keypadBackEnabled = remember(accessRevision) { SidetrackKeypadAccess.isEnabled(context) }
    val accessSettings =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            accessRevision++
        }
    LifecycleResumeEffect(Unit) {
        accessRevision++
        onPauseOrDispose {}
    }

    when (page) {
        KeyboardPage.Main -> KeyboardSettings(
            module = keypad?.module ?: keypadPrefs.module() ?: KeypadModule.T9,
            custom = keypad?.mapper?.customModule,
            inputMode = inputMode,
            onBack = onBack,
            backLabel = backLabel,
            keypadAccessAvailable = keypadAccessAvailable,
            keypadBackEnabled = keypadBackEnabled,
            onEnableKeypadBack = {
                ignoreFailure { accessSettings.launch(SidetrackKeypadAccess.settingsIntent()) }
            },
            onOpenModulePicker = onOpenModulePicker,
            onOpenGuide = onOpenGuide,
            onInputMode = { next ->
                local.inputMode = next
                inputMode = next
                keypad?.applyInputMode(next)
            },
            onMapping = { page = KeyboardPage.Mapping }
        )

        KeyboardPage.Mapping -> KeypadMappingScreen(
            back = { page = KeyboardPage.Main },
            learn = { module, control ->
                capture = module to control
                page = KeyboardPage.Capture
            },
            tester = { page = KeyboardPage.Tester }
        )

        KeyboardPage.Capture -> {
            val (module, control) = capture ?: return
            KeyCaptureScreen(module, control, done = { page = KeyboardPage.Mapping })
        }

        KeyboardPage.Tester -> KeyTesterScreen(back = { page = KeyboardPage.Mapping })
    }
}

@Composable
private fun KeyboardSettings(
    module: KeypadModule,
    custom: KeypadModule?,
    inputMode: T9Mode,
    onBack: () -> Unit,
    backLabel: String?,
    keypadAccessAvailable: Boolean,
    keypadBackEnabled: Boolean,
    onEnableKeypadBack: () -> Unit,
    onOpenModulePicker: (() -> Unit)?,
    onOpenGuide: (() -> Unit)?,
    onInputMode: (T9Mode) -> Unit,
    onMapping: () -> Unit
) {
    val list = rememberLazyListState()
    val resources = LocalContext.current.resources
    SidekitScaffold(
        resources.getString(R.string.keyboard_title),
        actions = listOf(
            SideAction.back(
                "back",
                backLabel ?: resources.getString(R.string.settings_title),
                onBack
            )
        )
    ) { padding ->
        SidekitList(padding, state = list) {
            if (keypadAccessAvailable) {
                item(key = "keypadBack") {
                    SidetrackItem(
                        resources.getString(R.string.keypad_back_key),
                        secondary = if (keypadBackEnabled) {
                            resources.getString(
                                R.string.toggle_on
                            )
                        } else {
                            resources.getString(R.string.keypad_back_off_enable)
                        },
                        secondaryToEnd = true,
                        onClick = onEnableKeypadBack
                    )
                }
            }
            item(key = "keypad") {
                SidetrackItem(
                    resources.getString(R.string.layout),
                    secondary =
                        custom?.let {
                            "${keypadModuleLabel(
                                it,
                                resources
                            )}${resources.getString(R.string.keypad_custom_suffix)}"
                        }
                            ?: keypadModuleLabel(module, resources),
                    secondaryToEnd = true,
                    showLinkArrow = true,
                    showLinkArrowWithSecondary = true,
                    onClick = onOpenModulePicker ?: {}
                )
            }
            item(key = "inputMode") {
                SidetrackItem(
                    resources.getString(R.string.keyboard_input_mode),
                    secondary = resources.getString(
                        if (inputMode ==
                            T9Mode.Numeric
                        ) {
                            R.string.keyboard_numbers
                        } else {
                            R.string.keyboard_letters
                        }
                    ),
                    secondaryToEnd = true,
                    onClick = {
                        onInputMode(
                            T9Mode.entries[
                                (inputMode.ordinal + 1) %
                                    T9Mode.entries.size
                            ]
                        )
                    }
                )
            }
            item(key = "mapping") {
                SidetrackItem(
                    resources.getString(R.string.keyboard_key_mapping),
                    secondary = resources.getString(R.string.keyboard_customize),
                    secondaryToEnd = true,
                    onClick = onMapping
                )
            }
            // The guide is a page of its own, shared with the layout picker's guide action, so
            // this row only has one thing to do: open it.
            item(key = "guideRow") {
                SidetrackItem(
                    resources.getString(R.string.onboarding_keypad_guide),
                    showLinkArrow = true,
                    showLinkArrowWithSecondary = true,
                    onClick = onOpenGuide ?: {}
                )
            }
        }
    }
}

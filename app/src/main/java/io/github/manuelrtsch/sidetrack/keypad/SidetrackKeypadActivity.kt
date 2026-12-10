package io.github.manuelrtsch.sidetrack.keypad

import android.view.KeyEvent
import hrln.interactive.sidekit.sdk.app.SidekitActivity
import io.github.manuelrtsch.sidetrack.app.SidetrackActivity
import io.github.manuelrtsch.sidetrack.core.chrome

/**
 * The shell between [SidekitActivity] and [SidetrackActivity] for keys Sidekit does not model.
 *
 * Sidetrack runs on the Sidephone modules Sidekit knows and on phones whose keypad it does not: the
 * Cat S22 Flip adds Delete and a mic-mute key beside its D-pad. Its keys never enter Sidekit's
 * module tables, so [SidetrackExtraKeys] translates them before detection and gives them
 * Sidetrack's actions. Keeping that wiring here leaves [SidetrackActivity]'s navigation, graph and
 * links untouched.
 */
abstract class SidetrackKeypadActivity : SidekitActivity() {
    private val extraKeys by lazy {
        SidetrackExtraKeys(
            onPlayingNow = ::onSidekitPlayingNow,
            onSearch = ::onSidekitSearch,
            focusActionBar = { chrome.focusActionBar() },
            openOptions = { chrome.openOptionsOrFocusBar() },
            textFocused = { keypad.textFocused },
            holdMs = keypad.longPressMs
        )
    }

    /** Offered every raw key, before Sidekit reads it as a module's key. */
    override fun onSidekitKey(event: KeyEvent): Boolean = extraKeys.handle(event)

    /** A hold never survives the pause, so a dialog that takes focus cannot leave one armed. */
    override fun onSidekitPause() {
        extraKeys.reset()
    }
}

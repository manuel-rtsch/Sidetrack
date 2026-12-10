package io.github.manuelrtsch.sidetrack.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.manuelrtsch.sidetrack.core.saved

/**
 * Reads the saved *Action bar height* choice and observes later changes to it.
 *
 * The height itself is decided by Sidekit's canvas, so this value reaches it through the
 * activity's `adaptiveActionBar` override rather than a composition local: the canvas is composed
 * above the app's screens and cannot see what they provide.
 */
@Composable
internal fun rememberAdaptiveActionBar(): Boolean {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { SidetrackLocalSettings(context) }
    var adaptive by remember(settings) { mutableStateOf(settings.adaptiveActionBar) }
    DisposableEffect(settings) {
        val stop = settings.observeAdaptiveActionBar { adaptive = settings.adaptiveActionBar }
        onDispose(stop)
    }
    return adaptive
}

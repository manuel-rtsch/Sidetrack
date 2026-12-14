package io.github.manuelrtsch.sidetrack

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.CaseColour
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.playback.SleepTimerState
import io.github.manuelrtsch.sidetrack.settings.SidetrackLocalSettings
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/**
 * Store-catalog screenshots: the same screens as [SidetrackScreenshotTest], but rendered the way
 * the app looks on the Sidephone's keypad with the Lavender case colour.
 *
 * The keypad part is Android's touch mode. Sidekit's header only offers the touch-only Options
 * button (the three dots) while the window is in touch mode, so the shots are taken with the
 * window pushed out of it — the state a keypad press produces on the device.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val state = screenshotState()

    private fun shoot(name: String, content: @Composable () -> Unit) {
        compose.activity.leaveTouchMode()
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                SidekitTheme(
                    colors = CaseColour.Lavender.palette(),
                    spacing = SidekitSpacing.Compact
                ) {
                    SidekitCanvas { content() }
                }
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/store/$name.png")
    }

    @Test fun home() = shoot("sidetrack_home") {
        HomeShot(state, SleepTimerState.Off)
    }

    @Test fun library() = shoot("sidetrack_library") {
        LibraryShot(state)
    }

    @Test fun nowPlayingBackdrop() {
        val settings = SidetrackLocalSettings(RuntimeEnvironment.getApplication())
        settings.nowPlayingBackdrop = true
        try {
            shoot("sidetrack_now_playing_backdrop") { NowPlayingUnderTest(state) }
        } finally {
            settings.nowPlayingBackdrop = false
        }
    }
}

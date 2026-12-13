package io.github.manuelrtsch.sidetrack

import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.input.KeypadModule
import io.github.manuelrtsch.sidetrack.data.KnownServices
import io.github.manuelrtsch.sidetrack.data.NavidromeDemo
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The screens around the catalog: settings, the account, sign-in and the keypad onboarding. The
 * browsing and playback screens live in [SidetrackScreenshotTest].
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SidetrackSetupScreenshotTest : SidetrackScreenshots() {
    @Test fun settings() = shoot("sidetrack_settings") {
        SettingsScreen(
            state.account,
            state.chrome,
            serviceName = "Spotify",
            onBack = {},
            onPlayback = {},
            onClearCache = {},
            onAccount = {},
            onDismissNotice = {},
            onAppearance = {},
            onAbout = {}
        )
    }

    @Test fun audioQuality() = shoot("sidetrack_audio_quality") {
        AudioQualityScreen(
            state.account,
            state.chrome,
            onBack = {},
            onSelect = {},
            onDismissNotice = {}
        )
    }

    @Test fun account() = shoot("sidetrack_account") {
        AccountScreen(
            state.account.copy(signedIn = true),
            state.chrome,
            serviceName = "Spotify",
            onBack = {},
            onSignOut = {},
            onDismissNotice = {}
        )
    }

    @Test fun playback() = shoot("sidetrack_playback") {
        PlaybackScreen(
            state.account,
            state.chrome,
            onBack = {},
            onAudioQuality = {},
            onAutoplay = {},
            onNormalization = {},
            onGapless = {},
            onDismissNotice = {}
        )
    }

    @Test fun loading() = shoot("sidetrack_loading") {
        LoadingScreen(title = "Loading artist")
    }

    @Test fun statusEmpty() = shoot("sidetrack_status_empty") {
        StatusScreen("Nothing here", hint = "A hint line")
    }

    @Test fun onboarding() = shoot("sidetrack_welcome") {
        SidetrackOnboardingContent(
            module = KeypadModule.T9,
            showKeypadBack = true,
            keypadBackEnabled = false,
            onOpenKeyboard = {},
            onAbout = {},
            onDone = {},
            onStepForward = {},
            onSkip = {}
        )
    }

    @Test fun keypadModule() = shoot("sidetrack_keypad_module") {
        SidetrackKeypadModuleScreen(
            module = KeypadModule.T9,
            onBack = {},
            onSelect = {}
        )
    }

    @Test fun keypadGuide() = shoot("sidetrack_keypad_guide") {
        SidetrackOnboardingContent(
            module = KeypadModule.T9,
            step = 1,
            onAbout = {},
            onDone = {},
            onStepBack = {},
            onStepForward = {}
        )
    }

    @Test fun makeItYours() = shoot("sidetrack_make_it_yours") {
        SidetrackOnboardingContent(
            module = KeypadModule.T9,
            step = 2,
            canSetQuality = true,
            onAppearance = {},
            onAbout = {},
            onDone = {},
            onStepBack = {},
            onSkip = {}
        )
    }

    @Test fun keyboard() = shoot("sidetrack_keyboard") {
        SidetrackKeyboardScreen(onBack = {}, onOpenGuide = {})
    }

    @Test fun keypadGuidePage() = shoot("sidetrack_keypad_guide_page") {
        SidetrackKeypadGuideScreen(onBack = {})
    }

    @Test fun signIn() = shoot("sidetrack_sign_in") {
        SignInScreen(
            SidetrackUiState(signedIn = false).chrome,
            onBack = {},
            onSignIn = {},
            onDismissNotice = {}
        )
    }

    @Test fun servicePicker() = shoot("sidetrack_service_picker") {
        ServicePickerScreen(
            services = KnownServices,
            onSelect = { true },
            onAbout = {}
        )
    }

    @Test fun signInPending() = shoot("sidetrack_sign_in_pending") {
        SignInScreen(
            SidetrackUiState(signedIn = false).chrome,
            onBack = {},
            onSignIn = {},
            onDismissNotice = {},
            serviceName = "Spotify",
            pending = true
        )
    }

    @Test fun navidromeSignIn() = shoot("sidetrack_sign_in_navidrome") {
        SignInScreen(
            SidetrackUiState(signedIn = false).chrome,
            onBack = {},
            onSignIn = {},
            onDismissNotice = {},
            serviceName = "Navidrome",
            passwordAuth = true,
            defaults = PasswordSignInDefaults(
                NavidromeDemo.SERVER_URL,
                NavidromeDemo.USERNAME,
                NavidromeDemo.PASSWORD
            )
        )
    }
}

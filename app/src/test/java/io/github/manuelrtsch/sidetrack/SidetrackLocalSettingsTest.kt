package io.github.manuelrtsch.sidetrack

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import hrln.interactive.sidekit.sdk.theme.SharedPreferencesSidekitThemeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SidetrackLocalSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences(SidetrackLocalSettings.FILE, Context.MODE_PRIVATE)
    private val themeStore get() = SharedPreferencesSidekitThemeStore(context, SidetrackLocalSettings.FILE)

    @Before fun clearSettings() {
        prefs.edit().clear().commit()
    }

    @Test fun `a fresh standalone install uses the compact layout`() {
        SidetrackLocalSettings(context).applyStandaloneThemeDefaults()

        assertTrue(themeStore.read().compact)
    }

    @Test fun `an explicit choice is not overwritten`() {
        prefs.edit().putBoolean("compact_layout", false).commit()

        SidetrackLocalSettings(context).applyStandaloneThemeDefaults()

        assertFalse(themeStore.read().compact)
    }

    @Test fun `compact rows are off until chosen`() {
        assertFalse(SidetrackLocalSettings(context).compactRows)
    }

    @Test fun `the compact rows choice is remembered across instances`() {
        SidetrackLocalSettings(context).compactRows = true

        assertTrue(SidetrackLocalSettings(context).compactRows)
    }

    @Test fun `search history keeps its order across instances`() {
        SidetrackLocalSettings(context).searchHistory = listOf("night", "aurora", "midnight")

        assertEquals(
            listOf("night", "aurora", "midnight"),
            SidetrackLocalSettings(context).searchHistory
        )
    }

    @Test fun `an empty search history is not a row of blanks`() {
        SidetrackLocalSettings(context).searchHistory = emptyList()

        assertTrue(SidetrackLocalSettings(context).searchHistory.isEmpty())
    }

    @Test fun `the last server is remembered per service`() {
        val settings = SidetrackLocalSettings(context)
        settings.rememberServerUrl(ServiceId.Jellyfin, "  https://jellyfin.example.org  ")
        settings.rememberServerUrl(ServiceId.Navidrome, "http://navidrome:4533")

        assertEquals("https://jellyfin.example.org", settings.lastServerUrl(ServiceId.Jellyfin))
        assertEquals("http://navidrome:4533", settings.lastServerUrl(ServiceId.Navidrome))
    }

    @Test fun `a service never signed into has no last server`() {
        assertNull(SidetrackLocalSettings(context).lastServerUrl(ServiceId.Plex))
    }

    @Test fun `a blank server is not remembered`() {
        val settings = SidetrackLocalSettings(context)
        settings.rememberServerUrl(ServiceId.Jellyfin, "   ")

        assertNull(settings.lastServerUrl(ServiceId.Jellyfin))
    }

    @Test fun `an existing install has not seen the welcome yet`() {
        assertFalse(SidetrackLocalSettings(context).hasSeenOnboarding())
    }

    @Test fun `finishing the setup is remembered across instances`() {
        SidetrackLocalSettings(context).markOnboardingSeen()

        assertTrue(SidetrackLocalSettings(context).hasSeenOnboarding())
    }

    @Test fun `the setup step is remembered and cleared on completion`() {
        SidetrackLocalSettings(context).onboardingStep = 1

        assertEquals(1, SidetrackLocalSettings(context).onboardingStep)

        SidetrackLocalSettings(context).markOnboardingSeen()

        assertEquals(0, SidetrackLocalSettings(context).onboardingStep)
    }

    @Test fun `a fresh install needs the welcome once`() {
        assertTrue(SidetrackLocalSettings(context).needsOnboarding())

        SidetrackLocalSettings(context).markOnboardingSeen()

        assertFalse(SidetrackLocalSettings(context).needsOnboarding())
    }

    @Test fun `an install that already saw the welcome never asks again`() {
        prefs.edit().putBoolean("onboarding_seen", true).commit()

        assertFalse(SidetrackLocalSettings(context).needsOnboarding())
        assertFalse(SidetrackLocalSettings(context).needsOnboarding())
    }

    @Test fun `the keypad accessibility service is detected by package and class suffix`() {
        val component = context.packageName + "/hrln.interactive.sidekit.sdk.system.KeypadAccessibilityService"
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "other.app/.OtherService:$component"
        )

        assertTrue(SidetrackKeypadAccess.isEnabled(context))
    }
}

package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.core.AccountUiState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.chrome
import io.github.manuelrtsch.sidetrack.settings.SettingsScreen
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsTutorialTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theTutorialRowReopensTheWelcomePage() {
        var opened = false
        compose.setContent {
            SidekitPreviewFrame {
                SettingsScreen(
                    account = AccountUiState(signedIn = true),
                    chrome = ChromeUiState(),
                    onBack = {},
                    onPlayback = {},
                    onClearCache = {},
                    onAccount = {},
                    onDismissNotice = {},
                    onAppearance = {},
                    onTutorial = { opened = true }
                )
            }
        }

        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Tutorial"))
        compose.onNodeWithText("Tutorial").performClick()
        compose.runOnIdle { assertTrue(opened) }
    }
}

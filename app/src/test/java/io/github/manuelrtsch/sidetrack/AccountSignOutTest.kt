package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.canvas.SidekitCanvas
import hrln.interactive.sidekit.design.theme.SidekitSpacing
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.account.AccountScreen
import io.github.manuelrtsch.sidetrack.core.AccountUiState
import io.github.manuelrtsch.sidetrack.core.ChromeUiState
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.writes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Signing out cannot be undone by anyone, so it is the account page's full-width destructive row
 * and asks before it writes: the question is the bar, and the close square is the "no".
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountSignOutTest {
    @get:Rule val compose = createComposeRule()

    private var signedOut = 0

    private fun show(account: AccountUiState = AccountUiState(signedIn = true)) {
        compose.setContent {
            SidekitTheme(spacing = SidekitSpacing.Compact) {
                SidekitCanvas {
                    AccountScreen(
                        account,
                        ChromeUiState(),
                        serviceName = "Spotify",
                        onBack = {},
                        onSignOut = { signedOut += 1 },
                        onDismissNotice = {}
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun pressSignOut() {
        compose.onNodeWithText("Sign out").performClick()
        compose.waitForIdle()
    }

    @Test
    fun theRowAsksBeforeItSignsOut() {
        show()
        pressSignOut()

        assertEquals("The row only asks", 0, signedOut)
        compose.onNodeWithContentDescription("Sign out of your account").assertExists()

        compose.onNodeWithContentDescription("Sign out of your account").performClick()
        compose.waitForIdle()
        assertEquals(1, signedOut)
    }

    @Test
    fun theCloseSquareCancelsAndTouchesNothing() {
        show()
        pressSignOut()

        compose.onNodeWithContentDescription("Cancel").performClick()
        compose.waitForIdle()

        assertEquals(0, signedOut)
        compose.onNodeWithContentDescription("Sign out of your account").assertDoesNotExist()
    }

    @Test
    fun signedOutOffersNothingToSignOut() {
        show(AccountUiState(signedIn = false))

        compose.onNodeWithText("Sign out").assertDoesNotExist()
    }
}

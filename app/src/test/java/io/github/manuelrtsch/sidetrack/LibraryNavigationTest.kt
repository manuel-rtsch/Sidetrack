package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.HOME
import io.github.manuelrtsch.sidetrack.app.LIBRARY
import io.github.manuelrtsch.sidetrack.app.closeLibrary
import io.github.manuelrtsch.sidetrack.app.openLibrary
import io.github.manuelrtsch.sidetrack.app.popScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Rapid taps between Home and Library must keep both screens on the stack. */
@RunWith(AndroidJUnit4::class)
class LibraryNavigationTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var nav: NavHostController

    private fun show() {
        compose.setContent {
            val controller = rememberNavController()
            nav = controller
            NavHost(controller, startDestination = HOME) {
                composable(HOME) { Box(Modifier.semantics { contentDescription = "Home body" }) }
                composable(LIBRARY) {
                    Box(Modifier.semantics { contentDescription = "Library body" })
                }
            }
        }
    }

    @Test
    fun `double tapping Library keeps one Library entry`() {
        show()
        compose.runOnIdle {
            nav.openLibrary()
            nav.openLibrary()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Library body").assertExists()
        compose.runOnIdle { nav.closeLibrary() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home body").assertExists()
    }

    @Test
    fun `double tapping Home never pops Home`() {
        show()
        compose.runOnIdle {
            nav.openLibrary()
            nav.closeLibrary()
            nav.closeLibrary()
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home body").assertExists()
        assertEquals(HOME, nav.currentDestination?.route)
    }

    @Test
    fun `a stale screen back callback is ignored after leaving`() {
        show()
        compose.runOnIdle {
            nav.openLibrary()
            val library = nav.currentBackStackEntry!!
            nav.popScreen(library)
            nav.popScreen(library)
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Home body").assertExists()
        assertEquals(HOME, nav.currentDestination?.route)
    }
}

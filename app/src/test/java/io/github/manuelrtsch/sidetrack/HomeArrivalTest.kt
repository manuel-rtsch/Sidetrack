package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import hrln.interactive.sidekit.design.motion.BodyEntrance
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.library.HomeArrival
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The vinyl cover that keeps a cold launch's Home from being seen half built. */
@RunWith(AndroidJUnit4::class)
class HomeArrivalTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aHeldHomeStaysBehindTheRecordUntilTheEntranceEnds() {
        var arrived = false
        compose.mainClock.autoAdvance = false
        compose.setContent {
            SidekitPreviewFrame {
                HomeArrival(hold = true, onArrived = { arrived = true }) {
                    Box(Modifier.size(1.dp).semantics { contentDescription = "Home body" })
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()

        compose.onNodeWithContentDescription("Sidetrack").assertExists()
        compose.onNodeWithContentDescription("Home body").assertExists()

        compose.mainClock.advanceTimeBy(BodyEntrance.DURATION_MS + 100L)
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Sidetrack").assertDoesNotExist()
        compose.onNodeWithContentDescription("Home body").assertExists()
        assertTrue("the launch hold was not released", arrived)
    }

    @Test
    fun aLaterVisitIsNeverCovered() {
        compose.setContent {
            SidekitPreviewFrame {
                HomeArrival(hold = false, onArrived = {}) {
                    Box(Modifier.size(1.dp).semantics { contentDescription = "Home body" })
                }
            }
        }

        compose.onNodeWithContentDescription("Sidetrack").assertDoesNotExist()
        compose.onNodeWithContentDescription("Home body").assertExists()
    }
}

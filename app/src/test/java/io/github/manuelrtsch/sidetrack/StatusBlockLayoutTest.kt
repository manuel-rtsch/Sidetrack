package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manuelrtsch.sidetrack.app.StatusScreen
import io.github.manuelrtsch.sidetrack.core.more
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * The one centring promise every status surface makes: a page block centres in the space it is
 * given, and when that space is too short the block keeps its top visible and scrolls instead of
 * pretending it still fits.
 *
 * The block is read from its pixels because its single semantics node covers the whole region: the
 * layout holds the column to the region's height, so only what is drawn says where the content is.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusBlockLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun blockRows(height: Int, width: Int = 480): IntRange {
        val image = compose.onNodeWithTag("status").captureToImage().toPixelMap()
        val background = image[2, 2]
        val rows = (0 until height).filter { y ->
            (width / 4 until width * 3 / 4).any { x -> image[x, y] != background }
        }
        assertTrue("the status block drew nothing", rows.isNotEmpty())
        return rows.first()..rows.last()
    }

    @Test
    fun aPageBlockCentresInTheSpaceItIsGiven() {
        compose.setContent {
            SidekitPreviewFrame {
                Box(Modifier.size(480.dp, 640.dp).testTag("status")) {
                    StatusScreen("Nothing here", hint = "A hint line")
                }
            }
        }
        compose.waitForIdle()

        val rows = blockRows(640)
        val centre = (rows.first + rows.last) / 2f
        // A title's last line carries descender space that draws no ink, so the block's drawn
        // rows sit a few pixels above its laid-out centre. The promise is centring, not an exact
        // pixel: anything beyond a line's descent means the block is not centred any more.
        assertTrue(
            "the block's centre is $centre, not the region's 320",
            kotlin.math.abs(centre - 320f) <= 6f
        )
    }

    @Test
    fun aRegionTooShortForTheBlockScrollsFromItsTop() {
        compose.setContent {
            SidekitPreviewFrame {
                Box(Modifier.size(480.dp, 150.dp).testTag("status")) {
                    StatusScreen("Nothing here", hint = "A hint line")
                }
            }
        }
        compose.waitForIdle()

        val rows = blockRows(150)
        // The block is taller than the region now. Centring cannot help, so it starts at the
        // block's own 16 dp padding and the text scrolls out under the bottom edge. A block that
        // stayed centred would start above the region and lose its record's top instead.
        assertTrue(
            "the block starts at ${rows.first}, not at its 16 dp padding",
            rows.first in 12..24
        )
        assertTrue("the block ends past the region: it was not clipped", rows.last <= 149)
    }
}

package io.github.manuelrtsch.sidetrack

import androidx.compose.ui.unit.dp
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.library.categoryCell
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The category square is the one size in Sidetrack that is not on the row scale: it is bound by the
 * page width, so it has a single value in both compact and spacious mode.
 *
 * The risk is not the number but a later "unification" with the artwork covers, which would shrink
 * the buttons below the touch target. So this reads the app's page width and checks the two things
 * that must stay true, not the 89.6 dp that happens to fall out of them.
 */
class CategoryCellTest {
    /** The SP-01 canvas is 480 dp wide; the page insets and the row gap are Sidekit's tokens. */
    private val contentWidth = 480.dp - 10.dp * 2
    private val gap = 3.dp
    private val columns = 5

    @Test
    fun `at the page width five squares fill the row and stay a touch target`() {
        val cell = categoryCell(contentWidth, columns, gap)
        val rowWidth = cell * columns + gap * (columns - 1)

        assertTrue(
            "five squares and four gaps have to fit the page: $rowWidth in $contentWidth",
            rowWidth <= contentWidth
        )
        assertTrue("a category square is at least a 48 dp touch target, was $cell", cell >= 48.dp)
    }
}

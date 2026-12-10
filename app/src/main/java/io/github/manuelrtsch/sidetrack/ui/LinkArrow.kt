package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.empty
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.loading

/**
 * The arrow on a row that opens something: library rows, settings rows and the pagination footer.
 *
 * It is a tailless chevron rather than Sidekit's `arrow_right_alt`, whose long stem made the row
 * read as "next" and left a wide mark beside short labels. The drawable is cropped to the glyph's
 * own outline, so the row only reserves the width the chevron actually paints instead of a 30 dp
 * square around a mostly transparent icon. [RowLinkArrowSize] still names the square the icon was
 * designed for; the chevron is scaled out of it at the same visual size as before.
 */
val RowLinkArrowSize: Dp = 30.dp

/** The smaller arrow inside a line of text that acts as a link, such as the album's artist line. */
val InlineLinkArrowSize: Dp = 18.dp

/**
 * The gap between a row's text and its arrow. Small on purpose: the chevron itself is only a
 * stroke, so the title can run up to it without the row spending width on empty space.
 */
val LinkArrowGap: Dp = 4.dp

// The chevron's ink inside the 960 x 960 Material Symbols grid, measured from the glyph.
private const val CHEVRON_WIDTH_OF_BOX = 274f / 960f
private const val CHEVRON_HEIGHT_OF_BOX = 458f / 960f

/**
 * The trailing inset every arrow row uses. It is the gap that centres the 30 dp loading record in
 * a compact (74 dp) row: (74 - 30) / 2 = 22 dp above, right and below. Content rows reuse the same
 * inset, so their arrows and a footer's spinner form one column down the screen.
 */
@Composable
fun rowLinkArrowInset(): Dp = (SidekitTheme.spacing.compactRowHeight - RowLinkArrowSize) / 2

/**
 * The one link arrow. It carries no description of its own: the row or line around it already
 * exposes the action, so the arrow is decoration.
 *
 * [size] is the square box the chevron was drawn for, not its layout width: the image is cropped
 * to its ink, so a row spends about a third of [size] on the arrow. A caller that wants the old
 * quarter-inch of air around the glyph adds [LinkArrowGap] or its own padding.
 *
 * [tint] defaults to the light content colour, which is what a row on the ordinary tile surface
 * resolves to. A row that paints its own container passes the colour it resolved for that
 * container instead.
 */
@Composable
fun LinkArrow(
    modifier: Modifier = Modifier,
    size: Dp = RowLinkArrowSize,
    tint: Color = SidekitTheme.colors.light
) {
    Image(
        painter = painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        modifier = modifier.size(
            width = size * CHEVRON_WIDTH_OF_BOX,
            height = size * CHEVRON_HEIGHT_OF_BOX
        ),
        colorFilter = ColorFilter.tint(tint)
    )
}

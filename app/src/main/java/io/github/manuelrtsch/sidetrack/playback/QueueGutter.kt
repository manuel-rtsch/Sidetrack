package io.github.manuelrtsch.sidetrack.playback

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitIconImage
import hrln.interactive.sidekit.design.icons.SidekitIcon
import hrln.interactive.sidekit.design.theme.SidekitTheme
import io.github.manuelrtsch.sidetrack.core.playback

/** A lifted row only lends the arrows a sliver of width, as Arrange apps does. */
internal val LiftedGutter = 30.dp

/** Icon size of the bare arrows beside a lifted row. */
internal val LiftedIconSize = 24.dp

/** What the queue's gutter is showing beside a row: nothing, the lift's arrows or its actions. */
internal enum class GutterMode { Lifted, Actions }

/** The two bare arrows beside a picked-up row, in the order they travel. */
@Composable
internal fun LiftArrows(up: Boolean, down: Boolean) {
    Column(
        Modifier.width(LiftedGutter),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (up) ReorderArrow(up = true, size = LiftedIconSize)
        if (down) ReorderArrow(up = false, size = LiftedIconSize)
    }
}

/**
 * A directional symbol beside a picked-up row. It is inert — one shows which way the row can
 * travel, it is not focusable or clickable. Keypad moving happens through the lift's key handler.
 */
@Composable
internal fun ReorderArrow(
    up: Boolean,
    size: Dp = SidekitTheme.spacing.iconSize,
    tint: Color = SidekitTheme.colors.surfaceA5
) {
    SidekitIconImage(
        SidekitIcon.ArrowUpward,
        modifier = if (up) Modifier else Modifier.rotate(180f),
        size = size,
        tint = tint,
        contentDescription = null
    )
}

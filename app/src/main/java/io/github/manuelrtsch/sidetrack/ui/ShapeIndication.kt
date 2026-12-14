package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.theme.drawFocusRing
import kotlinx.coroutines.launch

/**
 * Corner radius for the compact clickable chrome — the info line and the now-playing album row.
 * The theme's control token is 12 dp; these two asked for a touch more roundness. Clip and ring
 * read one shape here, so the number can never disagree with the ring.
 */
internal val CompactCorner = 16.dp

/**
 * The SideKit focus feedback, with the ring's corners taken from the shape the surface is clipped
 * with instead of the default 36 dp item pill.
 *
 * The SDK draws its ring at one fixed radius for everything, which only matches surfaces clipped
 * with [SidekitTheme.shapes.item]. A surface clipped with a tighter shape — the info line's 12 dp
 * control, a row's inset artwork — shows the pill's corners crossing its own clip, so these
 * surfaces pass this factory to their `clickable` instead of using the theme's indication. Same
 * ring, same lift, same press veil, same beat; only the corners agree with the clip.
 */
class ShapeIndication(private val cornerRadius: Float) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        Node(interactionSource, cornerRadius)

    override fun equals(other: Any?) =
        other is ShapeIndication && other.cornerRadius == cornerRadius

    override fun hashCode() = cornerRadius.hashCode()

    private class Node(private val source: InteractionSource, private val cornerRadius: Float) :
        Modifier.Node(),
        DrawModifierNode {
        private var pressed = false
        private val focus = Animatable(0f)

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> pressed = true

                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false

                        is FocusInteraction.Focus ->
                            launch {
                                focus.animateTo(1f, tween(FOCUS_ANIM_MS)) { invalidateDraw() }
                            }

                        is FocusInteraction.Unfocus ->
                            launch {
                                focus.animateTo(0f, tween(FOCUS_ANIM_MS)) { invalidateDraw() }
                            }
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val f = focus.value
            if (f > 0f) drawFocusRing(f, cornerRadius = cornerRadius)
            if (pressed) drawRect(Color.White.copy(alpha = 0.12f))
        }
    }
}

/**
 * The indication for a clickable clipped with [shape]: the ring carries the shape's corner radius.
 * Remembers one factory per radius, so equal shapes share the instance. A shape that is not a
 * rounded corner — a plain rectangle, say — gets a square ring, which is what its clip shows.
 */
@Composable
fun rememberShapeIndication(shape: Shape): IndicationNodeFactory {
    val density = LocalDensity.current
    // The shape size only scales the radius, never its meaning: a corner is a corner at any size.
    val radius = remember(shape, density) {
        (shape as? RoundedCornerShape)?.topStart?.toPx(Size(1000f, 1000f), density) ?: 0f
    }
    return remember(radius) { ShapeIndication(radius) }
}

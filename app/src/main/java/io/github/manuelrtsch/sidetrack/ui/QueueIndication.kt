package io.github.manuelrtsch.sidetrack.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import hrln.interactive.sidekit.design.theme.drawFocusRing
import io.github.manuelrtsch.sidetrack.app.with
import io.github.manuelrtsch.sidetrack.core.cancel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The SideKit focus ring for the queue, with both ends of the move animated. The old ring fades
 * out while the row is already leaving and the new one fades in, so the hand-off travels with the
 * list instead of blinking off one row and appearing on the next.
 */
object QueueIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        Node(interactionSource)

    override fun equals(other: Any?) = other === this

    override fun hashCode() = 0

    private class Node(private val source: InteractionSource) :
        Modifier.Node(),
        DrawModifierNode {
        private var pressed = false
        private val focus = Animatable(0f)
        private var focusJob: Job? = null

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> pressed = true

                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false

                        is FocusInteraction.Focus -> {
                            focusJob?.cancel()
                            focusJob =
                                launch {
                                    focus.animateTo(1f, tween(FOCUS_ANIM_MS)) { invalidateDraw() }
                                }
                        }

                        is FocusInteraction.Unfocus -> {
                            // Fade with the row as it leaves; the ring should travel, not blink.
                            focusJob?.cancel()
                            focusJob =
                                launch {
                                    focus.animateTo(0f, tween(FOCUS_ANIM_MS)) { invalidateDraw() }
                                }
                        }
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val f = focus.value
            if (f > 0f) drawFocusRing(f)
            if (pressed) drawRect(Color.White.copy(alpha = 0.12f))
        }
    }
}

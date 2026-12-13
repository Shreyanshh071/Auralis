package com.auralis.music.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Uses the clickable's interaction stream so a scroll can cancel a press without a second recognizer. */
internal data class TouchIndication(
    private val motion: InterfaceMotion,
    private val ink: Color
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): Modifier.Node = object : Modifier.Node(), DrawModifierNode {
        private val depth = Animatable(0f)
        private var focused = false
        private var hovered = false

        override fun onAttach() {
            focused = false
            hovered = false
            coroutineScope.launch {
                depth.snapTo(0f)
                val presses = mutableSetOf<PressInteraction.Press>()
                interactionSource.interactions.collectLatest { event ->
                    when (event) {
                        is PressInteraction.Press -> presses.add(event)
                        is PressInteraction.Release -> presses.remove(event.press)
                        is PressInteraction.Cancel -> presses.remove(event.press)
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                        is HoverInteraction.Enter -> hovered = true
                        is HoverInteraction.Exit -> hovered = false
                    }
                    invalidateDraw()
                    when {
                        presses.isNotEmpty() -> depth.animateTo(1f, motion.press)
                        else -> {
                            // Scroll containers can deliver press and release in the same frame.
                            if (event is PressInteraction.Release && depth.value < .45f) {
                                depth.animateTo(.5f, motion.press)
                            }
                            depth.animateTo(0f, motion.release)
                        }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            val fraction = depth.value
            if (fraction == 0f && !focused && !hovered) {
                drawContent()
                return
            }
            val amount = (4.dp.toPx() / size.maxDimension.coerceAtLeast(1f)).coerceAtMost(.055f)
            scale(1f - fraction * amount) {
                this@draw.drawContent()
                val emphasis = if (focused) .14f else if (hovered) .07f else 0f
                val alpha = maxOf(emphasis, fraction * .07f)
                if (alpha > 0f) drawRect(ink.copy(alpha = alpha))
            }
        }
    }
}

package com.auralis.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.drawscope.ContentDrawScope

/** Draw-only state layers: entry, exit, focus and press all ease from the current value. */
object SmoothHoverIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = SmoothHoverNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = javaClass.hashCode()
}

private class SmoothHoverNode(private val source: InteractionSource) : Modifier.Node(),
    DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var opacity = Animatable(0f)
    private val active = mutableSetOf<Interaction>()
    private var animation: Job? = null

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is HoverInteraction.Enter, is FocusInteraction.Focus, is PressInteraction.Press -> active.add(interaction)
                    is HoverInteraction.Exit -> active.remove(interaction.enter)
                    is FocusInteraction.Unfocus -> active.remove(interaction.focus)
                    is PressInteraction.Release -> active.remove(interaction.press)
                    is PressInteraction.Cancel -> active.remove(interaction.press)
                }
                val pressed = active.any { it is PressInteraction.Press }
                val target = if (pressed) .14f else if (active.isNotEmpty()) .08f else 0f
                animation?.cancel()
                animation = coroutineScope.launch {
                    opacity.animateTo(target, tween(if (pressed) 90 else 180, easing = FastOutSlowInEasing))
                }
            }
        }
    }

    override fun onDetach() {
        animation?.cancel()
        animation = null
        active.clear()
        opacity = Animatable(0f)
    }

    override fun ContentDrawScope.draw() {
        if (opacity.value > 0f) drawOptionHighlight(currentValueOf(LocalContentColor).copy(alpha = opacity.value))
        drawContent()
    }
}

/** Leave the outer rim and neighbouring rows untouched without shrinking the hit target. */
fun DrawScope.drawOptionHighlight(fill: Color, outline: Color? = null) {
    val shortest = size.minDimension
    if (shortest <= 0f) return
    val gap = minOf(4.dp.toPx(), shortest * .10f)
    val stroke = if (outline == null) 0f else minOf(1.5.dp.toPx(), gap)
    // A stroke straddles its path, so reserve the outer half as well.
    val inset = gap + stroke / 2f
    val origin = Offset(inset, inset)
    val bounds = Size(size.width - inset * 2f, size.height - inset * 2f)
    val radius = CornerRadius(minOf(12.dp.toPx(), bounds.minDimension / 2f))
    drawRoundRect(fill, topLeft = origin, size = bounds, cornerRadius = radius)
    if (outline != null) drawRoundRect(outline, topLeft = origin, size = bounds, cornerRadius = radius, style = Stroke(stroke))
}

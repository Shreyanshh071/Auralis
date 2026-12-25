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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.IntSize
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.drawscope.ContentDrawScope

/** Draw-only state layers: entry, exit, focus and press all ease from the current value. */
object SmoothHoverIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = SmoothHoverNode(interactionSource, false)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = javaClass.hashCode()
}

/** Adds a spotlight to controls which already paint their own hover and press states. */
internal data class SpotlightHoverIndication(private val shape: Shape? = null) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = SmoothHoverNode(interactionSource, true, shape)
}

private class SmoothHoverNode(private val source: InteractionSource, private val spotlightOnly: Boolean, private val shape: Shape? = null) : Modifier.Node(),
    DrawModifierNode, PointerInputModifierNode, CompositionLocalConsumerModifierNode {
    private var opacity = Animatable(0f)
    private var stateOpacity = Animatable(0f)
    private val active = mutableSetOf<Interaction>()
    private var animation: Job? = null
    private var stateAnimation: Job? = null
    private var pointer: Offset? = null

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Initial || pointerEvent.type == PointerEventType.Exit) return
        val position = pointerEvent.changes.firstOrNull { it.type == PointerType.Mouse }?.position ?: return
        if (pointer != position) {
            pointer = position
            if (opacity.value > 0f) invalidateDraw()
        }
    }

    override fun onCancelPointerInput() {
        pointer = null
        invalidateDraw()
    }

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
                val hovered = active.any { it is HoverInteraction.Enter }
                val target = if (hovered) if (spotlightOnly) .10f else if (pressed) .14f else .08f else 0f
                animation?.cancel()
                val reduced = currentValueOf(LocalReducedMotion)
                animation = coroutineScope.launch {
                    if (reduced) opacity.snapTo(target)
                    else opacity.animateTo(target, tween(if (pressed) 90 else 180, easing = FastOutSlowInEasing))
                }
                if (!spotlightOnly) {
                    val stateTarget = if (pressed) .06f else if (active.any { it is FocusInteraction.Focus }) .04f else 0f
                    stateAnimation?.cancel()
                    stateAnimation = coroutineScope.launch {
                        if (reduced) stateOpacity.snapTo(stateTarget)
                        else stateOpacity.animateTo(stateTarget, tween(150, easing = FastOutSlowInEasing))
                    }
                }
            }
        }
    }

    override fun onDetach() {
        animation?.cancel()
        animation = null
        stateAnimation?.cancel()
        stateAnimation = null
        active.clear()
        pointer = null
        opacity = Animatable(0f)
        stateOpacity = Animatable(0f)
    }

    override fun ContentDrawScope.draw() {
        if (!spotlightOnly && stateOpacity.value > 0f) {
            drawOptionHighlight(currentValueOf(LocalContentColor).copy(alpha = stateOpacity.value))
        }
        // Draw the spotlight over the surface so it also appears on opaque album artwork.
        drawContent()
        if (opacity.value > 0f) {
            val color = currentValueOf(LocalContentColor)
            val position = pointer
            if (position != null && size.minDimension > 0f) {
                // A row can carry a broad spotlight, but on a small icon that same
                // gradient fills most of the circle and reads as a solid gray button.
                val compact = size.minDimension <= 52.dp.toPx() &&
                    size.maxDimension <= size.minDimension * 1.35f
                val radius = if (compact) size.minDimension * .42f
                    else minOf(150.dp.toPx(), maxOf(size.minDimension * 1.2f, size.width * .28f))
                val center = if (compact) Offset(
                    position.x.coerceIn(radius, size.width - radius),
                    position.y.coerceIn(radius, size.height - radius)
                ) else position
                val strength = if (compact) .85f else if (spotlightOnly) 1.25f else 1.8f
                val glow = Brush.radialGradient(
                        0f to color.copy(alpha = opacity.value * strength),
                        .45f to color.copy(alpha = opacity.value * if (compact) .28f else .65f),
                        1f to color.copy(alpha = 0f),
                        center = center,
                        radius = radius
                )
                if (shape == null) {
                    val inset = if (spotlightOnly) 0f else highlightInset()
                    val bounds = Size(size.width - 2f * inset, size.height - 2f * inset)
                    drawRoundRect(glow, topLeft = Offset(inset, inset), size = bounds,
                        cornerRadius = CornerRadius(minOf(12.dp.toPx(), bounds.minDimension / 2f)))
                } else {
                    drawOutline(shape.createOutline(size, layoutDirection, this), glow)
                }
            }
        }
    }
}

/** Leave the outer rim and neighbouring rows untouched without shrinking the hit target. */
fun DrawScope.drawOptionHighlight(fill: Color, outline: Color? = null) {
    val shortest = size.minDimension
    if (shortest <= 0f) return
    val gap = highlightInset()
    val stroke = if (outline == null) 0f else minOf(1.5.dp.toPx(), gap)
    // A stroke straddles its path, so reserve the outer half as well.
    val inset = gap + stroke / 2f
    val origin = Offset(inset, inset)
    val bounds = Size(size.width - inset * 2f, size.height - inset * 2f)
    val radius = CornerRadius(minOf(12.dp.toPx(), bounds.minDimension / 2f))
    drawRoundRect(fill, topLeft = origin, size = bounds, cornerRadius = radius)
    if (outline != null) drawRoundRect(outline, topLeft = origin, size = bounds, cornerRadius = radius, style = Stroke(stroke))
}

private fun DrawScope.highlightInset() = minOf(4.dp.toPx(), size.minDimension * .10f)

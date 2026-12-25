package com.auralis.music.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.glass.LocalLiquidGlass
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.theme.dynamicPrimary

/** Pass a null callback when the containing row owns the switch action and semantics. */
@Composable
internal fun AuralisSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = MaterialTheme.dynamicPrimary,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    interactionSource: MutableInteractionSource? = null
) {
    val glass = LocalLiquidGlass.current
    val frost = glass?.frost == true
    val glossy = glass != null && !glass.frost && !glass.light
    val reducedMotion = LocalReducedMotion.current
    val interactions = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val profile = com.auralis.music.ui.theme.LocalInterfaceMotion.current
    val motion = if (reducedMotion) snap() else profile.control<Float>()
    val position by animateFloatAsState(if (checked) 1f else 0f, motion, label = "switch position")
    val stretch by animateFloatAsState(if (enabled && pressed && profile.touchEnabled && !reducedMotion) 1f else 0f, motion, label = "switch press")
    val thumbOn = if (accent.luminance() >= .45f) Color(0xFF16191F) else Color.White
    val thumbOff = if (foreground.luminance() >= .45f) Color(0xFFD9DDE4) else Color(0xFF454A55)
    val offMark = if (thumbOff.luminance() >= .45f) Color(0xFF343945) else Color.White

    val target = if (onCheckedChange == null) Modifier else Modifier
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .toggleable(
            value = checked, enabled = enabled, role = Role.Switch,
            interactionSource = interactions, indication = androidx.compose.foundation.LocalIndication.current,
            onValueChange = onCheckedChange
        )

    Box(modifier.then(target), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(54.dp, 32.dp).alpha(if (enabled) 1f else .48f)) {
            val fraction = position.coerceIn(0f, 1f)
            val track = lerp(foreground.copy(alpha = .12f), accent.copy(alpha = if (glass != null) .62f else 1f), fraction)
            val rim = if (frost) {
                lerp(foreground.copy(alpha = .12f), accent.copy(alpha = .30f), fraction)
            } else {
                lerp(foreground.copy(alpha = .28f), accent.copy(alpha = .88f), fraction)
            }
            val radius = CornerRadius(size.height / 2f)
            if (glossy) {
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(lerp(track, Color.White, .18f), track)),
                    cornerRadius = radius
                )
            } else if (frost) {
                drawRoundRect(lerp(track, accent.copy(alpha = .33f), fraction), cornerRadius = radius)
            } else {
                drawRoundRect(track, cornerRadius = radius)
            }
            val edge = .5.dp.toPx()
            drawRoundRect(
                color = rim, topLeft = Offset(edge, edge), size = Size(size.width - edge * 2f, size.height - edge * 2f),
                cornerRadius = CornerRadius(radius.x - edge), style = Stroke(edge * 2f)
            )

            val travel = if (layoutDirection == LayoutDirection.Ltr) fraction else 1f - fraction
            val center = Offset(16.dp.toPx() + (size.width - 32.dp.toPx()) * travel, size.height / 2f)
            val thumbRadius = 12.dp.toPx()
            val halfWidth = thumbRadius + 2.dp.toPx() * stretch.coerceIn(0f, 1f)
            val thumbTop = Offset(center.x - halfWidth, center.y - thumbRadius)
            val thumbSize = Size(halfWidth * 2f, thumbRadius * 2f)
            val thumb = lerp(thumbOff, if (frost) accent else thumbOn, fraction)
            val thumbCorners = CornerRadius(thumbRadius)
            if (glossy) {
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(lerp(thumb, Color.White, .20f), thumb, lerp(thumb, track, .24f)),
                        startY = thumbTop.y,
                        endY = thumbTop.y + thumbSize.height
                    ),
                    topLeft = thumbTop, size = thumbSize, cornerRadius = thumbCorners
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = .36f),
                    topLeft = thumbTop + Offset(edge, edge),
                    size = Size(thumbSize.width - 2f * edge, thumbSize.height - 2f * edge),
                    cornerRadius = CornerRadius(thumbRadius - edge), style = Stroke(2f * edge)
                )
            } else {
                drawRoundRect(thumb, topLeft = thumbTop, size = thumbSize, cornerRadius = thumbCorners)
            }

            val stroke = 1.6.dp.toPx()
            val mark = 1.dp.toPx()
            drawLine(offMark, center - Offset(3f * mark, 0f), center + Offset(3f * mark, 0f), stroke,
                cap = StrokeCap.Round, alpha = (1f - fraction) * .7f)
            val checkColor = if (frost) thumbOn else accent
            val checkCorner = center + Offset(-mark, 2.5f * mark)
            drawLine(checkColor, center + Offset(-4f * mark, -.5f * mark), checkCorner, stroke,
                cap = StrokeCap.Round, alpha = fraction)
            drawLine(checkColor, checkCorner, center + Offset(4f * mark, -2.5f * mark), stroke,
                cap = StrokeCap.Round, alpha = fraction)
        }
    }
}

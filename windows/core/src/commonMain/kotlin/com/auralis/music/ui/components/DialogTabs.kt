package com.auralis.music.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.DesktopDialogColors
import com.auralis.music.ui.theme.LocalReducedMotion

@Composable
fun Modifier.dialogTabIndicator(second: Boolean, gap: Dp = 0.dp): Modifier {
    val separate = gap > 0.dp
    return glidingTabIndicator(
        selected = if (second) 1 else 0,
        count = 2,
        gap = gap,
        fill = if (separate) Color.White.copy(alpha = .10f) else DesktopDialogColors.selectedTab,
        cornerRadius = if (separate) 12.dp else 10.dp,
        outline = if (separate) Color.White.copy(alpha = .50f) else null
    )
}

/** Draw one pill behind equally sized tabs. Its trailing edge catches up as selection settles. */
@Composable
fun Modifier.glidingTabIndicator(
    selected: Int,
    count: Int,
    fill: Color,
    gap: Dp = 0.dp,
    cornerRadius: Dp = 10.dp,
    outline: Color? = null
): Modifier {
    require(count > 0)
    val target = selected.coerceIn(0, count - 1).toFloat()
    val reduced = LocalReducedMotion.current
    val position by animateFloatAsState(target, spring(dampingRatio = 1f, stiffness = 620f, visibilityThreshold = .001f),
        label = "tabPillPosition")
    val trailing by animateFloatAsState(target, spring(dampingRatio = 1f, stiffness = 390f, visibilityThreshold = .001f),
        label = "tabPillTrailingEdge")
    return drawBehind {
        val spacing = gap.toPx()
        val width = (size.width - spacing * (count - 1)) / count
        if (width <= 0f || size.height <= 0f) return@drawBehind
        val current = if (reduced) target else position.coerceIn(0f, count - 1f)
        val lag = if (reduced) 0f else (current - trailing).coerceIn(-.16f, .16f)
        val step = width + spacing
        val front = current * step
        val back = front - lag * step
        val start = minOf(front, back).coerceAtLeast(0f)
        val end = (maxOf(front, back) + width).coerceAtMost(size.width)
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - end else start
        val origin = Offset(x, 0f)
        val bounds = Size(end - start, size.height)
        val corner = CornerRadius(cornerRadius.toPx().coerceAtMost(size.height / 2f))
        drawRoundRect(fill, origin, bounds, corner)
        if (outline != null) {
            val stroke = 1.dp.toPx()
            if (bounds.width > stroke && bounds.height > stroke) {
                drawRoundRect(outline, origin + Offset(stroke / 2, stroke / 2),
                    Size(bounds.width - stroke, bounds.height - stroke), corner, style = Stroke(stroke))
            }
        }
    }
}

/** Keep only the active form mounted, including when the user reverses direction mid-transition. */
@Composable
fun DialogTabBody(second: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val reduced = LocalReducedMotion.current
    val initial = remember { mutableStateOf(true) }
    val progress = remember(second, reduced) { Animatable(if (initial.value || reduced) 1f else 0f) }
    LaunchedEffect(progress) {
        initial.value = false
        if (progress.value < 1f) progress.animateTo(1f, tween(190))
    }
    Column(
        Modifier.fillMaxWidth().animateContentSize(tween(if (reduced) 0 else 210)).graphicsLayer {
            val remaining = 1f - progress.value
            alpha = 1f - .65f * remaining
            translationX = (if (second) 12.dp else (-12).dp).toPx() * remaining
        },
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

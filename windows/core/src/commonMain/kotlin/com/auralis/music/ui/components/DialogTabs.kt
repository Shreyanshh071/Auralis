package com.auralis.music.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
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
    val position by animateFloatAsState(
        if (second) 1f else 0f, tween(if (LocalReducedMotion.current) 0 else 210)
    )
    return drawBehind {
        val width = (size.width - gap.toPx()) / 2f
        val fraction = if (layoutDirection == LayoutDirection.Rtl) 1f - position else position
        val origin = Offset((width + gap.toPx()) * fraction, 0f)
        val bounds = Size(width, size.height)
        val separate = gap > 0.dp
        val corner = CornerRadius(if (separate) 12.dp.toPx() else 10.dp.toPx())
        drawRoundRect(if (separate) Color.White.copy(alpha = .10f) else DesktopDialogColors.selectedTab,
            origin, bounds, corner)
        if (separate) {
            drawRoundRect(Color.White.copy(alpha = .50f), origin, bounds, corner, style = Stroke(1.dp.toPx()))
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

package com.auralis.music.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.LocalReducedMotion

val LocalActionSuccess = staticCompositionLocalOf<((String) -> Unit)?> { null }
val ActionSuccessGreen = Color(0xFF55CE8C)

/** A one-shot ring keyed to a completed action or an observed state change. */
@Composable
fun Modifier.successPulse(event: Any?, color: Color = ActionSuccessGreen): Modifier {
    val reduced = LocalReducedMotion.current
    val phase = remember { Animatable(1f) }
    LaunchedEffect(event, reduced) {
        phase.snapTo(1f)
        if (event != null && !reduced) {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(430, easing = FastOutSlowInEasing))
        }
    }
    return drawBehind {
        val progress = phase.value
        if (progress >= 1f || size.minDimension <= 0f) return@drawBehind
        val inset = 1.dp.toPx() - 5.dp.toPx() * progress
        drawRoundRect(
            color.copy(alpha = color.alpha * .56f * (1f - progress)),
            topLeft = Offset(inset, inset),
            size = Size((size.width - inset * 2).coerceAtLeast(0f), (size.height - inset * 2).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(size.minDimension / 2 - inset),
            style = Stroke(1.5.dp.toPx())
        )
    }
}

@Composable
fun SoftSwapIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    if (LocalReducedMotion.current) {
        Icon(icon, contentDescription, modifier, tint)
        return
    }
    AnimatedContent(
        targetState = icon,
        modifier = modifier.then(if (contentDescription == null) Modifier else Modifier.semantics {
            this.contentDescription = contentDescription
        }),
        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(150)) },
        label = "iconCrossfade"
    ) { glyph ->
        val clarity by transition.animateFloat(
            transitionSpec = { tween(180, easing = FastOutSlowInEasing) },
            label = "iconClarity"
        ) { state -> if (state == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
        Icon(glyph, null, Modifier.graphicsLayer {
            scaleX = .86f + .14f * clarity
            scaleY = scaleX
        }.blur((2f * (1f - clarity)).dp), tint)
    }
}

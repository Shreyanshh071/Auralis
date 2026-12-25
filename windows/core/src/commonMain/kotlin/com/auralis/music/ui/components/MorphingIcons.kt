package com.auralis.music.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
private fun shapeProgress(target: Boolean): State<Float> {
    val value = if (target) 1f else 0f
    if (LocalReducedMotion.current) return rememberUpdatedState(value)
    return animateFloatAsState(
        value,
        tween(300, easing = FastOutSlowInEasing),
        label = "iconShape"
    )
}

private fun DrawScope.strokeBetween(
    start: Offset, end: Offset, color: Color, thickness: Float
) {
    val origin = Offset(start.x * size.width, start.y * size.height)
    val destination = Offset(end.x * size.width, end.y * size.height)
    if (origin == destination) drawCircle(color, thickness / 2f, origin)
    else drawLine(color, origin, destination, strokeWidth = thickness, cap = StrokeCap.Round)
}

private fun mix(from: Offset, to: Offset, fraction: Float) = from + (to - from) * fraction

/** Extend the outer dots into diagonal strokes while the center dot fades away. */
@Composable
fun MorphingOptionsGlyph(
    open: Boolean, label: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current
) {
    val progress by shapeProgress(open)
    Canvas(modifier.semantics { contentDescription = label }) {
        val t = progress
        val stroke = size.minDimension * .10f
        val left = Offset(.22f, .5f)
        val right = Offset(.78f, .5f)
        strokeBetween(mix(left, Offset(.25f, .25f), t), mix(left, Offset(.75f, .75f), t), color, stroke)
        strokeBetween(mix(right, Offset(.75f, .25f), t), mix(right, Offset(.25f, .75f), t), color, stroke)
        if (t < 1f) drawCircle(color.copy(alpha = color.alpha * (1f - t)), stroke / 2f, center)
    }
}

/** Reuse the two strokes of the add sign to form a check mark. */
@Composable
fun MorphingAddCheckGlyph(
    added: Boolean, label: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current
) {
    val progress by shapeProgress(added)
    Canvas(modifier.semantics { contentDescription = label }) {
        val t = progress
        val stroke = size.minDimension * .105f
        val joint = Offset(.40f, .70f)
        strokeBetween(mix(Offset(.22f, .5f), Offset(.20f, .50f), t),
            mix(Offset(.78f, .5f), joint, t), color, stroke)
        strokeBetween(mix(Offset(.5f, .22f), joint, t),
            mix(Offset(.5f, .78f), Offset(.82f, .28f), t), color, stroke)
    }
}

/** Unfold the search lens into one diagonal of a close icon and extend its handle into the other. */
@Composable
fun MorphingSearchGlyph(
    open: Boolean, label: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current
) {
    val progress by shapeProgress(open)
    Canvas(modifier.semantics { contentDescription = label }) {
        val t = progress
        val stroke = size.minDimension * .085f
        val lens = Path().apply {
            for (i in 0..24) {
                val fraction = i / 24f
                val angle = -PI * .25 + fraction * PI * 2
                val circlePoint = Offset(.42f + .24f * cos(angle).toFloat(), .42f + .24f * sin(angle).toFloat())
                val diagonal = mix(Offset(.77f, .23f), Offset(.23f, .77f), fraction)
                val point = mix(circlePoint, diagonal, t)
                if (i == 0) moveTo(point.x * size.width, point.y * size.height)
                else lineTo(point.x * size.width, point.y * size.height)
            }
        }
        drawPath(lens, color, style = androidx.compose.ui.graphics.drawscope.Stroke(
            width = stroke, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        strokeBetween(mix(Offset(.59f, .59f), Offset(.23f, .23f), t),
            mix(Offset(.81f, .81f), Offset(.77f, .77f), t), color, stroke)
    }
}

/** The four grid tiles stretch into list rows with a third row appearing as space opens. */
@Composable
fun MorphingViewModeGlyph(
    list: Boolean, label: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current
) {
    val progress by shapeProgress(list)
    Canvas(modifier.semantics { contentDescription = label }) {
        val t = progress
        repeat(3) { row ->
            repeat(2) { column ->
                val gridOrigin = Offset(.16f + column * .40f, .16f + minOf(row, 1) * .40f)
                val listOrigin = Offset(if (column == 0) .16f else .38f, .18f + row * .25f)
                val point = mix(gridOrigin, listOrigin, t)
                val gridSize = Offset(.28f, .28f)
                val listSize = Offset(if (column == 0) .14f else .46f, .14f)
                val bounds = mix(gridSize, listSize, t)
                drawRoundRect(
                    color.copy(alpha = color.alpha * if (row == 2) t else 1f),
                    topLeft = Offset(point.x * size.width, point.y * size.height),
                    size = Size(bounds.x * size.width, bounds.y * size.height),
                    cornerRadius = CornerRadius(size.minDimension * .035f)
                )
            }
        }
    }
}

package com.auralis.music.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.auralis.music.ui.theme.LocalReducedMotion

/*
 * Bold, rounded transport glyphs for the classic player. Material's FastRewind / Pause are thin at
 * any size; these are solid shapes whose corners are softened by stroking the same path with a
 * round join, so they read heavy and friendly like a native music app.
 */

/** Fills [path] and strokes it with a round join, which rounds every corner by about [round]/2. */
private fun DrawScope.roundedFill(path: Path, color: Color, round: Float) {
    drawPath(path, color, style = Fill)
    drawPath(path, color, style = Stroke(width = round, join = StrokeJoin.Round))
}

/** A right-pointing triangle filling the box from (left, top) to (right, bottom). */
private fun triangle(left: Float, top: Float, right: Float, bottom: Float, pointsRight: Boolean) = Path().apply {
    if (pointsRight) {
        moveTo(left, top)
        lineTo(right, (top + bottom) / 2f)
        lineTo(left, bottom)
    } else {
        moveTo(right, top)
        lineTo(left, (top + bottom) / 2f)
        lineTo(right, bottom)
    }
    close()
}

/** Two overlapping triangles pointing forward ([forward] = true) or back. */
@Composable
fun ClassicSkipGlyph(forward: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val round = size.height * 0.16f
        val inset = round / 2f
        val half = size.width / 2f
        val top = inset
        val bottom = size.height - inset
        // Each triangle spans just over half the width so the two touch at the middle.
        roundedFill(triangle(inset, top, half + inset * 0.2f, bottom, forward), color, round)
        roundedFill(triangle(half - inset * 0.2f, top, size.width - inset, bottom, forward), color, round)
    }
}

@Composable
fun ClassicPlayGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val round = size.height * 0.14f
        val inset = round / 2f
        // Nudged right so the triangle looks centred (its visual mass sits left of its box).
        val shift = size.width * 0.06f
        roundedFill(
            triangle(size.width * 0.14f + shift, inset, size.width * 0.92f + shift - inset, size.height - inset, true),
            color,
            round
        )
    }
}

@Composable
fun ClassicPauseGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val barWidth = size.width * 0.38f
        val gap = size.width * 0.2f
        val start = (size.width - barWidth * 2 - gap) / 2f
        val radius = CornerRadius(barWidth * 0.28f)
        drawRoundRect(color, Offset(start, 0f), Size(barWidth, size.height), radius)
        drawRoundRect(color, Offset(start + barWidth + gap, 0f), Size(barWidth, size.height), radius)
    }
}

/** The two halves of the play triangle separate into rounded pause bars. */
@Composable
fun MorphingPlayPauseGlyph(
    playing: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
    label: String = if (playing) "Pause" else "Play"
) {
    val target = if (playing) 1f else 0f
    val progress by if (LocalReducedMotion.current) rememberUpdatedState(target)
    else animateFloatAsState(target, tween(PLAY_PAUSE_DURATION_MS, easing = FastOutSlowInEasing), label = "playPauseShape")
    Canvas(modifier.semantics { contentDescription = label }) {
        playPauseHalves(size, progress) { points, round ->
            val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
                close()
            }
            roundedFill(path, color, round)
        }
    }
}

const val PLAY_PAUSE_DURATION_MS = 300

/** The full player and the Swing tray draw the same two interpolated polygons. */
fun playPauseHalves(size: Size, progress: Float, drawHalf: (List<Offset>, Float) -> Unit) {
    val round = size.height * .14f
    val inset = round / 2
    val left = size.width * .20f
    val right = size.width * .98f - inset
    val top = inset
    val bottom = size.height - inset
    val midY = size.height / 2
    val seam = (left + right) / 2
    val seamTop = (top + midY) / 2
    val seamBottom = (bottom + midY) / 2
    val bar = size.width * .38f
    val start = size.width * .02f
    val firstLeft = start + inset
    val firstRight = (start + bar - inset).coerceAtLeast(firstLeft)
    val secondLeft = size.width - start - bar + inset
    val secondRight = (size.width - start - inset).coerceAtLeast(secondLeft)
    fun half(from: List<Offset>, to: List<Offset>) {
        drawHalf(from.indices.map { i -> from[i] + (to[i] - from[i]) * progress }, round)
    }
    half(
        listOf(Offset(left, top), Offset(seam, seamTop), Offset(seam, seamBottom), Offset(left, bottom)),
        listOf(Offset(firstLeft, top), Offset(firstRight, top), Offset(firstRight, bottom), Offset(firstLeft, bottom))
    )
    half(
        listOf(Offset(seam, seamTop), Offset(right, midY), Offset(right, midY), Offset(seam, seamBottom)),
        listOf(Offset(secondLeft, top), Offset(secondRight, top), Offset(secondRight, bottom), Offset(secondLeft, bottom))
    )
}

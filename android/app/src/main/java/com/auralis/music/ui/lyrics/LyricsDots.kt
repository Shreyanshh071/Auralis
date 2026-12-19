package com.auralis.music.ui.lyrics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlin.math.PI

// Match desktop's dot motion. Android's lyric rows own visibility and skip timing.
/** Natural cubic spline through three animation keys. */
private class DotCurve(private val middle: Float, private val start: Float, private val peak: Float, private val end: Float) {
    private val bend = 3f * ((end - peak) / (1f - middle) - (peak - start) / middle)
    fun at(t: Float): Float {
        if (t <= 0f) return start
        if (t >= 1f) return end
        val first = t <= middle
        val width = if (first) middle else 1f - middle
        val a = if (first) (middle - t) / width else (1f - t) / width
        val b = 1f - a
        val leftBend = if (first) 0f else bend
        val rightBend = if (first) bend else 0f
        return a * (if (first) start else peak) + b * (if (first) peak else end) +
            ((a * a * a - a) * leftBend + (b * b * b - b) * rightBend) * width * width / 6f
    }
}

private val dotOpacity = DotCurve(.6f, .35f, 1f, 1f)
private val dotScale = DotCurve(.7f, .75f, 1.05f, 1f)
private val dotLift = DotCurve(.9f, 0f, -.12f, 0f)

private class DotSpring(frequency: Float, private val damping: Float) {
    private val omega = 2f * PI.toFloat() * frequency
    var value = 0f
        private set
    private var velocity = 0f
    fun step(target: Float, seconds: Float, reset: Boolean) {
        if (reset) { value = target; velocity = 0f; return }
        // Small integration steps keep the springs stable at low frame rates too.
        val steps = kotlin.math.ceil(seconds * 240f).toInt().coerceAtLeast(1)
        val dt = seconds / steps
        repeat(steps) {
            velocity += (omega * omega * (target - value) - 2f * damping * omega * velocity) * dt
            value += velocity * dt
        }
    }
}

/** Playback-clock springs: pause freezes motion; seeking resets instead of replaying it. */
private class DotMotion {
    val scales = Array(3) { DotSpring(.7f, .6f) }
    val lifts = Array(3) { DotSpring(1.25f, .4f) }
    val opacities = Array(3) { DotSpring(1f, .5f) }
    private var previous: Long? = null
    fun update(progress: Float, elapsedMs: Long) {
        val delta = previous?.let { elapsedMs - it }
        val reset = delta == null || delta < 0L || delta > 250L
        val seconds = (delta ?: 0L).coerceIn(0L, 250L) / 1000f
        previous = elapsedMs
        for (i in 0 until 3) {
            val q = (progress * 3f - i).coerceIn(0f, 1f)
            scales[i].step(dotScale.at(q), seconds, reset)
            lifts[i].step(dotLift.at(q), seconds, reset)
            opacities[i].step(dotOpacity.at(q).coerceIn(.35f, 1f), seconds, reset)
        }
    }
}

/** Use playback time so pausing freezes the dots and seeking resets their springs. */
@Composable
internal fun LyricsDots(
    elapsedMs: Long,
    durationMs: Long,
    targetHeight: Dp,
    color: Color,
    onSkip: (() -> Unit)?
) {
    val motion = remember(durationMs) { DotMotion() }
    val dotSize = targetHeight * .32f
    val diameter = dotSize * .92f
    val gap = diameter * .75f
    val progress = (elapsedMs.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    Canvas(
        Modifier
            .size(width = dotSize * 6, height = targetHeight)
            .then(if (onSkip != null) Modifier.clip(CircleShape).clickable(onClick = onSkip) else Modifier)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) }
    ) {
        motion.update(progress, elapsedMs)
        val d = diameter.toPx()
        val spacing = d + gap.toPx()
        for (i in 0 until 3) {
            val centre = Offset(
                size.width / 2f + (i - 1) * spacing,
                size.height / 2f + motion.lifts[i].value * d * 2.5f
            )
            val opacity = motion.opacities[i].value.coerceIn(0f, 1f)
            val alpha = color.alpha * opacity
            val radius = d / 2f * motion.scales[i].value.coerceAtLeast(0f)
            if (radius > 0f && alpha > 0f) {
                val haloRadius = radius * 2.2f
                val haloAlpha = alpha * (.20f + .28f * opacity)
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to color.copy(alpha = haloAlpha),
                        .45f to color.copy(alpha = haloAlpha * .65f),
                        1f to color.copy(alpha = 0f),
                        center = centre,
                        radius = haloRadius
                    ),
                    radius = haloRadius,
                    center = centre
                )
                drawCircle(color.copy(alpha = alpha), radius = radius, center = centre)
            }
        }
    }
}

internal fun lyricsDotsAlignment(position: String): Alignment.Horizontal =
    when (position.lowercase()) {
        "left", "start" -> Alignment.Start
        "right", "end" -> Alignment.End
        else -> Alignment.CenterHorizontally
    }

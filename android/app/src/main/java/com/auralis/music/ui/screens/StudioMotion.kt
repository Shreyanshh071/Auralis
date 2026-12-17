package com.auralis.music.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.auralis.music.studio.*
import com.auralis.music.studio.audio.*
import com.auralis.music.ui.theme.dynamicPrimary
import kotlin.math.*

internal enum class Motion { Mix, Reflection, Orbit, Clarity, Dynamics, Stereo, Surround, Tempo, Volume }

/** Each panel draws a parameter preview, independent of the microphone and visualizer permission. */
@Composable
internal fun StudioMotion(kind: Motion, s: StudioSettings) {
    val accent = MaterialTheme.dynamicPrimary
    val second = MaterialTheme.colorScheme.tertiary
    val on = when (kind) {
        Motion.Mix -> s.mixer.enabled
        Motion.Reflection -> s.reverb.enabled
        Motion.Orbit -> s.orbit.enabled
        Motion.Clarity -> s.clarity.enabled
        Motion.Dynamics -> s.loudness.enabled || s.normalize
        Motion.Stereo -> s.spatial.enabled || s.spatial.mono
        Motion.Surround -> s.spatial.surround
        Motion.Tempo -> true
        Motion.Volume -> s.curve.enabled
    }
    val strength = animateFloatAsState(if (on) 1f else .28f, tween(400), label = "Depth")
    val exponent = animateFloatAsState(if (s.curve.enabled) s.curve.exponent else 1f, label = "Response")
    val phase = if (com.auralis.music.ui.theme.LocalReducedMotion.current || !on || kind == Motion.Volume) {
        androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(.9f) }
    } else rememberInfiniteTransition(label = "Preview").animateFloat(0f, 2f * PI.toFloat(),
        infiniteRepeatable(tween(when (kind) {
            Motion.Orbit -> (1000 / s.orbit.rotationSpeedHz).roundToInt()
            Motion.Tempo -> (3600 / s.tempo.speed).roundToInt()
            else -> 5800
        }, easing = LinearEasing)), label = "Phase")
    Canvas(Modifier.fillMaxWidth().height(94.dp).clip(RoundedCornerShape(18.dp))
        .background(Brush.horizontalGradient(listOf(accent.copy(.09f), second.copy(.06f))))) {
        val t = phase.value
        val amount = strength.value
        val w = size.width
        val h = size.height
        fun point(x: Float, y: Float) = Offset(x * w, y * h)
        fun light(at: Offset, color: Color, r: Float) {
            drawCircle(color.copy(.13f), r * 2.4f, at)
            drawCircle(color, r, at)
        }
        when (kind) {
            Motion.Mix -> {
                val buses = s.mixer.buses + s.mixer.master
                buses.forEachIndexed { i, b ->
                    val x = (i + .5f) / buses.size
                    val y = .82f - .63f * ((b.gainDb + 60) / 72)
                    val color = if (b.mute) Color.Gray else if (b.isMaster) second else accent
                    drawLine(color.copy(.22f), point(x, .14f), point(x, .86f), 3.dp.toPx(), StrokeCap.Round)
                    drawLine(color.copy(amount), point(x, y), point(x, .86f), 3.dp.toPx(), StrokeCap.Round)
                    light(point(x, y), color, (4 + sin(t + i) * amount).dp.toPx())
                }
            }
            Motion.Reflection -> repeat(12) { i ->
                val f = (i + t / (2f * PI.toFloat())) / 12
                val radius = h * (.08f + f * (.55f + s.reverb.roomSize))
                val pos = center + Offset(cos(t) * w * .12f * s.reverb.width, sin(t) * h * .12f)
                drawRoundRect(lerp(accent, second, f), pos - Offset(radius * 1.5f, radius),
                    androidx.compose.ui.geometry.Size(radius * 3, radius * 2), androidx.compose.ui.geometry.CornerRadius(radius * .55f),
                    alpha = amount * (1 - f).pow(1f + s.reverb.damping) * (.5f + .5f * s.reverb.mix), style = Stroke(2.dp.toPx()))
            }
            Motion.Orbit -> {
                repeat(60) { i ->
                    val a = t - i * .052f
                    val radius = .12f + .29f * s.orbit.depth * amount
                    val pos = point(.5f + sin(a) * radius, .5f + sin(2 * a) * radius * .84f)
                    drawCircle(lerp(accent, second, i / 60f).copy(1 - i / 60f), (7f - i * .1f).dp.toPx(), pos)
                }
            }
            Motion.Clarity -> {
                val mix = s.clarity.amount.coerceIn(0f, 1f)
                val trims = s.clarity.preset.trimsDb
                val bassLift = (3.2f + trims[1]) / 6f
                val presenceLift = (3.8f + trims[4]) / 6f
                val airLift = (4.8f + trims[5]) / 6f
                repeat(3) { layer ->
                    val path = Path()
                    for (i in 0..96) {
                        val x = i / 96f
                        // Acoustic contour: sub-bass punch -> clean low-mid scoop -> presence peak -> airy shelf
                        val contour =
                            bassLift * exp(-((x - 0.14f) / 0.09f).pow(2)) -
                                0.48f * exp(-((x - 0.34f) / 0.11f).pow(2)) +
                                presenceLift * exp(-((x - 0.66f) / 0.13f).pow(2)) +
                                airLift * (1f / (1f + exp(-10f * (x - 0.82f))))
                        val shimmer = sin(x * 16f - t * (1f + layer * 0.2f) + layer * 1.1f) * (0.045f + 0.055f * mix)
                        val y = (0.58f - (contour * 0.28f * mix + shimmer) * amount).coerceIn(0.10f, 0.90f)
                        val pos = point(x, y)
                        if (i == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
                    }
                    drawPath(
                        path,
                        Brush.horizontalGradient(listOf(accent, lerp(accent, second, 0.55f), second)),
                        alpha = (1f - layer * 0.27f) * (0.35f + 0.65f * amount),
                        style = Stroke((2.2f - layer * 0.45f).dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                // Harmonic air sparkles in the upper spectrum
                repeat(6) { i ->
                    val phaseOffset = (t / (2f * PI.toFloat()) + i / 6f) % 1f
                    val x = 0.56f + 0.38f * ((i * 0.37f + sin(t + i) * 0.06f) % 1f)
                    val y = 0.72f - 0.52f * phaseOffset
                    val glowAlpha = sin(phaseOffset * PI.toFloat()).coerceIn(0f, 1f) * amount * (0.35f + 0.65f * mix)
                    if (glowAlpha > 0.02f) {
                        val pos = point(x, y)
                        drawCircle(second.copy(alpha = glowAlpha * 0.22f), 7.dp.toPx(), pos)
                        drawCircle(Color.White.copy(alpha = glowAlpha * 0.85f), 2.2.dp.toPx(), pos)
                    }
                }
            }
            Motion.Dynamics, Motion.Tempo -> repeat(4) { layer ->
                val path = Path()
                for (i in 0..120) {
                    val x = i / 120f
                    val freq = if (kind == Motion.Tempo) 12 * s.tempo.pitch else 14f
                    val wave = sin(x * freq + t + layer * .5f) * cos(5 * x - t)
                    val y = if (kind == Motion.Dynamics) tanh(wave * (1 + s.loudness.boostDb / 6)) * (1 - s.loudness.compression * .4f) else wave
                    val pos = point(x, .5f + y * .39f * amount)
                    if (i == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
                }
                drawPath(path, lerp(accent, second, layer / 3f), alpha = 1 - layer * .19f, style = Stroke(1.8.dp.toPx()))
            }
            Motion.Stereo, Motion.Surround -> {
                val stereo = kind == Motion.Stereo
                val spread = if (!stereo) 1f else if (s.spatial.mono) 0f else s.spatial.amount *
                    (if (s.spatial.mode == SpatialMode.Speakers) sin(Math.toRadians(s.spatial.speakerAngle.toDouble())).toFloat() else s.spatial.feedDb / 16 + .25f)
                repeat(if (stereo) 2 else 8) { i ->
                    val a = if (stereo) t + i * PI.toFloat() else t + i * PI.toFloat() / 4
                    val pos = point(.5f + spread * (if (stereo) (i * 2 - 1) * .34f else cos(a) * .39f) * amount, .5f + sin(a) * .31f * amount * spread)
                    val color = if (i % 2 == 0) accent else second
                    drawLine(color.copy(.5f), center, pos, 1.5.dp.toPx())
                    light(pos, color, 5.dp.toPx())
                }
                light(center, accent, 4.dp.toPx())
            }
            Motion.Volume -> {
                fun at(x: Float) = point(.06f + .88f * x, .86f - .72f * x.pow(exponent.value) * if (on) s.curve.limit else 1f)
                repeat(64) { i ->
                    val x = i / 64f
                    val pos = at(x)
                    drawLine(accent.copy(.16f), pos, Offset(pos.x, h * .86f), 2.dp.toPx())
                    drawLine(lerp(accent, second, x), pos, at(x + 1f / 64), 2.dp.toPx(), StrokeCap.Round)
                }
                light(at(s.volume), second, (5f + sin(t)).dp.toPx())
            }
        }
    }
}

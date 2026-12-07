package com.auralis.music.ui.player

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Shared 30 fps frame cadence for ambient winter snow so battery and CPU stay minimal. */
private const val SNOW_TICK_MS = 33L

@Immutable
internal data class MiniSnowFlakeSpec(
    val xFraction: Float,
    val yPhase: Float,
    val speedDpPerSec: Float,
    val radiusDp: Float,
    val baseAlpha: Float,
    val swayAmpDp: Float,
    val swayFreqRad: Float,
    val swayPhase: Float,
    val driftDpPerSec: Float,
    val haloScale: Float,
    val haloAlphaFactor: Float,
)

internal class CachedMiniSnowCap(
    val bodyPath: Path,
    val ridgePath: Path,
    val shadowPath: Path,
    val sheenPath: Path,
    val minY: Float,
    val maxY: Float,
)

private class CachedMiniCornerFrost(
    val mistBrush: Brush,
    val secondaryMistBrush: Brush,
    val primaryVeins: Path,
    val secondaryWisps: Path,
    val veinBrush: Brush,
    val speckles: List<MiniFrostSpeckle>,
)

private data class MiniFrostSpeckle(val x: Float, val y: Float, val radius: Float, val alpha: Float)

/**
 * Subtle corner frost mist and crystalline rime veins drawn inside the clipped mini-player surface,
 * behind foreground artwork, text, and buttons. Zero per-frame allocations.
 */
internal fun Modifier.winterMiniPlayerFrost(isDark: Boolean): Modifier = drawWithCache {
    val frost = buildMiniCornerFrost(size, density, isDark)
    onDrawBehind {
        if (frost != null) {
            drawRect(brush = frost.mistBrush)
            drawRect(brush = frost.secondaryMistBrush)
            drawPath(
                path = frost.primaryVeins,
                brush = frost.veinBrush,
                alpha = 0.62f,
                style = Stroke(width = 0.55.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = frost.secondaryWisps,
                brush = frost.veinBrush,
                alpha = 0.48f,
                style = Stroke(width = 0.40.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val dotColor = if (isDark) Color(0xFFEAF4FF) else Color(0xFF6B96C4)
            for (s in frost.speckles) {
                drawCircle(color = dotColor, radius = s.radius, center = Offset(s.x, s.y), alpha = s.alpha)
            }
        }
    }
}

/**
 * Sculpted organic snow accumulation along the mini-player's top border plus sparse, gently drifting
 * snow specks. Pauses completely while off-screen, backgrounded, or under reduced motion/effects.
 */
@Composable
internal fun WinterMiniPlayerOverlay(
    isDark: Boolean,
    backdropIsDark: Boolean,
    cornerRadius: Dp,
    entryBandHeight: Dp = 12.dp,
    flakeCount: Int = 16,
    modifier: Modifier = Modifier,
) {
    val onScreen = LocalMiniPlayerOnScreen.current
    val appearance = LocalAppearanceSettings.current
    val reducedMotion = LocalReducedMotion.current
    val animate = onScreen && !reducedMotion && !appearance.reduceEffects
    val timeSeconds = rememberMiniSnowClock(animate = animate)
    val flakes = remember(flakeCount) { createMiniSnowFlakes(flakeCount) }

    Spacer(
        modifier = modifier.drawWithCache {
            val cap = buildMiniSnowCap(size, cornerRadius.toPx(), density)
            val bodyBrush = if (cap != null) {
                Brush.verticalGradient(
                    colors = if (backdropIsDark) {
                        listOf(
                            Color(0xFFF9FCFF).copy(alpha = 0.96f),
                            Color(0xFFE3EEF9).copy(alpha = 0.92f),
                            Color(0xFFBDD0E6).copy(alpha = 0.84f),
                        )
                    } else {
                        listOf(
                            Color(0xFFFFFFFF).copy(alpha = 0.98f),
                            Color(0xFFDCE9F7).copy(alpha = 0.95f),
                            Color(0xFFA7C4E3).copy(alpha = 0.90f),
                        )
                    },
                    startY = cap.minY,
                    endY = cap.maxY
                )
            } else null

            onDrawBehind {
                drawMiniFallingSnow(
                    flakes = flakes,
                    timeSeconds = timeSeconds.value,
                    isDark = isDark,
                    backdropIsDark = backdropIsDark,
                    cornerRadiusPx = cornerRadius.toPx(),
                    entryBandPx = entryBandHeight.toPx()
                )
                if (cap != null && bodyBrush != null) {
                    drawPath(
                        path = cap.shadowPath,
                        color = Color.Black.copy(alpha = if (backdropIsDark) 0.28f else 0.16f)
                    )
                    drawPath(path = cap.bodyPath, brush = bodyBrush)
                    if (!backdropIsDark) {
                        drawPath(
                            path = cap.ridgePath,
                            color = Color(0xFF6B92BC).copy(alpha = 0.44f),
                            style = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    drawPath(
                        path = cap.ridgePath,
                        color = Color.White.copy(alpha = 0.95f),
                        style = Stroke(width = 0.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = cap.sheenPath,
                        color = Color.White.copy(alpha = 0.38f),
                        style = Stroke(width = 0.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }
    )
}

@Composable
private fun rememberMiniSnowClock(animate: Boolean): State<Float> {
    val time = remember { mutableFloatStateOf(1.4f) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(animate, lifecycleOwner) {
        if (!animate) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var prevNanos = 0L
            while (true) {
                delay(SNOW_TICK_MS - System.currentTimeMillis() % SNOW_TICK_MS)
                withFrameNanos { now ->
                    if (prevNanos != 0L) {
                        val dt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                        time.floatValue += dt
                    }
                    prevNanos = now
                }
            }
        }
    }
    return time
}

private fun DrawScope.drawMiniFallingSnow(
    flakes: List<MiniSnowFlakeSpec>,
    timeSeconds: Float,
    isDark: Boolean,
    backdropIsDark: Boolean,
    cornerRadiusPx: Float,
    entryBandPx: Float,
) {
    val w = size.width
    val h = size.height
    if (w <= 4f || h <= 4f) return

    val topY = -entryBandPx
    val bottomY = h - 2.dp.toPx()
    val travel = (bottomY - topY).coerceAtLeast(1f)
    val margin = 10.dp.toPx()
    val wrapW = w + margin * 2f
    val clampedR = cornerRadiusPx.coerceAtMost(minOf(w, h) * 0.5f)
    val flakeColor = if (isDark) Color(0xFFF2F7FF) else Color(0xFF4A73A1)
    val outerFlakeColor = if (backdropIsDark) Color(0xFFF2F7FF) else Color(0xFF5D85B2)

    for (i in flakes.indices) {
        val f = flakes[i]
        val speedPx = f.speedDpPerSec * density
        val progress = ((f.yPhase + (timeSeconds * speedPx) / travel) % 1f + 1f) % 1f
        val y = topY + progress * travel

        val rawX = f.xFraction * w +
            timeSeconds * f.driftDpPerSec * density +
            sin(timeSeconds * f.swayFreqRad + f.swayPhase) * f.swayAmpDp * density
        val x = ((rawX + margin) % wrapW + wrapW) % wrapW - margin
        if (x < 2f || x > w - 2f) continue

        // Keep particles inside rounded capsule bounds so none clip abruptly on rounded ends.
        if (y >= 0f && !isInsideRoundedRect(x, y, w, h, clampedR)) continue

        val topFade = smoothstep(0f, 0.22f, progress)
        val bottomFade = 1f - smoothstep(0.72f, 1f, progress)
        val cornerFade = if (clampedR > 2f && y < clampedR * 0.4f) {
            smoothstep(clampedR * 0.48f, clampedR * 1.1f, minOf(x, w - x))
        } else 1f

        val alpha = (f.baseAlpha * topFade * bottomFade * cornerFade).coerceIn(0f, 1f)
        if (alpha <= 0.01f) continue

        val radiusPx = f.radiusDp * density
        val center = Offset(x, y)
        val color = if (y < 0f) outerFlakeColor else flakeColor

        if (f.haloScale > 1f) {
            drawCircle(
                color = color,
                radius = radiusPx * f.haloScale,
                center = center,
                alpha = alpha * f.haloAlphaFactor
            )
        }
        drawCircle(color = color, radius = radiusPx, center = center, alpha = alpha)
    }
}

internal fun createMiniSnowFlakes(count: Int): List<MiniSnowFlakeSpec> {
    val rng = Random(20261207)
    return List(count.coerceAtLeast(1)) { idx ->
        val xFrac = ((idx + 0.14f + rng.nextFloat() * 0.72f) / count).coerceIn(0.04f, 0.96f)
        val tier = when {
            idx % 6 == 0 -> 2
            idx % 3 == 1 -> 1
            else -> 0
        }
        when (tier) {
            2 -> MiniSnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = 15f + rng.nextFloat() * 4.5f,
                radiusDp = 1.45f + rng.nextFloat() * 0.35f,
                baseAlpha = 0.46f + rng.nextFloat() * 0.18f,
                swayAmpDp = 3.5f + rng.nextFloat() * 3.0f,
                swayFreqRad = 0.65f + rng.nextFloat() * 0.45f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 1.5f + rng.nextFloat() * 1.8f,
                haloScale = 1.72f,
                haloAlphaFactor = 0.16f,
            )
            1 -> MiniSnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = 11f + rng.nextFloat() * 3.5f,
                radiusDp = 1.10f + rng.nextFloat() * 0.30f,
                baseAlpha = 0.30f + rng.nextFloat() * 0.15f,
                swayAmpDp = 2.8f + rng.nextFloat() * 2.5f,
                swayFreqRad = 0.55f + rng.nextFloat() * 0.45f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 1.0f + rng.nextFloat() * 1.5f,
                haloScale = 1.42f,
                haloAlphaFactor = 0.12f,
            )
            else -> MiniSnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = 7.5f + rng.nextFloat() * 3.0f,
                radiusDp = 0.78f + rng.nextFloat() * 0.25f,
                baseAlpha = 0.18f + rng.nextFloat() * 0.13f,
                swayAmpDp = 2.0f + rng.nextFloat() * 2.0f,
                swayFreqRad = 0.45f + rng.nextFloat() * 0.40f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 0.7f + rng.nextFloat() * 1.1f,
                haloScale = 1.0f,
                haloAlphaFactor = 0f,
            )
        }
    }
}

internal fun buildMiniSnowCap(size: Size, cornerRadiusPx: Float, density: Float): CachedMiniSnowCap? {
    val w = size.width
    val h = size.height
    if (w < 24f * density || h < 16f * density) return null

    val r = cornerRadiusPx.coerceIn(0f, minOf(w, h) * 0.5f)
    val startX = if (r > 2f * density) r * 0.60f else 0f
    val endX = w - startX
    val span = endX - startX
    if (span < 16f * density) return null

    val steps = (span / (2.5f * density)).roundToInt().coerceIn(24, 160)
    val taperPx = if (r > 2f * density) minOf(20f * density, span * 0.24f) else minOf(12f * density, span * 0.12f)
    val sinkPx = 1.0f * density
    val shadowDropPx = 1.35f * density
    val minHeightPx = 2.15f * density
    val maxHeightPx = 5.40f * density

    val topXs = FloatArray(steps + 1)
    val topYs = FloatArray(steps + 1)
    val botYs = FloatArray(steps + 1)
    val norms = FloatArray(steps + 1)
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY

    for (i in 0..steps) {
        val x = startX + (span * i) / steps
        val xDp = x / density
        val distEdge = minOf(x - startX, endX - x)
        val edgeEnv = smoothstep(0f, taperPx, distEdge)

        val wave = sin(xDp * 0.056f + 0.4f) * 0.42f +
            sin(xDp * 0.132f + 1.85f) * 0.30f +
            sin(xDp * 0.248f + 3.60f) * 0.18f +
            sin(xDp * 0.410f + 0.75f) * 0.10f
        val norm = (wave * 0.5f + 0.5f).coerceIn(0f, 1f)
        val macro = 0.84f + 0.16f * sin(xDp * 0.019f + 1.1f)
        val thickness = (minHeightPx + (maxHeightPx - minHeightPx) * norm * macro) * edgeEnv

        val edgeY = roundedTopEdgeY(x, w, r)
        val baseY = edgeY + sinkPx * edgeEnv
        val crestY = baseY - thickness

        topXs[i] = x
        topYs[i] = crestY
        botYs[i] = baseY
        norms[i] = norm * edgeEnv
        if (crestY < minY) minY = crestY
        if (baseY > maxY) maxY = baseY
    }

    val bodyPath = Path().apply {
        moveTo(topXs[0], topYs[0])
        for (i in 1..steps) lineTo(topXs[i], topYs[i])
        for (i in steps downTo 0) lineTo(topXs[i], botYs[i])
        close()
    }
    val ridgePath = Path().apply {
        moveTo(topXs[0], topYs[0])
        for (i in 1..steps) lineTo(topXs[i], topYs[i])
    }
    val shadowPath = Path().apply {
        moveTo(topXs[0], botYs[0])
        for (i in 1..steps) lineTo(topXs[i], botYs[i])
        for (i in steps downTo 0) {
            val edgeEnv = smoothstep(0f, taperPx, minOf(topXs[i] - startX, endX - topXs[i]))
            lineTo(topXs[i], botYs[i] + shadowDropPx * edgeEnv)
        }
        close()
    }
    val sheenPath = Path().apply {
        var drawing = false
        for (i in 2 until (steps - 1)) {
            if (norms[i] > 0.54f) {
                val y = topYs[i] + 1.0f * density
                if (!drawing) {
                    moveTo(topXs[i], y)
                    drawing = true
                } else {
                    lineTo(topXs[i], y)
                }
            } else {
                drawing = false
            }
        }
    }

    return CachedMiniSnowCap(
        bodyPath = bodyPath,
        ridgePath = ridgePath,
        shadowPath = shadowPath,
        sheenPath = sheenPath,
        minY = minY,
        maxY = maxY + 1f
    )
}

private fun buildMiniCornerFrost(size: Size, density: Float, isDark: Boolean): CachedMiniCornerFrost? {
    val w = size.width
    val h = size.height
    if (w < 48f * density || h < 24f * density) return null

    val reachW = minOf(w * 0.28f, 92f * density)
    val reachH = minOf(h * 0.88f, 54f * density)
    val mistColor = if (isDark) Color(0xFFD8ECFF) else Color(0xFF7CAAD9)
    val mistAlpha = if (isDark) 0.15f else 0.18f

    val mistBrush = Brush.radialGradient(
        colors = listOf(
            mistColor.copy(alpha = mistAlpha),
            mistColor.copy(alpha = mistAlpha * 0.42f),
            Color.Transparent
        ),
        center = Offset(w - 8f * density, 4f * density),
        radius = maxOf(reachW, reachH)
    )
    val secondaryMistBrush = Brush.radialGradient(
        colors = listOf(
            mistColor.copy(alpha = mistAlpha * 0.42f),
            Color.Transparent
        ),
        center = Offset(8f * density, 4f * density),
        radius = reachW * 0.46f
    )

    val primaryVeins = Path()
    val secondaryWisps = Path()

    fun addFrostCrystal(
        originX: Float,
        originY: Float,
        angleDeg: Float,
        lengthDp: Float,
        curveDp: Float,
        barbs: Int
    ) {
        val len = minOf(lengthDp * density, reachW * 0.45f)
        val rad = angleDeg * (PI.toFloat() / 180f)
        val dirX = cos(rad)
        val dirY = sin(rad)
        val perpX = -dirY
        val perpY = dirX
        val endX = originX + dirX * len
        val endY = originY + dirY * len
        val ctrlX = originX + dirX * (len * 0.5f) + perpX * (curveDp * density)
        val ctrlY = originY + dirY * (len * 0.5f) + perpY * (curveDp * density)

        primaryVeins.moveTo(originX, originY)
        primaryVeins.quadraticTo(ctrlX, ctrlY, endX, endY)

        for (b in 1..barbs) {
            val t = (b.toFloat() / (barbs + 1)) * 0.78f + 0.14f
            val omt = 1f - t
            val px = omt * omt * originX + 2f * omt * t * ctrlX + t * t * endX
            val py = omt * omt * originY + 2f * omt * t * ctrlY + t * t * endY
            for (side in floatArrayOf(-1f, 1f)) {
                val subRad = rad + side * 0.72f
                val subLen = len * (0.24f - t * 0.08f)
                secondaryWisps.moveTo(px, py)
                secondaryWisps.lineTo(px + cos(subRad) * subLen, py + sin(subRad) * subLen)
            }
        }
    }

    addFrostCrystal(w - 9f * density, 3f * density, 152f, 20f, 2.0f, 3)
    addFrostCrystal(w - 16f * density, 2f * density, 166f, 16f, -1.8f, 2)
    addFrostCrystal(w - 6f * density, 10f * density, 134f, 15f, 1.8f, 2)
    addFrostCrystal(w - 22f * density, 3f * density, 172f, 13f, 1.0f, 2)

    val veinAlpha = if (isDark) 0.23f else 0.24f
    val veinColor = if (isDark) Color(0xFFEBF5FF) else Color(0xFF6A97C8)
    val veinBrush = Brush.radialGradient(
        colors = listOf(
            veinColor.copy(alpha = veinAlpha),
            veinColor.copy(alpha = veinAlpha * 0.35f),
            Color.Transparent
        ),
        center = Offset(w - 8f * density, 4f * density),
        radius = maxOf(reachW * 0.45f, 28f * density)
    )

    val rng = Random(9412)
    val speckles = List(22) {
        val dx = (rng.nextFloat() * rng.nextFloat()) * minOf(reachW * 0.65f, 52f * density)
        val dy = (rng.nextFloat() * rng.nextFloat()) * minOf(reachH * 0.72f, 34f * density)
        val fade = (1f - (dx / (52f * density) * 0.6f + dy / (34f * density) * 0.4f)).coerceIn(0.12f, 1f)
        MiniFrostSpeckle(
            x = (w - 7f * density - dx).coerceIn(0f, w),
            y = (2f * density + dy).coerceIn(0f, h),
            radius = (0.36f + rng.nextFloat() * 0.50f) * density,
            alpha = (0.07f + rng.nextFloat() * 0.15f) * fade
        )
    }

    return CachedMiniCornerFrost(
        mistBrush = mistBrush,
        secondaryMistBrush = secondaryMistBrush,
        primaryVeins = primaryVeins,
        secondaryWisps = secondaryWisps,
        veinBrush = veinBrush,
        speckles = speckles
    )
}

internal fun roundedTopEdgeY(x: Float, width: Float, r: Float): Float {
    if (r <= 0.5f) return 0f
    return when {
        x < r -> {
            val dx = r - x
            r - sqrt((r * r - dx * dx).coerceAtLeast(0f))
        }
        x > width - r -> {
            val dx = x - (width - r)
            r - sqrt((r * r - dx * dx).coerceAtLeast(0f))
        }
        else -> 0f
    }
}

internal fun isInsideRoundedRect(x: Float, y: Float, width: Float, height: Float, r: Float): Boolean {
    if (x < 0f || x > width || y < 0f || y > height) return false
    if (r <= 0.5f) return true
    val cx = when {
        x < r -> r
        x > width - r -> width - r
        else -> return true
    }
    val cy = when {
        y < r -> r
        y > height - r -> height - r
        else -> return true
    }
    val dx = x - cx
    val dy = y - cy
    return dx * dx + dy * dy <= r * r
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val span = (edge1 - edge0).coerceAtLeast(1e-5f)
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

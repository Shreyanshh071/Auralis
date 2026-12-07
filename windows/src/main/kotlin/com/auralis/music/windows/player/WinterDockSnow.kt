package com.auralis.music.windows.player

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
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Shared 30 fps wall-clock cadence (matches ArtworkAura) so snow adds minimal wakeups. */
private const val SNOW_TICK_MS = 33L

@Immutable
private data class SnowFlakeSpec(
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

private class CachedSnowCap(
    val bodyPath: Path,
    val ridgePath: Path,
    val shadowPath: Path,
    val sheenPath: Path,
    val minY: Float,
    val maxY: Float,
)

private class CachedCornerFrost(
    val mistBrush: Brush,
    val secondaryMistBrush: Brush,
    val primaryVeins: Path,
    val secondaryWisps: Path,
    val veinBrush: Brush,
    val speckles: List<FrostSpeckle>,
)

private data class FrostSpeckle(val x: Float, val y: Float, val radius: Float, val alpha: Float)

/**
 * Subtle frosted rime glow + delicate crystalline corner veins drawn behind bar/pill foreground content.
 * Zero per-frame allocations: all paths and gradients are cached per container size.
 */
internal fun Modifier.winterDockFrost(isDark: Boolean): Modifier = drawWithCache {
    val frost = buildCornerFrost(size, density, isDark)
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
        // Whisper-thin frosted icy highlight along the top hairline edge.
        val rimAlpha = if (isDark) 0.14f else 0.18f
        val rimColor = if (isDark) Color(0xFFE6F2FF) else Color(0xFF7CA7D6)
        drawLine(
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                0.15f to rimColor.copy(alpha = rimAlpha * 0.65f),
                0.78f to rimColor.copy(alpha = rimAlpha),
                1f to rimColor.copy(alpha = rimAlpha * 0.35f)
            ),
            start = Offset(0f, 0.5.dp.toPx()),
            end = Offset(size.width, 0.5.dp.toPx()),
            strokeWidth = 1.dp.toPx()
        )
    }
}

/**
 * Lightweight winter snow overlay: sculpted organic snow accumulation along the top edge plus
 * sparse, gently drifting snowflakes over the music player dock.
 *
 * Uses closed-form time evaluation in the draw phase (zero per-frame allocations or recompositions)
 * and pauses completely when [active] is false or [reducedMotion] is enabled.
 */
@Composable
internal fun WinterDockSnowOverlay(
    isDark: Boolean,
    backdropIsDark: Boolean = isDark,
    active: Boolean = true,
    reducedMotion: Boolean = false,
    cornerRadius: Dp = 0.dp,
    entryBandHeight: Dp = 7.dp,
    flakeCount: Int = 26,
    modifier: Modifier = Modifier,
) {
    val timeSeconds = rememberWinterSnowClock(animate = active && !reducedMotion)
    val flakes = remember(flakeCount) { createSnowFlakes(flakeCount) }

    Spacer(
        modifier = modifier.drawWithCache {
            val cap = buildSnowCap(size, cornerRadius.toPx(), density)
            val bodyBrush = if (cap != null) {
                Brush.verticalGradient(
                    colors = if (backdropIsDark) {
                        listOf(
                            Color(0xFFF9FCFF).copy(alpha = 0.96f),
                            Color(0xFFE3EEF9).copy(alpha = 0.92f),
                            Color(0xFFBDD0E6).copy(alpha = 0.85f),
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
                // 1. Gentle sparse snowfall across the player & immediate top entry airspace.
                drawFallingSnow(
                    flakes = flakes,
                    timeSeconds = timeSeconds.value,
                    isDark = isDark,
                    backdropIsDark = backdropIsDark,
                    cornerRadiusPx = cornerRadius.toPx(),
                    entryBandPx = entryBandHeight.toPx()
                )
                // 2. Sculpted organic snow bank settled on the top border.
                if (cap != null && bodyBrush != null) {
                    // Subtle underside contact shadow grounds the snow on the dock border.
                    drawPath(
                        path = cap.shadowPath,
                        color = Color.Black.copy(alpha = if (backdropIsDark) 0.30f else 0.16f)
                    )
                    drawPath(path = cap.bodyPath, brush = bodyBrush)
                    // Delicate sunlit/moonlit top ridge highlight; cool glacial outline in light mode.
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
                        style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(
                        path = cap.sheenPath,
                        color = Color.White.copy(alpha = 0.38f),
                        style = Stroke(width = 0.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }
    )
}

@Composable
private fun rememberWinterSnowClock(animate: Boolean): State<Float> {
    val time = remember { mutableFloatStateOf(1.4f) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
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
    return time
}

private fun DrawScope.drawFallingSnow(
    flakes: List<SnowFlakeSpec>,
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
    val margin = 12.dp.toPx()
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

        // Fade smoothly in at the top entry band and dissolve softly near the bottom edge.
        val topFade = smoothstep(0f, 0.22f, progress)
        val bottomFade = 1f - smoothstep(0.72f, 1f, progress)
        // Above a rounded pill, keep snowflakes within the rounded top span rather than floating off corners.
        val cornerFade = if (clampedR > 2f && y < clampedR * 0.4f) {
            val leftDist = x
            val rightDist = w - x
            smoothstep(clampedR * 0.45f, clampedR * 1.1f, minOf(leftDist, rightDist))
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

private fun createSnowFlakes(count: Int): List<SnowFlakeSpec> {
    val rng = Random(20261207)
    return List(count.coerceAtLeast(1)) { idx ->
        // Stratified horizontal placement prevents awkward empty gaps or clumps.
        val xFrac = ((idx + 0.12f + rng.nextFloat() * 0.76f) / count).coerceIn(0.02f, 0.98f)
        val tier = when {
            idx % 6 == 0 -> 2 // near
            idx % 3 == 1 -> 1 // mid
            else -> 0         // far
        }
        when (tier) {
            2 -> SnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = 17f + rng.nextFloat() * 5f,
                radiusDp = 1.60f + rng.nextFloat() * 0.40f,
                baseAlpha = 0.48f + rng.nextFloat() * 0.18f,
                swayAmpDp = 4.0f + rng.nextFloat() * 3.5f,
                swayFreqRad = 0.65f + rng.nextFloat() * 0.45f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 1.8f + rng.nextFloat() * 2.2f,
                haloScale = 1.75f,
                haloAlphaFactor = 0.16f,
            )
            1 -> SnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = 12.5f + rng.nextFloat() * 4f,
                radiusDp = 1.20f + rng.nextFloat() * 0.35f,
                baseAlpha = 0.32f + rng.nextFloat() * 0.15f,
                swayAmpDp = 3.0f + rng.nextFloat() * 3.0f,
                swayFreqRad = 0.55f + rng.nextFloat() * 0.45f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 1.2f + rng.nextFloat() * 1.8f,
                haloScale = 1.45f,
                haloAlphaFactor = 0.12f,
            )
            else -> SnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = 8.5f + rng.nextFloat() * 3.5f,
                radiusDp = 0.80f + rng.nextFloat() * 0.28f,
                baseAlpha = 0.18f + rng.nextFloat() * 0.14f,
                swayAmpDp = 2.0f + rng.nextFloat() * 2.5f,
                swayFreqRad = 0.45f + rng.nextFloat() * 0.40f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 0.8f + rng.nextFloat() * 1.2f,
                haloScale = 1.0f,
                haloAlphaFactor = 0f,
            )
        }
    }
}

private fun buildSnowCap(size: Size, cornerRadiusPx: Float, density: Float): CachedSnowCap? {
    val w = size.width
    val h = size.height
    if (w < 24f * density || h < 16f * density) return null

    val r = cornerRadiusPx.coerceIn(0f, minOf(w, h) * 0.5f)
    val startX = if (r > 2f * density) r * 0.58f else 0f
    val endX = w - startX
    val span = endX - startX
    if (span < 18f * density) return null

    val steps = (span / (2.5f * density)).roundToInt().coerceIn(28, 220)
    val taperPx = if (r > 2f * density) minOf(22f * density, span * 0.24f) else minOf(12f * density, span * 0.08f)
    val sinkPx = 1.0f * density
    val shadowDropPx = 1.45f * density
    val minHeightPx = 2.35f * density
    val maxHeightPx = 6.20f * density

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

        // Asymmetric multi-harmonic wave in logical dp so drifts keep physical scale at any width.
        val wave = sin(xDp * 0.052f + 0.4f) * 0.42f +
            sin(xDp * 0.123f + 1.85f) * 0.30f +
            sin(xDp * 0.237f + 3.60f) * 0.18f +
            sin(xDp * 0.395f + 0.75f) * 0.10f
        val norm = (wave * 0.5f + 0.5f).coerceIn(0f, 1f)
        // Subtle gentle macro drift swell so left/center/right aren't uniform.
        val macro = 0.84f + 0.16f * sin(xDp * 0.017f + 1.1f)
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
                val y = topYs[i] + 1.1f * density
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

    return CachedSnowCap(
        bodyPath = bodyPath,
        ridgePath = ridgePath,
        shadowPath = shadowPath,
        sheenPath = sheenPath,
        minY = minY,
        maxY = maxY + 1f
    )
}

private fun buildCornerFrost(size: Size, density: Float, isDark: Boolean): CachedCornerFrost? {
    val w = size.width
    val h = size.height
    if (w < 48f * density || h < 24f * density) return null

    val reachW = minOf(w * 0.25f, 128f * density)
    val reachH = minOf(h * 0.92f, 72f * density)
    val mistColor = if (isDark) Color(0xFFD8ECFF) else Color(0xFF7CAAD9)
    val mistAlpha = if (isDark) 0.16f else 0.19f

    val mistBrush = Brush.radialGradient(
        colors = listOf(
            mistColor.copy(alpha = mistAlpha),
            mistColor.copy(alpha = mistAlpha * 0.42f),
            Color.Transparent
        ),
        center = Offset(w - 4f * density, 2f * density),
        radius = maxOf(reachW, reachH)
    )
    val secondaryMistBrush = Brush.radialGradient(
        colors = listOf(
            mistColor.copy(alpha = mistAlpha * 0.45f),
            Color.Transparent
        ),
        center = Offset(4f * density, 2f * density),
        radius = reachW * 0.48f
    )

    val primaryVeins = Path()
    val secondaryWisps = Path()

    // Short, feathered crystalline rime needles clustered near the top-right corner edge.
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

    addFrostCrystal(w - 5f * density, 2f * density, 150f, 24f, 2.5f, 3)
    addFrostCrystal(w - 13f * density, 2f * density, 165f, 20f, -2.0f, 3)
    addFrostCrystal(w - 3f * density, 9f * density, 132f, 18f, 2.0f, 2)
    addFrostCrystal(w - 22f * density, 2f * density, 172f, 16f, 1.2f, 2)
    addFrostCrystal(w - 4f * density, 18f * density, 124f, 14f, -1.5f, 2)

    val veinAlpha = if (isDark) 0.24f else 0.25f
    val veinColor = if (isDark) Color(0xFFEBF5FF) else Color(0xFF6A97C8)
    val veinBrush = Brush.radialGradient(
        colors = listOf(
            veinColor.copy(alpha = veinAlpha),
            veinColor.copy(alpha = veinAlpha * 0.35f),
            Color.Transparent
        ),
        center = Offset(w - 4f * density, 3f * density),
        radius = maxOf(reachW * 0.45f, 32f * density)
    )

    val rng = Random(9412)
    val speckles = List(26) {
        val dx = (rng.nextFloat() * rng.nextFloat()) * minOf(reachW * 0.70f, 68f * density)
        val dy = (rng.nextFloat() * rng.nextFloat()) * minOf(reachH * 0.78f, 44f * density)
        val fade = (1f - (dx / (68f * density) * 0.6f + dy / (44f * density) * 0.4f)).coerceIn(0.12f, 1f)
        FrostSpeckle(
            x = (w - 3f * density - dx).coerceIn(0f, w),
            y = (2f * density + dy).coerceIn(0f, h),
            radius = (0.38f + rng.nextFloat() * 0.55f) * density,
            alpha = (0.07f + rng.nextFloat() * 0.16f) * fade
        )
    }

    return CachedCornerFrost(
        mistBrush = mistBrush,
        secondaryMistBrush = secondaryMistBrush,
        primaryVeins = primaryVeins,
        secondaryWisps = secondaryWisps,
        veinBrush = veinBrush,
        speckles = speckles
    )
}

private fun roundedTopEdgeY(x: Float, width: Float, r: Float): Float {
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

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val span = (edge1 - edge0).coerceAtLeast(1e-5f)
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

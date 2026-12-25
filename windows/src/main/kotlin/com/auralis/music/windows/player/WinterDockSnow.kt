package com.auralis.music.windows.player

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Shared 30 fps wall-clock cadence (matches ArtworkAura) so snow adds minimal wakeups. */
private const val SNOW_TICK_MS = 33L

internal enum class FrostCorner { TOP_RIGHT, TOP_LEFT }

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

private class CachedCornerFrost3D(
    val mistBrush: Brush,
    val primaryShadowCracks: Path,
    val primaryCracks: Path,
    val secondaryCracks: Path,
    val tertiaryCracks: Path,
    val crackBrush: Brush,
    val shadowDots: List<Offset>,
    val midDots: List<Offset>,
    val glintDots: List<Offset>,
    val rimHighlightPath: Path,
    val rimHighlightBrush: Brush,
)

/**
 * 3D shattered-ice corner frost with curved-border awareness, branching crystal fracture lines,
 * etched relief shadow, and batched hoarfrost stipple. Pre-cached once in [drawWithCache].
 */
@Composable
internal fun Modifier.winterDockFrost(
    isDark: Boolean,
    corner: FrostCorner = FrostCorner.TOP_RIGHT,
    strength: Float = 0.85f,
    cornerRadius: Dp = 0.dp,
): Modifier = then(remember(isDark, corner, strength, cornerRadius) {
    // Reusing the modifier preserves the cached raster across route recompositions.
    Modifier.frostTile(isDark, corner, strength, cornerRadius)
})

private data class FrostTileCacheKey(
    val width: Int,
    val height: Int,
    val densityBits: Int,
    val isDark: Boolean,
    val corner: FrostCorner,
    val strengthBucket: Int,
    val radiusBits: Int,
)

private object FrostTileCache {
    private const val MAX_ENTRIES = 12
    private val map = object : LinkedHashMap<FrostTileCacheKey, ImageBitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FrostTileCacheKey, ImageBitmap>): Boolean = size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: FrostTileCacheKey): ImageBitmap? = map[key]

    @Synchronized
    fun put(key: FrostTileCacheKey, bitmap: ImageBitmap) {
        map[key] = bitmap
    }
}

private fun Modifier.frostTile(
    isDark: Boolean, corner: FrostCorner, strength: Float, cornerRadius: Dp
): Modifier = drawWithCache {
    if (com.auralis.music.windows.dev.PerfFlags.off("snow")) return@drawWithCache onDrawBehind {}
    val s = strength.coerceIn(0.15f, 1.35f)
    // The artwork never reaches beyond the corner. Cache the finished pixels so sidebar toggles
    // and resizes reuse the pre-rasterized texture without stroking paths or 480 dots again.
    val width = minOf(size.width.roundToInt(), 340.dp.roundToPx()).coerceAtLeast(1)
    val height = minOf(size.height.roundToInt(), 180.dp.roundToPx()).coerceAtLeast(1)
    val cornerRadiusPx = cornerRadius.toPx()
    val cacheKey = FrostTileCacheKey(
        width = width,
        height = height,
        densityBits = density.toRawBits(),
        isDark = isDark,
        corner = corner,
        strengthBucket = (s * 100f).roundToInt(),
        radiusBits = cornerRadiusPx.toRawBits(),
    )
    val cachedBitmap = FrostTileCache.get(cacheKey)
    val bitmap = if (cachedBitmap != null) {
        cachedBitmap
    } else {
        val tile = Size(width.toFloat(), height.toFloat())
        val frost = buildCornerFrost3D(tile, density, isDark, corner, s, cornerRadiusPx)
            ?: return@drawWithCache onDrawBehind {}
        val created = ImageBitmap(width, height)
        CanvasDrawScope().draw(this, layoutDirection, Canvas(created), tile) {

            drawRect(brush = frost.mistBrush)

            // Etched 3D underside shadow beneath major fracture lines.
            val shadowColor = if (isDark) {
                Color(0xFF040A14).copy(alpha = (0.58f * s).coerceIn(0f, 0.85f))
            } else {
                Color(0xFF284970).copy(alpha = (0.34f * s).coerceIn(0f, 0.65f))
            }
            drawPath(
                path = frost.primaryShadowCracks,
                color = shadowColor,
                style = Stroke(width = 0.92.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = frost.primaryCracks,
                brush = frost.crackBrush,
                style = Stroke(width = 0.80.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = frost.secondaryCracks,
                brush = frost.crackBrush,
                alpha = 0.72f,
                style = Stroke(width = 0.55.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = frost.tertiaryCracks,
                brush = frost.crackBrush,
                alpha = 0.46f,
                style = Stroke(width = 0.36.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Batched hoarfrost micro-crystal grain in 3 depth tiers (3 Skia drawPoints calls total).
            if (frost.shadowDots.isNotEmpty()) {
                val dotShadow = if (isDark) Color(0xFF6B9FD4).copy(alpha = (0.24f * s).coerceIn(0f, 0.50f))
                else Color(0xFF3E6A99).copy(alpha = (0.22f * s).coerceIn(0f, 0.48f))
                drawPoints(frost.shadowDots, PointMode.Points, dotShadow, strokeWidth = 0.95.dp.toPx(), cap = StrokeCap.Round)
            }
            if (frost.midDots.isNotEmpty()) {
                val dotMid = if (isDark) Color(0xFFDCEBFF).copy(alpha = (0.36f * s).coerceIn(0f, 0.62f))
                else Color(0xFF5683B5).copy(alpha = (0.28f * s).coerceIn(0f, 0.52f))
                drawPoints(frost.midDots, PointMode.Points, dotMid, strokeWidth = 0.80.dp.toPx(), cap = StrokeCap.Round)
            }
            if (frost.glintDots.isNotEmpty()) {
                val dotGlint = if (isDark) Color.White.copy(alpha = (0.64f * s).coerceIn(0f, 0.88f))
                else Color(0xFFFFFFFF).copy(alpha = (0.58f * s).coerceIn(0f, 0.84f))
                drawPoints(frost.glintDots, PointMode.Points, dotGlint, strokeWidth = 1.00.dp.toPx(), cap = StrokeCap.Round)
            }

            // Specular icy highlight hugging the rounded corner & border rim.
            drawPath(
                path = frost.rimHighlightPath,
                brush = frost.rimHighlightBrush,
                style = Stroke(width = 0.95.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
        created.asSkiaBitmap().setImmutable()
        created.prepareToDraw()
        FrostTileCache.put(cacheKey, created)
        created
    }
    val offset = if (corner == FrostCorner.TOP_LEFT) IntOffset.Zero else IntOffset(size.width.roundToInt() - width, 0)
    onDrawBehind { drawImage(bitmap, dstOffset = offset) }
}

/**
 * App-wide gentle ambient snowfall across the entire desktop window.
 * Uses closed-form time evaluation on a shared 33 ms grid (zero per-frame allocations or
 * recompositions) and pauses immediately when [active] is false or [reducedMotion] is enabled.
 */
@Composable
internal fun WinterAppSnowOverlay(
    isDark: Boolean,
    active: Boolean = true,
    reducedMotion: Boolean = false,
    flakeCount: Int = 185,
    modifier: Modifier = Modifier,
) {
    if (reducedMotion || com.auralis.music.windows.dev.PerfFlags.off("snow")) return
    val transientPaused = com.auralis.music.ui.player.LocalTransientVisualsPaused.current
    val covered = com.auralis.music.windows.media.WindowOcclusion.covered.value
    val quality = com.auralis.music.windows.AdaptiveRenderQuality.profile
    val effectiveFlakeCount = (flakeCount * quality.snowFlakeScale).roundToInt().coerceAtLeast(1)
    val timeSeconds = rememberWinterSnowClock(animate = active && !covered, paused = transientPaused, tickMs = quality.snowTickMs)
    val flakes = remember(effectiveFlakeCount) { createSnowFlakes(effectiveFlakeCount, appWide = true) }

    Spacer(
        modifier = modifier.graphicsLayer {}.drawWithCache {
            onDrawBehind {
                drawFallingSnow(
                    flakes = flakes,
                    timeSeconds = timeSeconds.value,
                    isDark = isDark,
                    backdropIsDark = isDark,
                    cornerRadiusPx = 0f,
                    entryBandPx = 0f,
                    appWide = true
                )
            }
        }
    )
}

/**
 * Sculpted organic snow accumulation along the top border of a dock/bar, with optional local snowfall
 * (set [showFallingSnow] = false when [WinterAppSnowOverlay] already covers the window).
 */
@Composable
internal fun WinterDockSnowOverlay(
    isDark: Boolean,
    backdropIsDark: Boolean = isDark,
    active: Boolean = true,
    reducedMotion: Boolean = false,
    showFallingSnow: Boolean = true,
    cornerRadius: Dp = 0.dp,
    entryBandHeight: Dp = 7.dp,
    flakeCount: Int = 28,
    modifier: Modifier = Modifier,
) {
    val transientPaused = com.auralis.music.ui.player.LocalTransientVisualsPaused.current
    val covered = com.auralis.music.windows.media.WindowOcclusion.covered.value
    val quality = com.auralis.music.windows.AdaptiveRenderQuality.profile
    val snowEnabled = showFallingSnow && !com.auralis.music.windows.dev.PerfFlags.off("snow")
    val effectiveFlakeCount = (flakeCount * quality.snowFlakeScale).roundToInt().coerceAtLeast(1)
    val timeSeconds = if (snowEnabled) {
        rememberWinterSnowClock(animate = active && !reducedMotion && !covered, paused = transientPaused, tickMs = quality.snowTickMs)
    } else null
    val flakes = remember(effectiveFlakeCount, snowEnabled) {
        if (snowEnabled) createSnowFlakes(effectiveFlakeCount, appWide = false) else emptyList()
    }

    Spacer(
        modifier = modifier.graphicsLayer {}.drawWithCache {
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
                if (showFallingSnow && timeSeconds != null) {
                    drawFallingSnow(
                        flakes = flakes,
                        timeSeconds = timeSeconds.value,
                        isDark = isDark,
                        backdropIsDark = backdropIsDark,
                        cornerRadiusPx = cornerRadius.toPx(),
                        entryBandPx = entryBandHeight.toPx(),
                        appWide = false
                    )
                }
                if (cap != null && bodyBrush != null) {
                    drawPath(
                        path = cap.shadowPath,
                        color = Color.Black.copy(alpha = if (backdropIsDark) 0.30f else 0.16f)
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
private fun rememberWinterSnowClock(
    animate: Boolean,
    paused: State<Boolean> = remember { mutableStateOf(false) },
    tickMs: Long = SNOW_TICK_MS,
): State<Float> {
    val time = remember { mutableFloatStateOf(1.4f) }
    LaunchedEffect(animate, paused, tickMs) {
        if (!animate) return@LaunchedEffect
        val cadenceMs = tickMs.coerceAtLeast(SNOW_TICK_MS)
        var prevNanos = 0L
        while (true) {
            if (paused.value) {
                prevNanos = 0L
                snapshotFlow { paused.value }.first { !it }
            }
            delay(cadenceMs - System.currentTimeMillis() % cadenceMs)
            if (paused.value) continue
            withFrameNanos { now ->
                if (prevNanos != 0L) {
                    val dt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.08f)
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
    appWide: Boolean,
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
    val flakeColor = if (isDark) Color(0xFFF4F8FF) else Color(0xFF4772A3)
    val outerFlakeColor = if (backdropIsDark) Color(0xFFF4F8FF) else Color(0xFF5681B0)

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

        val topFade = smoothstep(0f, if (appWide) 0.045f else 0.20f, progress)
        val bottomFade = 1f - smoothstep(if (appWide) 0.92f else 0.74f, 1f, progress)
        val cornerFade = if (clampedR > 2f && y < clampedR * 0.4f) {
            smoothstep(clampedR * 0.45f, clampedR * 1.1f, minOf(x, w - x))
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

private fun createSnowFlakes(count: Int, appWide: Boolean): List<SnowFlakeSpec> {
    val rng = Random(if (appWide) 20261208 else 20261207)
    val alphaScale = if (appWide) 0.92f else 1.0f
    return List(count.coerceAtLeast(1)) { idx ->
        val xFrac = ((idx + 0.12f + rng.nextFloat() * 0.76f) / count).coerceIn(0.02f, 0.98f)
        val tier = when {
            idx % 5 == 0 -> 2
            idx % 2 == 0 -> 1
            else -> 0
        }
        when (tier) {
            2 -> SnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = (if (appWide) 20f else 17.5f) + rng.nextFloat() * 6f,
                radiusDp = 1.65f + rng.nextFloat() * 0.50f,
                baseAlpha = (0.62f + rng.nextFloat() * 0.22f) * alphaScale,
                swayAmpDp = 5.5f + rng.nextFloat() * 4.5f,
                swayFreqRad = 0.60f + rng.nextFloat() * 0.42f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 2.1f + rng.nextFloat() * 2.4f,
                haloScale = 1.42f,
                haloAlphaFactor = 0.24f,
            )
            1 -> SnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = (if (appWide) 14.5f else 12.5f) + rng.nextFloat() * 4.5f,
                radiusDp = 1.15f + rng.nextFloat() * 0.35f,
                baseAlpha = (0.45f + rng.nextFloat() * 0.18f) * alphaScale,
                swayAmpDp = 3.8f + rng.nextFloat() * 3.2f,
                swayFreqRad = 0.50f + rng.nextFloat() * 0.40f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 1.3f + rng.nextFloat() * 1.9f,
                haloScale = 1.32f,
                haloAlphaFactor = 0.18f,
            )
            else -> SnowFlakeSpec(
                xFraction = xFrac,
                yPhase = rng.nextFloat(),
                speedDpPerSec = (if (appWide) 9.5f else 8.5f) + rng.nextFloat() * 3.5f,
                radiusDp = 0.82f + rng.nextFloat() * 0.28f,
                baseAlpha = (0.28f + rng.nextFloat() * 0.14f) * alphaScale,
                swayAmpDp = 2.4f + rng.nextFloat() * 2.4f,
                swayFreqRad = 0.42f + rng.nextFloat() * 0.35f,
                swayPhase = rng.nextFloat() * (2f * PI.toFloat()),
                driftDpPerSec = 0.8f + rng.nextFloat() * 1.3f,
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

        val wave = sin(xDp * 0.052f + 0.4f) * 0.42f +
            sin(xDp * 0.123f + 1.85f) * 0.30f +
            sin(xDp * 0.237f + 3.60f) * 0.18f +
            sin(xDp * 0.395f + 0.75f) * 0.10f
        val norm = (wave * 0.5f + 0.5f).coerceIn(0f, 1f)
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

private fun buildCornerFrost3D(
    size: Size,
    density: Float,
    isDark: Boolean,
    corner: FrostCorner,
    strength: Float,
    cornerRadiusPx: Float,
): CachedCornerFrost3D? {
    val w = size.width
    val h = size.height
    if (w < 44f * density || h < 24f * density) return null

    val r = cornerRadiusPx.coerceIn(0f, minOf(w, h) * 0.46f)
    val isLeft = corner == FrostCorner.TOP_LEFT
    fun mapX(distFromEdgeX: Float): Float = if (isLeft) distFromEdgeX else (w - distFromEdgeX)
    fun mapAngle(degTopRight: Float): Float = if (isLeft) (180f - degTopRight) else degTopRight

    // Place the radial corner origin right along the visible inner arc apex so rounded corners never clip it.
    val apexIn = if (r > 1f) r * (1f - 0.70710677f) + 2.5f * density else 3.0f * density
    val cornerCenter = Offset(mapX(apexIn), apexIn)

    val reachW = minOf(w * 0.45f, 148f * density)
    val reachH = minOf(h * 0.88f, 76f * density)
    val mistRadius = maxOf(reachW * 0.85f, reachH * 1.15f)

    val mistColor = if (isDark) Color(0xFFCEE6FF) else Color(0xFF6B9DD1)
    val mistAlpha = (if (isDark) 0.19f else 0.17f) * strength
    val mistBrush = Brush.radialGradient(
        colors = listOf(
            mistColor.copy(alpha = mistAlpha.coerceIn(0f, 0.40f)),
            mistColor.copy(alpha = (mistAlpha * 0.40f).coerceIn(0f, 0.25f)),
            Color.Transparent
        ),
        center = cornerCenter,
        radius = mistRadius
    )

    val primaryShadowCracks = Path()
    val primaryCracks = Path()
    val secondaryCracks = Path()
    val tertiaryCracks = Path()
    val rng = Random(20261209)
    val shadowDx = (if (isLeft) -0.46f else 0.46f) * density
    val shadowDy = 0.56f * density

    fun clampX(x: Float) = x.coerceIn(1.2f, w - 1.2f)
    fun clampY(y: Float) = y.coerceIn(1.2f, h - 1.2f)

    fun growCrack(
        ox: Float,
        oy: Float,
        angleDeg: Float,
        lengthPx: Float,
        segments: Int,
        depth: Int,
    ) {
        var cx = clampX(ox)
        var cy = clampY(oy)
        var curAngle = mapAngle(angleDeg) * (PI.toFloat() / 180f)
        val segLen = (lengthPx / segments.coerceAtLeast(1)).coerceAtLeast(1.5f * density)

        val targetPath = when (depth) {
            0 -> primaryCracks
            1 -> secondaryCracks
            else -> tertiaryCracks
        }
        targetPath.moveTo(cx, cy)
        if (depth == 0) primaryShadowCracks.moveTo(cx + shadowDx, cy + shadowDy)

        for (sIdx in 0 until segments) {
            curAngle += (rng.nextFloat() - 0.5f) * (if (depth == 0) 0.34f else 0.44f)
            val step = segLen * (0.78f + rng.nextFloat() * 0.44f)
            val nx = clampX(cx + cos(curAngle) * step)
            val ny = clampY(cy + sin(curAngle) * step)
            targetPath.lineTo(nx, ny)
            if (depth == 0) primaryShadowCracks.lineTo(nx + shadowDx, ny + shadowDy)

            if (depth == 0 && sIdx < segments - 1) {
                val side = if (rng.nextBoolean()) 1f else -1f
                val branchDeg = angleDeg + side * (26f + rng.nextFloat() * 24f)
                growCrack(
                    ox = nx,
                    oy = ny,
                    angleDeg = branchDeg,
                    lengthPx = lengthPx * (0.42f + rng.nextFloat() * 0.20f),
                    segments = 2,
                    depth = 1
                )
                if (rng.nextFloat() < 0.55f) {
                    val altDeg = angleDeg - side * (34f + rng.nextFloat() * 26f)
                    growCrack(
                        ox = nx,
                        oy = ny,
                        angleDeg = altDeg,
                        lengthPx = lengthPx * 0.30f,
                        segments = 2,
                        depth = 2
                    )
                }
            } else if (depth == 1 && sIdx == 0 && rng.nextFloat() < 0.72f) {
                val side = if (rng.nextBoolean()) 1f else -1f
                growCrack(
                    ox = nx,
                    oy = ny,
                    angleDeg = angleDeg + side * (32f + rng.nextFloat() * 24f),
                    lengthPx = lengthPx * 0.48f,
                    segments = 1,
                    depth = 2
                )
            }
            cx = nx
            cy = ny
        }
    }

    // Helper returning inner rim coordinates along rounded arc (phi in 0..PI/2).
    fun arcRimPoint(phi: Float, insetPx: Float): Pair<Float, Float> {
        val effR = (r - insetPx).coerceAtLeast(0f)
        val distX = if (r > 1f) (insetPx + effR * (1f - sin(phi))) else insetPx
        val y = if (r > 1f) (insetPx + effR * (1f - cos(phi))) else insetPx
        return distX to y
    }

    val inset = 1.2f * density
    // 1. Shattered-ice rays radiating cleanly inward from the curved corner arc without tangling at the center.
    val cornerNodes = ArrayList<Pair<Float, Float>>(8)
    val arcCrackCount = 7
    for (i in 0 until arcCrackCount) {
        val phi = ((i + 0.35f + rng.nextFloat() * 0.3f) / arcCrackCount) * (PI.toFloat() * 0.5f)
        val (distX, y) = arcRimPoint(phi, inset)
        val normalDeg = 90f + phi * (180f / PI.toFloat())
        val angle = normalDeg + (rng.nextFloat() - 0.5f) * 24f
        val len = minOf((15f + rng.nextFloat() * 18f) * density, minOf(w, h) * 0.42f)
        growCrack(mapX(distX), y, angle, len, segments = 3, depth = 0)
        val rad = mapAngle(angle) * (PI.toFloat() / 180f)
        val frac = 0.32f + rng.nextFloat() * 0.24f
        cornerNodes.add(clampX(mapX(distX) + cos(rad) * len * frac) to clampY(y + sin(rad) * len * frac))
    }

    // 2. Subtle polygonal ice fracture bridges linking neighboring rays near the corner rim.
    for (i in 0 until cornerNodes.lastIndex) {
        if (i % 2 == 1 && rng.nextFloat() < 0.45f) continue
        val (x1, y1) = cornerNodes[i]
        val (x2, y2) = cornerNodes[i + 1]
        secondaryCracks.moveTo(x1, y1)
        val mx = (x1 + x2) * 0.5f + (rng.nextFloat() - 0.5f) * 2.5f * density
        val my = (y1 + y2) * 0.5f + (rng.nextFloat() - 0.5f) * 2.5f * density
        secondaryCracks.lineTo(mx, my)
        secondaryCracks.lineTo(x2, y2)
    }

    // 3. Top-border stress fractures tapering along the top edge away from the corner.
    val topStartDist = r + 3.5f * density
    val topEndDist = maxOf(topStartDist + 10f * density, reachW)
    val topFringeCount = 13
    for (i in 0 until topFringeCount) {
        val t = (i + 0.15f + rng.nextFloat() * 0.70f) / topFringeCount
        val distX = topStartDist + (topEndDist - topStartDist) * t.pow(1.12f)
        val len = ((1f - t * 0.62f) * (16f + rng.nextFloat() * 14f)) * density
        val angle = 90f + (rng.nextFloat() - 0.42f) * 56f
        growCrack(mapX(distX), inset, angle, len, segments = if (t < 0.55f) 3 else 2, depth = if (i % 3 == 2) 1 else 0)
    }

    // 4. Vertical side-border stress fractures tapering down from the corner.
    val sideStartY = r + 3.5f * density
    val sideEndY = maxOf(sideStartY + 8f * density, reachH)
    val sideFringeCount = 8
    for (i in 0 until sideFringeCount) {
        val t = (i + 0.15f + rng.nextFloat() * 0.70f) / sideFringeCount
        val y = sideStartY + (sideEndY - sideStartY) * t.pow(1.08f)
        val len = ((1f - t * 0.58f) * (14f + rng.nextFloat() * 12f)) * density
        val angle = 180f + (rng.nextFloat() - 0.55f) * 50f
        growCrack(mapX(inset), y, angle, len, segments = if (t < 0.6f) 3 else 2, depth = if (i % 3 == 2) 1 else 0)
    }

    val crackAlpha = (if (isDark) 0.64f else 0.50f) * strength
    val crackColor = if (isDark) Color(0xFFF3F8FF) else Color(0xFF3E6C9E)
    val crackRadius = maxOf(reachW * 0.92f, reachH * 1.1f)
    val crackBrush = Brush.radialGradient(
        colors = listOf(
            crackColor.copy(alpha = crackAlpha.coerceIn(0f, 0.92f)),
            crackColor.copy(alpha = (crackAlpha * 0.56f).coerceIn(0f, 0.75f)),
            crackColor.copy(alpha = (crackAlpha * 0.14f).coerceIn(0f, 0.40f)),
            Color.Transparent
        ),
        center = cornerCenter,
        radius = crackRadius
    )

    // 5. Dense crystalline hoarfrost grain (480 batched points: corner pocket + top/side rim band + fade).
    val dotRng = Random(20261211)
    val shadowDots = ArrayList<Offset>(140)
    val midDots = ArrayList<Offset>(220)
    val glintDots = ArrayList<Offset>(120)

    repeat(480) { idx ->
        val mode = idx % 10
        val ptDistX: Float
        val ptY: Float
        when {
            // 40%: curved corner pocket hugging the exact arc
            mode < 4 -> {
                val phi = dotRng.nextFloat() * (PI.toFloat() * 0.5f)
                val (ax, ay) = arcRimPoint(phi, inset)
                val inward = dotRng.nextFloat().pow(1.65f) * minOf(38f * density, minOf(w, h) * 0.6f)
                ptDistX = ax + sin(phi) * inward + (dotRng.nextFloat() - 0.5f) * 4f * density
                ptY = ay + cos(phi) * inward + (dotRng.nextFloat() - 0.5f) * 4f * density
            }
            // 35%: top border hoarfrost fringe
            mode < 7 -> {
                val u = dotRng.nextFloat().pow(1.35f)
                ptDistX = r * 0.4f + u * reachW * 0.92f
                ptY = inset + dotRng.nextFloat().pow(1.75f) * (20f * density * (1f - u * 0.55f))
            }
            // 25%: vertical side border + soft scatter fade
            else -> {
                val v = dotRng.nextFloat().pow(1.35f)
                ptDistX = inset + dotRng.nextFloat().pow(1.75f) * (20f * density * (1f - v * 0.55f))
                ptY = r * 0.4f + v * reachH * 0.92f
            }
        }
        val px = clampX(mapX(ptDistX))
        val py = clampY(ptY)
        val pt = Offset(px, py)
        when {
            idx % 5 == 0 -> glintDots.add(pt)
            idx % 3 == 0 -> shadowDots.add(Offset(clampX(px + shadowDx * 0.7f), clampY(py + shadowDy * 0.7f)))
            else -> midDots.add(pt)
        }
    }

    // 6. Specular icy rim path curving seamlessly around the top border, corner arc, and side border.
    val rimInset = 0.75f * density
    val rimTopEnd = minOf(w * 0.48f, reachW)
    val rimSideEnd = minOf(h * 0.85f, reachH)
    val rimHighlightPath = Path().apply {
        moveTo(clampX(mapX(rimTopEnd)), rimInset)
        if (r > 1.5f) {
            lineTo(clampX(mapX(r)), rimInset)
            val arcSteps = 10
            for (k in 1..arcSteps) {
                val phi = (k.toFloat() / arcSteps) * (PI.toFloat() * 0.5f)
                val (ax, ay) = arcRimPoint(phi, rimInset)
                lineTo(clampX(mapX(ax)), clampY(ay))
            }
        } else {
            lineTo(clampX(mapX(rimInset)), rimInset)
        }
        lineTo(clampX(mapX(rimInset)), clampY(rimSideEnd))
    }
    val rimColor = if (isDark) Color(0xFFEBF5FF) else Color(0xFF6B9DD1)
    val rimAlpha = (if (isDark) 0.48f else 0.42f) * strength
    val rimHighlightBrush = Brush.radialGradient(
        colors = listOf(
            rimColor.copy(alpha = rimAlpha.coerceIn(0f, 0.82f)),
            rimColor.copy(alpha = (rimAlpha * 0.35f).coerceIn(0f, 0.50f)),
            Color.Transparent
        ),
        center = cornerCenter,
        radius = maxOf(rimTopEnd, rimSideEnd)
    )

    return CachedCornerFrost3D(
        mistBrush = mistBrush,
        primaryShadowCracks = primaryShadowCracks,
        primaryCracks = primaryCracks,
        secondaryCracks = secondaryCracks,
        tertiaryCracks = tertiaryCracks,
        crackBrush = crackBrush,
        shadowDots = shadowDots,
        midDots = midDots,
        glintDots = glintDots,
        rimHighlightPath = rimHighlightPath,
        rimHighlightBrush = rimHighlightBrush,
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

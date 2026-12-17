package com.auralis.music.windows

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.auralis.music.ui.theme.LocalAuralisDynamicPalette
import com.auralis.music.ui.theme.OutfitFontFamily
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Stylish, theme-adaptive "Auralis" wordmark for the desktop navigation header.
 * Combines Outfit display typography with a frosted theme-tinted gradient,
 * icy specular rim highlight, aurora baseline accent, and subtle winter snow/star details
 * anchored directly to the measured glyph ink geometry.
 */
@Composable
internal fun AuralisThemedWordmark(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colours = MaterialTheme.colorScheme
    val dynamicPalette = LocalAuralisDynamicPalette.current
    val isDark = colours.surface.luminance() < 0.5f
    val measurer = rememberTextMeasurer()

    // Pull live theme & dynamic artwork accents, softened so contrast stays crisp on any surface.
    val primaryAccent = if (dynamicPalette.tintA != Color.Unspecified) {
        lerp(colours.primary, dynamicPalette.tintA, 0.45f)
    } else {
        colours.primary
    }
    val secondaryAccent = if (dynamicPalette.tintB != Color.Unspecified) {
        lerp(colours.tertiary, dynamicPalette.tintB, 0.45f)
    } else {
        colours.tertiary
    }

    val isCanonicalBrand = text.equals("Auralis", ignoreCase = true)
    // Swap lowercase 'i' for dotless 'ı' on "Auralis" so we can draw a crisp 4-point frost star above its stem.
    val renderText = if (isCanonicalBrand) "Aural\u0131s" else text

    val topInk = if (isDark) {
        Color(0xFFFAFDFF)
    } else {
        lerp(colours.onSurface, Color(0xFF0E1522), 0.35f)
    }
    val midInk = if (isDark) {
        lerp(Color(0xFFE7F2FF), primaryAccent, 0.22f)
    } else {
        lerp(colours.onSurface, primaryAccent, 0.32f)
    }
    val bottomInk = if (isDark) {
        lerp(colours.onSurface, lerp(Color(0xFFBFDDFC), secondaryAccent, 0.55f), 0.44f)
    } else {
        lerp(primaryAccent, Color(0xFF1A3A63), 0.35f)
    }
    val glowColor = if (isDark) {
        lerp(Color(0xFFA6D4FF), primaryAccent, 0.50f).copy(alpha = 0.22f)
    } else {
        primaryAccent.copy(alpha = 0.12f)
    }
    val rimTop = if (isDark) Color.White.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.68f)
    val rimBottom = if (isDark) {
        lerp(Color(0xFFAAD6FF), primaryAccent, 0.5f).copy(alpha = 0.40f)
    } else {
        primaryAccent.copy(alpha = 0.24f)
    }
    val auroraStart = if (isDark) Color(0xFFF3F9FF).copy(alpha = 0.90f) else primaryAccent.copy(alpha = 0.85f)
    val auroraMid = lerp(Color(0xFF9CD4FF), primaryAccent, 0.62f).copy(alpha = if (isDark) 0.78f else 0.70f)
    val auroraEnd = secondaryAccent.copy(alpha = 0f)

    Box(
        modifier = modifier
            .height(34.dp)
            .semantics(mergeDescendants = true) {
                heading()
                this.text = AnnotatedString(text)
            }
            .drawWithCache {
                val maxW = size.width.roundToInt().coerceAtLeast(1)
                val baseStyle = TextStyle(
                    fontFamily = OutfitFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    lineHeight = 25.sp,
                    letterSpacing = (-0.025).em,
                )
                val layout = measurer.measure(
                    text = AnnotatedString(renderText),
                    style = baseStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = maxW)
                )

                val textW = layout.size.width.toFloat().coerceAtLeast(1f)
                val textH = layout.size.height.toFloat().coerceAtLeast(1f)
                val baseline = layout.firstBaseline
                val topOffset = ((size.height - textH) / 2f - 1.dp.toPx()).coerceAtLeast(0f)

                val faceBrush = Brush.linearGradient(
                    0.0f to topInk,
                    0.48f to midInk,
                    1.0f to bottomInk,
                    start = Offset(0f, topOffset),
                    end = Offset(textW * 0.85f, topOffset + textH)
                )
                val rimBrush = Brush.linearGradient(
                    0.0f to rimTop,
                    0.45f to Color.Transparent,
                    1.0f to rimBottom,
                    start = Offset(0f, topOffset),
                    end = Offset(textW, topOffset + textH)
                )
                val glowStyle = baseStyle.copy(
                    color = glowColor,
                    shadow = Shadow(
                        color = glowColor,
                        offset = Offset(0f, 1.dp.toPx()),
                        blurRadius = 5.dp.toPx()
                    )
                )
                val glowLayout = measurer.measure(
                    text = AnnotatedString(renderText),
                    style = glowStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = maxW)
                )

                val hasFullWord = isCanonicalBrand && !layout.didOverflowWidth && renderText.length == 7
                val inkBounds = if (hasFullWord) {
                    scanGlyphInkBounds(this, layout)
                } else {
                    emptyList()
                }
                val aInk = inkBounds.getOrNull(0)
                val lInk = inkBounds.getOrNull(4)
                val iInk = inkBounds.getOrNull(5)
                val sInk = inkBounds.getOrNull(6)

                // Soft snow cushions perched directly onto the actual ink crowns of 'A' and 'l'.
                val snowA = if (aInk != null) {
                    buildCushionSnowCap(
                        left = aInk.topLeftX - 0.6.dp.toPx(),
                        right = aInk.topRightX + 0.6.dp.toPx(),
                        inkTopY = topOffset + aInk.minY,
                        thickness = 1.65.dp.toPx(),
                        drape = 1.05.dp.toPx()
                    )
                } else null
                val snowL = if (lInk != null) {
                    buildCushionSnowCap(
                        left = lInk.topLeftX - 0.35.dp.toPx(),
                        right = lInk.topRightX + 0.35.dp.toPx(),
                        inkTopY = topOffset + lInk.minY,
                        thickness = 1.45.dp.toPx(),
                        drape = 0.85.dp.toPx()
                    )
                } else null

                val snowBodyBrush = Brush.verticalGradient(
                    colors = if (isDark) {
                        listOf(Color(0xFFFCFEFF), Color(0xFFE3EFFB), Color(0xFFBDD3EA))
                    } else {
                        listOf(Color(0xFFFFFFFF), Color(0xFFDCEBF9), Color(0xFFAECAE7))
                    },
                    startY = topOffset,
                    endY = topOffset + 8.dp.toPx()
                )

                // 4-point crystal star placed cleanly at the optical 'i' dot height above 'ı'.
                val starCenter = if (iInk != null && lInk != null) {
                    val opticalDotY = topOffset + (lInk.minY * 0.65f + iInk.minY * 0.35f) + 0.3.dp.toPx()
                    Offset(
                        x = (iInk.minX + iInk.maxX) * 0.5f,
                        y = opticalDotY
                    )
                } else null
                val starPath = starCenter?.let { buildFourPointStar(it, outerR = 2.75.dp.toPx(), innerR = 0.78.dp.toPx()) }

                // Tiny frost glint tucked subtly near the upper-right of 's'.
                val glintCenter = if (sInk != null && aInk != null) {
                    Offset(
                        x = sInk.maxX + 3.6.dp.toPx(),
                        y = topOffset + (aInk.minY + sInk.minY) * 0.5f
                    )
                } else null
                val glintPath = glintCenter?.let { buildFourPointStar(it, outerR = 1.85.dp.toPx(), innerR = 0.50.dp.toPx()) }

                // Sleek tapered aurora ribbon right beneath the wordmark baseline.
                val ribbonY = topOffset + baseline + 3.2.dp.toPx()
                val ribbonStart = (aInk?.minX ?: 0f) + 0.5.dp.toPx()
                val ribbonEnd = ((sInk?.maxX ?: textW) * 0.94f).coerceAtLeast(ribbonStart + 24.dp.toPx())
                val ribbonPath = Path().apply {
                    val midX = ribbonStart + (ribbonEnd - ribbonStart) * 0.34f
                    val halfH = 0.72.dp.toPx()
                    moveTo(ribbonStart, ribbonY)
                    quadraticTo(midX, ribbonY - halfH, ribbonEnd, ribbonY)
                    quadraticTo(midX, ribbonY + halfH, ribbonStart, ribbonY)
                    close()
                }
                val ribbonBrush = Brush.horizontalGradient(
                    0.0f to auroraStart.copy(alpha = 0f),
                    0.12f to auroraStart,
                    0.46f to auroraMid,
                    1.0f to auroraEnd,
                    startX = ribbonStart,
                    endX = ribbonEnd
                )

                onDrawBehind {
                    // 1. Aurora underline glow + tapered ribbon
                    drawPath(
                        path = ribbonPath,
                        brush = ribbonBrush,
                        alpha = 0.38f,
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawPath(path = ribbonPath, brush = ribbonBrush)

                    // 2. Subtle ambient theme glow behind text
                    drawText(
                        textLayoutResult = glowLayout,
                        topLeft = Offset(0f, topOffset)
                    )

                    // 3. Primary frosted gradient face + crystalline rim highlight
                    drawText(
                        textLayoutResult = layout,
                        brush = faceBrush,
                        topLeft = Offset(0f, topOffset)
                    )
                    drawText(
                        textLayoutResult = layout,
                        brush = rimBrush,
                        topLeft = Offset(0f, topOffset),
                        drawStyle = Stroke(width = 0.45.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )

                    // 4. Sculpted winter snow cushions resting directly on 'A' and 'l'
                    snowA?.let { drawSnowCrest(it, snowBodyBrush, isDark) }
                    snowL?.let { drawSnowCrest(it, snowBodyBrush, isDark) }

                    // 5. Glowing crystal star dot over 'i' + tiny trailing frost glint
                    if (starCenter != null && starPath != null) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    lerp(Color.White, primaryAccent, 0.45f).copy(alpha = 0.48f),
                                    Color.Transparent
                                ),
                                center = starCenter,
                                radius = 4.8.dp.toPx()
                            ),
                            radius = 4.8.dp.toPx(),
                            center = starCenter
                        )
                        drawPath(
                            path = starPath,
                            color = if (isDark) Color(0xFFF6FBFF) else lerp(primaryAccent, Color(0xFF28558A), 0.35f)
                        )
                    }
                    if (glintCenter != null && glintPath != null) {
                        drawPath(
                            path = glintPath,
                            color = (if (isDark) Color(0xFFD9ECFF) else primaryAccent).copy(alpha = 0.72f)
                        )
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {}
}

private data class GlyphInkBounds(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val topLeftX: Float,
    val topRightX: Float,
)

/**
 * Renders the measured text once into an offscreen bitmap inside [drawWithCache] so we can find
 * the exact top-most inked pixels of each glyph (independent of font ascent whitespace).
 */
private data class WordmarkInkCacheKey(
    val text: String,
    val width: Int,
    val height: Int,
    val fontSizeBits: Long,
    val weight: Int,
    val densityBits: Int,
    val fontScaleBits: Int,
)

private object WordmarkInkCache {
    private const val MAX_ENTRIES = 8
    private val map = object : LinkedHashMap<WordmarkInkCacheKey, List<GlyphInkBounds?>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<WordmarkInkCacheKey, List<GlyphInkBounds?>>): Boolean = size > MAX_ENTRIES
    }

    @Synchronized
    fun get(key: WordmarkInkCacheKey): List<GlyphInkBounds?>? = map[key]

    @Synchronized
    fun put(key: WordmarkInkCacheKey, bounds: List<GlyphInkBounds?>) {
        map[key] = bounds
    }
}

private fun scanGlyphInkBounds(scope: CacheDrawScope, layout: TextLayoutResult): List<GlyphInkBounds?> {
    val w = ceil(layout.size.width.toFloat()).toInt().coerceAtLeast(1)
    val h = ceil(layout.size.height.toFloat()).toInt().coerceAtLeast(1)
    val cacheKey = WordmarkInkCacheKey(
        text = layout.layoutInput.text.text,
        width = w,
        height = h,
        fontSizeBits = layout.layoutInput.style.fontSize.value.toRawBits().toLong(),
        weight = layout.layoutInput.style.fontWeight?.weight ?: 0,
        densityBits = scope.density.toRawBits(),
        fontScaleBits = scope.fontScale.toRawBits(),
    )
    WordmarkInkCache.get(cacheKey)?.let { return it }
    val bitmap = ImageBitmap(w, h)
    CanvasDrawScope().draw(scope, scope.layoutDirection, Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
        drawText(layout, color = Color.White, topLeft = Offset.Zero)
    }
    val pixels = IntArray(w * h)
    bitmap.readPixels(pixels)

    val count = layout.layoutInput.text.length
    return List(count) { index ->
        val box = layout.getBoundingBox(index)
        val xStart = box.left.toInt().coerceIn(0, w - 1)
        val xEnd = ceil(box.right).toInt().coerceIn(xStart + 1, w)
        val yStart = box.top.toInt().coerceIn(0, h - 1)
        val yEnd = ceil(box.bottom).toInt().coerceIn(yStart + 1, h)

        var minX = Int.MAX_VALUE
        var maxX = -1
        var minY = Int.MAX_VALUE
        for (y in yStart until yEnd) {
            val rowOffset = y * w
            for (x in xStart until xEnd) {
                val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
                if (alpha > 48) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                }
            }
        }
        if (minY == Int.MAX_VALUE || maxX < minX) return@List null

        // Measure the horizontal span of the glyph's crown (within top ~1.5px of its ink top).
        val crownBandEnd = (minY + ceil(1.5f * scope.density).toInt()).coerceAtMost(yEnd)
        var crownLeft = Int.MAX_VALUE
        var crownRight = -1
        for (y in minY until crownBandEnd) {
            val rowOffset = y * w
            for (x in minX..maxX) {
                val alpha = (pixels[rowOffset + x] ushr 24) and 0xFF
                if (alpha > 64) {
                    if (x < crownLeft) crownLeft = x
                    if (x > crownRight) crownRight = x
                }
            }
        }
        if (crownRight < crownLeft) {
            crownLeft = minX
            crownRight = maxX
        }
        GlyphInkBounds(
            minX = minX.toFloat(),
            maxX = (maxX + 1).toFloat(),
            minY = minY.toFloat(),
            topLeftX = crownLeft.toFloat(),
            topRightX = (crownRight + 1).toFloat(),
        )
    }.also { WordmarkInkCache.put(cacheKey, it) }
}

private class GlyphSnowCrest(
    val shadowPath: Path,
    val bodyPath: Path,
    val ridgePath: Path,
)

private fun buildCushionSnowCap(
    left: Float,
    right: Float,
    inkTopY: Float,
    thickness: Float,
    drape: Float,
): GlyphSnowCrest {
    val width = (right - left).coerceAtLeast(2f)
    val mid = (left + right) * 0.5f
    val crownY = inkTopY - thickness
    val baseEdgeY = inkTopY + drape * 0.65f
    val underCenterY = inkTopY + drape * 0.32f

    val body = Path().apply {
        moveTo(left, baseEdgeY)
        cubicTo(
            left - width * 0.04f, inkTopY - thickness * 0.45f,
            left + width * 0.18f, crownY,
            mid, crownY
        )
        cubicTo(
            right - width * 0.18f, crownY,
            right + width * 0.04f, inkTopY - thickness * 0.45f,
            right, baseEdgeY
        )
        quadraticTo(right - width * 0.25f, inkTopY + drape * 0.85f, mid, underCenterY)
        quadraticTo(left + width * 0.25f, inkTopY + drape * 0.85f, left, baseEdgeY)
        close()
    }
    val shadow = Path().apply {
        moveTo(left + width * 0.08f, baseEdgeY + drape * 0.15f)
        quadraticTo(mid, inkTopY + drape * 1.15f, right - width * 0.08f, baseEdgeY + drape * 0.15f)
        quadraticTo(mid, underCenterY, left + width * 0.08f, baseEdgeY + drape * 0.15f)
        close()
    }
    val ridge = Path().apply {
        moveTo(left + width * 0.12f, inkTopY - thickness * 0.25f)
        quadraticTo(mid, crownY + thickness * 0.12f, right - width * 0.12f, inkTopY - thickness * 0.25f)
    }
    return GlyphSnowCrest(shadow, body, ridge)
}

private fun DrawScope.drawSnowCrest(crest: GlyphSnowCrest, brush: Brush, isDark: Boolean) {
    drawPath(crest.shadowPath, color = Color.Black.copy(alpha = if (isDark) 0.26f else 0.12f))
    drawPath(crest.bodyPath, brush = brush)
    drawPath(
        crest.ridgePath,
        color = Color.White.copy(alpha = 0.90f),
        style = Stroke(width = 0.55.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun buildFourPointStar(center: Offset, outerR: Float, innerR: Float): Path = Path().apply {
    moveTo(center.x, center.y - outerR)
    lineTo(center.x + innerR, center.y - innerR)
    lineTo(center.x + outerR, center.y)
    lineTo(center.x + innerR, center.y + innerR)
    lineTo(center.x, center.y + outerR)
    lineTo(center.x - innerR, center.y + innerR)
    lineTo(center.x - outerR, center.y)
    lineTo(center.x - innerR, center.y - innerR)
    close()
}

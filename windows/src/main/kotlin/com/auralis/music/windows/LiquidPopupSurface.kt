package com.auralis.music.windows

import com.auralis.music.ui.glass.Vitro
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.*
import androidx.compose.foundation.shape.RoundedCornerShape
import java.util.concurrent.atomic.AtomicLong

/** App-only display list, recorded while a popup is open. Never includes the popup itself. */
internal class PopupGlassSource(val layer: GraphicsLayer) {
    val users = mutableIntStateOf(0)
    val frame = mutableLongStateOf(0L)
    val ready = mutableStateOf(false)
    val counter = AtomicLong()
    var origin = Offset.Zero
}
internal val LocalPopupGlassSource = staticCompositionLocalOf<PopupGlassSource?> { null }
internal val LocalBackgroundGlassSource = staticCompositionLocalOf<PopupGlassSource?> { null }

// BitChord's fixed liquid-glass recipe (LiquidGlass.kt, commit 04a4a83889bb8fa5bd6ee6f6097f0c6608671d68).
// https://github.com/kushagrasinghx/BitChord (GPL-3.0); lens shader is Kyant's Apache-2.0 implementation.
internal fun liquidGlassTint(light: Boolean): Color =
    (if (light) Color(0xFFFAFAFA) else Color(0xFF121212)).copy(alpha = if (light) .35f else .22f)
private const val GLASS_SCALE = .33f

@Composable internal fun rememberPopupGlassSource(): PopupGlassSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) { PopupGlassSource(layer) }
}

internal fun Modifier.recordPopupGlass(source: PopupGlassSource): Modifier = this
    .onGloballyPositioned { source.origin = it.positionInWindow() }
    .drawWithContent {
        if (source.users.intValue > 0 && !com.auralis.music.windows.dev.PerfFlags.off("liquidglass") &&
            size.width >= 1f && size.height >= 1f) {
            // Copy density: a mutable DrawScope must not be its own recorded layer's density.
            val copiedDensity = Density(density, fontScale)
            com.auralis.music.windows.dev.PerformanceProfiler.count("effect.popup_source_record")
            source.layer.record(size.toIntSize()) {
                val previousDensity = drawContext.density
                drawContext.density = copiedDensity
                try { this@drawWithContent.drawContent() }
                finally { drawContext.density = previousDensity }
            }
            drawLayer(source.layer)
            source.ready.value = true
            source.frame.longValue = source.counter.incrementAndGet()
        } else {
            if (source.ready.value) {
                // Drop the last popup's display list and its references to full-window artwork.
                source.layer.record(IntSize(1, 1)) {}
                source.ready.value = false
            }
            drawContent()
        }
    }

private class RecordedGlassKey {
    var recorded = false
    var sourceFrame = -1L
    var underlayFrame = -1L
    var relX = Float.NaN
    var relY = Float.NaN
    var uRelX = Float.NaN
    var uRelY = Float.NaN
    var width = -1
    var height = -1
    var frosted = false
    var tintValue = 0UL
    var backdropBaseValue = 0UL
    var underlayTintValue = 0UL

    fun matches(
        sourceFrame: Long,
        underlayFrame: Long,
        relX: Float,
        relY: Float,
        uRelX: Float,
        uRelY: Float,
        width: Int,
        height: Int,
        frosted: Boolean,
        tintValue: ULong,
        backdropBaseValue: ULong,
        underlayTintValue: ULong
    ): Boolean = recorded &&
        this.sourceFrame == sourceFrame &&
        this.underlayFrame == underlayFrame &&
        this.relX == relX &&
        this.relY == relY &&
        this.uRelX == uRelX &&
        this.uRelY == uRelY &&
        this.width == width &&
        this.height == height &&
        this.frosted == frosted &&
        this.tintValue == tintValue &&
        this.backdropBaseValue == backdropBaseValue &&
        this.underlayTintValue == underlayTintValue

    fun update(
        sourceFrame: Long,
        underlayFrame: Long,
        relX: Float,
        relY: Float,
        uRelX: Float,
        uRelY: Float,
        width: Int,
        height: Int,
        frosted: Boolean,
        tintValue: ULong,
        backdropBaseValue: ULong,
        underlayTintValue: ULong
    ) {
        this.recorded = true
        this.sourceFrame = sourceFrame
        this.underlayFrame = underlayFrame
        this.relX = relX
        this.relY = relY
        this.uRelX = uRelX
        this.uRelY = uRelY
        this.width = width
        this.height = height
        this.frosted = frosted
        this.tintValue = tintValue
        this.backdropBaseValue = backdropBaseValue
        this.underlayTintValue = underlayTintValue
    }
}

/** Shared by options menus and search; popup coordinates are relative to the owner window. */
@Composable
internal fun LiquidPopupSurface(modifier: Modifier = Modifier,
    tint: Color = liquidGlassTint(false), frosted: Boolean = false,
    cornerRadius: Dp = 18.dp, blurDp: Float = 6.5f, lensHeightDp: Float = 24f, lensAmountDp: Float = 36f,
    lensBand: Float = .48f, chromaticAberration: Float = 0f,
    shadowElevation: Dp = 6.dp, glassScale: Float = GLASS_SCALE,
    backdropBase: Color = Color.Transparent,
    underlay: PopupGlassSource? = null,
    underlayTint: Color = Color.Transparent,
    rimAlpha: Float = .55f,
    rimFalloff: Float = 1.8f,
    clipRimInside: Boolean = true,
    captureBackdrop: Boolean = true,
    fallbackTintAlpha: Float = .68f,
    content: @Composable () -> Unit) {
    Box(modifier.liquidPopupGlass(
        tint, frosted, cornerRadius, blurDp, lensHeightDp, lensAmountDp, lensBand, chromaticAberration,
        shadowElevation, glassScale, backdropBase, underlay, underlayTint, rimAlpha, rimFalloff,
        clipRimInside, captureBackdrop, fallbackTintAlpha = fallbackTintAlpha
    )) { content() }
}

@Composable
internal fun Modifier.liquidPopupGlass(
    tint: Color = liquidGlassTint(false), frosted: Boolean = false,
    cornerRadius: Dp = 18.dp, blurDp: Float = 6.5f, lensHeightDp: Float = 24f, lensAmountDp: Float = 36f,
    lensBand: Float = .48f, chromaticAberration: Float = 0f,
    shadowElevation: Dp = 6.dp, glassScale: Float = GLASS_SCALE,
    backdropBase: Color = Color.Transparent,
    underlay: PopupGlassSource? = null,
    underlayTint: Color = Color.Transparent,
    rimAlpha: Float = .55f,
    rimFalloff: Float = 1.8f,
    clipRimInside: Boolean = true,
    captureBackdrop: Boolean = true,
    source: PopupGlassSource? = LocalPopupGlassSource.current,
    observeSourceFrames: Boolean = true,
    fallbackTintAlpha: Float = .68f
): Modifier {
    val glassOff = com.auralis.music.windows.dev.PerfFlags.off("liquidglass")
    val blurOff = com.auralis.music.windows.dev.PerfFlags.off("blur")
    val quality = com.auralis.music.windows.AdaptiveRenderQuality.profile
    val shape = RoundedCornerShape(cornerRadius)
    val layer = rememberGraphicsLayer()
    val effect = remember { DockGlassEffect() }
    val rim = remember { LiquidGlassRim() }
    val cache = remember { RecordedGlassKey() }
    var localOrigin by remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(source, underlay, captureBackdrop, glassOff) {
        if (!captureBackdrop || glassOff) {
            onDispose {}
        } else {
            // Force a fresh backdrop sample if an existing surface becomes active again.
            cache.sourceFrame = -2L
            source?.users?.let { it.intValue++ }
            underlay?.users?.let { it.intValue++ }
            onDispose {
                source?.users?.let { it.intValue-- }
                underlay?.users?.let { it.intValue-- }
            }
        }
    }
    DisposableEffect(effect) { onDispose { effect.close() } }
    DisposableEffect(rim) { onDispose { rim.close() } }
    return this.shadow(if (frosted) 0.dp else shadowElevation, shape,
        ambientColor = Color.Black.copy(alpha = .18f), spotColor = Color.Black.copy(alpha = .18f)).clip(shape)
        .onGloballyPositioned { localOrigin = it.positionInWindow() }
        .drawWithCache {
            val scale = if (Vitro.enabled && size.minDimension <= 64.dp.toPx()) 1f
            else if (frosted) .5f * quality.liquidGlassScaleRatio
            else glassScale * quality.liquidGlassScaleRatio
            val padding = 54.dp.toPx() * scale
            val copiedDensity = Density(density, fontScale)
            val effectiveBlurDp = if (blurOff) 0f else blurDp * quality.blurScale
            layer.renderEffect = when {
                glassOff -> null
                frosted && !Vitro.enabled -> if (blurOff) null else androidx.compose.ui.graphics.BlurEffect(
                    24.dp.toPx() * scale * quality.blurScale,
                    24.dp.toPx() * scale * quality.blurScale
                )
                else -> effect.create(size.width * scale, size.height * scale, padding, density * scale,
                    cornerRadius.toPx() * scale, blurDp = effectiveBlurDp, lensHeightDp = lensHeightDp, lensAmountDp = lensAmountDp,
                    lensBand = lensBand, chromaticAberration = chromaticAberration)
            }
            cache.recorded = false
            onDrawWithContent {
                val srcFrame = when {
                    glassOff || !captureBackdrop -> cache.sourceFrame
                    observeSourceFrames -> source?.frame?.longValue ?: 0L
                    else -> source?.counter?.get() ?: 0L
                }
                val uFrame = if (captureBackdrop && !glassOff) (underlay?.frame?.longValue ?: 0L) else cache.underlayFrame
                val captured = !glassOff && source?.ready?.value == true
                val canReuseCached = !glassOff && !captureBackdrop && cache.recorded
                val hasUnderlay = !glassOff && underlay?.ready?.value == true
                if (!glassOff && ((captured && captureBackdrop) || canReuseCached)) {
                    val targetW = (size.width * scale + padding * 2).toInt()
                    val targetH = (size.height * scale + padding * 2).toInt()
                    val x = if (captured) localOrigin.x - source!!.origin.x else cache.relX
                    val y = if (captured) localOrigin.y - source.origin.y else cache.relY
                    val ux = if (hasUnderlay) localOrigin.x - underlay!!.origin.x else cache.uRelX
                    val uy = if (hasUnderlay) localOrigin.y - underlay.origin.y else cache.uRelY
                    if (captureBackdrop && captured && !cache.matches(
                            srcFrame, uFrame, x, y, ux, uy, targetW, targetH, frosted,
                            tint.value, backdropBase.value, underlayTint.value
                        )
                    ) {
                        com.auralis.music.windows.dev.PerformanceProfiler.count("effect.liquid_popup_record")
                        layer.record(copiedDensity, layoutDirection, IntSize(targetW, targetH)) {
                            if (hasUnderlay) {
                                drawContext.canvas.save()
                                drawContext.canvas.translate(padding, padding)
                                drawContext.canvas.scale(scale, scale)
                                drawContext.canvas.translate(-ux, -uy)
                                drawLayer(underlay!!.layer)
                                drawContext.canvas.restore()
                                if (underlayTint.alpha > 0f) drawRect(underlayTint)
                            } else if (backdropBase.alpha > 0f) {
                                drawRect(backdropBase)
                            }
                            drawContext.canvas.translate(padding, padding)
                            drawContext.canvas.scale(scale, scale)
                            drawContext.canvas.translate(-x, -y)
                            drawLayer(source!!.layer)
                        }
                        cache.update(
                            srcFrame, uFrame, x, y, ux, uy, targetW, targetH, frosted,
                            tint.value, backdropBase.value, underlayTint.value
                        )
                    }
                    drawContext.canvas.save()
                    drawContext.canvas.scale(1f / scale, 1f / scale)
                    drawContext.canvas.translate(-padding, -padding)
                    drawLayer(layer)
                    drawContext.canvas.restore()
                } else if (backdropBase.alpha > 0f) {
                    drawRect(backdropBase)
                }
                drawRect(tint.copy(alpha = if (!glassOff && ((captured && captureBackdrop) || canReuseCached)) tint.alpha else fallbackTintAlpha))
                drawContent()
                if (!frosted && !glassOff) rim.draw(
                    drawContext.canvas.nativeCanvas,
                    size.width,
                    size.height,
                    cornerRadius.toPx(),
                    density,
                    alpha = rimAlpha,
                    falloff = rimFalloff,
                    clipInside = clipRimInside
                )
            }
        }
        .then(if (frosted) Modifier.border(1.dp, Color.White.copy(alpha = .14f), shape) else Modifier)
}

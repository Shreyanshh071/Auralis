package com.auralis.music.windows.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.ui.components.AuralisSlider
import com.auralis.music.windows.PopupGlassSource
import com.auralis.music.windows.liquidPopupGlass
import com.kyant.backdrop.Backdrop
import kotlin.math.ceil
import kotlin.math.roundToInt

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun GlassSeekTrack(
    fraction: Float,
    dragFraction: Float?,
    duration: Long,
    backdrop: Backdrop,
    compact: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    fractionProvider: (() -> Float)? = null
) {
    var hovered by remember { mutableStateOf(false) }
    var lastPreview by remember { mutableStateOf(0f) }
    fun previewAt(x: Float?, width: Int) {
        if (x != null && width > 0) lastPreview = (x / width).coerceIn(0f, 1f)
    }
    val preview = dragFraction ?: lastPreview
    val bubbleBottom = with(LocalDensity.current) { (if (compact) 13.dp else 6.dp).roundToPx() }
    Box(modifier
        .onPointerEvent(PointerEventType.Enter) {
            hovered = true
            previewAt(it.changes.firstOrNull()?.position?.x, size.width)
        }
        .onPointerEvent(PointerEventType.Move) { previewAt(it.changes.firstOrNull()?.position?.x, size.width) }
        .onPointerEvent(PointerEventType.Exit) { hovered = false }
    ) {
        AuralisSlider(
            value = fraction,
            valueProvider = fractionProvider,
            onValueChange = {
                lastPreview = it
                onValueChange(it)
            },
            onValueChangeFinished = onValueChangeFinished,
            isPlaying = false,
            currentPosMs = 0L,
            totalDurationMs = duration,
            sliderStyle = "Slim",
            showTimestamps = false,
            slimThicknessRest = if (compact) 3.dp else 12.dp,
            slimThicknessHover = if (compact) 5.dp else 18.dp,
            slimTrackSurface = { thickness ->
                Box(Modifier.fillMaxWidth().height(thickness).sliderGlass(backdrop))
            }
        )
        AnimatedVisibility(
            visible = duration > 0 && (hovered || dragFraction != null),
            modifier = Modifier.align(Alignment { bubble, track, _ ->
                val x = (track.width * preview - bubble.width / 2f).roundToInt()
                    .coerceIn(0, (track.width - bubble.width).coerceAtLeast(0))
                IntOffset(x, bubbleBottom - bubble.height)
            }),
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(100))
        ) {
            val shape = RoundedCornerShape(7.dp)
            Text(
                text = playerTimeText((preview * duration).toLong()),
                color = Color.White,
                fontSize = if (compact) 12.sp else 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.shadow(2.dp, shape, clip = false,
                    ambientColor = Color.Black.copy(alpha = .22f), spotColor = Color.Black.copy(alpha = .22f))
                    .playerGlass(backdrop, shape, GlassPart.TimeBubble)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

private enum class GlassPart { Rail, TimeBubble, Preview }

@Composable
internal fun Modifier.sliderGlass(backdrop: Backdrop): Modifier =
    playerGlass(backdrop, CircleShape, GlassPart.Rail)

@Composable
internal fun Modifier.previewGlass(backdrop: Backdrop): Modifier =
    playerGlass(backdrop, CircleShape, GlassPart.Preview)

@Composable
internal fun Modifier.frostedPlayerPill(
    backdrop: Backdrop?,
    dockSource: PopupGlassSource? = null
): Modifier {
    val glass = if (backdrop != null) {
        shadow(6.dp, CircleShape).previewGlass(backdrop)
    } else {
        liquidPopupGlass(source = dockSource, frosted = true,
            cornerRadius = 38.5.dp, tint = Color.Black.copy(alpha = .24f), blurDp = 9f)
    }
    return glass.border(
        1.4.dp, Brush.verticalGradient(listOf(Color(0x55FFFFFF), Color(0x2AFFFFFF))), CircleShape
    )
}

@Composable
private fun Modifier.playerGlass(backdrop: Backdrop, shape: CornerBasedShape, part: GlassPart): Modifier {
    val glassOff = com.auralis.music.windows.dev.PerfFlags.off("liquidglass")
    val blurOff = com.auralis.music.windows.dev.PerfFlags.off("blur")
    val useLens = !glassOff && part != GlassPart.Preview && com.auralis.music.ui.glass.Vitro.enabled
    val lens = remember(useLens) { if (useLens) com.auralis.music.windows.DockGlassEffect() else null }
    androidx.compose.runtime.DisposableEffect(lens) { onDispose { lens?.close() } }
    val layer = rememberGraphicsLayer()
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val tint = when (part) {
        GlassPart.Preview -> Color.Black.copy(alpha = .24f)
        GlassPart.TimeBubble -> Color(0xFF28252B).copy(alpha = .56f)
        GlassPart.Rail -> Color.White.copy(alpha = .04f)
    }
    return clip(shape)
        .onGloballyPositioned { coordinates = it }
        .drawWithCache {
            // Sample outside the thin rail so the blur averages the cover in both directions.
            val radius = (if (part == GlassPart.Rail) 10.dp else 9.dp).toPx()
            val pad = ceil(radius * 3).toInt()
            val drawDensity = Density(density, fontScale)
            val sampleSize = IntSize(ceil(size.width).toInt() + pad * 2, ceil(size.height).toInt() + pad * 2)
            layer.renderEffect = when {
                glassOff -> null
                lens != null -> lens.create(
                    size.width, size.height, pad.toFloat(), density,
                    cornerRadius = if (part == GlassPart.TimeBubble) 9.dp.toPx() else size.minDimension / 2f,
                    compactBlurDp = if (blurOff) 0f else if (part == GlassPart.Rail) 10f else 2.5f
                )
                blurOff -> null
                else -> BlurEffect(radius, radius, TileMode.Clamp)
            }
            onDrawWithContent {
                val position = coordinates
                if (!glassOff && position != null && position.isAttached) {
                    com.auralis.music.windows.dev.PerformanceProfiler.count("effect.player_glass_record")
                    // Include the area around the chip so the artwork edge diffuses across it.
                    layer.record(drawDensity, layoutDirection, sampleSize) {
                        translate(pad.toFloat(), pad.toFloat()) {
                            with(backdrop) { drawBackdrop(drawDensity, position, null) }
                        }
                    }
                    translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(layer) }
                }
                drawRect(tint)
                drawContent()
            }
        }
        .then(if (part != GlassPart.Rail) Modifier else Modifier.border(.75.dp, Brush.verticalGradient(listOf(
            Color.White.copy(alpha = .20f),
            Color.White.copy(alpha = .04f),
            Color.White.copy(alpha = .11f)
        )), shape))
}

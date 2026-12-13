package com.auralis.music.ui.glass

import android.os.Build
import androidx.compose.animation.core.EaseInOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

internal fun supportsProgressiveHeaderBlur(settings: AppearanceSettings): Boolean =
    settings.liquidGlass && !settings.lightGlass && !settings.frostGlass &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
internal fun rememberScrollHeaderBlur(): HazeState? {
    val settings = LocalAppearanceSettings.current
    val enabled = supportsProgressiveHeaderBlur(settings) && settings.progressiveHeaderBlur
    return if (enabled) remember { HazeState() } else null
}

internal fun Modifier.scrollHeaderSource(state: HazeState?): Modifier =
    if (state == null) this else hazeSource(state)

internal fun LazyListState.headerBlurProgress(start: Float, ramp: Float): Float {
    if (firstVisibleItemIndex > 0) return 1f
    val header = layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return 0f
    if (header.size <= 0) return 0f
    return ((firstVisibleItemScrollOffset.toFloat() / header.size - start) / ramp).coerceIn(0f, 1f)
}

private val BlurFootMask = Brush.verticalGradient(
    *Array(7) { i ->
        val fraction = i / 6f
        (0.58f + fraction * 0.42f) to Color.Black.copy(alpha = 1f - EaseInOut.transform(fraction))
    }
)

/** Draw between the scrollable content and the pinned header controls. */
@OptIn(ExperimentalHazeApi::class)
@Composable
internal fun ScrollHeaderBlur(
    state: HazeState?,
    background: Color,
    modifier: Modifier = Modifier,
    headerHeight: Dp = 58.dp,
    strength: () -> Float = { 1f }
) {
    if (state == null) return
    val strip = modifier.fillMaxWidth().height(headerHeight + 16.dp)
    Box(
        strip
            .graphicsLayer {
                alpha = strength()
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                drawRect(BlurFootMask, blendMode = BlendMode.DstIn)
            }
            .hazeEffect(state) {
                blurEnabled = true
                backgroundColor = background
                blurRadius = 24.dp
                noiseFactor = 0f
                tints = emptyList()
                inputScale = HazeInputScale.Fixed(0.35f)
                progressive = HazeProgressive.verticalGradient(
                    easing = EaseInOut, startIntensity = 1f, endIntensity = 0f
                )
            }
    )
}

/** Sample the settings list's existing backdrop and feather it into the scrolling content. */
@Composable
internal fun SettingsHeaderBackdrop(
    backdrop: Backdrop,
    background: Color,
    headerHeight: Dp,
    strength: () -> Float
) {
    val scale = 0.5f
    Box(
        Modifier.fillMaxWidth().height(headerHeight + 16.dp)
            .graphicsLayer {
                alpha = strength()
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                drawRect(BlurFootMask, blendMode = BlendMode.DstIn)
            }
            .drawBackdrop(
                backdrop = backdrop,
                shape = { RectangleShape },
                effects = { blur(24.dp.toPx() * scale) },
                highlight = null,
                shadow = null,
                backdropScale = scale,
                onDrawBehind = { drawRect(background) }
            )
    )
}

/** Keep the blur uniform behind the controls and feather only the area below them. */
@Composable
internal fun FrostHeaderBackdrop(
    backdrop: Backdrop,
    background: Color,
    headerHeight: Dp
) {
    val feather = 22.dp
    val surface = if (isLiquidGlassSupported()) {
        val scale = 0.33f
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { RectangleShape },
            effects = { blur(FROST_BLUR.toPx() * scale) },
            highlight = null,
            shadow = null,
            backdropScale = scale,
            onDrawBehind = { drawRect(background) },
            onDrawSurface = { drawRect(background.copy(alpha = .40f)) }
        )
    } else {
        Modifier.background(background.copy(alpha = .88f))
    }
    Box(
        Modifier.fillMaxWidth().height(headerHeight + feather)
            // Extend the capture upward while keeping its bottom edge in the same place.
            .underStatusBar()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val edge = Brush.verticalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startY = size.height - feather.toPx(),
                    endY = size.height
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(edge, blendMode = BlendMode.DstIn)
                }
            }
            .then(surface)
    )
}

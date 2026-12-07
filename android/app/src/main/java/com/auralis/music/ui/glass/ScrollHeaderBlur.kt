package com.auralis.music.ui.glass

import android.os.Build
import androidx.compose.animation.core.EaseInOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.LocalAppearanceSettings
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

@Composable
internal fun rememberScrollHeaderBlur(): HazeState? {
    val settings = LocalAppearanceSettings.current
    val enabled = settings.liquidGlass && settings.progressiveHeaderBlur &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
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
    Box(
        modifier.fillMaxWidth().height(headerHeight + 16.dp)
            .graphicsLayer {
                alpha = strength()
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                drawRect(BlurFootMask, blendMode = BlendMode.DstIn)
            }
            .hazeEffect(state) {
                backgroundColor = background
                blurRadius = 24.dp
                noiseFactor = 0f
                tints = emptyList()
                inputScale = HazeInputScale.Fixed(0.35f)
                progressive = HazeProgressive.verticalGradient(easing = EaseInOut, startIntensity = 1f, endIntensity = 0f)
            }
    )
}

package com.auralis.music.ui.theme

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal fun tileBounds(source: Rect, page: Size, progress: Float): Rect =
    lerp(source, Rect(0f, 0f, page.width, page.height), progress.coerceIn(0f, 1f))

// Fill the expanding window uniformly, cropping the excess instead of stretching text.
internal fun GraphicsLayerScope.revealTile(source: Rect, progress: Float) {
    if (size.isEmpty()) return
    val p = progress.coerceIn(0f, 1f)
    val bounds = tileBounds(source, size, p)
    val scale = maxOf(bounds.width / size.width, bounds.height / size.height)
    transformOrigin = TransformOrigin(0f, 0f)
    translationX = bounds.left
    translationY = bounds.top
    scaleX = scale
    scaleY = scale
    clip = p < 1f
    if (clip) {
        shape = TileWindow(bounds.width / scale, bounds.height / scale, 26.dp.toPx() * (1f - p) / scale)
    }
}

private class TileWindow(val width: Float, val height: Float, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(Rect(0f, 0f, width, height), CornerRadius(radius)))
}

// Keep the grid opaque until the page completely covers it, including predictive back.
internal fun tileGridAlpha(progress: Float): Float = if (progress >= 1f) 0f else 1f

internal const val TileHandoff = .23f

internal fun tilePageAlpha(progress: Float): Float {
    val fraction = (progress / TileHandoff).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

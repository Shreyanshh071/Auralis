package com.auralis.music.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.auralis.music.ui.components.DesktopArtworkRenderer

@Composable
internal actual fun ArtistPortrait(url: String, name: String, stacked: Boolean, photoHeight: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val context = LocalPlatformContext.current
    // Both layers share one decode, including while the verified portrait replaces the preview.
    val painter = rememberAsyncImagePainter(remember(url, context) {
        ImageRequest.Builder(context).data(DesktopArtworkRenderer.model(url))
            .size(DesktopArtworkRenderer.LARGE_PX).crossfade(true).build()
    })
    BoxWithConstraints(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val fade = Brush.verticalGradient(listOf(Color.Black, Color.Transparent),
                startY = size.height - 42.dp.toPx(), endY = size.height)
            onDrawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
        }, contentAlignment = Alignment.Center) {
        // Render the soft colour field at a fraction of the display resolution.
        Image(painter, null, contentScale = ContentScale.FillBounds,
            modifier = Modifier.size(maxWidth / 6, maxHeight / 6)
                .graphicsLayer { scaleX = 6.15f; scaleY = 6.15f }.blur(12.dp))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(photoHeight)) {
            Image(painter, name, contentScale = ContentScale.Fit,
                modifier = Modifier.align(if (stacked) Alignment.Center else Alignment.CenterEnd)
                    .widthIn(max = this@BoxWithConstraints.maxWidth * if (stacked) 1f else .56f)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        val fade = Brush.horizontalGradient(
                            0f to Color.Transparent, .08f to Color.Black.copy(alpha = .18f),
                            .22f to Color.Black.copy(alpha = .82f), .33f to Color.Black)
                        val bottom = Brush.verticalGradient(
                            .84f to Color.Black, .94f to Color.Black.copy(alpha = .74f), 1f to Color.Transparent)
                        onDrawWithContent {
                            drawContent()
                            drawRect(bottom, blendMode = BlendMode.DstIn)
                            if (!stacked) drawRect(fade, blendMode = BlendMode.DstIn)
                        }
                    })
        }
        val heightPx = with(androidx.compose.ui.platform.LocalDensity.current) { photoHeight.toPx() }
        val shade = if (stacked) Brush.verticalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = .68f)),
            startY = heightPx * .42f, endY = heightPx)
        else Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = .58f), .36f to Color.Black.copy(alpha = .42f),
            .69f to Color.Transparent)
        Box(Modifier.matchParentSize().background(shade))
        if (!stacked) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = .36f)),
            startY = heightPx * .80f, endY = heightPx
        )))
    }
}

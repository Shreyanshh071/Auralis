package com.auralis.music.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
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
internal actual fun ArtistPortrait(url: String, name: String, stacked: Boolean, photoHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier, motion: State<ImageBitmap?>?) {
    val context = LocalPlatformContext.current
    // Both layers share one decode, including while the verified portrait replaces the preview.
    val painter = rememberAsyncImagePainter(remember(url, context) {
        ImageRequest.Builder(context).data(DesktopArtworkRenderer.model(url))
            .size(DesktopArtworkRenderer.LARGE_PX).crossfade(true).build()
    })
    val playing by remember(motion) { derivedStateOf { motion?.value != null } }
    // Only read animation values inside draw/layer callbacks, keeping the artist page
    // out of frame-by-frame recomposition. The caller gates visibility and reduced motion.
    val drift = if (motion != null && !playing && url.isNotBlank()) {
        rememberInfiniteTransition(label = "Portrait").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(11500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "Portrait drift"
        )
    } else null
    // Extend only the backdrop under the next heading, keeping the list and hit targets in place.
    BoxWithConstraints(modifier.layout { measurable, constraints ->
        val extra = if (playing) 48.dp.roundToPx() else 0
        val layer = measurable.measure(constraints.copy(maxHeight = constraints.maxHeight + extra,
            minHeight = constraints.minHeight + extra))
        layout(layer.width, layer.height - extra) { layer.place(0, 0) }
    }.clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val fade = Brush.verticalGradient(listOf(Color.Black, Color.Transparent),
                startY = size.height - (if (playing) 104.dp else 42.dp).toPx(), endY = size.height)
            onDrawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
        }, contentAlignment = Alignment.Center) {
        // Render the soft colour field at a fraction of the display resolution.
        Image(painter, null, contentScale = ContentScale.FillBounds,
            modifier = Modifier.size(maxWidth / 6, maxHeight / 6)
                .graphicsLayer {
                    val progress = drift?.value ?: .5f
                    scaleX = if (drift == null) 6.15f else 6.8f
                    scaleY = scaleX
                    translationX = size.width * (.5f - progress) * .46f
                }.blur(12.dp))
        if (drift != null) {
            Box(Modifier.matchParentSize().drawBehind {
                val progress = drift.value
                drawRect(Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = .05f + .05f * progress), Color.Transparent),
                    center = Offset(size.width * (.62f + .24f * progress), size.height * .28f),
                    radius = size.width * .50f
                ))
            })
        }
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(photoHeight)) {
            Image(painter, name, contentScale = ContentScale.Fit,
                modifier = Modifier.align(if (stacked) Alignment.Center else Alignment.CenterEnd)
                    .widthIn(max = this@BoxWithConstraints.maxWidth * if (stacked) 1f else .56f)
                    .graphicsLayer {
                        compositingStrategy = CompositingStrategy.Offscreen
                        val progress = drift?.value ?: 0f
                        scaleX = 1f + progress * .065f
                        scaleY = scaleX
                        translationX = size.width * progress * .016f
                        translationY = size.height * progress * .009f
                    }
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
        val opacity = androidx.compose.animation.core.animateFloatAsState(
            if (playing) 1f else 0f, androidx.compose.animation.core.tween(320), label = "Artist video"
        )
        if (playing && motion != null) {
            ArtistVideoLayers(motion, photoHeight, Modifier.matchParentSize().graphicsLayer { alpha = opacity.value })
        }
        val heightPx = with(androidx.compose.ui.platform.LocalDensity.current) { photoHeight.toPx() }
        val shade = if (playing) Brush.verticalGradient(
            0f to Color.Transparent, .48f to Color.Black.copy(alpha = .66f),
            1f to Color.Black.copy(alpha = .46f),
            startY = heightPx * .48f, endY = heightPx * 1.27f)
        else if (stacked) Brush.verticalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = .68f)),
            startY = heightPx * .42f, endY = heightPx)
        else Brush.horizontalGradient(
            0f to Color.Black.copy(alpha = .58f), .36f to Color.Black.copy(alpha = .42f),
            .69f to Color.Transparent)
        Box(Modifier.matchParentSize().background(shade))
        if (!stacked && !playing) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            listOf(Color.Transparent, Color.Black.copy(alpha = .36f)),
            startY = heightPx * .80f, endY = heightPx
        )))
    }
}

@Composable
private fun ArtistVideoLayers(frame: State<ImageBitmap?>, height: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    val image = frame.value ?: return
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        // Use the same decoded frame for the sharp banner and the low-resolution wash behind About.
        Image(image, null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(maxWidth / 8, maxHeight / 8)
                .graphicsLayer { scaleX = 8.6f; scaleY = 8.6f; alpha = .70f }.blur(12.dp))
        Image(image, null, contentScale = ContentScale.Crop, alignment = androidx.compose.ui.BiasAlignment(0f, -.35f),
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().height(height)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val fade = Brush.verticalGradient(.60f to Color.Black, 1f to Color.Transparent)
                    onDrawWithContent {
                        drawContent()
                        drawRect(fade, blendMode = BlendMode.DstIn)
                    }
                })
    }
}

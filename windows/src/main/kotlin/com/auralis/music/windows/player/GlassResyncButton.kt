package com.auralis.music.windows.player

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.auralis.music.ui.components.clickable
import com.auralis.music.windows.DockGlassEffect
import com.auralis.music.windows.LiquidGlassRim
import com.kyant.backdrop.Backdrop

internal class ResyncBackdrop(val backdrop: Backdrop,
    val lyrics: com.kyant.backdrop.backdrops.LayerBackdrop? = null) { val users = mutableIntStateOf(0) }
internal val LocalResyncBackdrop = staticCompositionLocalOf<ResyncBackdrop?> { null }

/** BitChord/phone-style liquid glass: crisp 6.5dp blur, 22dp/32dp lens refraction, 5% crystal tint, clipped rim. */
@Composable
internal fun GlassResyncButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val source = LocalResyncBackdrop.current
    DisposableEffect(source) {
        source?.users?.let { it.intValue++ }
        onDispose { source?.users?.let { it.intValue-- } }
    }
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    val swell by animateFloatAsState(if (pressed) 1.05f else if (hovered) 1.025f else 1f,
        spring(dampingRatio = .7f, stiffness = 350f), label = "resync glass press")
    val shape = RoundedCornerShape(32.dp)
    val layer = rememberGraphicsLayer()
    val effect = remember { DockGlassEffect() }
    val rim = remember { LiquidGlassRim() }
    DisposableEffect(effect) { onDispose { effect.close() } }
    DisposableEffect(rim) { onDispose { rim.close() } }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val hover by animateFloatAsState(if (pressed) 1f else if (hovered) .6f else 0f, label = "resync glass hover")
    Row(modifier.graphicsLayer { scaleX = swell; scaleY = swell }
        .shadow(6.dp, shape, clip = false,
            ambientColor = Color.Black.copy(alpha = .18f), spotColor = Color.Black.copy(alpha = .18f)).clip(shape)
        .onGloballyPositioned { coordinates = it }
        .drawWithCache {
            val pad = 32.dp.toPx()
            val copiedDensity = Density(density, fontScale)
            layer.renderEffect = effect.create(size.width, size.height, pad, density,
                cornerRadius = size.height / 2f, blurDp = 6.5f, lensHeightDp = 22f,
                lensAmountDp = 32f, lensBand = .48f, chromaticAberration = 0f)
            onDrawWithContent {
                if (source != null) {
                    layer.record(copiedDensity, layoutDirection,
                        IntSize((size.width + pad * 2).toInt(), (size.height + pad * 2).toInt())) {
                        drawContext.canvas.translate(pad, pad)
                        with(source.backdrop) { drawBackdrop(copiedDensity, coordinates, null) }
                    }
                    drawContext.canvas.translate(-pad, -pad)
                    drawLayer(layer)
                    drawContext.canvas.translate(pad, pad)
                } else {
                    drawRect(Color(0xFF101116).copy(alpha = .75f))
                }
                drawRect(Color.White.copy(alpha = .05f + .06f * hover))
                drawContent()
                rim.draw(drawContext.canvas.nativeCanvas, size.width, size.height, size.height / 2f, density,
                    alpha = .55f, falloff = 1.8f, clipInside = true)
            }
        }
        .clickable(interactions, indication = null, onClick = onClick)
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Sync, null, tint = Color.White.copy(alpha = .85f), modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(7.dp))
        // Trim the font's extra top/bottom line spacing so the glyphs centre on the icon,
        // instead of the label sitting low in the pill.
        Text(label, color = Color.White.copy(alpha = .92f), fontSize = 13.sp, fontWeight = FontWeight.Medium,
            style = androidx.compose.material3.LocalTextStyle.current.merge(
                lineHeight = 13.sp,
                lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
                    alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
                    trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both
                )
            ))
    }
}

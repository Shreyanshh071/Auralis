package com.auralis.music.windows.browse

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.components.clickable
import com.auralis.music.ui.i18n.Strings
import com.auralis.music.ui.i18n.desktopText
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.windows.LiquidPopupSurface
import com.auralis.music.windows.LocalBackgroundGlassSource
import com.auralis.music.windows.LocalPopupGlassSource
import com.auralis.music.windows.recordPopupGlass
import com.auralis.music.windows.rememberPopupGlassSource
import kotlinx.coroutines.launch

private val FloatingControlSize = 50.dp
private val FloatingControlCorner = 25.dp
private val FloatingArtworkSize = 38.dp
private val FloatingArtworkCorner = 11.dp
private const val HoverSwellFraction = 0.55f

/** Record the page separately so both glass controls can refract it without sampling themselves. */
@Composable
internal fun FloatingBrowseNavigation(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    listState: LazyListState? = null,
    heroIndex: Int = 0,
    showTitle: Boolean = true,
    artwork: @Composable () -> Unit = {},
    content: @Composable () -> Unit
) {
    val glass = rememberPopupGlassSource()
    val scope = rememberCoroutineScope()
    val reducedMotion = LocalReducedMotion.current
    val light = MaterialTheme.colorScheme.onSurface.luminance() < .5f
    val foreground = if (light) Color(0xFF141418) else Color.White
    val revealLine = with(LocalDensity.current) { 72.dp.roundToPx() }
    val heroScrolledPast by remember(listState, heroIndex, revealLine) {
        derivedStateOf {
            if (listState == null || !listState.canScrollBackward) return@derivedStateOf false
            val layout = listState.layoutInfo
            val hero = layout.visibleItemsInfo.firstOrNull { it.index == heroIndex }
            listState.firstVisibleItemIndex > heroIndex ||
                (hero != null && hero.offset + hero.size - layout.viewportStartOffset <= revealLine)
        }
    }
    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().recordPopupGlass(glass)) { content() }
        CompositionLocalProvider(LocalPopupGlassSource provides glass) {
            Row(
                Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 12.dp, end = 64.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrowseGlass(
                    Modifier.size(FloatingControlSize),
                    cornerRadius = FloatingControlCorner,
                    light = light,
                    hoverScale = 1.04f,
                    pressScale = 1.08f,
                    reducedMotion = reducedMotion
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            str(Strings.back),
                            tint = foreground,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                AnimatedVisibility(
                    visible = showTitle && title.isNotBlank() && heroScrolledPast,
                    enter = fadeIn(tween(if (reducedMotion) 0 else 160)) +
                        slideInHorizontally(tween(if (reducedMotion) 0 else 200)) { -it / 6 },
                    exit = fadeOut(tween(if (reducedMotion) 0 else 120)) +
                        slideOutHorizontally(tween(if (reducedMotion) 0 else 140)) { -it / 6 }
                ) {
                    BrowseGlass(
                        Modifier.widthIn(max = 380.dp).height(FloatingControlSize),
                        cornerRadius = FloatingControlCorner,
                        light = light,
                        hoverScale = 1.02f,
                        pressScale = 1.045f,
                        reducedMotion = reducedMotion
                    ) {
                        Row(
                            Modifier.height(FloatingControlSize).clickable(
                                role = Role.Button,
                                onClickLabel = desktopText("Scroll to top")
                            ) {
                                scope.launch {
                                    if (reducedMotion) listState?.scrollToItem(0)
                                    else listState?.animateScrollToItem(0)
                                }
                            }.padding(start = 6.dp, end = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(FloatingArtworkSize).clip(RoundedCornerShape(FloatingArtworkCorner))) {
                                artwork()
                            }
                            Text(
                                title,
                                color = foreground,
                                fontSize = 15.5.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseGlass(
    modifier: Modifier,
    cornerRadius: Dp,
    light: Boolean,
    hoverScale: Float,
    pressScale: Float,
    reducedMotion: Boolean,
    content: @Composable () -> Unit
) {
    var pointer by remember { mutableStateOf(Offset.Unspecified) }
    var hovered by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val swell = remember { Animatable(0f, 0.001f) }
    LaunchedEffect(hovered, pressed, reducedMotion) {
        val target = if (pressed) 1f else if (hovered) HoverSwellFraction else 0f
        if (reducedMotion) swell.snapTo(target)
        else swell.animateTo(
            target,
            spring(dampingRatio = 0.55f, stiffness = 320f, visibilityThreshold = 0.001f)
        )
    }

    val underlay = LocalBackgroundGlassSource.current
    // Fallback opaque base only when there is no ArtworkAppBackground underlay.
    val backdropBase = remember(light) {
        if (light) Color(0xFFF2F2F5) else Color(0xFF101116)
    }
    // Keep tint light like BitChord/phone over dark artwork so blurred colors & highlights pop.
    val tint = remember(light) {
        if (light) Color(0xFFFAFAFA).copy(alpha = .35f) else Color.White.copy(alpha = .05f)
    }

    val interactiveModifier = modifier
        .graphicsLayer {
            val s = if (reducedMotion) 1f else when {
                swell.value <= HoverSwellFraction -> 1f + (hoverScale - 1f) * (swell.value / HoverSwellFraction)
                else -> hoverScale + (pressScale - hoverScale) * ((swell.value - HoverSwellFraction) / (1f - HoverSwellFraction))
            }
            scaleX = s
            scaleY = s
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val position = event.changes.firstOrNull()?.position
                    when (event.type) {
                        PointerEventType.Enter, PointerEventType.Move -> {
                            hovered = true
                            position?.let { pointer = it }
                        }
                        PointerEventType.Press -> {
                            pressed = true
                            position?.let { pointer = it }
                        }
                        PointerEventType.Release -> pressed = false
                        PointerEventType.Exit -> {
                            hovered = false
                            pressed = false
                        }
                    }
                }
            }
        }

    // The glass samples two live surfaces. Defer their recording and shader work
    // until the revealing page is fully visible, keeping the button hit area stable.
    if (com.auralis.music.windows.LocalPageTransition.current.value) {
        Box(interactiveModifier.clip(RoundedCornerShape(cornerRadius)).background(tint),
            contentAlignment = Alignment.Center) { content() }
        return
    }
    LiquidPopupSurface(
        interactiveModifier,
        tint = tint,
        cornerRadius = cornerRadius,
        blurDp = 6.5f,
        lensHeightDp = 24f,
        lensAmountDp = 36f,
        lensBand = .48f,
        chromaticAberration = 0f,
        shadowElevation = 6.dp,
        glassScale = .5f,
        backdropBase = backdropBase,
        underlay = underlay,
        rimAlpha = .55f,
        rimFalloff = 1.8f,
        clipRimInside = true
    ) {
        Box(
            Modifier
                .drawBehind {
                    val glowAlpha = 0.08f * (swell.value / HoverSwellFraction).coerceIn(0f, 1f) +
                        0.08f * ((swell.value - HoverSwellFraction) / (1f - HoverSwellFraction)).coerceIn(0f, 1f)
                    if (glowAlpha > 0.005f && pointer.isSpecified) {
                        drawRect(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = glowAlpha), Color.Transparent),
                                center = pointer,
                                radius = size.minDimension * 1.4f
                            ),
                            blendMode = BlendMode.Plus
                        )
                    }
                }
        ) {
            content()
        }
    }
}

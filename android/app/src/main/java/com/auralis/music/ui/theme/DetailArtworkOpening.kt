package com.auralis.music.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal fun playlistArtworkKey(id: String) = "playlist:$id"
internal fun artistArtworkKey(id: String, name: String) = "artist:${id.ifBlank { name }}"

internal val LocalDetailArtworkMotion = staticCompositionLocalOf<DetailArtworkMotion?> { null }

@Stable
internal class DetailArtworkMotion {
    var opening by mutableStateOf<ArtworkOpening?>(null)
        private set

    fun start(opening: ArtworkOpening) {
        this.opening = opening
    }

    fun finish(opening: ArtworkOpening) {
        if (this.opening === opening) this.opening = null
    }
}

internal class ArtworkOpening(
    val key: String,
    val source: ArtworkOpeningSource,
    val origin: Rect,
    val corner: Dp,
    val cover: @Composable () -> Unit
) {
    var target by mutableStateOf<ArtworkArrival?>(null)
    val progress = Animatable(0f)
    val handoff: Float get() = ((progress.value - .72f) / .28f).coerceIn(0f, 1f)
}

internal data class ArtworkArrival(val bounds: Rect, val corner: Dp)

internal class ArtworkOpeningSource(private val motion: DetailArtworkMotion?) {
    private var bounds = Rect.Zero

    val modifier: Modifier
        get() = if (motion == null) Modifier else Modifier
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .drawWithContent {
                val active = motion.opening
                if (active?.source !== this@ArtworkOpeningSource || active?.target == null) drawContent()
            }

    fun start(key: String, corner: Dp, cover: @Composable () -> Unit) {
        if (bounds.width > 0f && bounds.height > 0f) motion?.start(ArtworkOpening(key, this, bounds, corner, cover))
    }
}

@Composable
internal fun rememberArtworkOpeningSource(): ArtworkOpeningSource {
    val motion = LocalDetailArtworkMotion.current.takeUnless { LocalReducedMotion.current }
    return remember(motion) { ArtworkOpeningSource(motion) }
}

private fun LayoutCoordinates.artworkBoundsInRoot(): Rect {
    val origin = positionInRoot()
    return Rect(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
}

@Composable
internal fun detailArtworkArrival(key: String, corner: Dp, active: Boolean, artworkHeight: Dp = Dp.Unspecified): Modifier {
    val motion = LocalDetailArtworkMotion.current ?: return Modifier
    if (LocalPreviewMotionActive.current == false) return Modifier
    val opening = motion.opening?.takeIf { it.key == key && active } ?: return Modifier
    val heightPx = with(LocalDensity.current) { if (artworkHeight == Dp.Unspecified) null else artworkHeight.toPx() }
    DisposableEffect(opening) {
        onDispose { motion.finish(opening) }
    }
    return Modifier
        .onGloballyPositioned {
            val measured = it.artworkBoundsInRoot()
            val bounds = heightPx?.let { height -> Rect(measured.left, measured.top, measured.right, measured.top + height) } ?: measured
            if (bounds.width > 0f && bounds.height > 0f) opening.target = ArtworkArrival(bounds, corner)
        }
        .graphicsLayer { alpha = if (opening.target == null) 1f else opening.handoff }
}

@Composable
internal fun DetailArtworkOverlay(modifier: Modifier = Modifier) {
    val motion = LocalDetailArtworkMotion.current ?: return
    val opening = motion.opening ?: return
    val target = opening.target
    val density = LocalDensity.current
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(opening) {
        try {
            if (withTimeoutOrNull(350L) { snapshotFlow { opening.target }.first { it != null } } != null) {
                opening.progress.animateTo(1f, tween(340, easing = FastOutSlowInEasing))
            }
        } finally {
            motion.finish(opening)
        }
    }
    Box(modifier.onGloballyPositioned { hostOrigin = it.positionInRoot() }, contentAlignment = Alignment.TopStart) {
        if (target != null) {
            Box(
                Modifier.requiredSize(
                    with(density) { opening.origin.width.toDp() },
                    with(density) { opening.origin.height.toDp() }
                ).graphicsLayer {
                    val p = opening.progress.value
                    val current = opening.target ?: target
                    val from = opening.origin
                    val to = current.bounds
                    fun mix(start: Float, end: Float) = start + (end - start) * p
                    translationX = mix(from.left, to.left) - hostOrigin.x
                    translationY = mix(from.top, to.top) - hostOrigin.y
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = mix(from.width, to.width) / from.width
                    scaleY = mix(from.height, to.height) / from.height
                    val startCorner = minOf(opening.corner.toPx(), minOf(from.width, from.height) / 2f)
                    val endCorner = minOf(current.corner.toPx(), minOf(to.width, to.height) / 2f)
                    shape = RoundedCornerShape((mix(startCorner, endCorner) / minOf(scaleX, scaleY)).toDp())
                    clip = true
                    alpha = 1f - opening.handoff
                }
            ) {
                opening.cover()
            }
        }
    }
}

@Composable
internal fun detailArtworkPageEnter() =
    if (LocalReducedMotion.current) androidx.compose.animation.EnterTransition.None
    else fadeIn(tween(250, easing = FastOutSlowInEasing)) +
        scaleIn(initialScale = .985f, animationSpec = tween(300, easing = FastOutSlowInEasing))

@Composable
internal fun detailArtworkPageExit() =
    if (LocalReducedMotion.current) androidx.compose.animation.ExitTransition.None
    else fadeOut(tween(240, easing = FastOutSlowInEasing)) +
        scaleOut(targetScale = .985f, animationSpec = tween(260, easing = FastOutSlowInEasing))

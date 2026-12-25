package com.auralis.music.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal fun playlistArtworkKey(id: String) = "playlist:$id"
internal fun artistArtworkKey(id: String, name: String): String {
    val artist = com.auralis.music.data.network.ArtistChannels.resolve(
        com.auralis.music.domain.model.Artist(id = id, name = name)
    )
    return "artist:${artist.id.ifBlank { name }}"
}

internal val LocalDetailArtworkMotion = staticCompositionLocalOf<DetailArtworkMotion?> { null }

@Stable
internal class DetailArtworkMotion {
    var opening by mutableStateOf<ArtworkOpening?>(null)
        private set
    private val completed = LinkedHashMap<String, ArtworkOpening>()

    fun updateArrival(key: String, arrival: ArtworkArrival?) {
        completed[key]?.target = arrival
        opening?.takeIf { it.key == key && !it.reversing && arrival != null }?.target = arrival
    }

    fun start(opening: ArtworkOpening) {
        completed.remove(opening.key)
        this.opening = opening
    }

    fun close(key: String?) {
        if (key == null) return
        val previous = completed.remove(key) ?: opening?.takeIf { it.key == key && !it.reversing } ?: return
        val hero = previous.target
        if (hero == null || !previous.overlayDrawn) {
            if (opening === previous) opening = null
            return
        }
        opening = ArtworkOpening(previous.key, previous.slot, previous.origin, previous.corner,
            previous.cover, reversing = true, startProgress = 1f - previous.progress.value).also {
            it.target = hero
            it.overlayDrawn = !previous.landed
        }
    }

    fun finish(opening: ArtworkOpening) {
        if (this.opening !== opening) return
        if (!opening.reversing && opening.landed && opening.target != null) {
            if (completed.size >= 8) completed.remove(completed.keys.first())
            completed[opening.key] = opening
        }
        this.opening = null
    }
}

internal class ArtworkOpening(
    val key: String,
    val slot: String,
    val origin: Rect,
    val corner: Dp,
    val cover: @Composable () -> Unit,
    val reversing: Boolean = false,
    startProgress: Float = 0f
) {
    var target by mutableStateOf<ArtworkArrival?>(null)
    val progress = Animatable(startProgress)
    val landed: Boolean get() = progress.value >= 1f
    var overlayDrawn by mutableStateOf(false)
    var returnBounds by mutableStateOf<Rect?>(null)
}

internal data class ArtworkArrival(val bounds: Rect, val corner: Dp, val scrim: Brush?)

internal class ArtworkOpeningSource(private val motion: DetailArtworkMotion?, val slot: String) {
    private var coordinates: LayoutCoordinates? = null

    val modifier: Modifier
        get() = if (motion == null) Modifier else Modifier
            .onGloballyPositioned {
                coordinates = it
                val bounds = it.artworkBoundsInRoot()
                val active = motion.opening
                if (active?.reversing == true && active.slot == slot && !bounds.isEmpty) {
                    active.returnBounds = bounds
                }
            }
            .drawWithContent {
                val active = motion.opening
                if (active?.slot != slot || !active.overlayDrawn || (active.reversing && active.landed)) {
                    drawContent()
                }
            }

    fun start(key: String, corner: Dp, cover: @Composable () -> Unit) {
        val bounds = coordinates?.takeIf { it.isAttached }?.artworkBoundsInRoot() ?: return
        if (!bounds.isEmpty) motion?.start(ArtworkOpening(key, slot, bounds, corner, cover))
    }
}

@Composable
internal fun rememberArtworkOpeningSource(slot: String): ArtworkOpeningSource {
    val motion = LocalDetailArtworkMotion.current.takeUnless { LocalReducedMotion.current }
    return remember(motion, slot) { ArtworkOpeningSource(motion, slot) }
}

private fun LayoutCoordinates.artworkBoundsInRoot(): Rect {
    val origin = positionInRoot()
    return Rect(origin.x, origin.y, origin.x + size.width, origin.y + size.height)
}

@Composable
internal fun detailArtworkArrival(key: String, corner: Dp, active: Boolean, scrim: Brush?): Modifier {
    val motion = LocalDetailArtworkMotion.current ?: return Modifier
    if (LocalPreviewMotionActive.current == false) return Modifier
    val opening = motion.opening?.takeIf { it.key == key && (active || it.reversing) }
    DisposableEffect(motion, key) { onDispose { motion.updateArrival(key, null) } }
    return Modifier
        .onGloballyPositioned {
            val bounds = it.artworkBoundsInRoot()
            if (active && !bounds.isEmpty && opening?.reversing != true) {
                motion.updateArrival(key, ArtworkArrival(bounds, corner, scrim))
            }
        }
        .graphicsLayer {
            alpha = if (opening == null || (opening.reversing && !opening.overlayDrawn) ||
                (!opening.reversing && opening.landed)) 1f else 0f
        }
}

@Composable
internal fun DetailArtworkOverlay(modifier: Modifier = Modifier) {
    val motion = LocalDetailArtworkMotion.current ?: return
    val opening = motion.opening ?: return
    val travelMs = LocalInterfaceMotion.current.duration(DetailArtworkDurationMillis)
    val target = opening.target
    val density = LocalDensity.current
    var overlayOrigin by remember(opening) { mutableStateOf<Offset?>(null) }
    LaunchedEffect(opening) {
        try {
            // Only time out navigation that never produces a header. Drawing can take
            // several frames on a busy device and must not cancel an accepted transition.
            if (withTimeoutOrNull(2000L) { snapshotFlow { opening.target }.first { it != null } } != null) {
                snapshotFlow { opening.overlayDrawn }.first { it }
                val duration = (travelMs * (1f - opening.progress.value)).toInt()
                opening.progress.animateTo(1f, tween(duration, easing = FastOutSlowInEasing))
            }
        } finally {
            motion.finish(opening)
        }
    }
    Box(modifier, contentAlignment = Alignment.TopStart) {
        if (target != null) {
            val side = maxOf(opening.origin.width, opening.origin.height, target.bounds.width, target.bounds.height)
            val mask = remember { Path() }
            Box(Modifier.requiredSize(with(density) { side.toDp() })
                .onGloballyPositioned { overlayOrigin = it.positionInRoot() }
                .drawWithContent {
                    val origin = overlayOrigin ?: return@drawWithContent
                    val progress = opening.progress.value
                    val p = if (opening.reversing) 1f - progress else progress
                    val from = opening.returnBounds ?: opening.origin
                    val to = target.bounds
                    fun mix(start: Float, end: Float) = start + (end - start) * p
                    val left = mix(from.left, to.left) - origin.x
                    val top = mix(from.top, to.top) - origin.y
                    val width = mix(from.width, to.width)
                    val height = mix(from.height, to.height)
                    val startCorner = minOf(opening.corner.toPx(), minOf(from.width, from.height) / 2f)
                    val endCorner = minOf(target.corner.toPx(), minOf(to.width, to.height) / 2f)
                    mask.reset()
                    mask.addRoundRect(RoundRect(Rect(left, top, left + width, top + height),
                        CornerRadius(mix(startCorner, endCorner))))
                    val scale = maxOf(width, height) / side
                    if (!opening.landed) clipPath(mask) {
                        withTransform({
                            translate(left + (width - side * scale) / 2f, top + (height - side * scale) / 2f)
                            scale(scale, scale, pivot = Offset.Zero)
                        }) {
                            this@drawWithContent.drawContent()
                            target.scrim?.let { drawRect(it, alpha = ((p - .65f) / .35f).coerceIn(0f, 1f)) }
                        }
                    }
                    if (!opening.overlayDrawn) opening.overlayDrawn = true
            }) { opening.cover() }
        }
    }
}

package com.auralis.music.windows.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

// Keep the library measured at its windowed size while the native window covers the taskbar.
// Read and update these bounds during layout only, so a drag never remeasures the list.
internal class LibraryViewport {
    private var windowed: Constraints? = null
    private var bottomInset by mutableIntStateOf(0)
    var leftInset by mutableIntStateOf(0)
        private set
    var topInset by mutableIntStateOf(0)
        private set
    var barHeight by mutableIntStateOf(0)
    val barCenterFromBottom get() = bottomInset + barHeight * .5f

    fun holdSize(overlay: Boolean) = Modifier.layout { measurable, constraints ->
        if (!overlay) windowed = constraints
        val page = measurable.measure(windowed ?: constraints)
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        // A maximized window generally gains only the taskbar strip.
        val nearMaximized = page.width >= width * .95f && page.height >= height * .85f
        val left = if (nearMaximized) 0 else (width - page.width) / 2
        val top = if (nearMaximized) 0 else (height - page.height) / 2
        leftInset = left
        topInset = top
        bottomInset = height - top - page.height
        layout(width, height) { page.place(left, top) }
    }
}

// Cap a missed frame during the fast part of the move without slowing normal 60 Hz frames.
internal const val PlayerFrameLimitNanos = 22_000_000L
// Spread the full window's travel across the animation. Only the content settles
// past its final size, so the window never hits the edges and bounces back.
internal val PlayerOpenSpec = tween<Float>(320, easing = CubicBezierEasing(.22f, .17f, .42f, 1f))
internal val PlayerReopenSpec = spring<Float>(dampingRatio = .77f, stiffness = 560f, visibilityThreshold = .001f)
internal val PlayerCloseSpec = tween<Float>(
    durationMillis = 310, easing = CubicBezierEasing(.32f, .16f, .36f, 1f)
)

internal fun playerContentLift(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return (1f - p) * (.47f * p * p - .15f)
}

// Keep the full-size player measured once. Fade only as it lands on the playback bar.
internal fun playerWidthFraction(progress: Float) = .36f + .64f * progress
internal fun playerOpacity(progress: Float) = (progress / .055f).coerceIn(0f, 1f)

internal class ExpansionViewport(
    val widthFraction: Float, val heightFraction: Float, val scale: Float, val radiusDp: Float
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val x = size.width * (1f - widthFraction / scale) / 2
        val y = size.height * (1f - heightFraction / scale) / 2
        val radius = with(density) { radiusDp.dp.toPx() } / scale
        return Outline.Rounded(RoundRect(x, y, size.width - x, size.height - y, CornerRadius(radius)))
    }
}

// Keep pointer travel separate from the visible offset. The grip stiffens as
// the sheet approaches its stop, but reversing at the stop responds immediately.
private const val MaxPull = .80f
private const val MaxDrop = .55f

internal fun playerDrop(pull: Float): Float {
    val t = (pull / MaxPull).coerceIn(0f, 1f)
    return MaxDrop * t + .09f * t * (1f - t)
}

internal fun shouldDismissPlayer(pull: Float, velocityPxPerSecond: Float): Boolean =
    pull > .25f || (pull > 0f && velocityPxPerSecond > 1600f)

internal val PlayerHandleWidth = 80.dp
internal val PlayerHandleHeight = 32.dp

internal val PlayerGrabCursor: PointerIcon by lazy {
    runCatching {
        val toolkit = java.awt.Toolkit.getDefaultToolkit()
        val size = toolkit.getBestCursorSize(32, 32)
        if (size.width == 0 || size.height == 0) return@runCatching PointerIcon.Hand

        val image = java.awt.image.BufferedImage(size.width, size.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val palm = java.awt.geom.Path2D.Double().apply {
            moveTo(13.0, 24.0)
            curveTo(11.4, 22.1, 8.7, 20.4, 6.9, 18.6)
            curveTo(5.2, 17.0, 7.4, 14.7, 9.4, 16.3)
            lineTo(12.0, 18.0)
            lineTo(10.3, 11.0)
            curveTo(9.9, 8.8, 12.7, 8.1, 13.3, 10.3)
            lineTo(14.3, 15.0)
            lineTo(13.8, 8.3)
            curveTo(13.8, 6.1, 16.8, 6.1, 16.9, 8.3)
            lineTo(17.2, 14.3)
            lineTo(17.5, 9.0)
            curveTo(17.7, 6.9, 20.5, 7.2, 20.4, 9.3)
            lineTo(20.1, 15.2)
            lineTo(21.5, 12.2)
            curveTo(22.4, 10.3, 24.7, 11.4, 24.0, 13.4)
            lineTo(23.2, 18.5)
            curveTo(22.9, 20.9, 21.5, 22.5, 20.5, 24.0)
            curveTo(18.8, 24.7, 15.0, 24.7, 13.0, 24.0)
            closePath()
        }
        val graphics = image.createGraphics()
        try {
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
            graphics.scale(size.width / 32.0, size.height / 32.0)
            graphics.color = java.awt.Color.WHITE
            graphics.fill(palm)
            graphics.color = java.awt.Color.BLACK
            graphics.stroke = java.awt.BasicStroke(1.0f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            graphics.draw(palm)
        } finally {
            graphics.dispose()
        }
        val hotspot = java.awt.Point(size.width / 2, size.height / 2)
        PointerIcon(toolkit.createCustomCursor(image, hotspot, "Open hand"))
    }.getOrDefault(PointerIcon.Hand)
}

internal class PlayerPull {
    var dismissed by androidx.compose.runtime.mutableStateOf(false)
        private set

    fun commitDismissal() {
        dismissed = true
    }

    var fraction by mutableFloatStateOf(0f)
        private set
    val displaced by derivedStateOf { fraction > 0f }
    private var settling: Job? = null
    private var target = 0f
    private var following: Job? = null

    // Coalesce mouse events into one layer update per frame. Use elapsed time so
    // the grip feels the same at 60 and 144 Hz.
    fun dragBy(delta: Float, scope: CoroutineScope, reduced: Boolean) {
        target = (target + delta).coerceIn(0f, MaxPull)
        if (reduced) {
            fraction = target
            return
        }
        if (following?.isActive == true) return
        following = scope.launch {
            var previous = 0L
            while (true) {
                val now = withFrameNanos { it }
                val elapsed = if (previous == 0L) 12f else (now - previous) / 1_000_000f
                previous = now
                val distance = target - fraction
                if (abs(distance) < .0002f) {
                    fraction = target
                    break
                }
                fraction += distance * (1f - kotlin.math.exp(-elapsed / 14f))
            }
        }
    }

    fun finishDrag(): Float {
        following?.cancel()
        following = null
        return target
    }

    fun move(value: Float) {
        dismissed = false
        finishDrag()
        settling?.cancel()
        settling = null
        fraction = value.coerceIn(0f, MaxPull)
        target = fraction
    }

    fun restore(scope: CoroutineScope, reduced: Boolean) {
        finishDrag()
        settling?.cancel()
        if (reduced || fraction == 0f) {
            fraction = 0f
            return
        }
        settling = scope.launch {
            animate(fraction, 0f, animationSpec = spring(dampingRatio = 1f, stiffness = 380f, visibilityThreshold = .0005f)) { value, _ ->
                fraction = value.coerceAtLeast(0f)
            }
            fraction = 0f
        }
    }
}

// Listen on the stationary parent. Moving the input surface with the artwork causes drag feedback.
internal fun Modifier.playerPullGesture(
    pull: PlayerPull, enabled: Boolean, reduced: Boolean, scope: CoroutineScope, dismiss: () -> Unit
): Modifier = if (!enabled) this else pointerInput(pull, reduced) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val height = size.height.coerceAtLeast(1).toFloat()
        val start = pull.fraction
        val localY = down.position.y - playerDrop(start) * height
        if (abs(down.position.x - size.width / 2f) > PlayerHandleWidth.toPx() / 2 ||
            localY !in 0f..PlayerHandleHeight.toPx()
        ) {
            return@awaitEachGesture
        }
        down.consume()
        pull.move(start)
        val velocity = VelocityTracker()
        velocity.addPosition(down.uptimeMillis, down.position)
        val slop = if (down.type == PointerType.Mouse) 4.dp.toPx() else viewConfiguration.touchSlop
        var dragging = false
        var lastY = down.position.y + slop
        var released = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val dy = change.position.y - down.position.y
            velocity.addPosition(change.uptimeMillis, change.position)
            change.consume()
            if (dy > slop) dragging = true
            if (dragging) {
                pull.dragBy((change.position.y - lastY) / height, scope, reduced)
                lastY = change.position.y
            }
            if (!change.pressed) {
                released = event.type == PointerEventType.Release
                break
            }
        }
        val travel = pull.finishDrag()
        if (dragging && released && shouldDismissPlayer(travel, velocity.calculateVelocity().y)) {
            pull.commitDismissal()
            dismiss()
        } else {
            pull.restore(scope, reduced)
        }
    }
}

internal fun Modifier.playerExpansion(
    pull: PlayerPull? = null,
    library: LibraryViewport? = null,
    source: Rect? = null,
    progress: () -> Float
) = graphicsLayer {
    // Keep the edges flush during the content spring's final subpixel oscillation.
    val p = progress().coerceIn(0f, 1f).let { if (it >= .999f) 1f else it }
    val drag = playerDrop(pull?.fraction ?: 0f)
    val rounding = (drag / .16f).coerceAtMost(1f)
    val shrink = .035f * rounding * p
    if (source != null && pull?.dismissed != true && size.width > 0f && size.height > 0f) {
        val start = 1f - p
        val width = p + start * (source.width / size.width).coerceIn(.02f, 1f) - shrink
        val height = p + start * (source.height / size.height).coerceIn(.02f, 1f) - shrink
        // Reveal the changing rectangle without stretching the cover or lyrics.
        scaleX = maxOf(width, height)
        scaleY = scaleX
        translationX = (source.center.x + (library?.leftInset ?: 0) - size.width / 2) * start
        translationY = (source.center.y + (library?.topInset ?: 0) - size.height / 2) * start +
            size.height * (drag * p - shrink / 2)
        alpha = playerOpacity(p)
        clip = p < 1f || drag > 0f
        shape = if (clip) ExpansionViewport(width, height, scaleX, 16f * start + 26f * rounding * p)
            else androidx.compose.ui.graphics.RectangleShape
        return@graphicsLayer
    }
    val anchorHeight = minOf(size.height * .09f, 64.dp.toPx())
    val centerFromBottom = library?.barCenterFromBottom?.takeIf { it > 0f }
        ?: (anchorHeight / 2 + 10.dp.toPx())
    val heightFraction = p + (1f - p) * anchorHeight / size.height.coerceAtLeast(1f) - shrink
    translationX = 0f
    scaleX = playerWidthFraction(p) - shrink
    scaleY = scaleX
    // Compensate for center scaling so the top edge stays on the resisted path.
    translationY = (size.height / 2 - centerFromBottom) * (1f - p) + size.height * (drag * p - shrink / 2)
    alpha = playerOpacity(p)
    clip = p < 1f || drag > 0f
    shape = if (clip) ExpansionViewport(scaleX, heightFraction, scaleX, 26f * maxOf(1f - p, rounding))
        else androidx.compose.ui.graphics.RectangleShape
}

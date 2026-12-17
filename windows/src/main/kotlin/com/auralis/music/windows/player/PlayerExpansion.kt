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
        bottomInset = height - top - page.height
        layout(width, height) { page.place(left, top) }
    }
}

// Cap a missed frame during the fast part of the move without slowing normal 60 Hz frames.
internal const val PlayerFrameLimitNanos = 22_000_000L
internal val PlayerOpenSpec = spring<Float>(dampingRatio = .77f, stiffness = 560f, visibilityThreshold = .001f)
internal val PlayerCloseSpec = tween<Float>(
    durationMillis = 270, easing = CubicBezierEasing(.24f, .50f, .32f, 1f)
)

// Keep the full-size player measured once. Fade only as it lands on the playback bar.
internal fun playerWidthFraction(progress: Float) = .36f + .64f * progress
internal fun playerOpacity(progress: Float) = (progress / .055f).coerceIn(0f, 1f)

private class PlayerViewport(val heightFraction: Float, val scale: Float, val rounding: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val inset = size.height * (1f - heightFraction / scale) / 2
        val radius = with(density) { 26.dp.toPx() } * rounding / scale
        return Outline.Rounded(RoundRect(0f, inset, size.width, size.height - inset, CornerRadius(radius)))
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

internal class PlayerPull {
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
        if (abs(down.position.x - size.width / 2f) > 40.dp.toPx() || localY !in 0f..32.dp.toPx()) {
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
            dismiss()
        } else {
            pull.restore(scope, reduced)
        }
    }
}

internal fun Modifier.playerExpansion(
    pull: PlayerPull? = null,
    library: LibraryViewport? = null,
    progress: () -> Float
) = graphicsLayer {
    val p = progress().coerceIn(0f, 1f)
    val drag = playerDrop(pull?.fraction ?: 0f)
    val rounding = (drag / .16f).coerceAtMost(1f)
    val shrink = .035f * rounding * p
    val anchorHeight = minOf(size.height * .09f, 64.dp.toPx())
    val centerFromBottom = library?.barCenterFromBottom?.takeIf { it > 0f }
        ?: (anchorHeight / 2 + 10.dp.toPx())
    val heightFraction = p + (1f - p) * anchorHeight / size.height.coerceAtLeast(1f) - shrink
    scaleX = playerWidthFraction(p) - shrink
    scaleY = scaleX
    // Compensate for center scaling so the top edge stays on the resisted path.
    translationY = (size.height / 2 - centerFromBottom) * (1f - p) + size.height * (drag * p - shrink / 2)
    alpha = playerOpacity(p)
    clip = p < 1f || drag > 0f
    shape = if (clip) PlayerViewport(heightFraction, scaleX, maxOf(1f - p, rounding)) else androidx.compose.ui.graphics.RectangleShape
}

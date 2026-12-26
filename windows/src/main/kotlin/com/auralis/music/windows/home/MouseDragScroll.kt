package com.auralis.music.windows.home

import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.ScrollableDefaults
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.windows.player.shelfWheelScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import kotlin.math.abs

/** Mouse dragging works from a card too; crossing horizontal slop cancels its click. */
@Composable
internal fun Modifier.mouseDragScroll(
    state: ScrollableState,
    fling: FlingBehavior = ScrollableDefaults.flingBehavior(),
    handleWheel: Boolean = true
): Modifier {
    val momentum = if (LocalReducedMotion.current) null else fling
    return then(if (handleWheel) shelfWheelScroll(state) else Modifier).dragShelf(state, momentum)
}

private fun Modifier.dragShelf(state: ScrollableState, fling: FlingBehavior?): Modifier = pointerInput(state, fling) {
    val scope = CoroutineScope(kotlin.coroutines.coroutineContext)
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
        val velocity = fling?.let { VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) } }
        if (state.isScrollInProgress) scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { state.stopScroll(androidx.compose.foundation.MutatePriority.UserInput) }
        var dragging = false
        var cancelled = false
        var previous = down.position
        var lastMotion = down.uptimeMillis
        var lastDelta = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            // Desktop may emit several events at the same position during a single move.
            if (change.position.x != previous.x) {
                lastDelta = previous.x - change.position.x
                lastMotion = change.uptimeMillis
                velocity?.addPosition(change.uptimeMillis, change.position)
            }
            if (!change.pressed) {
                if (dragging && fling != null && velocity != null) {
                    val limit = minOf(viewConfiguration.maximumFlingVelocity, size.width * 4.5f)
                    val speed = releaseSpeed(-velocity.calculateVelocity().x, lastDelta, change.uptimeMillis - lastMotion, limit)
                    scope.launch { state.scroll { with(fling) { performFling(speed) } } }
                }
                break
            }
            val distance = change.position - down.position
            if (!dragging && !cancelled) {
                if (abs(distance.y) > viewConfiguration.touchSlop && abs(distance.y) > abs(distance.x)) cancelled = true
                else if (abs(distance.x) > viewConfiguration.touchSlop) {
                    dragging = true
                    state.dispatchRawDelta(-distance.x + kotlin.math.sign(distance.x) * viewConfiguration.touchSlop)
                }
            } else if (dragging) state.dispatchRawDelta(previous.x - change.position.x)
            if (dragging) change.consume()
            previous = change.position
        }
    }
}

internal fun releaseSpeed(estimate: Float, delta: Float, idleMs: Long, limit: Float): Float =
    if (idleMs > 80 || !estimate.isFinite() || estimate * delta <= 0f) 0f else estimate.coerceIn(-limit, limit)

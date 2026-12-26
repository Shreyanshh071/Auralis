package com.auralis.music.windows.player

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.awt.event.MouseWheelEvent
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
internal fun lyricsWheelScroll(state: LazyListState, onUserScroll: () -> Unit): Modifier =
    wheelScroll(state, onUserScroll)

@Composable
internal fun Modifier.desktopVerticalScroll(state: ScrollState): Modifier =
    then(desktopListScroll(state)).verticalScroll(state)

@Composable
internal fun Modifier.desktopNestedVerticalScroll(state: ScrollState): Modifier {
    val scroll = verticalScroll(state)
    if (com.auralis.music.ui.theme.LocalReducedMotion.current) return scroll
    // The child consumes wheel input first. The inner handler runs before Compose's fallback scroll.
    return scroll.then(wheelScrollWithPass(state, null, false, null, PointerEventPass.Main))
}

@Composable
internal fun desktopListScroll(state: ScrollableState, deferWheel: ((Float) -> Boolean)? = null): Modifier {
    if (com.auralis.music.ui.theme.LocalReducedMotion.current) return Modifier
    return wheelScroll(state, null, deferWheel = deferWheel)
}

@Composable
internal fun wheelScroll(state: ScrollableState, onUserScroll: (() -> Unit)?,
    horizontal: Boolean = false, deferWheel: ((Float) -> Boolean)? = null): Modifier =
    wheelScrollWithPass(state, onUserScroll, horizontal, deferWheel, PointerEventPass.Initial)

@Composable
internal fun shelfWheelScroll(state: ScrollableState): Modifier =
    wheelScrollWithPass(state, null, true, null, PointerEventPass.Initial, horizontalOnly = true)

/**
 * Wheel and touchpad travel in display pixels, proportional to the input. Every delta adds its
 * full distance (no per-event or per-burst clamp) and the list eases toward the unspent total, so
 * speed follows how much input arrived and how fast. Precision-touchpad deltas are fractional and
 * already carry the OS's own motion and inertia, so they ease over a much shorter window and are
 * never accelerated. Notches from a fast-spun mouse wheel travel progressively farther each.
 */
@Composable
private fun wheelScrollWithPass(state: ScrollableState, onUserScroll: (() -> Unit)?,
    horizontal: Boolean, deferWheel: ((Float) -> Boolean)?,
    eventPass: PointerEventPass, horizontalOnly: Boolean = false): Modifier {
    val defer by rememberUpdatedState(deferWheel)
    val reduced = com.auralis.music.ui.theme.LocalReducedMotion.current
    val density = LocalDensity.current
    val lyrics = onUserScroll != null
    val unit = with(density) { 48.dp.toPx() }
    val callback by rememberUpdatedState(onUserScroll)
    val motion = remember(state) { WheelMotion() }
    val requests = remember(state) { Channel<Unit>(Channel.CONFLATED) }
    LaunchedEffect(state) {
        for (request in requests) {
            if (abs(motion.pending) <= .25f) continue
            try {
                state.scroll(MutatePriority.UserInput) {
                    var lastFrame = 0L
                    while (abs(motion.pending) > .25f) {
                        withFrameNanos { frame ->
                            val seconds = if (lastFrame == 0L) {
                                if (lyrics) 1f / 60f else 1f / 120f
                            } else
                                ((frame - lastFrame) / 1_000_000_000f).coerceIn(1f / 480f, 1f / 20f)
                            lastFrame = frame
                            var step = if (lyrics) {
                                val ease = if (motion.precise) PRECISE_EASE_SECONDS else NOTCH_EASE_SECONDS
                                motion.pending * (1f - exp(-seconds / ease))
                            } else {
                                motion.nextStep(seconds, if (horizontal && motion.precise) 90f else 34f)
                            }
                            // Land the tail instead of creeping through sub-pixel frames.
                            if (abs(motion.pending - step) < .5f) step = motion.pending
                            val consumed = scrollBy(step)
                            motion.pending -= consumed
                            // Discard travel at a boundary so reversing the wheel responds immediately.
                            if (abs(consumed - step) > .5f ||
                                (step > 0f && !state.canScrollForward) ||
                                (step < 0f && !state.canScrollBackward)) motion.stop()
                        }
                    }
                    motion.stop()
                }
            } catch (cancelled: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancelled
                // A drag/seek can interrupt a wheel gesture. Keep the input collector alive
                // so the next wheel event still works, without resuming the old momentum.
                motion.stop()
            }
        }
    }
    return Modifier.pointerInput(state, unit, horizontal, reduced, eventPass) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(eventPass)
                if (event.type != PointerEventType.Scroll) continue
                if (event.changes.any { it.isConsumed }) {
                    if (eventPass == PointerEventPass.Main) motion.stop()
                    continue
                }
                val dy = event.changes.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                val dx = event.changes.sumOf { it.scrollDelta.x.toDouble() }.toFloat()
                val shift = event.keyboardModifiers.isShiftPressed || (event.nativeEvent as? MouseWheelEvent)?.isShiftDown == true
                if (horizontalOnly && !shift && abs(dx) <= abs(dy)) continue
                val delta = if (horizontal && abs(dx) > abs(dy)) dx else dy
                if (!delta.isFinite() || delta == 0f) continue
                val wheel = event.nativeEvent as? MouseWheelEvent
                if (wheel?.isControlDown == true && !lyrics || defer?.invoke(delta) == true) continue
                if (horizontal && !(if (delta > 0) state.canScrollForward else state.canScrollBackward)) continue
                if (!horizontal && !lyrics && (shift ||
                        event.changes.any { abs(it.scrollDelta.x) > abs(it.scrollDelta.y) })) continue
                callback?.invoke()
                val time = event.changes.first().uptimeMillis
                val sinceLast = time - motion.lastInput
                val sameGesture = motion.lastInput != 0L && sinceLast in 0..GESTURE_GAP_MS
                val reversed = motion.pending != 0f && sign(delta) != sign(motion.pending) ||
                    sameGesture && sign(delta) != motion.direction
                motion.lastInput = time
                motion.direction = sign(delta)
                // A touchpad's fractional deltas mark the whole gesture as precise, including
                // any whole-number deltas inside it.
                val fractional = abs(delta - delta.roundToInt()) > .001f
                motion.precise = fractional || (sameGesture && !reversed && motion.precise)
                if (reversed) motion.stop()
                // Precision gestures already include OS inertia. Let Compose handle the original
                // event and cancel any outstanding wheel tail, even on a change of input device.
                if (!horizontal && !lyrics && motion.precise) {
                    motion.stop()
                    continue
                }
                motion.boost = if (!lyrics || motion.precise || !sameGesture || reversed) 1f else {
                    val rate = ((ACCELERATION_SLOW_MS - sinceLast).toFloat() /
                        (ACCELERATION_SLOW_MS - ACCELERATION_FAST_MS)).coerceIn(0f, 1f)
                    (motion.boost + (1f + rate * (MAX_NOTCH_BOOST - 1f))) / 2f
                }
                val travel = if (wheel?.scrollType == MouseWheelEvent.WHEEL_BLOCK_SCROLL) {
                    val pageSize = if (horizontal) size.width else (state as? ScrollState)?.viewportSize ?: size.height
                    delta * pageSize * .85f
                } else {
                    // Honour Windows' "lines per notch"; 48dp is the default three lines.
                    val lines = wheel?.scrollAmount?.takeIf { it > 0 } ?: 3
                    delta * unit * (lines / 3f) * motion.boost
                }
                if (horizontal && reduced) {
                    state.dispatchRawDelta(travel)
                    event.changes.forEach { it.consume() }
                    continue
                }
                motion.pending += travel
                event.changes.forEach { it.consume() }
                if (abs(motion.pending) > .25f) requests.trySend(Unit)
            }
        }
    }
}

/** Notches ease over ~85ms; touchpad input already moves smoothly, so it follows within ~30ms. */
private const val NOTCH_EASE_SECONDS = .085f
private const val PRECISE_EASE_SECONDS = .03f
private const val GESTURE_GAP_MS = 250L
/** Notches slower than this apart travel 1x; at [ACCELERATION_FAST_MS] apart they reach the full boost. */
private const val ACCELERATION_SLOW_MS = 110L
private const val ACCELERATION_FAST_MS = 20L
private const val MAX_NOTCH_BOOST = 2.5f

internal class WheelMotion(
    var pending: Float = 0f,
    var precise: Boolean = false,
    var boost: Float = 1f,
    var direction: Float = 0f,
    var lastInput: Long = 0L,
) {
    private var velocity = 0f

    // Exact critically damped spring over the elapsed frame. More wheel ticks move
    // the target without restarting the animation or creating a velocity jump.
    fun nextStep(seconds: Float, rate: Float): Float {
        val decay = exp(-rate * seconds)
        val slope = rate * pending - velocity
        val remaining = (pending + slope * seconds) * decay
        velocity = (velocity + rate * slope * seconds) * decay
        return pending - remaining
    }

    fun stop() {
        pending = 0f
        velocity = 0f
    }
}

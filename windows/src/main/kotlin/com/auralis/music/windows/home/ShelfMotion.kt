package com.auralis.music.windows.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.windows.player.WheelMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Move by the number of complete cards that fit, including a shorter final page. */
internal fun shelfTarget(position: Float, stride: Int, gap: Int, width: Int, count: Int, direction: Int): Int {
    val columns = ((width + gap) / stride).coerceAtLeast(1)
    val end = (count * stride - gap - width).coerceAtLeast(0)
    return (((position / stride).roundToInt() + direction * columns) * stride).coerceIn(0, end)
}

@Composable
internal fun rememberShelfPage(list: LazyListState): (Int) -> Unit {
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    return remember(list, scope, reduced) {
        val motion = WheelMotion()
        var animation: Job? = null
        val move: (Int) -> Unit = move@{ direction ->
            val layout = list.layoutInfo
            val first = layout.visibleItemsInfo.firstOrNull() ?: return@move
            val gap = layout.mainAxisItemSpacing
            val stride = first.size + gap
            if (stride <= 0) return@move
            val position = first.index * stride - first.offset
            val width = layout.viewportEndOffset - layout.viewportStartOffset
            // Rapid clicks retarget one spring. Reversals drop the remaining forward travel.
            if (animation?.isActive != true || motion.pending * direction < 0f) motion.stop()
            val target = shelfTarget(position + motion.pending, stride, gap, width, layout.totalItemsCount, direction)
            motion.pending = (target - position).toFloat()
            if (animation?.isActive == true) return@move
            animation = scope.launch {
                list.scroll {
                    var previous = 0L
                    while (abs(motion.pending) > .25f) {
                        val frame = withFrameNanos { it }
                        val dt = if (previous == 0L) 1f / 120 else ((frame - previous) * 1e-9f).coerceIn(0f, .05f)
                        previous = frame
                        val step = if (reduced || abs(motion.pending) < 1f) motion.pending else motion.nextStep(dt, 20f)
                        val consumed = scrollBy(step)
                        motion.pending -= consumed
                        if (abs(consumed - step) > .5f || reduced) break
                    }
                }
            }
        }
        move
    }
}

/** Animate just the clipped part of the shelf. Fully visible cards stay flat and readable. */
@Composable
internal fun Modifier.shelfEdge(list: LazyListState, index: Int): Modifier {
    if (LocalReducedMotion.current) return this
    return graphicsLayer {
        val layout = list.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
        val edge = if (item == null || item.size == 0) 0f else {
            val left = (layout.viewportStartOffset - item.offset).coerceAtLeast(0)
            val right = (item.offset + item.size - layout.viewportEndOffset).coerceAtLeast(0)
            ((right - left).toFloat() / item.size).coerceIn(-1f, 1f)
        }
        val t = abs(edge)
        val ease = t * t * (3f - 2f * t)
        cameraDistance = size.width * 3f
        rotationY = -edge * 9f
        scaleX = 1f - .055f * ease
        scaleY = scaleX
        alpha = 1f - .32f * ease
    }
}

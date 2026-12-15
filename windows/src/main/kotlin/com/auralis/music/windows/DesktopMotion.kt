package com.auralis.music.windows

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/**
 * High refresh uses Compose's native display clock. For the 60 Hz preference sample
 * that same clock at absolute deadlines, so 144 Hz doesn't round down to 48 Hz.
 * Only transition animation updates are paced. Never block the event or render thread.
 */
internal suspend fun runDesktopTransition(highRefresh: Boolean, limitFrameGaps: Boolean = false, animate: suspend () -> Unit) {
    val clock = currentCoroutineContext()[MonotonicFrameClock]
    if ((highRefresh && !limitFrameGaps) || clock == null) return animate()
    withContext(TransitionClock(clock, highRefresh, limitFrameGaps)) { animate() }
}

private class TransitionClock(
    private val display: MonotonicFrameClock,
    private val highRefresh: Boolean,
    private val limitFrameGaps: Boolean
) : MonotonicFrameClock {
    private var lastDisplayTime: Long? = null
    private var animationTime = 0L
    private var nextFrame = 0L

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
        val period = 1_000_000_000L / 60
        while (true) {
            val now = display.withFrameNanos { it }
            if (!highRefresh && nextFrame != 0L && now + 500_000L < nextFrame) continue
            nextFrame = if (nextFrame == 0L || now - nextFrame >= period) now + period else nextFrame + period
            if (!limitFrameGaps) return onFrame(now)
            // A cold layout or shader compilation can consume an entire short transition.
            // Keep display sampling on real time, but advance motion by at most two 60 Hz frames.
            val previous = lastDisplayTime
            lastDisplayTime = now
            animationTime = if (previous == null) now else animationTime + (now - previous).coerceIn(0L, 33_333_334L)
            return onFrame(animationTime)
        }
    }
}

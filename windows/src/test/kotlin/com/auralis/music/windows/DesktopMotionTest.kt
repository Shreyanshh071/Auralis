package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.withFrameNanos
import com.auralis.music.windows.player.PlayerCloseSpec
import com.auralis.music.windows.player.PlayerFrameLimitNanos
import com.auralis.music.windows.player.PlayerOpenSpec
import com.auralis.music.windows.player.PlayerReopenSpec
import com.auralis.music.windows.player.playerContentLift
import com.auralis.music.windows.player.playerOpacity
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopMotionTest {
    private fun updatesPerSecond(highRefresh: Boolean, hz: Int): Int {
        val display = object : MonotonicFrameClock {
            var tick = 0L
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R) =
                onFrame(tick++ * 1_000_000_000L / hz)
        }
        var updates = 0
        runBlocking(display) {
            runDesktopTransition(highRefresh) {
                while (withFrameNanos { it } < 1_000_000_000L) updates++
            }
        }
        return updates
    }

    @Test fun displayTimingAndLimitFollowActualRefreshIntervals() {
        for (hz in listOf(60, 90, 120, 144, 165, 240)) {
            assertEquals(hz, updatesPerSecond(true, hz))
            assertTrue(updatesPerSecond(false, hz) in 59..60)
        }
    }

    @Test fun stalledPlayerFramesStillReachTheBarBeforeFadingOut() {
        val display = object : MonotonicFrameClock {
            var tick = 0L
            var dispatching = false
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                val now = tick * 16_666_667L + if (tick >= 3) 115_000_000L else 0L
                tick++
                dispatching = true
                return try { onFrame(now) } finally { dispatching = false }
            }
        }
        val samples = mutableListOf<Float>()
        runBlocking(display) {
            val progress = Animatable(1f)
            runDesktopTransition(true, limitFrameGaps = true, maxFrameNanos = PlayerFrameLimitNanos) {
                progress.animateTo(0f, PlayerCloseSpec) {
                    assertTrue(display.dispatching)
                    samples += value
                }
            }
        }
        assertEquals(1f, samples.first())
        assertEquals(0f, samples.last())
        assertTrue(samples.zipWithNext().all { (a, b) -> a - b in 0f..0.20f })
        assertTrue(samples.any { it in .055f..0.1f && playerOpacity(it) == 1f })
        assertTrue(samples.count { playerOpacity(it) in .01f..0.99f } >= 2)
    }

    @Test fun freshOpenTravelsContinuouslyAt144HzWithOnlyContentOvershoot() {
        val display = object : MonotonicFrameClock {
            var tick = 0L
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R) =
                onFrame(tick++ * 1_000_000_000L / 144)
        }
        val samples = mutableListOf<Float>()
        runBlocking(display) {
            runDesktopTransition(true, limitFrameGaps = true, maxFrameNanos = PlayerFrameLimitNanos) {
                Animatable(0f).animateTo(1f, PlayerOpenSpec) { samples += value }
            }
        }
        assertTrue(samples.size in 47..51)
        assertTrue(samples.zipWithNext().all { (a, b) -> b - a in 0f..0.055f })
        assertTrue(samples[18] < .85f)
        assertTrue(samples.maxOf(::playerContentLift) in .01f.. .035f)
        assertEquals(0f, playerContentLift(samples.last()))
    }

    @Test fun reopeningMidCloseStartsAtCurrentSizeAndSettlesAfterOneSmallBounce() {
        val display = object : MonotonicFrameClock {
            var tick = 0L
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                yield() // Like a real display, suspend between frames so cancellation is observed.
                return onFrame(tick++ * 16_666_667L)
            }
        }
        val samples = mutableListOf<Float>()
        runBlocking(display) {
            val progress = Animatable(1f)
            val close = launch {
                runDesktopTransition(false, limitFrameGaps = true, maxFrameNanos = PlayerFrameLimitNanos) {
                    progress.animateTo(0f, PlayerCloseSpec) {
                        if (value < .5f) this@launch.cancel()
                    }
                }
            }
            close.join()
            val interruptedAt = progress.value
            assertTrue(interruptedAt in .3f..0.5f, "Interrupted at $interruptedAt")
            runDesktopTransition(false, limitFrameGaps = true, maxFrameNanos = PlayerFrameLimitNanos) {
                progress.animateTo(1f, PlayerReopenSpec) { samples += value }
            }
            assertEquals(interruptedAt, samples.first(), .0001f)
        }
        assertTrue(samples[8] > .95f)
        assertTrue(samples.max() in 1.001f..1.035f)
        assertEquals(1f, samples.last())
    }
}

package com.auralis.music.windows

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.runBlocking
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
}

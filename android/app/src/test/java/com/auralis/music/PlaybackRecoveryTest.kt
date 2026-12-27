package com.auralis.music

import com.auralis.music.data.service.PlaybackRecovery
import org.junit.Assert.*
import org.junit.Test

class PlaybackRecoveryTest {
    @Test fun repeatedStallsShortenWaitAndQualityChangeIsTrackScoped() {
        val recovery = PlaybackRecovery()
        assertEquals(6_000L, recovery.rebufferDelayMs(0))
        assertEquals(750L, recovery.rebufferDelayMs(12_000))
        assertEquals(6_000L, recovery.rebufferDelayMs(60_000))
        recovery.switchedToStandard()
        recovery.tryAgain(90_000)
        assertTrue(recovery.avoidLossless)
        recovery.reset()
        assertFalse(recovery.avoidLossless)
        assertEquals(6_000L, recovery.rebufferDelayMs(61_000))
    }

    @Test fun repeatedFailureAtCachedBoundaryChangesSourceThenStopsRetrying() {
        val recovery = PlaybackRecovery()
        assertTrue(recovery.tryAgain(27_831))
        assertFalse(recovery.bypassLossless)
        assertTrue(recovery.tryAgain(27_898))
        assertTrue(recovery.bypassLossless)
        assertFalse(recovery.tryAgain(27_831))
    }

    @Test fun progressOrNewTrackRestoresFirstRetry() {
        val recovery = PlaybackRecovery()
        repeat(2) { recovery.tryAgain(27_831) }
        assertTrue(recovery.tryAgain(52_767))
        assertFalse(recovery.bypassLossless)
        recovery.reset()
        assertTrue(recovery.tryAgain(0))
        assertEquals(1, recovery.attempt)
    }
}

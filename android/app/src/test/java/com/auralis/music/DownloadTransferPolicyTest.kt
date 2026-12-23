package com.auralis.music

import com.auralis.music.data.download.DownloadTransferPolicy
import org.junit.Assert.*
import org.junit.Test

class DownloadTransferPolicyTest {
    @Test fun slowLosslessSourceFallsBackAfterGracePeriod() {
        assertFalse(DownloadTransferPolicy.isTooSlow(true, 19_000, 10_000))
        assertTrue(DownloadTransferPolicy.isTooSlow(true, 20_000, 32_000))
        assertFalse(DownloadTransferPolicy.isTooSlow(true, 20_000, 512_000))
    }

    @Test fun standardAudioAllowsLowerBandwidthButRejectsTrickle() {
        assertFalse(DownloadTransferPolicy.isTooSlow(false, 20_000, 100_000))
        assertTrue(DownloadTransferPolicy.isTooSlow(false, 20_000, 20_000))
        assertEquals(120_000L, DownloadTransferPolicy.sourceBudgetMs(true))
        assertEquals(180_000L, DownloadTransferPolicy.sourceBudgetMs(false))
    }
}

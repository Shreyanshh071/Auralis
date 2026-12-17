package com.auralis.music.desktop.playback

import com.auralis.music.data.network.FailureCategory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopPlaybackRecoveryPolicyTest {
    @Test fun exhaustedMidSongRecoveryKeepsTheQueueAtTheInterruptedTrack() {
        assertTrue(shouldHoldFailedPlayback(FailureCategory.MEDIA_FORBIDDEN, 45_026, isDeferred = false))
        assertTrue(shouldHoldFailedPlayback(FailureCategory.PLAYER, 45_026, isDeferred = false))
    }

    @Test fun startupOnlySkipsTrackSpecificFailures() {
        assertFalse(shouldHoldFailedPlayback(FailureCategory.CONTENT_UNAVAILABLE, 0, isDeferred = false))
        assertFalse(shouldHoldFailedPlayback(FailureCategory.MEDIA_FORBIDDEN, 0, isDeferred = false))
        assertTrue(shouldHoldFailedPlayback(FailureCategory.NETWORK_UNAVAILABLE, 0, isDeferred = false))
        assertTrue(shouldHoldFailedPlayback(FailureCategory.CONTENT_UNAVAILABLE, 0, isDeferred = true))
    }
}

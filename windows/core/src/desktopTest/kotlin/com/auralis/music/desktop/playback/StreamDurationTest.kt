package com.auralis.music.desktop.playback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamDurationTest {
    @Test fun rejectsShortPreviewsForDifferentFullLengthTracks() {
        assertTrue(isTruncatedStream(durationSec = 399, streamMs = 30_000))
        assertTrue(isTruncatedStream(durationSec = 214, streamMs = 29_800))
        assertTrue(isTruncatedStream(durationSec = 55, streamMs = 30_000))
        assertTrue(isTruncatedStream(durationSec = 120, streamMs = 58_000))
    }

    @Test fun permitsRealShortTracksUnknownLengthsAndNormalTimingDifferences() {
        assertFalse(isTruncatedStream(durationSec = 30, streamMs = 29_800))
        assertFalse(isTruncatedStream(durationSec = 399, streamMs = 397_000))
        assertFalse(isTruncatedStream(durationSec = 399, streamMs = 0))
        assertFalse(isTruncatedStream(durationSec = 32, streamMs = 30_000))
        for (unknown in listOf(0L, 200L, 210L)) {
            assertFalse(isTruncatedStream(durationSec = unknown, streamMs = 30_000))
        }
    }

    @Test fun cleanFinishWithSmallDurationDriftDoesNotReplayTheEnding() {
        assertFalse(streamEndedEarly(225_250, 230_867, hasUpstreamFailure = false))
        assertTrue(streamEndedEarly(225_250, 230_867, hasUpstreamFailure = true))
        assertFalse(streamEndedEarly(222_439, 230_867, hasUpstreamFailure = false))
        assertFalse(streamEndedEarly(222_689, 230_867, hasUpstreamFailure = false))
        assertTrue(streamEndedEarly(222_439, 230_867, hasUpstreamFailure = true))
        assertTrue(streamEndedEarly(219_000, 230_867, hasUpstreamFailure = false))
        assertTrue(streamEndedEarly(584_999, 600_000, hasUpstreamFailure = false))
        assertTrue(streamEndedEarly(0, 5_500, hasUpstreamFailure = false))
        assertFalse(streamEndedEarly(225_250, 0, hasUpstreamFailure = false))
    }

    @Test fun watchdogCanFinishTheTrackWithoutReopeningItsTail() {
        assertTrue(stalledAtTrackEnd(durationSec = 253, streamMs = 0, positionMs = 239_522))
        assertTrue(stalledAtTrackEnd(durationSec = 237, streamMs = 0, positionMs = 225_250))
        assertTrue(stalledAtTrackEnd(durationSec = 230, streamMs = 230_867, positionMs = 225_250))
        assertFalse(stalledAtTrackEnd(durationSec = 253, streamMs = 30_000, positionMs = 29_500))
        assertFalse(stalledAtTrackEnd(durationSec = 253, streamMs = 253_000, positionMs = 180_000))
        assertFalse(stalledAtTrackEnd(durationSec = 0, streamMs = 0, positionMs = 225_250))
        assertFalse(stalledAtTrackEnd(durationSec = 30, streamMs = 30_000, positionMs = 0))
    }
}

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
}

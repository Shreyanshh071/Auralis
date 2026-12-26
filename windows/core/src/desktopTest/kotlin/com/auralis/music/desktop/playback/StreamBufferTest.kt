package com.auralis.music.desktop.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamBufferTest {
    @Test fun extraBufferExpiresAndRenewsAfterAnotherStall() {
        val buffer = StreamBuffer()
        assertEquals(1200, buffer.cacheMs(true, 0))
        assertEquals(1800, buffer.cacheMs(false, 0))
        buffer.onStall(0)
        assertEquals(3000, buffer.cacheMs(true, 1))
        buffer.onStall(100_000_000_000L)
        assertEquals(3000, buffer.cacheMs(false, 180_000_000_000L))
        assertEquals(1800, buffer.cacheMs(false, 280_000_000_000L))
    }

    @Test fun explicitRelaySettingDoesNotAffectDirectStreams() {
        val buffer = StreamBuffer(950)
        buffer.onStall(0)
        assertEquals(950, buffer.cacheMs(true, 1))
        assertEquals(3000, buffer.cacheMs(false, 1))
    }

    @Test fun refusedStreamsGetShorterGracePeriod() {
        assertEquals(2000L, stallDeadlineMs(true, true))
        assertEquals(2000L, stallDeadlineMs(false, true))
        assertEquals(4500L, stallDeadlineMs(true, false))
        assertEquals(6000L, stallDeadlineMs(false, false))
    }
}

package com.auralis.music

import com.auralis.music.data.service.acceptsWebPlaybackCallback
import com.auralis.music.data.service.acceptsWebPlaybackPage
import com.auralis.music.data.service.webPlaybackVideoId
import org.junit.Assert.*
import org.junit.Test

class WebPlaybackCallbackPolicyTest {
    @Test fun `web fallback uses the matched recording for a catalog track`() {
        assertEquals("recording01", webPlaybackVideoId("sp_17EQgR65WFWBb2fyg12thT", "recording01"))
        assertEquals("recording01", webPlaybackVideoId("original123", "recording01"))
        assertEquals("original123", webPlaybackVideoId("original123", "bad-match"))
    }

    @Test fun `web fallback only opens playable video ids`() {
        assertNull(webPlaybackVideoId("spotify:track:17EQgR65WFWBb2fyg12thT", null))
        assertNull(webPlaybackVideoId("sp_local123", null))
        assertNull(webPlaybackVideoId("unavailable:recording01", "recording01"))
    }

    @Test fun `page finishing after native handoff cannot restart web audio`() {
        assertTrue(acceptsWebPlaybackPage("recording-a", 10, 10, "recording-a"))
        // stop clears the active recording and advances the request, while Chromium
        // can still deliver the old navigation's page-finished event.
        assertFalse(acceptsWebPlaybackPage(null, 11, 10, "recording-a"))
        assertFalse(acceptsWebPlaybackCallback(null, 11, 10))
        assertFalse(acceptsWebPlaybackCallback(null, 11, 11))
    }

    @Test fun `previous recording callbacks cannot control the new song`() {
        assertFalse(acceptsWebPlaybackPage("recording-b", 12, 10, "recording-a"))
        assertFalse(acceptsWebPlaybackPage("recording-b", 12, 12, "recording-a"))
        assertFalse(acceptsWebPlaybackCallback("recording-b", 12, 10))
        assertTrue(acceptsWebPlaybackPage("recording-b", 12, 12, "recording-b"))
        assertTrue(acceptsWebPlaybackCallback("recording-b", 12, 12))
    }

    @Test fun `old navigation to the same recording cannot inherit a new request`() {
        assertFalse(acceptsWebPlaybackPage("recording-a", 13, 10, "recording-a"))
        assertFalse(acceptsWebPlaybackCallback("recording-a", 13, 0))
    }
}

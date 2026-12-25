package com.auralis.music.data.network

import org.junit.Assert.*
import org.junit.Test

class SpicyLyricsAccessTest {
    @Test fun acceptsAndTrimsTheBundledPublishableKey() {
        assertEquals("sl_pk_application", SpicyLyricsAccess.resolve(" sl_pk_application "))
    }
    @Test fun secretsAndMalformedKeysAreNeverUsed() {
        assertEquals("", SpicyLyricsAccess.resolve("sl_sk_never"))
        assertEquals("", SpicyLyricsAccess.resolve("invalid"))
        assertEquals("", SpicyLyricsAccess.resolve(""))
    }
}

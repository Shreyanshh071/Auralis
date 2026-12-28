package com.auralis.music

import com.auralis.music.ui.screens.redactLogLine
import org.junit.Assert.assertEquals
import org.junit.Test

class LogcatRedactionTest {
    @Test fun filtersCredentialsBeforeCopying() {
        listOf("Authorization: Bearer private", "Cookie: SID=private; other=private",
            """{"apiKey":"private"}""", "https://test.invalid/?key=private",
            "https://user:private@test.invalid", "refresh_token=private", "password=private value",
            "sk-private").forEach { assertEquals("[credentials redacted]", redactLogLine(it)) }
        assertEquals("Translation HTTP 429", redactLogLine("Translation HTTP 429"))
    }
}

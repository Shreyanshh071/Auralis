package com.auralis.music.windows.profile

import com.auralis.music.data.network.YouTubeSession
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class YouTubeRenewalTest {
    private val old = "LOGIN_INFO=old; SAPISID=old"
    private val fresh = "LOGIN_INFO=new; SAPISID=new"

    @BeforeTest fun connect() = YouTubeSession.save(old, "", "1", "Listener", "channel||user")
    @AfterTest fun disconnect() = YouTubeSession.signOut()

    private fun client(id: String, beforeReply: () -> Unit = {}) =
        YouTubeMusicClient(old, "1", renewal = { fresh }) { _, _, headers ->
            if (headers["Cookie"] == old) """{"LOGGED_IN":false}"""
            else {
                assertEquals(fresh, headers["Cookie"])
                beforeReply()
                """{"LOGGED_IN":true,"SESSION_INDEX":1,"DATASYNC_ID":"$id||user"}"""
            }
        }

    @Test fun acceptsRotatedCredentialForVerifiedChannel() = runBlocking {
        val api = client("channel")
        api.resolveScope()
        assertEquals(fresh, api.sessionCookie)
        assertEquals("channel", YouTubeSession.syncIdFor(fresh, "1"))
    }

    @Test fun rejectsDifferentChannel() = runBlocking {
        val api = client("other")
        val error = assertFailsWith<IllegalStateException> { api.resolveScope() }
        assertTrue(error.message.orEmpty().contains("verify the saved YouTube channel"))
        assertEquals(old, api.sessionCookie)
        assertEquals("channel", YouTubeSession.syncIdFor(old, "1"))
    }

    @Test fun cannotUndoSignOutDuringRenewal() = runBlocking {
        val api = client("channel") { YouTubeSession.signOut() }
        assertFailsWith<IllegalStateException> { api.resolveScope() }
        assertFalse(YouTubeSession.isSignedIn)
    }
}

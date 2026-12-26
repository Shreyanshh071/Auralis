package com.auralis.music.windows.profile

import com.auralis.music.data.network.YouTubeSession
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class YouTubeBrowserAccountTest {
    private val session = "LOGIN_INFO=browser; SAPISID=browser"
    private val previous = "LOGIN_INFO=old; SAPISID=old"

    @BeforeTest fun setup() = YouTubeSession.save(previous, "", "0", "Original", "original")
    @AfterTest fun cleanup() = YouTubeSession.signOut()

    private suspend fun discover() = browserAccounts(session) { url, body, headers ->
        val index = headers.getValue("X-Goog-AuthUser")
        assertEquals(session, headers["Cookie"])
        if (body == null) {
            assertTrue(url.endsWith("?authuser=$index"))
            if (index.toInt() > 2) return@browserAccounts """{"LOGGED_IN":false}"""
            val actual = if (index == "2") "0" else index
            """{"LOGGED_IN":true,"SESSION_INDEX":$actual,"DATASYNC_ID":"channel$actual||user","VISITOR_DATA":"visitor$actual"}"""
        } else {
            assertTrue(url.contains("account/account_menu"))
            if (index == "2") return@browserAccounts """{"responseContext":{"dataSyncId":"channel0||user"}}"""
            assertEquals("channel$index", body.getJSONObject("context").getJSONObject("user").getString("onBehalfOfUser"))
            """{"activeAccountHeaderRenderer":{"accountName":{"simpleText":"Listener $index"},"channelHandle":{"simpleText":"@listener$index"}}}"""
        }
    }

    @Test fun browsingWithoutSelectionPreservesSessionAndIgnoresDefaultRedirect() = runBlocking {
        val revision = YouTubeSession.revision.value
        val choices = discover()
        assertEquals(listOf("@listener0", "@listener1"), choices.map { it.identity.subtitle })
        assertEquals(revision, YouTubeSession.revision.value)
        assertEquals("original", YouTubeSession.syncIdFor(previous, "0"))
    }

    @Test fun secondAccountCarriesItsOwnScopeIntoSubsequentRequests() = runBlocking {
        var remembered = 0
        discover()[1].connect { remembered++ }
        assertEquals(1, remembered)
        assertEquals("channel1", YouTubeSession.syncIdFor(session, "1"))
        assertEquals("Listener 1", YouTubeSession.accountLabel.value)
        assertEquals("visitor1", YouTubeSession.visitorData)
        val client = YouTubeMusicClient { url, _, headers ->
            assertTrue(url.endsWith("?authuser=1"))
            assertEquals("1", headers["X-Goog-AuthUser"])
            """{"LOGGED_IN":true,"SESSION_INDEX":1,"DATASYNC_ID":"channel1||user"}"""
        }
        client.resolveScope()
        assertEquals("1", client.scope.authUser)
    }

    @Test fun missingSelectionCannotSilentlySwitchToDefault() = runBlocking {
        discover()[1].connect {}
        val client = YouTubeMusicClient { _, _, _ ->
            """{"LOGGED_IN":true,"SESSION_INDEX":0,"DATASYNC_ID":"channel0||user"}"""
        }
        assertFailsWith<IllegalStateException> { client.resolveScope() }
        assertEquals("channel1", YouTubeSession.syncIdFor(session, "1"))
    }

    @Test fun loggedOutProfileLeavesOriginalAccountAlone() = runBlocking {
        assertFailsWith<IllegalStateException> {
            browserAccounts(session) { _, _, _ -> """{"LOGGED_IN":false}""" }
        }
        assertEquals("original", YouTubeSession.syncIdFor(previous, "0"))
    }

    @Test fun skippedAndDuplicateSlotsDoNotHideLaterAccounts() = runBlocking {
        val choices = browserAccounts(session) { _, body, headers ->
            val index = headers.getValue("X-Goog-AuthUser")
            if (index == "1") error("Unavailable account")
            if (index !in listOf("0", "3", "5")) return@browserAccounts """{"LOGGED_IN":false}"""
            val id = if (index == "3") "0" else index
            if (body == null) """{"LOGGED_IN":true,"SESSION_INDEX":$index,"DATASYNC_ID":"channel$id||user"}"""
            else """{"activeAccountHeaderRenderer":{"accountName":{"simpleText":"Account $id"}}}"""
        }
        assertEquals(listOf("0", "5"), choices.map { it.scope.authUser })
        assertEquals("original", YouTubeSession.syncIdFor(previous, "0"))
    }

    @Test fun indexedMenuCanConfirmAnotherAccountWhenHtmlAlwaysReturnsDefault() = runBlocking {
        val choices = browserAccounts(session) { url, body, headers ->
            val index = headers.getValue("X-Goog-AuthUser")
            if (body == null) """{"LOGGED_IN":true,"SESSION_INDEX":0,"DATASYNC_ID":"channel0||user"}"""
            else {
                assertTrue(url.endsWith("&authuser=$index"))
                if (index != "0") {
                    assertFalse(body.getJSONObject("context").getJSONObject("user").has("onBehalfOfUser"))
                    assertFalse(headers.containsKey("X-Goog-PageId"))
                }
                val id = if (index == "4") "4" else "0"
                """{"responseContext":{"mainAppWebResponseContext":{"datasyncId":"channel$id||user"}},
                    "activeAccountHeaderRenderer":{"accountName":{"simpleText":"Listener $id"}}}"""
            }
        }
        assertEquals(listOf("Listener 0", "Listener 4"), choices.map { it.identity.name })
        choices.last().connect {}
        assertEquals("channel4", YouTubeSession.syncIdFor(session, "4"))
    }

    @Test fun missingSyncIdKeepsDistinctMenuAccountsAndRejectsAChangedSelection() = runBlocking {
        var changed = false
        val menu: (String, org.json.JSONObject?, Map<String, String>) -> String = { _, body, headers ->
            val index = headers.getValue("X-Goog-AuthUser").toInt()
            if (body == null) """{"LOGGED_IN":true,"SESSION_INDEX":0,"DATASYNC_ID":"primary||user"}"""
            else if (index > 3) """{"responseContext":{}}"""
            else {
                if (index != 0) assertFalse(body.getJSONObject("context").getJSONObject("user").has("onBehalfOfUser"))
                val id = if (changed) 0 else index
                val field = if (id == 1) "email" else "channelHandle"
                val label = if (id == 1) "listener@example.com" else "@listener$id"
                """{"responseContext":{"visitorData":"test"},"activeAccountHeaderRenderer":{
                    "accountName":{"simpleText":"Listener"},"$field":{"simpleText":"$label"}}}"""
            }
        }
        val accounts = browserAccounts(session, menu)
        assertEquals(4, accounts.size)
        accounts[1].connect {}
        val api = YouTubeMusicClient(transport = menu)
        api.resolveScope()
        assertEquals("1", api.scope.authUser)
        assertNull(api.scope.dataSyncId)
        assertEquals("listener@example.com", api.identity().subtitle)
        changed = true
        assertFailsWith<IllegalStateException> { YouTubeMusicClient(transport = menu).resolveScope() }
        Unit
    }
}

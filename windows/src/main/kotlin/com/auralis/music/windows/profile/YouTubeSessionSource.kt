package com.auralis.music.windows.profile

import com.auralis.music.data.network.YouTubeSession
import com.auralis.music.util.Log
import java.io.File

/**
 * The browser profile the listener picked to connect YouTube Music, remembered so the session can
 * be renewed from that same profile. Google rotates its sign-in cookies; once the browser takes a
 * new one, the copy Auralis holds stops working and YouTube answers "logged out". Re-reading the
 * profile the listener chose (never any other) picks up the current one, so they aren't asked to
 * reconnect while they're still signed in there. A pasted cookie has no profile to renew from.
 */
internal object YouTubeSessionSource {
    private const val TAG = "YouTubeSessionSource"
    private val store by lazy {
        com.auralis.music.util.PropertiesFileKeyValueStore(File(com.auralis.music.util.desktopAppDataDir(), "youtube-session-source.properties"), synchronous = true)
    }

    /** The listener connected from [profile]. */
    fun remember(profile: BrowserYouTubeLogin.Profile) = runCatching {
        store.putStrings(mapOf("mode" to "profile", "browser" to profile.browser, "name" to profile.name, "database" to profile.database.absolutePath,
            "firefox" to profile.firefox.toString(), "localState" to profile.localState?.absolutePath.orEmpty()))
    }

    /** The listener signed in with Google in Auralis's own sign-in window (see [YouTubeBrowserSignIn]). */
    fun rememberSignInWindow() = runCatching { store.putStrings(mapOf("mode" to "auralis", "database" to "")) }

    /** The session came from somewhere else (a pasted cookie): nothing to renew from. */
    fun forget() = runCatching { store.putStrings(mapOf("mode" to "", "database" to "")) }

    fun isRemembered(profile: BrowserYouTubeLogin.Profile): Boolean =
        store.getString("mode", "") == "profile" && store.getString("database", "") == profile.database.absolutePath

    private fun profile(): BrowserYouTubeLogin.Profile? {
        val database = store.getString("database", "").orEmpty().takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile } ?: return null
        return BrowserYouTubeLogin.Profile(store.getString("browser", "").orEmpty(), store.getString("name", "").orEmpty(), database,
            store.getString("firefox", "false") == "true",
            store.getString("localState", "").orEmpty().takeIf { it.isNotBlank() }?.let(::File))
    }

    /** An unverified candidate. The client must confirm the selected account before saving it. */
    suspend fun candidate(stale: String): String? {
        val fresh = if (store.getString("mode", "") == "auralis") {
            YouTubeBrowserSignIn.renew() ?: return null
        } else {
            val profile = profile() ?: return null
            runCatching { BrowserYouTubeLogin.read(profile) }
                .onFailure { Log.w(TAG, "Couldn't renew from ${profile.label}: ${it.message}") }.getOrNull() ?: return null
        }
        return fresh.takeIf { it != stale && YouTubeSession.hasAuthCookies(it) }
    }
}

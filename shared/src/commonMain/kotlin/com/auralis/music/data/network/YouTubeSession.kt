package com.auralis.music.data.network

import com.auralis.music.util.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

/**
 * The user's own YouTube sign-in, used for account features and authenticated playback.
 *
 * Auralis sign-in (email or Google through Firebase) never gives YouTube a session: age-restricted
 * videos answer "Sign in to confirm your age" to every signed-out client, so the only way to play
 * or download them is a real YouTube login. The user signs in to music.youtube.com inside the app
 * ([com.auralis.music.ui.screens.YouTubeSignInScreen]) and its cookies are kept here.
 *
 * The cookie stays on this phone: app-private storage, app backup disabled, never uploaded to
 * Auralis's servers. It is sent only to YouTube.
 */
object YouTubeSession {
    /** Where Android keeps the session (SharedPreferences file name). */
    const val PREFS_NAME = "auralis_youtube_session"
    private const val KEY_COOKIE = "cookie"
    private const val KEY_VISITOR_DATA = "visitor_data"
    private const val KEY_AUTH_USER = "auth_user"
    private const val KEY_ACCOUNT_LABEL = "account_label"
    private const val KEY_DATA_SYNC_ID = "data_sync_id"
    private const val KEY_RAW_DATA_SYNC_ID = "raw_data_sync_id"
    private const val KEY_CLIENT_VERSION = "client_version"
    private const val KEY_NON_PREMIUM_UNTIL = "non_premium_until_ms"
    private const val NON_PREMIUM_TTL_MS = 12 * 3600 * 1000L
    private const val NON_PREMIUM_CONFIRM_THRESHOLD = 2
    @Volatile private var rawDataSyncId: String = ""
    @Volatile var clientVersion: String = ""
        private set
    @Volatile private var nonPremiumUntilMs: Long = 0L
    private val standardOnlyVideoIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    // A primary account's DATASYNC_ID is "user||". Only "channel||user" delegates.
    val delegatedSessionId: String get() = rawDataSyncId.takeIf {
        it.substringAfter("||", "").isNotBlank()
    }?.substringBefore("||").orEmpty()

    fun playlistSyncUserContext(): org.json.JSONObject = org.json.JSONObject()
        .put("lockedSafetyMode", false).apply {
            if (delegatedSessionId.isNotBlank()) put("onBehalfOfUser", delegatedSessionId)
        }

    private var prefs: KeyValueStore? = null

    @Volatile private var cookie: String = ""
    @Volatile var visitorData: String = ""
        private set
    @Volatile private var authUser: String = "0"
    /** The account's session ID, recorded at sign-in (YouTube's DATASYNC_ID, account part). */
    @Volatile private var dataSyncId: String = ""

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _accountLabel = MutableStateFlow("")
    /** Shown in Profile so the user can tell which YouTube account is linked. */
    val accountLabel: StateFlow<String> = _accountLabel.asStateFlow()

    fun init(store: KeyValueStore) {
        if (prefs != null) return
        val p = store
        prefs = p
        cookie = p.getString(KEY_COOKIE, "").orEmpty()
        visitorData = p.getString(KEY_VISITOR_DATA, "").orEmpty()
        authUser = p.getString(KEY_AUTH_USER, "0").orEmpty().ifBlank { "0" }
        dataSyncId = p.getString(KEY_DATA_SYNC_ID, "").orEmpty()
        rawDataSyncId = p.getString(KEY_RAW_DATA_SYNC_ID, "").orEmpty()
        clientVersion = p.getString(KEY_CLIENT_VERSION, "").orEmpty()
        _accountLabel.value = p.getString(KEY_ACCOUNT_LABEL, "").orEmpty()
        _signedIn.value = hasAuthCookies(cookie)
        nonPremiumUntilMs = if (_signedIn.value) {
            p.getString(KEY_NON_PREMIUM_UNTIL, "0")?.toLongOrNull() ?: 0L
        } else 0L
        standardOnlyVideoIds.clear()
    }

    val isSignedIn: Boolean get() = _signedIn.value

    @Volatile var revision: Long = 0
        private set

    /** True when the signed-in YouTube account was confirmed to serve only standard (non-Premium) audio. */
    val isKnownNonPremium: Boolean
        get() = isSignedIn && System.currentTimeMillis() < nonPremiumUntilMs

    /** Clears any cached non-Premium verdict when YouTube delivers a Premium audio stream. */
    fun recordPremiumAudioFound() {
        standardOnlyVideoIds.clear()
        if (nonPremiumUntilMs != 0L) {
            nonPremiumUntilMs = 0L
            prefs?.putStrings(mapOf(KEY_NON_PREMIUM_UNTIL to ""))
        }
    }

    /** Records a standard-only response from YouTube Music; marks the account non-Premium after confirmation. */
    fun recordStandardOnlyAudio(videoId: String) {
        if (!isSignedIn || videoId.isBlank()) return
        standardOnlyVideoIds.add(videoId)
        if (standardOnlyVideoIds.size >= NON_PREMIUM_CONFIRM_THRESHOLD && !isKnownNonPremium) {
            val until = System.currentTimeMillis() + NON_PREMIUM_TTL_MS
            nonPremiumUntilMs = until
            prefs?.putStrings(mapOf(KEY_NON_PREMIUM_UNTIL to until.toString()))
        }
    }

    /** Stable selected-account identity for playlist links; never returns session cookies. */
    fun playlistSyncIdentity(): String {
        check(isSignedIn && dataSyncId.isNotBlank()) { "Reconnect YouTube Music to confirm the account used for playlist sync." }
        return sha1Hex("$authUser|$dataSyncId")
    }

    fun playlistSyncUser(): String = dataSyncId.also { playlistSyncIdentity() }

    @Synchronized
    fun save(cookie: String, visitorData: String, authUser: String, accountLabel: String, dataSyncId: String = "", clientVersion: String = "") {
        this.cookie = cookie
        this.visitorData = visitorData
        this.authUser = authUser.filter(Char::isDigit).ifBlank { "0" }
        this.dataSyncId = normalizeDataSyncId(dataSyncId)
        this.rawDataSyncId = dataSyncId
        this.clientVersion = clientVersion
        prefs?.putStrings(linkedMapOf(
            KEY_COOKIE to cookie,
            KEY_VISITOR_DATA to visitorData,
            KEY_AUTH_USER to this.authUser,
            KEY_ACCOUNT_LABEL to accountLabel,
            KEY_DATA_SYNC_ID to this.dataSyncId,
            KEY_RAW_DATA_SYNC_ID to rawDataSyncId,
            KEY_CLIENT_VERSION to clientVersion,
            KEY_NON_PREMIUM_UNTIL to ""
        ))
        nonPremiumUntilMs = 0L
        standardOnlyVideoIds.clear()
        _accountLabel.value = accountLabel
        _signedIn.value = hasAuthCookies(cookie)
        revision++
    }

    @Synchronized
    fun signOut() {
        cookie = ""
        visitorData = ""
        authUser = "0"
        dataSyncId = ""
        rawDataSyncId = ""
        clientVersion = ""
        nonPremiumUntilMs = 0L
        standardOnlyVideoIds.clear()
        prefs?.clear()
        _accountLabel.value = ""
        _signedIn.value = false
        revision++
    }

    /**
     * YouTube rotates parts of the login (SIDCC, the PSIDTS/PSIDCC pairs) on its responses, the way
     * a browser keeps them fresh. Saving the cookie once at sign-in let it go stale until YouTube
     * treated the app as signed out. This copies those new values into the saved session. Deletions
     * are ignored: only signing out here ends the session.
     */
    val cookieRefresh: okhttp3.Interceptor = okhttp3.Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        val sent = request.header("Cookie")
        if (!sent.isNullOrBlank() && sent == cookie && isYouTubeHost(request.url.host)) {
            absorbSetCookies(okhttp3.Cookie.parseAll(request.url, response.headers))
        }
        response
    }

    private fun isYouTubeHost(host: String) = host == "youtube.com" || host.endsWith(".youtube.com")

    /** Merges fresh values for cookies YouTube sent back; true when the saved session changed. */
    @Synchronized
    fun absorbSetCookies(fresh: List<okhttp3.Cookie>, now: Long = System.currentTimeMillis()): Boolean {
        if (!hasAuthCookies(cookie)) return false
        val updated = mergeCookies(cookie, fresh, now)
        if (updated == cookie) return false
        cookie = updated
        prefs?.putStrings(mapOf(KEY_COOKIE to updated))
        return true
    }

    /** [current] with each live cookie in [fresh] replaced or added; expired or blank ones change nothing. */
    fun mergeCookies(current: String, fresh: List<okhttp3.Cookie>, now: Long): String {
        val jar = LinkedHashMap(parseCookies(current))
        for (c in fresh) {
            if (c.value.isBlank() || c.expiresAt <= now) continue
            jar[c.name] = c.value
        }
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    /** "12345||" or "12345||67890" -> "12345": the part YouTube binds tokens to. */
    fun normalizeDataSyncId(raw: String): String = raw.substringBefore("||").trim()

    /** Signed in means YouTube set its login cookies, not just any cookie from the login page. */
    fun hasAuthCookies(cookie: String): Boolean {
        val names = parseCookies(cookie).keys
        return "LOGIN_INFO" in names &&
            ("SAPISID" in names || "__Secure-3PAPISID" in names || "__Secure-1PAPISID" in names)
    }

    fun parseCookies(cookie: String): Map<String, String> =
        cookie.split(";")
            .mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
            }
            .toMap()

    /**
     * Headers that make an InnerTube request count as this signed-in account: the cookie plus
     * YouTube's SAPISIDHASH authorization (SHA-1 of "timestamp SAPISID origin"), the same scheme
     * youtube.com's own pages use. Empty when signed out.
     */
    fun authHeaders(origin: String): Map<String, String> {
        val current = cookie
        if (!hasAuthCookies(current)) return emptyMap()
        val cookies = parseCookies(current)
        val timestamp = (System.currentTimeMillis() / 1000L).toString()
        val authorization = listOf(
            "SAPISIDHASH" to (cookies["SAPISID"] ?: cookies["__Secure-3PAPISID"]),
            "SAPISID1PHASH" to cookies["__Secure-1PAPISID"],
            "SAPISID3PHASH" to cookies["__Secure-3PAPISID"]
        ).mapNotNull { (scheme, sid) ->
            sid?.takeIf { it.isNotBlank() }?.let { "$scheme ${timestamp}_${sha1Hex("$timestamp $it $origin")}" }
        }.joinToString(" ")

        return buildMap {
            put("Cookie", current)
            put("Authorization", authorization)
            put("X-Origin", origin)
            put("X-Goog-AuthUser", authUser)
            put("X-Youtube-Bootstrap-Logged-In", "true")
            if (visitorData.isNotBlank()) put("X-Goog-Visitor-Id", visitorData)
            if (delegatedSessionId.isNotBlank()) put("X-Goog-PageId", delegatedSessionId)
        }
    }

    private fun sha1Hex(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

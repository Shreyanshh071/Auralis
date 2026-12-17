package com.auralis.music.debug

import android.util.Base64
import android.util.Log
import com.auralis.music.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONObject
import java.time.Instant
import java.time.format.DateTimeFormatterBuilder
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Debug-only probe of the browser verification and ticket flow used by Laya's lossless providers. */
internal class ZarzPlaybackClient {
    enum class Provider(val brokerId: String) { TIDAL("tid"), QOBUZ("qbz") }

    data class Stream(val url: String? = null, val dashManifest: String? = null)

    private data class Session(val id: String, val secret: String)

    private val installId = UUID.randomUUID().toString()
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private var session: Session? = null

    suspend fun beginVerification(): String? {
        session = null
        val url = HOST.newBuilder().addPathSegments("v2/bootstrap")
            .addQueryParameter("app_version", APP_VERSION)
            .addQueryParameter("install_id", installId)
            .build()
        val result = send(Request.Builder().url(url), "Bootstrap")
        if (setSession(result)) return null
        val challenge = result.optString("auth_url").ifBlank { result.optString("challenge_url") }
        val challengeUrl = if (challenge.isNotBlank()) {
            challenge.toHttpUrl()
        } else {
            val challengeId = result.optString("challenge_id")
            check(challengeId.isNotBlank()) { "Zarz returned neither a challenge nor a session." }
            HOST.newBuilder().addPathSegments("v2/challenge")
                .addQueryParameter("id", challengeId)
                .addQueryParameter("cb", "mornye://session-grant?cb_version=v2grant")
                .build()
        }
        check(challengeUrl.scheme == "https" && challengeUrl.host == HOST.host) {
            "Zarz returned an unexpected verification address."
        }
        return challengeUrl.toString()
    }

    suspend fun exchange(grant: String) {
        val body = JSONObject()
            .put("grant", grant)
            .put("install_id", installId)
            .put("app_version", APP_VERSION)
            .put("platform", PLATFORM)
        val result = send(
            Request.Builder().url(HOST.resolve("/v2/session/exchange")!!)
                .post(body.toString().toRequestBody(JSON)),
            "Session exchange",
        )
        check(setSession(result)) { "Zarz returned an incomplete session." }
    }

    suspend fun resolve(provider: Provider, trackId: String): Stream {
        val qobuz = provider == Provider.QOBUZ
        val trackUrl = "https://open.qobuz.com/track/$trackId"
        val resource = if (qobuz) trackUrl else trackId
        val ticketResponse = post(
            "/v2/tickets",
            JSONObject().put("capability", "download_ticket")
                .put("provider", provider.brokerId)
                .put("resource_hash", "${provider.brokerId}:track:$resource".encodeUtf8().sha256().hex()),
            "${provider.name} playback ticket",
        )
        val ticket = ticketResponse.optString("ticket_id").ifBlank { ticketResponse.optString("ticket") }
        check(ticket.isNotBlank()) { "Zarz returned no playback ticket." }
        val request = JSONObject().put("id", trackId)
        if (qobuz) {
            request.put("url", trackUrl).put("type", "track")
                .put("quality", "hi-res-max").put("upload_to_r2", false)
        } else {
            request.put("quality", "LOSSLESS")
        }
        val result = post("/v2/dl/${provider.brokerId}", request, "${provider.name} stream lookup", ticket)
        val data = result.optJSONObject("data") ?: result
        check(!data.optString("assetPresentation").equals("PREVIEW", ignoreCase = true)) {
            "The provider returned a preview."
        }
        if (qobuz) {
            val url = sequenceOf(data, result).flatMap { node ->
                sequenceOf("download_url", "url", "link").map { node.optString(it) }
            }.firstOrNull { it.isNotBlank() }
            return Stream(url = requireHttps(url))
        }

        val encoded = data.optString("manifest")
        check(encoded.isNotBlank()) { "Tidal returned no playback manifest." }
        val manifest = String(Base64.decode(encoded, Base64.DEFAULT), Charsets.UTF_8).trimStart()
        if (manifest.startsWith("{")) {
            val url = JSONObject(manifest).optJSONArray("urls")?.optString(0)
            return Stream(url = requireHttps(url))
        }
        check(manifest.startsWith("<?xml") || manifest.startsWith("<MPD")) {
            "Tidal returned an unrecognized playback manifest."
        }
        return Stream(dashManifest = manifest)
    }

    private fun requireHttps(url: String?): String {
        check(!url.isNullOrBlank() && url.toHttpUrl().isHttps) { "No HTTPS audio URL was returned." }
        return url
    }

    private fun setSession(result: JSONObject): Boolean {
        val id = result.optString("session_id")
        val secret = result.optString("session_secret")
        if (id.isBlank() || secret.isBlank()) return false
        session = Session(id, secret)
        return true
    }

    private suspend fun post(path: String, json: JSONObject, stage: String, ticket: String? = null): JSONObject {
        val active = checkNotNull(session) { "Complete verification first." }
        val text = json.toString()
        val hash = text.encodeUtf8().sha256().hex()
        val now = Instant.now()
        val timestamp = TIMESTAMP.format(now)
        val nonce = UUID.randomUUID().toString().replace("-", "").take(24)
        val rollingKey = sign("${now.epochSecond / 300}:${active.id}", active.secret)
        val signatureInput = listOf(
            "ZARZ-HMAC-V1", "POST", path, "", hash, timestamp, nonce, active.id, APP_VERSION, PLATFORM,
        ).joinToString("\n")
        val request = Request.Builder().url(HOST.resolve(path)!!).post(text.toRequestBody(JSON))
            .header("X-Zarz-Session", active.id)
            .header("X-Zarz-Timestamp", timestamp)
            .header("X-Zarz-Nonce", nonce)
            .header("X-Zarz-Body-SHA256", hash)
            .header("X-Zarz-Signature", sign(signatureInput, rollingKey))
            .header("X-Zarz-App-Version", APP_VERSION)
            .header("X-Zarz-Platform", PLATFORM)
        if (ticket != null) request.header("X-Zarz-Ticket", ticket)
        return send(request, stage)
    }

    private suspend fun send(request: Request.Builder, stage: String): JSONObject = withContext(Dispatchers.IO) {
        val call = request.header("Accept", "application/json")
            .header("User-Agent", "Auralis/${BuildConfig.VERSION_NAME} (Android)")
            .build()
        http.newCall(call).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val result = runCatching { JSONObject(text) }.getOrNull()
            val responseIds = if (response.isSuccessful) emptyList() else listOfNotNull(
                response.header("X-Request-ID")?.takeIf { it.matches(RESPONSE_ID) }?.let { "Request ID $it" },
                response.header("CF-Ray")?.takeIf { it.matches(RESPONSE_ID) }?.let { "Cloudflare Ray $it" },
            )
            Log.i(
                TAG,
                "$stage ${call.method} ${call.url.encodedPath} HTTP ${response.code}" +
                    responseIds.joinToString(" · ", prefix = if (responseIds.isEmpty()) "" else " · "),
            )
            check(response.isSuccessful) {
                val details = listOfNotNull(
                    result?.optString("code")?.takeIf { it.matches(ERROR_CODE) },
                    (result?.optString("error") ?: text).trim().takeIf { it.matches(ERROR_LABEL) },
                    result?.optString("message")?.takeIf { it.matches(ERROR_LABEL) },
                    result?.optString("origin")?.takeIf { it.matches(ERROR_CODE) },
                    "Cloudflare challenge".takeIf { response.header("cf-mitigated") == "challenge" },
                ).distinct()
                val explanation = if (details.isEmpty()) {
                    if (result != null) "JSON error without a displayable reason" else "Non-JSON error"
                } else {
                    details.joinToString(" · ")
                }
                (listOf("$stage failed with HTTP ${response.code}.", explanation) + responseIds).joinToString("\n")
            }
            checkNotNull(result) { "$stage returned invalid JSON." }
        }
    }

    private fun sign(value: String, key: String): String =
        value.encodeUtf8().hmacSha256(key.encodeUtf8()).base64Url().trimEnd('=')

    companion object {
        private val HOST = "https://api.zarz.moe/".toHttpUrl()
        private const val TAG = "AuralisZarz"
        private val RESPONSE_ID = Regex("[A-Za-z0-9_-]{1,80}")
        private const val APP_VERSION = "auralis-android"
        private const val PLATFORM = "extension"
        private val JSON = "application/json".toMediaType()
        private val ERROR_CODE = Regex("[A-Za-z][A-Za-z0-9_]{1,39}")
        private val ERROR_LABEL = Regex("[A-Za-z][A-Za-z ._-]{1,79}")
        private val TIMESTAMP = DateTimeFormatterBuilder().appendInstant(3).toFormatter()
    }
}

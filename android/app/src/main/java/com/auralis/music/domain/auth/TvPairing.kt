package com.auralis.music.domain.auth

import com.auralis.music.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

internal object TvPairing {
    private val origin = if (BuildConfig.TV_PAIR_LOCAL_TEST) {
        "http://127.0.0.1:8799".toHttpUrl()
    } else {
        BuildConfig.CONNECT_REALTIME_URL.replaceFirst("wss://", "https://").toHttpUrl()
            .newBuilder().encodedPath("/").build()
    }
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json".toMediaType()
    val codePattern = Regex("[A-HJ-NP-Z2-9]{8}")
    val approvalPage = origin.resolve("/tv")!!

    class Session(val code: String, private val secret: String, val expiresIn: Int, val interval: Int) {
        val scanUrl = approvalPage.newBuilder().fragment(code).build()
        val displayCode = code.chunked(4).joinToString("-")
        fun claimRequest() = JSONObject().put("code", code).put("secret", secret)
    }

    class RequestFailed(val status: Int) : IOException()

    suspend fun start(): Session {
        val data = post("start", JSONObject())
        val code = data.getString("code")
        val secret = data.getString("secret")
        check(codePattern.matches(code) && secret.length == 43)
        return Session(code, secret, data.getInt("expiresIn").coerceIn(1, 300), data.getInt("interval").coerceIn(4, 60))
    }

    suspend fun poll(session: Session): String? {
        val result = post("poll", session.claimRequest())
        return when (result.getString("status")) {
            "pending" -> null
            "approved" -> result.getString("token")
            else -> throw IOException("Unexpected pairing status")
        }
    }

    suspend fun cancel(session: Session) {
        post("cancel", session.claimRequest())
    }

    suspend fun approve(code: String, token: String) {
        post("approve", JSONObject().put("code", code), token)
    }

    private suspend fun post(action: String, body: JSONObject, token: String? = null): JSONObject =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder().url(origin.resolve("/v1/tv-pair/$action")!!)
                .post(body.toString().toRequestBody(jsonType))
                .apply { token?.let { header("Authorization", "Bearer $it") } }
                .build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!it.isSuccessful) throw RequestFailed(it.code)
                            JSONObject(it.body?.string() ?: throw IOException("Empty pairing response"))
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
}

package com.auralis.music.ui.player

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/** Return the first verified match; a miss never cancels another provider. */
internal suspend fun <T : Any> firstMotionResult(providers: List<suspend () -> T?>): T? =
    coroutineScope {
        val results = Channel<T?>(providers.size)
        val jobs = providers.map { provider ->
            launch {
                var result: T? = null
                try {
                    result = provider()
                } finally {
                    results.trySend(result)
                }
            }
        }
        try {
            repeat(providers.size) {
                results.receive()?.let { return@coroutineScope it }
            }
            null
        } finally {
            jobs.forEach { it.cancel() }
            results.cancel()
        }
    }


// Cancel the actual request when another provider wins, including a pending response body.
internal suspend fun <T> OkHttpClient.motionResponse(request: Request, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use(read)
                    continuation.resume(result)
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }

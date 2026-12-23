package com.auralis.music.data.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

internal class SlowFlacTransfer : IOException("Lossless transfer is too slow")

/**
 * Reuse the open response for the first third. A strong ETag prevents stitching together
 * different versions. Return false before reading for servers that require a single stream.
 * A failed range throws so the manager can retry the whole file with a fresh response.
 */
internal suspend fun downloadFlacRanges(
    client: OkHttpClient,
    request: Request,
    response: Response,
    file: File,
    remainingMs: Long,
    onProgress: (Float) -> Unit
): Boolean {
    val total = response.body?.contentLength() ?: return false
    if (total < 6L * 1024 * 1024 || remainingMs <= 0) return false
    val etag = response.header("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') } ?: return false
    if (response.code != 206 || response.header("Content-Range") != "bytes 0-${total - 1}/$total") return false

    val started = System.nanoTime()
    val received = AtomicLong()
    val lastUpdate = AtomicLong()
    suspend fun copyPart(part: Response, start: Long, end: Long) {
        val input = part.body?.byteStream() ?: throw IOException("Missing FLAC response")
        RandomAccessFile(file, "rw").use { output ->
            output.seek(start)
            var left = end - start
            val buffer = ByteArray(64 * 1024)
            while (left > 0) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (count < 0) throw EOFException("Incomplete FLAC range")
                output.write(buffer, 0, count)
                left -= count
                val bytes = received.addAndGet(count.toLong())
                val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
                if (DownloadTransferPolicy.isTooSlow(true, elapsed, bytes)) throw SlowFlacTransfer()
                val previous = lastUpdate.get()
                if (elapsed - previous >= 200 && lastUpdate.compareAndSet(previous, elapsed)) {
                    onProgress(bytes.toFloat() / total)
                }
            }
        }
    }

    val third = total / 3
    coroutineScope {
        for (index in 1..2) {
            launch(Dispatchers.IO) {
                val start = index * third
                val end = if (index == 2) total else 2 * third
                val range = "$start-${end - 1}"
                val partRequest = request.newBuilder()
                    .header("Range", "bytes=$range")
                    .header("If-Range", etag)
                    .build()
                val call = client.newCall(partRequest)
                call.timeout().timeout(remainingMs, TimeUnit.MILLISECONDS)
                call.execute().use { part ->
                    if (part.code != 206 || part.header("ETag") != etag ||
                        part.header("Content-Range") != "bytes $range/$total" ||
                        part.body?.contentLength() != end - start) {
                        throw IOException("FLAC range could not be verified")
                    }
                    copyPart(part, start, end)
                }
            }
        }
        copyPart(response, 0, third)
        response.close()
    }
    check(received.get() == total && file.length() == total) { "Incomplete FLAC file" }
    onProgress(1f)
    return true
}

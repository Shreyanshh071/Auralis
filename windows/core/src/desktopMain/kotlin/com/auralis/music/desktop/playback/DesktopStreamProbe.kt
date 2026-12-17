package com.auralis.music.desktop.playback

import okhttp3.OkHttpClient
import okhttp3.Request

internal object DesktopStreamProbe {
    fun playable(status: Int) = status == 200 || status == 206

    /** Validate real starting audio, with bounded reads even when a server ignores Range. */
    fun check(client: OkHttpClient, url: String, userAgent: String,
        timeoutMs: Long? = null, resumeFraction: Double = 0.0, firstBlock: (String, ByteArray) -> Unit): Int {
        val started = System.nanoTime()
        var first: ByteArray? = null
        var length = PlaybackResource.clenOf(url)
        val status = readBlock(client, url, userAgent, timeoutMs, 0L, length) { bytes, total ->
            first = bytes
            length = total
        }
        if (!playable(status)) return status
        // Different encodings have different byte offsets. Check the block near the saved
        // playback time as well as the header, within the original probe deadline.
        val total = length ?: 0L
        if (resumeFraction > 0.0 && total > LocalStreamRelay.FIRST_BLOCK_BYTES) {
            val offset = (resumeFraction * total).toLong().coerceIn(0L, total - 1)
            val start = offset - offset % LocalStreamRelay.FIRST_BLOCK_BYTES
            // A server can serve the first megabyte and refuse everything after it.
            // VLC also needs the tail to read the index of some MP4 files.
            val last = (total - 1) / LocalStreamRelay.FIRST_BLOCK_BYTES * LocalStreamRelay.FIRST_BLOCK_BYTES
            for (block in listOf(start, last).distinct()) {
                if (block == 0L) continue
                val remaining = timeoutMs?.minus((System.nanoTime() - started) / 1_000_000)
                if (remaining != null && remaining <= 0) return -1
                val seek = readBlock(client, url, userAgent, remaining, block, total) { _, _ -> }
                if (!playable(seek)) return seek
            }
        }
        firstBlock(url, first ?: return -1)
        return status
    }

    private fun readBlock(client: OkHttpClient, url: String, userAgent: String, timeoutMs: Long?,
        start: Long, knownLength: Long?, accept: (ByteArray, Long?) -> Unit): Int {
        return try {
            val end = minOf(start + LocalStreamRelay.FIRST_BLOCK_BYTES, knownLength?.takeIf { it > 0 } ?: Long.MAX_VALUE) - 1
            val request = Request.Builder().url(url).header("User-Agent", userAgent)
                .header("Range", "bytes=$start-$end")
                .header("Accept-Encoding", "identity").build()
            val call = client.newCall(request)
            if (timeoutMs != null) call.timeout().timeout(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            call.execute().use { response ->
                if (!playable(response.code)) return response.code
                val type = response.header("Content-Type").orEmpty().lowercase()
                if (type.startsWith("text/") || type.contains("json")) return -1
                val range = response.header("Content-Range")
                if (response.code == 206 && range?.startsWith("bytes $start-") != true) return -1
                if (start > 0 && response.code != 206) return -1
                val length = knownLength ?: range?.substringAfter('/')?.toLongOrNull()
                val expected = minOf(LocalStreamRelay.FIRST_BLOCK_BYTES,
                    length?.takeIf { it > start }?.minus(start) ?: LocalStreamRelay.FIRST_BLOCK_BYTES).toInt()
                val bytes = response.body?.byteStream()?.readNBytes(expected) ?: return -1
                if (bytes.size != expected) return -1
                accept(bytes, length)
                response.code
            }
        } catch (_: Exception) { -1 }
    }
}

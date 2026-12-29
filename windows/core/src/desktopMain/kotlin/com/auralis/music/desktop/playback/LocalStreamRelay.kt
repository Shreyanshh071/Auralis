package com.auralis.music.desktop.playback

import com.auralis.music.data.network.FailureCategory
import com.auralis.music.data.network.FailureClassifier
import com.auralis.music.data.network.PlaybackFailure
import com.auralis.music.data.network.YouTubeTraffic
import com.auralis.music.util.Log
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * A loopback HTTP server between libVLC and YouTube's stream servers.
 *
 * Follow libVLC's continuous read with one upstream response, caching aligned blocks for seeks.
 * If that response is refused or cut short, resume with bounded requests at the first missing
 * block. Only 127.0.0.1 can reach the relay.
 */
object LocalStreamRelay {
    private const val TAG = "LocalStreamRelay"
    // Each request to YouTube costs ~0.4-0.6s of waiting whatever its size, while bandwidth is
    // ~850 KB/s: 32 KiB pieces made a cold start pay that wait five to eight times before sound
    // (5-7s). 256 KiB is still well within what YouTube serves per request.
    private const val CHUNK_BYTES = 256L * 1024L
    private const val CACHE_BLOCKS = 32 // 8 MiB per retained stream, at most four streams.
    private const val PREFETCH_BLOCKS = 8 // 2 MiB ahead; foreground seeks never queue behind this.
    private const val PRELOAD_BLOCKS = 1 // 256 KiB: ~10s of 160 kbps audio
    private const val CHUNK_ATTEMPTS = 2
    private const val MAX_REFRESHES = 3
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"

    /** Why the relay wants a fresh link: the link that failed and how it failed. */
    data class Refresh(val failedUrl: String, val failure: PlaybackFailure)

    private class Stream(
        @Volatile var url: String,
        /** A fresh URL for the same song, or null when there is none (or no allowance is left). */
        @Volatile var refresh: ((Refresh) -> String?)?,
        @Volatile var length: Long = -1L,
        @Volatile var contentType: String? = null,
        /** The playback intent its requests are attributed to. */
        @Volatile var tag: YouTubeTraffic.Tag? = null
    ) {
        @Volatile var refreshes = 0
        /** The last upstream failure, until a later piece arrives; null while reads succeed. */
        @Volatile var lastFailure: PlaybackFailure? = null
        // Read-ahead and VLC seeks can complete out of order. A successful read of another
        // block must not erase a repeated refusal before VLC drains its buffered audio.
        @Volatile var refusedBlock: Pair<Long, PlaybackFailure>? = null
        val generation = AtomicLong()
        val blocks = object : LinkedHashMap<Long, ByteArray>(CACHE_BLOCKS, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?) = size > CACHE_BLOCKS
        }
        val pending = ConcurrentHashMap<Long, CompletableFuture<ByteArray?>>()
        val refreshLock = Any()
    }

    /** Streams kept at once. One player needs few; the Discord bot plays one per server. */
    @Volatile var maxStreams = 4

    private val streams = ConcurrentHashMap<String, Stream>()
    private val registrationOrder = ConcurrentLinkedQueue<String>()
    private val prefetcher = Executors.newFixedThreadPool(2) { r -> Thread(r, "stream-prefetch").apply { isDaemon = true } }

    private val client: OkHttpClient by lazy {
        com.auralis.music.data.network.NetworkClientProvider.okHttpClient.newBuilder()
            .followRedirects(true)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** Explicit IPv4 loopback so -Djava.net.preferIPv6Addresses=system never binds the relay to ::1. */
    internal val LOOPBACK_IPV4: InetAddress = InetAddress.getByAddress("127.0.0.1", byteArrayOf(127, 0, 0, 1))

    private val server: HttpServer by lazy {
        HttpServer.create(InetSocketAddress(LOOPBACK_IPV4, 0), 0).apply {
            executor = Executors.newCachedThreadPool { r -> Thread(r, "stream-relay").apply { isDaemon = true } }
            createContext("/s/") { exchange -> runCatching { serve(exchange) }; exchange.close() }
            start()
            Log.i(TAG, "Listening on ${address.address.hostAddress}:${address.port}")
        }
    }

    internal val bindAddress: InetSocketAddress get() = server.address

    /** The size of the first piece the resolver's stream check fetches and hands over. */
    const val FIRST_BLOCK_BYTES = CHUNK_BYTES
    /** First pieces fetched by the resolver's check, by stream URL, until a stream claims them. */
    private val firstBlocks = LinkedHashMap<String, ByteArray>()

    /** The resolver already fetched bytes 0..[FIRST_BLOCK_BYTES] of [url] while checking it. */
    fun offerFirstBlock(url: String, bytes: ByteArray) {
        val length = clenOf(url)
        // Only a whole block (or a whole stream shorter than one) is a valid cache entry.
        if (bytes.size.toLong() != FIRST_BLOCK_BYTES && bytes.size.toLong() != length) return
        synchronized(firstBlocks) {
            firstBlocks[url] = bytes
            while (firstBlocks.size > 8) firstBlocks.keys.iterator().let { it.next(); it.remove() }
        }
        streams.values.firstOrNull { it.url == url }?.let { stream ->
            synchronized(stream.blocks) { stream.blocks.putIfAbsent(0L, bytes) }
        }
    }

    /**
     * A local URL for libVLC that serves [upstreamUrl]; [refresh] fetches a new URL for the same
     * song. The song being played: other songs' read-ahead stops so it has the connections.
     */
    fun register(upstreamUrl: String, refresh: ((Refresh) -> String?)? = null, tag: YouTubeTraffic.Tag? = null): String {
        val token = tokenFor(upstreamUrl, refresh, tag)
        streams.forEach { (other, stream) -> if (other != token) stream.generation.incrementAndGet() }
        return "http://127.0.0.1:${server.address.port}/s/$token"
    }

    /**
     * Fetches the start of the next song ahead of time ([PRELOAD_BLOCKS] pieces, several seconds
     * of audio), so skipping to it starts from memory. [register] then reuses the same stream.
     */
    fun preload(upstreamUrl: String, refresh: ((Refresh) -> String?)? = null, tag: YouTubeTraffic.Tag? = null) {
        val stream = streams[tokenFor(upstreamUrl, refresh, tag)] ?: return
        val generation = stream.generation.get()
        prefetcher.execute {
            runCatching {
                var position = 0L
                repeat(PRELOAD_BLOCKS) {
                    if (stream.generation.get() != generation || (stream.length in 1..position)) return@runCatching
                    val end = if (stream.length > 0) minOf(position + CHUNK_BYTES - 1, stream.length - 1) else position + CHUNK_BYTES - 1
                    if (cachedBlock(stream, position, end) == null) return@runCatching
                    position += CHUNK_BYTES
                }
            }
        }
    }

    /** The stream already registered for [upstreamUrl], or a new one with its first piece warming. */
    private fun tokenFor(upstreamUrl: String, refresh: ((Refresh) -> String?)?, tag: YouTubeTraffic.Tag?): String {
        streams.entries.firstOrNull { it.value.url == upstreamUrl && it.value.refusedBlock == null }?.let { existing ->
            // A preloaded stream becoming the playing one takes playback's refresh and attribution.
            if (refresh != null) existing.value.refresh = refresh
            if (tag != null) existing.value.tag = tag
            registrationOrder.remove(existing.key)
            registrationOrder.add(existing.key)
            return existing.key
        }
        val token = UUID.randomUUID().toString()
        val stream = Stream(upstreamUrl, refresh, length = clenOf(upstreamUrl), tag = tag)
        synchronized(firstBlocks) { firstBlocks.remove(upstreamUrl) }?.let { synchronized(stream.blocks) { stream.blocks[0L] = it } }
        streams[token] = stream
        registrationOrder.add(token)
        while (streams.size > maxStreams) registrationOrder.poll()?.let { streams.remove(it)?.generation?.incrementAndGet() }
        // Pre-warm the first block so it's in memory when libVLC connects (unless the check brought it).
        if (synchronized(stream.blocks) { stream.blocks[0L] } == null) prefetcher.execute {
            runCatching {
                cachedBlock(stream, 0L, minOf(CHUNK_BYTES - 1, if (stream.length > 0) stream.length - 1 else CHUNK_BYTES - 1))
            }
        }
        return token
    }

    private fun clenOf(url: String): Long =
        Regex("[?&]clen=([0-9]+)").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: -1L

    private fun serve(exchange: HttpExchange) {
        val stream = streams[exchange.requestURI.path.substringAfter("/s/")]
        if (stream == null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        if (stream.length < 0) stream.length = fetchLength(stream) ?: run {
            exchange.sendResponseHeaders(502, -1)
            return
        }
        val total = stream.length
        val rangeHeader = exchange.requestHeaders.getFirst("Range")
        val (start, end) = parseRange(rangeHeader, total) ?: run {
            exchange.responseHeaders.add("Content-Range", "bytes */$total")
            exchange.sendResponseHeaders(416, -1)
            return
        }
        exchange.responseHeaders.add("Accept-Ranges", "bytes")
        exchange.responseHeaders.add("Content-Type", stream.contentType ?: mimeOf(stream.url))
        if (rangeHeader != null) exchange.responseHeaders.add("Content-Range", "bytes $start-$end/$total")
        val bodyLength = end - start + 1
        if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
            exchange.responseHeaders.add("Content-Length", bodyLength.toString())
            exchange.sendResponseHeaders(if (rangeHeader != null) 206 else 200, -1)
            return
        }
        exchange.sendResponseHeaders(if (rangeHeader != null) 206 else 200, bodyLength)

        val generation = stream.generation.incrementAndGet()
        val out = exchange.responseBody
        var position = start
        var prefetchStarted = false
        val continuous = if (end == total - 1 && bodyLength > CHUNK_BYTES) ContinuousRead(stream) else null
        try {
            while (position <= end) {
                val blockStart = position / CHUNK_BYTES * CHUNK_BYTES
                val blockEnd = minOf(blockStart + CHUNK_BYTES - 1, total - 1)
                val reader = if (blockStart == 0L && PlaybackResource.canStartDirectly(stream.url)) null else continuous
                val bytes = cachedBlock(stream, blockStart, blockEnd, reader)
                    ?: refreshAndFetch(stream, blockStart, blockEnd)?.also { storeBlock(stream, blockStart, it) }
                    ?: throw IOException("YouTube kept refusing bytes $blockStart-$blockEnd")
                val offset = (position - blockStart).toInt()
                val count = minOf((bytes.size - offset).toLong(), end - position + 1).toInt()
                out.write(bytes, offset, count)
                out.flush()
                position += count
                if (!prefetchStarted && continuous?.fallback == true) {
                    prefetchStarted = true
                    prefetch(stream, blockStart + CHUNK_BYTES, generation)
                }
            }
        } catch (e: IOException) {
            // libVLC closes the connection when it seeks or stops; that is not an error.
            if (e.message?.startsWith("YouTube") == true) Log.w(TAG, e.message!!)
        } finally {
            continuous?.close()
        }
    }

    // Owned by one VLC request. A seek gets its own response and cannot move this cursor.
    private class ContinuousRead(private val stream: Stream) : java.io.Closeable {
        private var response: okhttp3.Response? = null
        private var next = -1L
        var fallback = false
            private set

        fun read(from: Long, to: Long): ByteArray? {
            if (fallback) return fetchChunk(stream, from, to)
            try {
                if (next != from) {
                    close()
                    val request = Request.Builder().url(stream.url)
                        .header("User-Agent", USER_AGENT)
                        .header("Accept-Encoding", "identity")
                        .header("Range", "bytes=$from-").build()
                    val call = client.newCall(request)
                    val result = stream.tag?.let { YouTubeTraffic.withTag(it) { call.execute() } } ?: call.execute()
                    response = result
                    if (result.code == 429) {
                        stream.lastFailure = FailureClassifier.classifyMedia(result.code, stream.url,
                            retryAfter = result.header("Retry-After"))
                        return null
                    }
                    val valid = when (result.code) {
                        206 -> result.header("Content-Range") == "bytes $from-${stream.length - 1}/${stream.length}"
                        200 -> from == 0L && result.body?.contentLength() == stream.length
                        else -> false
                    }
                    if (!valid) throw IOException("Unexpected continuous response ${result.code}")
                }
                val count = (to - from + 1).toInt()
                val bytes = response?.body?.byteStream()?.readNBytes(count)
                if (bytes?.size != count) throw IOException("Short continuous response")
                next = to + 1
                stream.lastFailure = null
                return bytes
            } catch (e: IOException) {
                close()
                fallback = true
                Log.w(TAG, "Continuous read stopped at $from (${e.javaClass.simpleName}), trying bounded ranges")
                return fetchChunk(stream, from, to)
            }
        }

        override fun close() {
            response?.close()
            response = null
        }
    }

    private fun storeBlock(stream: Stream, start: Long, bytes: ByteArray) {
        synchronized(stream.blocks) { stream.blocks[start] = bytes }
        if (stream.refusedBlock?.first == start) stream.refusedBlock = null
    }

    /** One fetch per aligned block, shared by playback, prefetch and overlapping seek requests. */
    private fun cachedBlock(stream: Stream, start: Long, end: Long, continuous: ContinuousRead? = null): ByteArray? {
        synchronized(stream.blocks) { stream.blocks[start] }?.let { return it }
        val result = CompletableFuture<ByteArray?>()
        stream.pending.putIfAbsent(start, result)?.let { return it.get() }
        try {
            // A completed download may have arrived between the first lookup and claiming it.
            val bytes = synchronized(stream.blocks) { stream.blocks[start] }
                ?: if (continuous != null) continuous.read(start, end) else fetchChunk(stream, start, end)
            if (bytes != null) storeBlock(stream, start, bytes)
            result.complete(bytes)
            return bytes
        } catch (e: Exception) {
            result.completeExceptionally(e)
            throw e
        } finally { stream.pending.remove(start, result) }
    }

    private fun prefetch(stream: Stream, from: Long, generation: Long) {
        prefetcher.execute {
            runCatching {
                var position = from
                repeat(PREFETCH_BLOCKS) {
                    if (stream.generation.get() != generation || position >= stream.length) return@runCatching
                    val end = minOf(position + CHUNK_BYTES - 1, stream.length - 1)
                    if (cachedBlock(stream, position, end) == null) return@runCatching
                    position += CHUNK_BYTES
                }
            }
        }
    }

    /**
     * A fresh URL for the song, then the same piece from it; null when that fails too. Pieces that
     * failed together share one refresh: a waiter that finds the link already replaced just reads
     * from the new one. A replacement must be the same media (format and length), never another
     * file spliced in mid-song.
     */
    private fun refreshAndFetch(stream: Stream, from: Long, to: Long): ByteArray? {
        val failedUrl = stream.url
        synchronized(stream.refreshLock) {
            if (stream.refusedBlock != null) return null
            if (stream.url != failedUrl) fetchChunk(stream, from, to)?.let { return it }
            val refresh = stream.refresh ?: return null
            while (stream.refreshes < MAX_REFRESHES) {
                val failure = stream.lastFailure ?: PlaybackFailure(FailureCategory.UNKNOWN, "media")
                if (failure.category == FailureCategory.RATE_LIMITED) return null
                stream.refreshes++
                val current = stream.url
                val fresh = refresh(Refresh(current, failure)) ?: break
                val freshLength = clenOf(fresh)
                if ((freshLength > 0 && stream.length > 0 && freshLength != stream.length) ||
                    !PlaybackResource.sameMedia(current, fresh)
                ) {
                    Log.w(TAG, "Fresh URL is different media (itag ${PlaybackResource.itagOf(fresh)} vs ${PlaybackResource.itagOf(current)}, " +
                        "$freshLength vs ${stream.length} bytes); not switching")
                    break
                }
                Log.i(TAG, "Bytes $from-$to failed (${failure.category}); switched to a fresh URL (${stream.refreshes}/$MAX_REFRESHES)")
                stream.url = fresh
                fetchChunk(stream, from, to)?.let { return it }
                // A second refusal of these bytes needs a new encoding and a new VLC stream.
                if (failure.category == FailureCategory.MEDIA_FORBIDDEN) break
            }
            stream.lastFailure?.takeIf { it.category == FailureCategory.MEDIA_FORBIDDEN }?.let {
                stream.refusedBlock = from to it
            }
            return null
        }
    }

    /** The upstream failure behind the relay URL [localUrl], if its last read failed. */
    fun failureFor(localUrl: String): PlaybackFailure? =
        streams[localUrl.substringAfter("/s/", "")]?.let { stream ->
            val last = stream.lastFailure
            if (last?.category?.networkWide == true) last else stream.refusedBlock?.second ?: last
        }

    /** Total bytes already known to the relay, without making a network request. */
    internal fun contentLengthFor(localUrl: String): Long? =
        streams[localUrl.substringAfter("/s/", "")]?.length?.takeIf { it > 0 }

    /** Bytes [from]..[to] of the stream, retrying a failed request once; refusals aren't retried here. */
    private fun fetchChunk(stream: Stream, from: Long, to: Long): ByteArray? {
        val tag = stream.tag ?: return fetchChunkTagged(stream, from, to)
        return YouTubeTraffic.withTag(tag) { fetchChunkTagged(stream, from, to) }
    }

    private fun fetchChunkTagged(stream: Stream, from: Long, to: Long): ByteArray? {
        val directStartup = from == 0L && PlaybackResource.canStartDirectly(stream.url)
        val attempts = if (directStartup) 1 else CHUNK_ATTEMPTS
        repeat(attempts) { attempt ->
            val url = stream.url
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Range", "bytes=$from-$to")
                    .header("Accept-Encoding", "identity")
                    .build()
                val call = client.newCall(request)
                if (directStartup) call.timeout().timeout(4L, TimeUnit.SECONDS)
                call.execute().use { response ->
                    if (response.code == 206 || response.code == 200) {
                        val type = response.header("Content-Type").orEmpty().lowercase()
                        if (directStartup && (type.startsWith("text/") || type.contains("json"))) {
                            stream.lastFailure = PlaybackFailure(FailureCategory.TRANSIENT, "media", detail = "non-audio response")
                            return null
                        }
                        response.header("Content-Type")?.let { stream.contentType = it }
                        // Never accept a whole-file 200 response as a nonzero range: that
                        // would feed the decoder bytes from the wrong timestamp.
                        val rangeStart = response.header("Content-Range")?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull()
                        val validRange = if (response.code == 206) rangeStart == from else from == 0L
                        if (validRange) {
                            val expected = (to - from + 1).toInt()
                            val body = response.body?.byteStream()?.readNBytes(expected)
                            if (body?.size == expected) {
                                stream.lastFailure = null
                                return body
                            }
                        }
                        stream.lastFailure = PlaybackFailure(FailureCategory.TRANSIENT, "media", response.code, detail = "short or misaligned range")
                    } else {
                        val failure = FailureClassifier.classifyMedia(response.code, url, retryAfter = response.header("Retry-After"))
                        stream.lastFailure = failure
                        Log.w(TAG, "Bytes $from-$to: $failure (attempt ${attempt + 1})")
                        when (failure.category) {
                            // Only this edge node, only without expiry evidence: never a CDN-wide block.
                            FailureCategory.MEDIA_FORBIDDEN -> { DesktopStreamResolver.markHostFailed(url); return null }
                            FailureCategory.URL_EXPIRED, FailureCategory.RATE_LIMITED -> return null
                            else -> Unit
                        }
                    }
                }
            } catch (e: IOException) {
                stream.lastFailure = FailureClassifier.classify(e, "media")
                Log.w(TAG, "Bytes $from-$to failed (attempt ${attempt + 1}): ${e.javaClass.simpleName}")
            }
            if (attempt + 1 < attempts) Thread.sleep(250L * (attempt + 1))
        }
        return null
    }

    /** The stream's total length from a two-byte request's Content-Range, when the URL has no clen. */
    private fun fetchLength(stream: Stream): Long? = try {
        val request = Request.Builder().url(stream.url).header("User-Agent", USER_AGENT).header("Range", "bytes=0-1").build()
        client.newCall(request).execute().use { response ->
            stream.contentType = response.header("Content-Type")
            response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
        }
    } catch (e: IOException) {
        null
    }

    /** "bytes=a-b", "bytes=a-" or "bytes=-n" against [total]; the whole stream without a header. */
    private fun parseRange(header: String?, total: Long): Pair<Long, Long>? {
        if (header == null) return 0L to total - 1
        val spec = header.substringAfter("bytes=", "").substringBefore(',').trim()
        val startText = spec.substringBefore('-')
        val endText = spec.substringAfter('-', "")
        val range = when {
            startText.isEmpty() -> {
                val suffix = endText.toLongOrNull() ?: return null
                (total - suffix).coerceAtLeast(0L) to total - 1
            }
            else -> {
                val start = startText.toLongOrNull() ?: return null
                val end = endText.toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
                start to end
            }
        }
        return range.takeIf { it.first in 0..it.second }
    }

    private fun mimeOf(url: String): String =
        Regex("[?&]mime=([^&]+)").find(url)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") } ?: "application/octet-stream"
}

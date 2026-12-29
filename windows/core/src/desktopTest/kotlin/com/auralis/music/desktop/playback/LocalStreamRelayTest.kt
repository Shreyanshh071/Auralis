package com.auralis.music.desktop.playback

import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URL
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The relay against a fake stream server: "/limited" refuses every byte past 1 MiB (as YouTube
 * does for some URLs) and "/full" serves everything.
 */
class LocalStreamRelayTest {
    private val size = 2_600_000
    private val data = ByteArray(size) { (it % 251).toByte() }
    private val requests = java.util.concurrent.ConcurrentLinkedQueue<String>()
    private lateinit var upstream: HttpServer
    private val base get() = "http://127.0.0.1:${upstream.address.port}"

    @BeforeTest
    fun startUpstream() {
        upstream = HttpServer.create(InetSocketAddress(LocalStreamRelay.LOOPBACK_IPV4, 0), 0)
        upstream.createContext("/") { ex ->
            val limited = ex.requestURI.path == "/limited"
            val range = ex.requestHeaders.getFirst("Range")!!.removePrefix("bytes=")
            val start = range.substringBefore('-').toInt()
            val end = range.substringAfter('-').toIntOrNull() ?: (size - 1)
            requests.add(range)
            val path = ex.requestURI.path
            if (path == "/busy" && range.endsWith("-")) {
                ex.sendResponseHeaders(429, -1)
            } else if ((limited && end >= 1_048_576) ||
                (path == "/continuous" && start >= 786432 && !range.endsWith("-")) ||
                (path == "/pieces" && range.endsWith("-"))) {
                ex.sendResponseHeaders(403, -1)
            } else {
                val reported = if (path == "/wrong" && range.endsWith("-")) 0 else start
                ex.responseHeaders.add("Content-Range", "bytes $reported-$end/$size")
                ex.responseHeaders.add("Content-Type", "audio/webm")
                val truncate = path == "/cut" && range.endsWith("-")
                ex.sendResponseHeaders(206, if (truncate) 0L else (end - start + 1).toLong())
                ex.responseBody.write(data, start, if (truncate) 262144 + 117 else end - start + 1)
            }
            ex.close()
        }
        upstream.start()
    }

    @AfterTest
    fun stopUpstream() = upstream.stop(0)

    private fun read(url: String, range: String?): Pair<Int, ByteArray> {
        val connection = URL(url).openConnection() as HttpURLConnection
        range?.let { connection.setRequestProperty("Range", it) }
        val code = connection.responseCode
        val body = runCatching { connection.inputStream.use { it.readBytes() } }.getOrElse { ByteArray(0) }
        return code to body
    }

    @Test
    fun repeatedRefusalReservesTheNextRecoveryForAnotherFormat() {
        var refreshes = 0
        val url = "$base/continuous?itag=251&clen=$size"
        val local = LocalStreamRelay.register(url, refresh = { "$url&link=${++refreshes}" })
        repeat(2) { assertTrue(read(local, "bytes=786432-1048575").second.isEmpty()) }
        assertEquals(1, refreshes)
        assertContentEquals(data.copyOfRange(262144, 262154), read(local, "bytes=262144-262153").second)
        assertEquals(com.auralis.music.data.network.FailureCategory.MEDIA_FORBIDDEN, LocalStreamRelay.failureFor(local)?.category)
    }

    @Test
    fun recoveryChecksAudioNearTheResumeTimeBeforeCachingTheHeader() {
        val client = okhttp3.OkHttpClient()
        val saved = mutableListOf<String>()
        fun check(path: String) = DesktopStreamProbe.check(client, "$base/$path?clen=$size", "test",
            resumeFraction = 45_025.0 / 151_521) { url, _ -> saved += url }
        // This file is smaller than the original, so the same time falls in block three.
        assertEquals(206, check("full"))
        assertEquals(listOf("0-262143", "524288-786431", "2359296-2599999"), requests.toList())
        assertEquals(403, check("limited"), "A working header and resume point can still hide a refused tail")
        assertEquals(1, saved.size)
        val refused = DesktopStreamProbe.check(client, "$base/continuous?clen=$size", "test",
            resumeFraction = 786432.0 / size) { url, _ -> saved += url }
        assertEquals(403, refused)
        assertEquals(1, saved.size)
    }

    @Test
    fun playsPastRefusedFourthBlockInOneRequestAfterProbe() {
        val url = "$base/continuous?clen=$size"
        LocalStreamRelay.offerFirstBlock(url, data.copyOf(262144))
        assertContentEquals(data, read(LocalStreamRelay.register(url), "bytes=0-").second)
        assertEquals(listOf("262144-"), requests.toList())
    }

    @Test
    fun fallsBackAtFirstUncachedBlockForRefusedOrMisalignedResponses() {
        for (path in listOf("pieces", "wrong")) {
            val url = "$base/$path?clen=$size"
            LocalStreamRelay.offerFirstBlock(url, data.copyOf(262144))
            assertContentEquals(data, read(LocalStreamRelay.register(url), "bytes=0-").second)
            assertEquals(listOf("262144-", "262144-524287"), requests.take(2))
            requests.clear()
        }
    }

    @Test
    fun interruptedReadReplacesOnlyTheIncompleteBlock() {
        val url = "$base/cut?clen=$size"
        LocalStreamRelay.offerFirstBlock(url, data.copyOf(262144))
        assertContentEquals(data, read(LocalStreamRelay.register(url), "bytes=0-").second)
        assertEquals(listOf("262144-", "524288-786431"), requests.take(2))
    }

    @Test
    fun doesNotRetryRateLimitedContinuousReads() {
        val url = "$base/busy?clen=$size"
        LocalStreamRelay.offerFirstBlock(url, data.copyOf(262144))
        val local = LocalStreamRelay.register(url)
        read(local, "bytes=0-")
        assertEquals(listOf("262144-"), requests.toList())
        assertEquals(com.auralis.music.data.network.FailureCategory.RATE_LIMITED, LocalStreamRelay.failureFor(local)?.category)
    }

    @Test
    fun servesAWholeStreamThatYouTubeOnlyServesInPieces() {
        val local = LocalStreamRelay.register("$base/full?clen=$size")
        val (code, body) = read(local, "bytes=0-")
        assertEquals(206, code)
        assertContentEquals(data, body)
    }

    @Test
    fun switchesToAFreshUrlWhenBytesPastTheFirstMegabyteAreRefused() {
        val local = LocalStreamRelay.register("$base/limited?clen=$size", refresh = { "$base/full?clen=$size" })
        val (_, body) = read(local, "bytes=0-")
        assertContentEquals(data, body)
    }

    @Test
    fun seeksPastTheLimitThroughAFreshUrl() {
        val local = LocalStreamRelay.register("$base/limited?clen=$size", refresh = { "$base/full?clen=$size" })
        val (code, body) = read(local, "bytes=2000000-")
        assertEquals(206, code)
        assertContentEquals(data.copyOfRange(2_000_000, size), body)
    }

    @Test
    fun concurrentRefusedPiecesShareOneRefresh() {
        val refreshes = java.util.concurrent.atomic.AtomicInteger()
        val local = LocalStreamRelay.register("$base/limited?clen=$size&n=coalesce", refresh = {
            refreshes.incrementAndGet()
            Thread.sleep(150) // the other reader's piece fails meanwhile
            "$base/full?clen=$size&n=coalesce"
        })
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val a = pool.submit<Pair<Int, ByteArray>> { read(local, "bytes=1100000-1200000") }
            val b = pool.submit<Pair<Int, ByteArray>> { read(local, "bytes=2100000-2200000") }
            assertContentEquals(data.copyOfRange(1_100_000, 1_200_001), a.get().second)
            assertContentEquals(data.copyOfRange(2_100_000, 2_200_001), b.get().second)
        } finally { pool.shutdown() }
        assertEquals(1, refreshes.get(), "pieces that failed together must share one fresh link")
    }

    @Test
    fun sameLengthButAnotherFormatIsNotSplicedIn() {
        val local = LocalStreamRelay.register("$base/limited?itag=251&clen=$size&n=itag", refresh = { "$base/full?itag=140&clen=$size&n=itag" })
        val (_, body) = read(local, "bytes=0-")
        assertTrue(body.size < size, "equal length alone must not let another format continue the stream")
        assertContentEquals(data.copyOfRange(0, body.size), body)
    }

    @Test
    fun aRefusalIsReportedWithItsCategory() {
        val local = LocalStreamRelay.register("$base/limited?clen=$size&n=report")
        read(local, "bytes=1100000-1100100")
        assertEquals(com.auralis.music.data.network.FailureCategory.MEDIA_FORBIDDEN, LocalStreamRelay.failureFor(local)?.category)
    }

    @Test
    fun relayAlwaysBindsToIpv4LoopbackEvenWhenSystemPrefersIpv6() {
        val address = LocalStreamRelay.bindAddress
        assertTrue(address.address is java.net.Inet4Address, "expected IPv4 loopback, got ${address.address}")
        assertEquals("127.0.0.1", address.address.hostAddress)

        // Windows 1.0.7 launches with -Djava.net.preferIPv6Addresses=system, which makes
        // InetAddress.getLoopbackAddress() return ::1 on Windows while libVLC connects to 127.0.0.1.
        val javaBin = ProcessHandle.current().info().command().orElse(
            java.io.File(System.getProperty("java.home"), "bin/java").absolutePath
        )
        val process = ProcessBuilder(
            javaBin,
            "-Djava.net.preferIPv6Addresses=system",
            "-cp",
            System.getProperty("java.class.path"),
            Ipv6LoopbackRelayCheck::class.java.name
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), "Subprocess failed under preferIPv6Addresses=system:\n$output")
    }

    @Test
    fun neverSplicesInADifferentFile() {
        val local = LocalStreamRelay.register("$base/limited?clen=$size", refresh = { "$base/full?clen=999" })
        val (_, body) = read(local, "bytes=0-")
        assertTrue(body.size < size, "a refresh to another file must end the stream, not continue it")
        assertContentEquals(data.copyOfRange(0, body.size), body)
    }
}

private object Ipv6LoopbackRelayCheck {
    @JvmStatic
    fun main(args: Array<String>) {
        val bound = LocalStreamRelay.bindAddress
        check(bound.address is java.net.Inet4Address && bound.address.hostAddress == "127.0.0.1") {
            "Expected relay bound to 127.0.0.1, got ${bound.address} (system loopback=${InetAddress.getLoopbackAddress()})"
        }
        val conn = URL("http://127.0.0.1:${bound.port}/s/missing").openConnection() as HttpURLConnection
        conn.connectTimeout = 2_000
        conn.readTimeout = 2_000
        val code = conn.responseCode
        check(code == 404) { "Expected HTTP 404 over 127.0.0.1:${bound.port}, got $code" }
        kotlin.system.exitProcess(0)
    }
}

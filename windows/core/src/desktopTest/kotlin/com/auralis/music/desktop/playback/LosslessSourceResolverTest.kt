package com.auralis.music.desktop.playback

import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.data.network.LosslessSourceResolver
import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourceKind
import com.auralis.music.domain.model.SourceTestResult
import com.auralis.music.domain.model.Track
import com.auralis.music.util.KeyValueStore
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LosslessSourceResolverTest {

    private lateinit var server: HttpServer
    private lateinit var resolver: LosslessSourceResolver
    private val baseUrl get() = "http://127.0.0.1:${server.address.port}"

    private fun flac(title: String, artist: String, seconds: Long): ByteArray {
        val comments = Buffer().writeIntLe(0).writeIntLe(2)
        for (tag in listOf("TITLE=$title", "ARTIST=$artist")) {
            val bytes = tag.toByteArray()
            comments.writeIntLe(bytes.size).write(bytes)
        }
        val data = Buffer().writeUtf8("fLaC").writeInt(34).write(ByteArray(10))
            .writeLong((44100L shl 44) or (44100L * seconds)).write(ByteArray(16))
            .writeInt((0x84 shl 24) or comments.size.toInt())
        data.writeAll(comments)
        return data.readByteArray()
    }

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.start()
        resolver = LosslessSourceResolver { OkHttpClient() }
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `custom http testConnection validates info endpoint and auth`() { runBlocking {
        server.createContext("/good/info") { ex ->
            val auth = ex.requestHeaders.getFirst("Authorization")
            val code = if (auth == "Bearer secret123") 200 else 401
            val body = if (code == 200) """{"name":"Personal Worker","formats":["flac"]}""" else """{"error":"nope"}"""
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val badAuth = resolver.testConnection(
            LosslessSourceConfig(id = "1", name = "Test", baseUrl = "$baseUrl/good", apiKey = "wrong")
        )
        assertIs<SourceTestResult.Failure>(badAuth)

        val goodAuth = resolver.testConnection(
            LosslessSourceConfig(id = "1", name = "Test", baseUrl = "$baseUrl/good", apiKey = "secret123")
        )
        val success = assertIs<SourceTestResult.Success>(goodAuth)
        assertTrue(success.message.contains("Personal Worker"))

        val invalidUrl = resolver.testConnection(
            LosslessSourceConfig(id = "2", name = "Bad", baseUrl = "ftp://example.com")
        )
        assertIs<SourceTestResult.Failure>(invalidUrl)
    } }

    @Test
    fun `custom http resolve enforces duration and falls back to backup source`() { runBlocking {
        server.createContext("/primary/resolve") { ex ->
            val bytes = """{"error":"down"}""".toByteArray()
            ex.sendResponseHeaders(500, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/mismatch/resolve") { ex ->
            // 20s duration mismatch should be rejected so synced lyrics never drift.
            val bytes = """{"url":"https://cdn.example.com/edit.flac","durationSec":160}""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/backup/resolve") { ex ->
            val bytes = """{
                "url":"https://cdn.example.com/song.flac",
                "format":"flac",
                "bitDepth":24,
                "sampleRate":96000,
                "durationSec":215,
                "headers":{"X-Edge":"ok"}
            }""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val track = Track(id = "yt1", title = "Starboy", artist = "The Weeknd", duration = 214L)
        val sources = listOf(
            LosslessSourceConfig(id = "p1", name = "Primary", baseUrl = "$baseUrl/primary"),
            LosslessSourceConfig(id = "m1", name = "Mismatch", baseUrl = "$baseUrl/mismatch"),
            LosslessSourceConfig(id = "b1", name = "Backup", baseUrl = "$baseUrl/backup")
        )

        // Metered + wifiOnly must skip resolution
        assertNull(resolver.resolve(track, sources, isMeteredNetwork = true, wifiOnly = true))

        val resolved = resolver.resolve(track, sources, isMeteredNetwork = false, wifiOnly = true)
        assertNotNull(resolved)
        assertEquals("https://cdn.example.com/song.flac", resolved.url)
        assertEquals("Backup", resolved.sourceName)
        assertEquals("FLAC • 24-bit / 96 kHz", resolved.qualityLabel())
        assertEquals("ok", resolved.headers["X-Edge"])
        assertTrue(resolver.isInCooldown("p1"))
    } }

    @Test
    fun `providers overlap but priority wins before spending a Muzo lookup`() { runBlocking {
        val ready = CountDownLatch(2)
        val requests = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            ready.countDown()
            assertTrue(ready.await(3, TimeUnit.SECONDS))
            chain.proceed(chain.request())
        }.build()
        server.createContext("/") { ex ->
            val bytes = """{"url":"$baseUrl${ex.requestURI.path}.flac"}""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        val sources = listOf(
            LosslessSourceConfig(id = "a", name = "First", baseUrl = "$baseUrl/a"),
            LosslessSourceConfig(id = "b", name = "Second", baseUrl = "$baseUrl/b"),
            LosslessSourceConfig(id = "m", name = "Muzo", baseUrl = baseUrl,
                kind = LosslessSourceKind.MUZO_DIRECT, apiKey = "test")
        )
        val track = Track(id = "R-hYM3BqTbA", title = "Self Aware", artist = "Artist")
        val result = LosslessSourceResolver { client }.resolve(track, sources)
        assertEquals("a", result?.sourceId)
        assertEquals(2, requests.get())
    } }

    @Test
    fun `misses are reused until recording details or source state change`() { runBlocking {
        var requests = 0
        server.createContext("/missing/resolve") { ex ->
            requests++
            ex.sendResponseHeaders(204, -1)
            ex.close()
        }
        val sources = listOf(LosslessSourceConfig(id = "missing", name = "Missing", baseUrl = "$baseUrl/missing"))
        val track = Track(id = "yt1", title = "Starboy", artist = "The Weeknd")
        repeat(2) { assertNull(resolver.resolve(track, sources)) }
        assertEquals(1, requests)
        assertNull(resolver.resolve(track.copy(duration = 214), sources))
        resolver.clearCooldown("missing")
        assertNull(resolver.resolve(track, sources))
        assertEquals(3, requests)
    } }

    @Test
    fun `opensubsonic resolves highest quality matching flac track`() { runBlocking {
        server.createContext("/sub/rest/ping.view") { ex ->
            val bytes = """{"subsonic-response":{"status":"ok","version":"1.16.1"}}""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/sub/rest/search3.view") { ex ->
            val bytes = """{
              "subsonic-response": {
                "status": "ok",
                "searchResult3": {
                  "song": [
                    {"id":"mp3-1","title":"Starboy","artist":"The Weeknd","duration":214,"suffix":"mp3","bitRate":320},
                    {"id":"flac-1","title":"Starboy","artist":"The Weeknd","duration":215,"suffix":"flac","bitDepth":16,"samplingRate":44100,"bitRate":1020}
                  ]
                }
              }
            }""".toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val config = LosslessSourceConfig(
            id = "nav1",
            name = "My Navidrome",
            kind = LosslessSourceKind.OPENSUBSONIC,
            baseUrl = "$baseUrl/sub",
            username = "alice",
            apiKey = "pass123"
        )
        assertIs<SourceTestResult.Success>(resolver.testConnection(config))

        val track = Track(id = "yt2", title = "Starboy", artist = "The Weeknd", duration = 214L)
        val resolved = resolver.resolve(track, listOf(config))
        assertNotNull(resolved)
        assertTrue(resolved.url.contains("/sub/rest/stream.view?"))
        assertTrue(resolved.url.contains("id=flac-1"))
        assertEquals("FLAC • 16-bit / 44.1 kHz", resolved.qualityLabel())
    } }

    @Test
    fun `manager persists and reorders sources in KeyValueStore`() {
        val map = mutableMapOf<String, String>()
        val store = object : KeyValueStore {
            override fun getString(key: String, default: String): String = map[key] ?: default
            override fun putStrings(values: Map<String, String>) { map.putAll(values) }
            override fun clear() { map.clear() }
        }
        LosslessSourcesManager.init(store)
        val a = LosslessSourcesManager.upsertSource(
            LosslessSourceConfig(id = "a", name = "First", baseUrl = "https://one.workers.dev/manifest.json")
        )
        val b = LosslessSourcesManager.upsertSource(
            LosslessSourceConfig(id = "b", name = "Second", baseUrl = "https://two.workers.dev/")
        )
        assertEquals("https://one.workers.dev", a.baseUrl)
        assertEquals("https://two.workers.dev", b.baseUrl)

        LosslessSourcesManager.moveSource("b", -1)
        assertEquals(listOf("b", "a"), LosslessSourcesManager.settings.value.sources.map { it.id })

        // Re-init from the same backing store verifies persistence
        LosslessSourcesManager.init(store)
        assertEquals(listOf("b", "a"), LosslessSourcesManager.settings.value.sources.map { it.id })
    }

    @Test
    fun `muzo direct validates api key quota and resolves flac stream with bearer header`() { runBlocking {
        server.createContext("/api/v1/user/usage") { ex ->
            val key = ex.requestHeaders.getFirst("X-API-Key")
            val code = if (key == "muzo_key_123") 200 else 401
            val body = if (code == 200) {
                """{"status":"ok","usageToday":5,"dailyLimit":100,"remainingToday":95}"""
            } else {
                """{"error":"unauthorized"}"""
            }
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        var lookups = 0
        var taggedTitle = "Self Aware"
        var taggedDuration = 180L
        var untagged = false
        var echoedId = "R-hYM3BqTbA"
        server.createContext("/audio/") { ex ->
            val title = if (ex.requestURI.path == "/audio/wrong") "Different Song" else taggedTitle
            val bytes = if (untagged && ex.requestURI.path != "/audio/wrong") {
                Buffer().writeUtf8("fLaC").writeInt(Int.MIN_VALUE or 34).write(ByteArray(10))
                    .writeLong((44100L shl 44) or (44100L * taggedDuration)).write(ByteArray(16))
                    .readByteArray()
            } else flac(title, "Artist", taggedDuration)
            val authorized = ex.requestHeaders.getFirst("Authorization") == "Bearer muzo_key_123" &&
                ex.requestHeaders.getFirst("Range") == "bytes=0-65535"
            ex.sendResponseHeaders(if (authorized) 206 else 403, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/v1/stream/lossless") { ex ->
            lookups++
            val key = ex.requestHeaders.getFirst("X-API-Key")
            val query = ex.requestURI.rawQuery.orEmpty()
            val code = if (key == "muzo_key_123" && query.contains("id=R-hYM3BqTbA")) 200 else 404
            val body = if (code == 200) {
                """{"id":"$echoedId","format":"flac","url":"$baseUrl/audio/wrong","urls":["$baseUrl/audio/wrong","$baseUrl/audio/2","$baseUrl/audio/3"]}"""
            } else {
                """{"error":"not found"}"""
            }
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }


        val badConfig = LosslessSourceConfig(
            id = "m_bad",
            name = "Muzo",
            kind = LosslessSourceKind.MUZO_DIRECT,
            baseUrl = baseUrl,
            apiKey = "bad_key"
        )
        assertIs<SourceTestResult.Failure>(resolver.testConnection(badConfig))

        val goodConfig = LosslessSourceConfig(
            id = "m_good",
            name = "Muzo Data FLAC",
            kind = LosslessSourceKind.MUZO_DIRECT,
            baseUrl = baseUrl,
            apiKey = "muzo_key_123"
        )
        val ok = assertIs<SourceTestResult.Success>(resolver.testConnection(goodConfig))
        assertTrue(ok.message.contains("95/100"))

        val track = Track(id = "R-hYM3BqTbA", title = "Self Aware", artist = "Artist", duration = 180L)
        val resolved = resolver.resolve(track, listOf(goodConfig))
        assertNotNull(resolved)
        assertEquals("$baseUrl/audio/2", resolved.url)
        val backup = assertNotNull(resolver.nextMuzoStream(resolved, track))
        assertEquals("$baseUrl/audio/3", backup.url)
        assertNull(resolver.nextMuzoStream(backup, track))
        assertEquals(1, lookups)
        assertEquals("FLAC", resolved.format)
        assertEquals(180L, resolved.durationSec)
        assertEquals("Bearer muzo_key_123", resolved.headers["Authorization"])

        taggedTitle = "Different Song"
        assertNull(resolver.resolve(track, listOf(goodConfig)))
        taggedTitle = track.title
        taggedDuration = 30L
        assertNull(resolver.resolve(track, listOf(goodConfig)))

        untagged = true
        taggedDuration = 181L
        resolver = LosslessSourceResolver { OkHttpClient() }
        val exact = assertNotNull(resolver.resolve(track, listOf(goodConfig)))
        assertEquals("$baseUrl/audio/2", exact.url)
        assertEquals(181L, exact.durationSec)
        assertEquals("$baseUrl/audio/3", assertNotNull(resolver.nextMuzoStream(exact, track)).url)
        assertNull(resolver.nextMuzoStream(exact, track.copy(id = "anotherSong")))
        assertNull(resolver.resolve(track.copy(duration = 0), listOf(goodConfig)))
        assertNull(resolver.resolve(track.copy(duration = 185), listOf(goodConfig)))

        echoedId = "anotherSong"
        resolver = LosslessSourceResolver { OkHttpClient() }
        assertNull(resolver.resolve(track, listOf(goodConfig)))
    } }

    @Test
    fun `bitchord addon detects manifest and resolves lossless flac only`() { runBlocking {
        server.createContext("/addon") { ex ->
            val path = ex.requestURI.path
            val (code, body) = when {
                path == "/addon" || path == "/addon/" ->
                    200 to """{"id":"my.jepa.addons","name":"jepa Addons","version":"1.8.0","resources":["search","stream"]}"""
                path == "/addon/search" ->
                    200 to """{"tracks":[
                        {"id":"au:1","title":"Blinding Lights","artist":"The Weeknd","duration":200,"format":"mp3","audioQuality":"MP3 320 kbps"},
                        {"id":"dz:wrong","title":"Blinding Lights","artist":"The Weeknd","duration":140,"format":"flac","audioQuality":"LOSSLESS"},
                        {"id":"dz:908604612","title":"Blinding Lights","artist":"The Weeknd","album":"After Hours","duration":200,"format":"flac","audioQuality":"LOSSLESS"}
                    ]}"""
                path == "/addon/stream/dz:908604612" ->
                    200 to """{"url":"https://cdn.example.com/blinding.flac","format":"flac","codec":"flac","mimeType":"audio/flac","encrypted":false,"bitDepth":24,"sampleRate":44100}"""
                else -> 404 to """{"error":"not found"}"""
            }
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val config = LosslessSourceConfig(id = "bc1", name = "jepa", baseUrl = "$baseUrl/addon")
        val testResult = resolver.testConnection(config)
        val ok = assertIs<SourceTestResult.Success>(testResult)
        assertTrue(ok.message.contains("jepa Addons"))

        val track = Track(id = "yt_blinding", title = "Blinding Lights", artist = "The Weeknd", duration = 200L)
        val resolved = resolver.resolve(track, listOf(config))
        assertNotNull(resolved)
        assertEquals("https://cdn.example.com/blinding.flac", resolved.url)
        assertEquals("FLAC • 24-bit / 44.1 kHz", resolved.qualityLabel())
    } }

    @Test
    fun `bitchord addon verifies lossless format from stream when search omits format`() { runBlocking {
        server.createContext("/addon-lite") { ex ->
            val path = ex.requestURI.path
            val (code, body) = when {
                path == "/addon-lite/manifest.json" ->
                    200 to """{"id":"lite.addon","name":"Lite BitChord","resources":["search","stream"]}"""
                path == "/addon-lite/search" ->
                    200 to """{"tracks":[
                        {"id":"mp3:1","title":"Starboy","artist":"The Weeknd","duration":230},
                        {"id":"qb:2","title":"Starboy","artist":"The Weeknd","duration":230}
                    ]}"""
                path == "/addon-lite/stream/mp3:1" ->
                    200 to """{"url":"https://cdn.example.com/starboy.mp3","format":"mp3","mimeType":"audio/mpeg"}"""
                path == "/addon-lite/stream/qb:2" ->
                    200 to """{"url":"https://cdn.example.com/starboy.flac","format":"flac","bitDepth":24,"sampleRate":96000}"""
                else -> 404 to """{"error":"not found"}"""
            }
            val bytes = body.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }

        val config = LosslessSourceConfig(id = "bc2", name = "Lite", baseUrl = "$baseUrl/addon-lite")
        val ok = assertIs<SourceTestResult.Success>(resolver.testConnection(config))
        assertTrue(ok.message.contains("Lite BitChord"))

        val track = Track(id = "yt_starboy", title = "Starboy", artist = "The Weeknd", duration = 230L)
        val resolved = resolver.resolve(track, listOf(config))
        assertNotNull(resolved)
        assertEquals("https://cdn.example.com/starboy.flac", resolved.url)
        assertEquals("FLAC • 24-bit / 96 kHz", resolved.qualityLabel())
    } }
}

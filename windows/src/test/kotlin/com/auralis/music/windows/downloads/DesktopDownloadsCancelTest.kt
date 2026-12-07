package com.auralis.music.windows.downloads

import com.auralis.music.desktop.library.DesktopDownloads
import com.auralis.music.domain.model.Track
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

/** A playlist cancelled mid-download starts again when it is downloaded a second time (user report 2026-11-29). */
class DesktopDownloadsCancelTest {
    @Test fun cancelledPlaylistDownloadsAgain() = runBlocking {
        val bytes = ByteArray(4096) { (it % 255).toByte() }.apply { "ftyp".toByteArray().copyInto(this, 4) }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/audio") { e ->
            e.responseHeaders.add("Content-Type", "audio/mp4")
            e.sendResponseHeaders(200, bytes.size.toLong())
            e.responseBody.use { it.write(bytes) }; e.close()
        }
        server.start()
        val root = Files.createTempDirectory("auralis-cancel-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val lookups = AtomicInteger()
        // The first round's lookups block without checking for cancellation, like a slow stream extraction.
        val manager = DesktopDownloads(root, scope, readTimeoutMs = 2000L, alternates = emptyList()) { _ ->
            if (lookups.incrementAndGet() <= 3) Thread.sleep(700)
            "http://127.0.0.1:${server.address.port}/audio"
        }
        val tracks = (1..3).map { Track("song$it", "Song $it", "Artist") }
        try {
            manager.enqueue(tracks, "pl", "Playlist")
            delay(150)
            manager.removeGroup("pl")
            assertTrue(manager.entries.value.none { it.groupId == "pl" })
            manager.enqueue(tracks, "pl", "Playlist")
            withTimeout(15_000) {
                while (manager.entries.value.count { it.groupId == "pl" && manager.available(it) } < tracks.size) delay(20)
            }
            // Let the cancelled round's blocked lookups return: they must not undo the finished download.
            delay(1200)
            val group = manager.entries.value.filter { it.groupId == "pl" }
            assertEquals(tracks.size, group.size)
            assertTrue(group.all { manager.available(it) }, group.joinToString { "${it.track.id}=${it.status}" })
            tracks.forEach { assertNotNull(manager.localFile(it.id)) }
        } finally { scope.cancel(); server.stop(0); root.deleteRecursively() }
    }

    @Test fun cancelledPlaylistLeavesNoGhostEntries() = runBlocking {
        val root = Files.createTempDirectory("auralis-cancel-ghost").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val manager = DesktopDownloads(root, scope, readTimeoutMs = 2000L, alternates = emptyList()) { _ ->
            Thread.sleep(500)
            "http://127.0.0.1:9/never"
        }
        try {
            manager.enqueue(listOf(Track("a", "A", "Artist"), Track("b", "B", "Artist")), "pl", "Playlist")
            delay(100)
            manager.removeGroup("pl")
            delay(1200)
            assertTrue(manager.entries.value.none { it.groupId == "pl" },
                "A cancelled download came back: ${manager.entries.value.joinToString { "${it.track.id}=${it.status}" }}")
        } finally { scope.cancel(); root.deleteRecursively() }
    }
}

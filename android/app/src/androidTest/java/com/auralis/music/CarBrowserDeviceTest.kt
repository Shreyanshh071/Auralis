package com.auralis.music

import android.content.ComponentName
import android.graphics.BitmapFactory
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.service.AuralisMediaService
import com.auralis.music.service.CarArtworkProvider
import com.auralis.music.service.SurfaceLibrary
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class CarBrowserDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    private fun browse(check: (MediaBrowser) -> Unit) {
        val ready = CompletableFuture<Unit>()
        lateinit var browser: MediaBrowser
        instrumentation.runOnMainSync {
            browser = MediaBrowser(app, ComponentName(app, AuralisMediaService::class.java),
                object : MediaBrowser.ConnectionCallback() {
                    override fun onConnected() { ready.complete(Unit) }
                    override fun onConnectionFailed() { ready.completeExceptionally(AssertionError("Connection failed")) }
                }, null)
            browser.connect()
        }
        try {
            ready.get(15, TimeUnit.SECONDS)
            check(browser)
        } finally {
            instrumentation.runOnMainSync { browser.disconnect() }
        }
    }

    private fun MediaBrowser.children(id: String): List<MediaBrowser.MediaItem> {
        val result = CompletableFuture<List<MediaBrowser.MediaItem>>()
        instrumentation.runOnMainSync {
            subscribe(id, object : MediaBrowser.SubscriptionCallback() {
                override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                    result.complete(children)
                }
                override fun onError(parentId: String) {
                    result.completeExceptionally(AssertionError("Failed to load $parentId"))
                }
            })
        }
        return result.get(15, TimeUnit.SECONDS)
    }

    @Test fun browseLibraryThroughPlatformBridge() = browse { browser ->
        assertEquals(SurfaceLibrary.ROOT, browser.root)
        val folders = browser.children(browser.root)
        assertEquals(4, folders.size)
        folders.forEach {
            assertTrue(it.isBrowsable && !it.isPlayable)
            val icon = requireNotNull(it.description.iconUri)
            assertEquals("android.resource", icon.scheme)
            assertNotNull(app.getDrawable(icon.lastPathSegment!!.toInt()))
        }
        assertEquals(listOf(SurfaceLibrary.PLAYLISTS, SurfaceLibrary.DOWNLOADS),
            browser.children(SurfaceLibrary.LIBRARY).map { it.mediaId })
        listOf(SurfaceLibrary.TOP_PLAYED, SurfaceLibrary.RECENT, SurfaceLibrary.FAVORITES,
            SurfaceLibrary.DOWNLOADS).forEach { id ->
            assertTrue(browser.children(id).all { it.isPlayable && !it.isBrowsable })
        }
    }

    @Test fun localArtworkIsReadableAsAnImage() {
        val source = Uri.parse("android.resource://${app.packageName}/${R.drawable.tv_banner}")
        val uri = requireNotNull(CarArtworkProvider.cover(app, source.toString()))
        val bitmap = app.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
        assertNotNull(bitmap)
    }

    // Only run against a disposable emulator seeded with three offline audio fixtures.
    @Test fun offlineControls() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("carFixtures") == "true")
        browse { browser ->
            val tracks = browser.children(SurfaceLibrary.DOWNLOADS)
            assertEquals(listOf("car_fixture_1", "car_fixture_2", "car_fixture_3"),
                tracks.map { it.mediaId!!.substringAfterLast('/') })
            val controller = MediaController(app, browser.sessionToken)
            val controls = controller.transportControls
            val player = AuralisAudioPlayer.getInstance(app)
            fun awaitTrack(n: Int) = runBlocking {
                withTimeout(15000) {
                    player.currentTrack.first { it?.id == "car_fixture_$n" }
                    player.isPlaying.first { it }
                }
            }
            try {
                controls.playFromMediaId(tracks[1].mediaId, null)
                awaitTrack(2)
                controls.skipToNext()
                awaitTrack(3)
                controls.skipToPrevious()
                awaitTrack(2)
                controls.pause()
                runBlocking { withTimeout(5000) { player.isPlaying.first { !it } } }
                runBlocking {
                    withTimeout(5000) {
                        while (controller.queue?.size != 3) kotlinx.coroutines.delay(50)
                    }
                }
                val queue = requireNotNull(controller.queue)
                assertEquals(listOf("Fixture 1", "Fixture 2", "Fixture 3"),
                    queue.map { it.description.title.toString() })
                controls.skipToQueueItem(queue.last().queueId)
                awaitTrack(3)
                controls.playFromSearch("Fixture 1", null)
                awaitTrack(1)
            } finally {
                controls.pause()
            }
        }
    }
}

package com.auralis.music.windows.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import javax.imageio.ImageIO
import kotlin.test.*

class RecentSongsPlacementTest {
    @Test fun clickingThePartialColumnStaysInPlaceAndPromotionSlidesTheSongToTheFront() {
        val order = mutableStateOf(List(20) { Track("track$it", "Song $it", "Artist") })
        var clicked: Track? = null
        val scene = ImageComposeScene(450, 224, coroutineContext = Dispatchers.Unconfined) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                RecentSongs(order.value, false, 180.dp) { track, modifier ->
                    Box(modifier.fillMaxHeight().clickable { clicked = track }) {
                        if (track.id == "track8" || track.id == "new") {
                            Box(Modifier.padding(4.dp).size(18.dp).background(if (track.id == "track8") Color.Red else Color.Green))
                        }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun markerX(green: Boolean = false): Int {
                val screenshot = scene.render(frame++ * 16_666_667L).use { rendered ->
                    rendered.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
                }
                return (0 until screenshot.width).firstOrNull { x ->
                    (0 until screenshot.height).any { y ->
                        val rgb = screenshot.getRGB(x, y)
                        val red = (rgb shr 16) and 255
                        val greenLevel = (rgb shr 8) and 255
                        (if (green) greenLevel > 140 && red < 40 else red > 140 && greenLevel < 40) && (rgb and 255) < 40
                    }
                } ?: -1
            }
            repeat(24) { scene.render(frame++ * 16_666_667L).close() }
            val start = markerX()
            assertEquals(388, start)
            val click = Offset(430f, 26f)
            scene.sendPointerEvent(PointerEventType.Press, click, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Release, click, type = PointerType.Mouse)
            assertEquals("track8", clicked?.id)
            repeat(8) { assertEquals(start, markerX()) }

            order.value = listOf(assertNotNull(clicked)) + order.value.filterNot { it.id == clicked?.id }
            val path = List(27) { markerX() }
            assertTrue(path.any { it in 5 until start }, "The moved song must appear in intermediate positions: $path")
            assertEquals(4, path.last(), "The viewport should stay on the first column")
            order.value = listOf(Track("new", "New song", "Artist")) + order.value
            assertEquals(-1, markerX(green = true), "A new song starts fading in")
            repeat(24) { scene.render(frame++ * 16_666_667L).close() }
            assertEquals(4, markerX(green = true))
        } finally { scene.close() }
    }
}

class RecentSongHoverTest {
    @Test fun rowHighlightsCrossFadeAndMenuClicksDoNotPlayTheSong() {
        var plays = 0
        var menus = 0
        val scene = ImageComposeScene(460, 112, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
                    Column(Modifier.fillMaxSize().background(Color(0xFF202020))) {
                        repeat(2) { CompactSong(Track("track$it", "A song", "Artist"), false,
                            { plays++ }, { menus++ }, Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun render() = scene.render(frame++ * 16_666_667L).use {
                it.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
            }
            fun level(y: Int) = render().getRGB(250, y) and 255
            repeat(16) { render() }
            val idle = level(6)
            scene.sendPointerEvent(PointerEventType.Move, Offset(250f, 28f), type = PointerType.Mouse)
            assertEquals(idle, level(6))
            repeat(16) { render() }
            val lit = level(6)
            assertTrue(lit > idle + 10)
            assertEquals(idle, render().getRGB(70, 6) and 255, "The far side of the row stays clear")
            scene.sendPointerEvent(PointerEventType.Move, Offset(250f, 84f), type = PointerType.Mouse)
            assertEquals(lit, level(6), "Old row fades out rather than vanishing")
            repeat(4) { render() }
            val fading = level(6)
            assertTrue(fading in (idle + 1) until lit)
            val entering = level(62)
            assertTrue(entering in (idle + 1) until lit)
            repeat(16) { render() }
            assertEquals(idle, level(6))
            assertEquals(lit, level(62))
            fun click(x: Float) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, 84f), type = PointerType.Mouse)
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, 84f), type = PointerType.Mouse)
            }
            click(250f); assertEquals(1, plays)
            click(446f); assertEquals(1, menus); assertEquals(1, plays)
        } finally { scene.close() }
    }

    @Test fun trailingQueueShortcutAddsTheSongWithoutPlayingOrOpeningOptions() {
        var plays = 0
        var menus = 0
        var queued = 0
        val scene = ImageComposeScene(460, 112, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                CompactSong(Track("track", "A song", "Artist"), false,
                    { plays++ }, { menus++ }, Modifier.fillMaxWidth(), onAddToQueue = { queued++ })
            }
        }
        try {
            scene.render(0L).close()
            val queuePosition = Offset(404f, 28f)
            scene.sendPointerEvent(PointerEventType.Move, queuePosition, type = PointerType.Mouse)
            scene.render(16_666_667L).close()
            scene.sendPointerEvent(PointerEventType.Press, queuePosition, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Release, queuePosition, type = PointerType.Mouse)
            assertEquals(1, queued)
            assertEquals(0, plays)
            assertEquals(0, menus)
        } finally { scene.close() }
    }

}

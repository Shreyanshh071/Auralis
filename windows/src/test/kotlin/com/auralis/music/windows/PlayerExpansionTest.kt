package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.auralis.music.windows.library.songMenuPosition
import com.auralis.music.windows.player.PlayerPull
import com.auralis.music.windows.player.LibraryViewport
import com.auralis.music.windows.player.playerDrop
import com.auralis.music.windows.player.playerExpansion
import com.auralis.music.windows.player.playerPullGesture
import com.auralis.music.windows.player.shouldDismissPlayer
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import javax.imageio.ImageIO
import kotlin.test.*

class PlayerExpansionTest {
    @Test fun committedLyricsDragLandsAtBarEvenWhenFlickPrecedesFirstDragFrame() {
        val progress = mutableFloatStateOf(1f)
        val pull = PlayerPull()
        val scene = ImageComposeScene(400, 300, coroutineContext = Dispatchers.Unconfined) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize()
                    .playerExpansion(pull, source = Rect(280f, 60f, 380f, 180f)) { progress.floatValue }
                    .background(Color.White))
            }
        }
        try {
            scene.render(0L).close()
            for ((index, distance) in listOf(0f, .65f).withIndex()) {
                // Publish a complete input frame before sampling the offscreen scene.
                Snapshot.withMutableSnapshot {
                    pull.move(distance)
                    pull.commitDismissal()
                    progress.floatValue = .08f
                }
                scene.render((index + 1) * 16_666_667L).use { frame ->
                    val image = frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
                    assertEquals(255, image.getRGB(200, 275) and 255)
                    assertEquals(0, image.getRGB(330, 120) and 255)
                }
            }
        } finally { scene.close() }
    }

    @Test fun lyricsExpansionReturnsToItsSidebarOrigin() {
        val progress = mutableFloatStateOf(.2f)
        val scene = ImageComposeScene(400, 300, coroutineContext = Dispatchers.Unconfined) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize()
                    .playerExpansion(source = Rect(280f, 60f, 380f, 180f)) { progress.floatValue }
                    .background(Color.White))
            }
        }
        try {
            fun render(time: Long) = scene.render(time).use {
                it.encodeToData(EncodedImageFormat.PNG)!!.use { data -> ImageIO.read(data.bytes.inputStream()) }
            }
            val opening = render(0L)
            assertTrue((opening.getRGB(330, 120) and 255) > 0)
            assertEquals(0, opening.getRGB(155, 120) and 255)
            Snapshot.withMutableSnapshot { progress.floatValue = 1f }
            assertEquals(255, render(16_666_667L).getRGB(155, 120) and 255)
            Snapshot.withMutableSnapshot { progress.floatValue = .2f }
            assertEquals(opening.getRGB(330, 120), render(33_333_334L).getRGB(330, 120))
        } finally { scene.close() }
    }

    @Test fun collapseLandsOnTheWindowedBarAboveTheTaskbar() {
        val library = LibraryViewport().apply { barHeight = 88 }
        val fullscreen = mutableStateOf(false)
        val scene = ImageComposeScene(400, 300, coroutineContext = Dispatchers.Unconfined) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxWidth().height(if (fullscreen.value) 300.dp else 270.dp)
                    .then(library.holdSize(fullscreen.value)))
                Box(Modifier.fillMaxSize().playerExpansion(library = library) { .06f }.background(Color.White))
            }
        }
        try {
            scene.render(0L).close()
            fullscreen.value = true
            scene.render(16_666_667L).close()
            val image = scene.render(33_333_334L).use {
                it.encodeToData(EncodedImageFormat.PNG)!!.use { data -> ImageIO.read(data.bytes.inputStream()) }
            }
            assertEquals(74f, library.barCenterFromBottom)
            assertEquals(255, image.getRGB(200, 226) and 255)
            assertEquals(0, image.getRGB(200, 270) and 255)
        } finally { scene.close() }
    }

    @Test fun handleIgnoresClicksAndTracksDragsUntilRelease() {
        val pull = PlayerPull()
        var dismissals = 0
        val scene = ImageComposeScene(400, 300, coroutineContext = Dispatchers.Unconfined) {
            val scope = rememberCoroutineScope()
            Box(Modifier.fillMaxSize().playerPullGesture(pull, true, true, scope) { dismissals++ }
                .playerExpansion(pull) { 1f }.background(Color.White))
        }
        try {
            scene.render(0L).close()
            var time = 0L
            fun send(type: PointerEventType, y: Float, x: Float = 200f) {
                time += 150L
                scene.sendPointerEvent(type, Offset(x, y), type = PointerType.Mouse, timeMillis = time)
            }
            send(PointerEventType.Move, 10f)
            send(PointerEventType.Press, 10f)
            send(PointerEventType.Release, 10f)
            assertEquals(0, dismissals)
            assertEquals(0f, pull.fraction)
            send(PointerEventType.Press, 10f, 60f)
            send(PointerEventType.Move, 170f, 60f)
            send(PointerEventType.Release, 170f, 60f)
            assertEquals(0, dismissals)
            send(PointerEventType.Press, 10f)
            send(PointerEventType.Move, 50f)
            assertTrue(pull.fraction in 0.1f..0.15f)
            send(PointerEventType.Release, 50f)
            assertEquals(0f, pull.fraction)
            assertFalse(pull.dismissed)
            send(PointerEventType.Press, 10f)
            send(PointerEventType.Move, 160f)
            assertTrue(pull.fraction in 0.45f..0.5f)
            assertEquals(0, dismissals)
            send(PointerEventType.Release, 160f)
            assertEquals(1, dismissals)
            assertTrue(pull.dismissed)
        } finally { scene.close() }
    }

    @Test fun pullResistsAndStopsThenImmediatelyReverses() {
        val pull = PlayerPull()
        assertEquals(0f, playerDrop(0f))
        assertTrue(playerDrop(.2f) < .2f)
        assertTrue(playerDrop(.6f) - playerDrop(.4f) < playerDrop(.2f))
        pull.move(1.3f)
        assertEquals(.55f, playerDrop(pull.fraction))
        pull.move(pull.fraction - .01f)
        assertTrue(playerDrop(pull.fraction) < .55f)
    }

    @Test fun releaseUsesDistanceOrDownwardFlickAfterSlop() {
        assertFalse(shouldDismissPlayer(0f, 2000f))
        assertFalse(shouldDismissPlayer(.11f, -2000f))
        assertFalse(shouldDismissPlayer(.25f, 1600f))
        assertTrue(shouldDismissPlayer(.11f, 1601f))
        assertTrue(shouldDismissPlayer(.26f, 0f))
    }

    @Test fun popupStaysAttachedToTheClickWhenItFlipsOrClamps() {
        val menu = IntSize(300, 500)
        val window = IntSize(1000, 800)
        fun pivot(x: Int, y: Int): TransformOrigin {
            val click = IntOffset(x, y)
            return menuPivot(click, songMenuPosition(click, window, menu), menu)
        }
        assertEquals(TransformOrigin(0f, 0f), pivot(25, 20))
        assertEquals(TransformOrigin(1f, 0f), pivot(900, 20))
        assertEquals(TransformOrigin(0f, 1f), pivot(25, 750))
        assertEquals(TransformOrigin(1f, 1f), pivot(900, 750))
        assertEquals(TransformOrigin(1f, .8f), pivot(900, 400))
    }

    @Test fun playerExpandsFromBottomCenterAndRetracesItsPath() {
        val progress = mutableFloatStateOf(0f)
        val scene = ImageComposeScene(400, 240, coroutineContext = Dispatchers.Unconfined) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize().playerExpansion { progress.floatValue }.background(Color.White))
            }
        }
        try {
            var frame = 0L
            fun sample(p: Float): List<Boolean> {
                progress.floatValue = p
                repeat(2) { scene.render(frame++ * 16_666_667L).close() }
                val image = scene.render(frame++ * 16_666_667L).use { rendered ->
                    rendered.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
                }
                return listOf(200 to 210, 200 to 135, 5 to 210, 5 to 5).map { (x,y) ->
                    (image.getRGB(x, y) and 255) > 100
                }
            }
            assertTrue(sample(0f).none { it })
            val early = sample(.2f)
            assertEquals(listOf(true, false, false, false), early)
            assertEquals(listOf(true, true, false, false), sample(.6f))
            assertTrue(sample(1f).all { it })
            assertEquals(early, sample(.2f))
            assertTrue(sample(0f).none { it })
        } finally { scene.close() }
    }
}

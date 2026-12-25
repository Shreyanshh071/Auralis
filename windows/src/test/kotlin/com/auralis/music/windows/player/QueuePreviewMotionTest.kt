package com.auralis.music.windows.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.auralis.music.desktop.playback.DesktopPlaybackController.Queue
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QueuePreviewMotionTest {
    @Test
    fun nextKeepsAnimatingWhenPreviousAppears() {
        val tracks = listOf("First", "Second", "Third").map { Track(it, it, "Artist $it") }
        var index by mutableStateOf(0)
        var reduced by mutableStateOf(false)
        val scene = ImageComposeScene(420, 77, coroutineContext = Dispatchers.Unconfined) {
            CompositionLocalProvider(LocalReducedMotion provides reduced) {
                QueuePreviews(Queue(tracks, index), {})
            }
        }
        try {
            var time = 0L
            // Sample only the right half so the appearance of PREV cannot count as motion.
            fun nextFrame() = scene.render(time.also { time += 16_666_667L }).use { image ->
                val pixels = IntArray(210 * 77)
                image.toComposeImageBitmap().readPixels(pixels, startX = 210, width = 210, height = 77)
                pixels.contentHashCode()
            }
            repeat(3) { nextFrame() }
            val initial = nextFrame()
            index = 1
            val frames = List(36) { nextFrame() }
            assertTrue(frames.distinct().size >= 15, "NEXT should transition across multiple frames")
            assertTrue(frames.last() != initial)
            assertEquals(frames.last(), nextFrame())
            reduced = true
            index = 0
            nextFrame()
            assertEquals(initial, nextFrame())
        } finally {
            scene.close()
        }
    }
}

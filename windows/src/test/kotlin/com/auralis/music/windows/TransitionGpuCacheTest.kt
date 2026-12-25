package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Surface
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TransitionGpuCacheTest {
    @Test fun unattachedHostFallsBackToLiveDraw() {
        assertNull(TransitionGpuCacheHost.currentSurface())
        val active = mutableStateOf(false)
        val scene = ImageComposeScene(64, 64, coroutineContext = Dispatchers.Unconfined) {
            Box(
                Modifier
                    .fillMaxSize()
                    .transitionGpuCache(active = active.value, invalidationKey = "k", bleed = 4.dp)
                    .background(Color(0xFF336699))
            )
        }
        try {
            val inactiveRgb = scene.render(0L).use { frame ->
                frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(32, 32) }
            }
            active.value = true
            val activeRgb = scene.render(16_666_667L).use { frame ->
                frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(32, 32) }
            }
            assertEquals(inactiveRgb, activeRgb)
        } finally {
            scene.close()
        }
    }

    @Test fun attachedSurfaceCapturesAndReusesPixels() {
        val backing = Surface.makeRasterN32Premul(64, 64)
        val active = mutableStateOf(true)
        val color = mutableStateOf(Color(0xFF336699))
        val scene = ImageComposeScene(64, 64, coroutineContext = Dispatchers.Unconfined) {
            Box(
                Modifier
                    .fillMaxSize()
                    .transitionGpuCache(active = active.value, invalidationKey = "k", bleed = 4.dp)
                    .background(color.value)
            )
        }
        try {
            TransitionGpuCacheHost.withTestSurface(backing) {
                val frame1 = scene.render(0L).use { frame ->
                    frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(32, 32) }
                }
                assertEquals(0xFF336699.toInt(), frame1)
                color.value = Color(0xFFCC4422)
                val frame2 = scene.render(16_666_667L).use { frame ->
                    frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(32, 32) }
                }
                // Still cached while active and key unchanged.
                assertEquals(0xFF336699.toInt(), frame2)
                active.value = false
                val frame3 = scene.render(33_333_334L).use { frame ->
                    frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(32, 32) }
                }
                assertEquals(0xFFCC4422.toInt(), frame3)
            }
        } finally {
            scene.close()
            backing.close()
        }
    }

    @Test fun scheduleCloseHandlesNullGracefully() {
        TransitionGpuCacheHost.scheduleClose(null)
        TransitionGpuCacheHost.drainPendingCloses()
    }
}

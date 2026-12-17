package com.auralis.music.windows.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class PreviewGlassTest {
    @Test fun pillBlursTheBoundaryAndPreservesBackgroundColours() {
        val scene = ImageComposeScene(220, 100, coroutineContext = Dispatchers.Unconfined) {
            val source = rememberLayerBackdrop()
            Box(Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize().layerBackdrop(source)) {
                    drawRect(Color.Red)
                    drawRect(Color.Blue, Offset(110f, 0f), Size(110f, 100f))
                }
                Box(Modifier.padding(10.dp).size(200.dp, 80.dp).previewGlass(source))
            }
        }
        try {
            repeat(4) { scene.render(it * 16_666_667L).close() }
            val pixels = scene.render(100_000_000L).use { frame ->
                frame.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
            }
            fun red(x: Int) = (pixels.getRGB(x, 50) shr 16) and 255
            fun blue(x: Int) = pixels.getRGB(x, 50) and 255
            assertTrue(red(60) > 140 && blue(160) > 140)
            assertTrue(red(110) > 35 && blue(110) > 35)
        } finally { scene.close() }
    }
}

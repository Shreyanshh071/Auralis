package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.components.clickable
import kotlinx.coroutines.Dispatchers
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpotlightHoverTest {
    @Test fun compactIconHoverFadesBeforeTheButtonEdge() {
        val scene = ImageComposeScene(100, 100, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        com.auralis.music.ui.components.IconButton(onClick = {}, modifier = Modifier.size(48.dp)) {}
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun render(): java.awt.image.BufferedImage {
                repeat(16) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use { rendered ->
                    rendered.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
                }
            }
            val idle = render()
            scene.sendPointerEvent(PointerEventType.Move, Offset(50f, 50f), type = PointerType.Mouse)
            val hovered = render()
            assertTrue((hovered.getRGB(50, 50) and 255) > (idle.getRGB(50, 50) and 255) + 6,
                "The center must still glow: idle=${idle.getRGB(50, 50)} hover=${hovered.getRGB(50, 50)}")
            assertEquals(idle.getRGB(71, 50), hovered.getRGB(71, 50), "The compact glow must not form a gray disc")
        } finally {
            scene.close()
        }
    }

    @Test fun spotlightFollowsTheMouseAndFadesAwayOnBothKindsOfClickable() {
        for (customHover in listOf(false, true)) {
            var clicks = 0
            val scene = ImageComposeScene(320, 150, coroutineContext = Dispatchers.Unconfined) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        val source = remember { MutableInteractionSource() }
                        val click = if (customHover) Modifier.clickable(source, indication = null) { clicks++ }
                            else Modifier.clickable { clicks++ }
                        Box(Modifier.size(280.dp, 100.dp).then(click))
                    }
                    }
                }
            }
            try {
                var frame = 0L
                fun sample(): Pair<Int, Int> {
                    repeat(16) { scene.render(frame++ * 16_666_667L).close() }
                    return scene.render(frame++ * 16_666_667L).use { rendered ->
                        rendered.encodeToData()!!.use { data ->
                            val bitmap = ImageIO.read(data.bytes.inputStream())
                            (bitmap.getRGB(65, 75) and 255) to (bitmap.getRGB(255, 75) and 255)
                        }
                    }
                }
                fun move(x: Float) {
                    scene.sendPointerEvent(PointerEventType.Move, Offset(x, 75f), type = PointerType.Mouse)
                }
                val idle = sample()
                move(65f)
                val left = sample()
                assertTrue(left.first > left.second + 12, "The glow should concentrate near the left cursor: $left")
                move(255f)
                val right = sample()
                assertTrue(right.second > right.first + 12, "The glow must follow the moved cursor: $right")
                move(315f)
                assertEquals(idle, sample(), "Hover lighting should fade when the cursor leaves")
                val point = Offset(65f, 75f)
                scene.sendPointerEvent(PointerEventType.Press, point, type = PointerType.Mouse)
                scene.sendPointerEvent(PointerEventType.Release, point, type = PointerType.Mouse)
                assertEquals(1, clicks)
            } finally { scene.close() }
        }
    }
}

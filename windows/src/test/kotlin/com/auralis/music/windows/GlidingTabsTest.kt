package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.components.glidingTabIndicator
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GlidingTabsTest {
    @Test fun selectionGlidesAndCanReverseAcrossFourTabs() {
        for (direction in LayoutDirection.entries) {
            val selected = mutableStateOf(0)
            val reduced = mutableStateOf(false)
            val scene = ImageComposeScene(320, 40, coroutineContext = Dispatchers.Unconfined) {
                CompositionLocalProvider(LocalLayoutDirection provides direction, LocalReducedMotion provides reduced.value) {
                    Box(Modifier.size(320.dp, 40.dp).background(Color.Black)
                        .glidingTabIndicator(selected.value, 4, fill = Color.White))
                }
            }
            try {
                var frame = 0L
                fun range(frames: Int = 0): IntRange {
                    repeat(frames) { scene.render(frame++ * 16_666_667L).close() }
                    return scene.render(frame++ * 16_666_667L).use { rendered ->
                        rendered.encodeToData()!!.use { data ->
                            val bitmap = ImageIO.read(data.bytes.inputStream())
                            val lit = (0 until bitmap.width).filter { bitmap.getRGB(it, 20) and 255 > 128 }
                            lit.first()..lit.last()
                        }
                    }
                }
                fun logical(bounds: IntRange) = if (direction == LayoutDirection.Ltr) bounds
                    else (319 - bounds.last)..(319 - bounds.first)
                assertEquals(0..79, logical(range(3)))
                selected.value = 3
                val mid = logical(range(8))
                assertTrue(mid.first in 1..239)
                assertTrue(mid.last - mid.first >= 79)
                selected.value = 0
                val reversing = logical(range(2))
                assertTrue(reversing.first in 1..239)
                assertEquals(0..79, logical(range(45)))
                selected.value = 3
                assertEquals(240..319, logical(range(45)))
                reduced.value = true
                selected.value = 1
                assertEquals(80..159, logical(range(2)))
            } finally { scene.close() }
        }
    }
}

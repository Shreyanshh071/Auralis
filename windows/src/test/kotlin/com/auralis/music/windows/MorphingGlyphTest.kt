package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.components.MorphingAddCheckGlyph
import com.auralis.music.ui.components.MorphingOptionsGlyph
import com.auralis.music.ui.components.MorphingSearchGlyph
import com.auralis.music.ui.components.MorphingViewModeGlyph
import com.auralis.music.ui.player.MorphingPlayPauseGlyph
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MorphingGlyphTest {
    @Test fun stateChangesDrawIntermediateShapesAndRespectReducedMotion() {
        for (icon in 0..4) {
            val active = mutableStateOf(false)
            val reduced = mutableStateOf(false)
            val scene = ImageComposeScene(64, 64, coroutineContext = Dispatchers.Unconfined) {
                CompositionLocalProvider(LocalReducedMotion provides reduced.value) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        val modifier = Modifier.size(40.dp)
                        when (icon) {
                            0 -> MorphingPlayPauseGlyph(active.value, Color.White, modifier)
                            1 -> MorphingOptionsGlyph(active.value, "Options", modifier, Color.White)
                            2 -> MorphingAddCheckGlyph(active.value, "Add", modifier, Color.White)
                            3 -> MorphingSearchGlyph(active.value, "Search", modifier, Color.White)
                            4 -> MorphingViewModeGlyph(active.value, "View", modifier, Color.White)
                        }
                    }
                }
            }
            try {
                var frame = 0L
                fun sample(frames: Int): List<Int> {
                    repeat(frames) { scene.render(frame++ * 16_666_667L).close() }
                    return scene.render(frame++ * 16_666_667L).use { rendered ->
                        rendered.encodeToData()!!.use { data ->
                            val bitmap = ImageIO.read(data.bytes.inputStream())
                            bitmap.getRGB(0, 0, 64, 64, null, 0, 64).toList()
                        }
                    }
                }
                val start = sample(3)
                active.value = true
                val middle = sample(7)
                val end = sample(20)
                assertFalse(start == end, "Icon $icon has distinct endpoints")
                assertFalse(start == middle || end == middle, "Icon $icon draws an intermediate shape")
                reduced.value = true
                active.value = false
                val snapped = sample(3)
                fun changedPixels(first: List<Int>, second: List<Int>) =
                    first.zip(second).count { (a, b) -> kotlin.math.abs((a and 255) - (b and 255)) > 8 }
                val distance = changedPixels(start, snapped)
                val fullDistance = changedPixels(start, end)
                // The software renderer can vary coverage at a stroked path's edge.
                assertTrue(distance < maxOf(40, fullDistance / 5),
                    "Icon $icon snaps with reduced motion (changed pixels = $distance)")
                assertTrue(changedPixels(snapped, sample(20)) < 12,
                    "Icon $icon must remain settled in reduced motion")
            } finally { scene.close() }
        }
    }
}

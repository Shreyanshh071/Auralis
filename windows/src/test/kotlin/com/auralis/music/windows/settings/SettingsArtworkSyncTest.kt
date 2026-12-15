package com.auralis.music.windows.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import com.auralis.music.windows.LocalBackgroundGlassSource
import com.auralis.music.windows.recordPopupGlass
import com.auralis.music.windows.rememberPopupGlassSource
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.ArtworkPalette
import com.auralis.music.windows.player.ArtworkBackdrop
import com.auralis.music.windows.player.LocalArtworkBackdrop
import kotlin.test.*

class SettingsArtworkSyncTest {
    private class Probe(val panel: Int, val dialog: Int)

    private fun render(scene: ImageComposeScene, from: Long): Probe {
        repeat(24) { frame -> scene.render(from + frame * 16_666_667L).close() }
        return scene.render(from + 400_000_000L).use { image ->
            val bitmap = image.toComposeImageBitmap()
            fun pixel(x: Int, y: Int) = IntArray(1).also {
                bitmap.readPixels(it, startX = x, startY = y, width = 1, height = 1)
            }[0]
            Probe(panel = pixel(120, 500), dialog = pixel(450, 120))
        }
    }

    @Test fun settingsFollowTheSongWhileDialogsStayOpaque() {
        val red = ArtworkBackdrop("red-artwork", ArtworkPalette(Color.Red, Color.Red, Color.Red))
        val blue = ArtworkBackdrop("blue-artwork", ArtworkPalette(Color.Blue, Color.Blue, Color.Blue))
        val backdrop = mutableStateOf<ArtworkBackdrop?>(red)
        val scene = ImageComposeScene(900, 600, coroutineContext = kotlinx.coroutines.Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val source = rememberPopupGlassSource()
                Box(Modifier.fillMaxSize().recordPopupGlass(source)
                    .background(backdrop.value?.palette?.primary ?: Color.Black))
                CompositionLocalProvider(LocalArtworkBackdrop provides backdrop.value,
                    LocalBackgroundGlassSource provides source) {
                    SettingsPopupOverlay(Modifier.fillMaxSize(), {}) {
                        Column(Modifier.fillMaxSize().padding(24.dp)) {
                            Text("General")
                            Surface(Modifier.padding(start = 300.dp, top = 40.dp).size(260.dp, 120.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh) { Text("Dialog") }
                        }
                    }
                }
            }
        }
        try {
            val onRed = render(scene, 0L)
            backdrop.value = blue
            val onBlue = render(scene, 1_000_000_000L)
            backdrop.value = null
            val plain = render(scene, 2_000_000_000L)
            assertEquals(Color(0xFF232528).toArgb(), plain.panel)
            assertEquals(Color(0xFF34373C).toArgb(), plain.dialog)
            assertTrue(Color(onRed.panel).red > .45f && Color(onRed.panel).blue < .1f)
            assertTrue(Color(onBlue.panel).blue > .45f && Color(onBlue.panel).red < .1f)
            assertEquals(plain.dialog, onRed.dialog)
            assertEquals(plain.dialog, onBlue.dialog)
        } finally { scene.close() }
    }
}

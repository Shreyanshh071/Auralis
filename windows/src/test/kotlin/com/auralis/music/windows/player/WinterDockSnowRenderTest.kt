package com.auralis.music.windows.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class WinterDockSnowRenderTest {

    @Test
    fun rendersWinterSnowCapAndCornerFrostOnDesktopBarAndPillWithoutArtifacts() {
        val outDir = File("build/screens").apply { mkdirs() }

        // 1. Desktop NowPlayingBar-shaped dark dock (with 24px space above to inspect snow cap).
        val darkScene = ImageComposeScene(1040, 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF101010), surface = Color(0xFF18191E))) {
                CompositionLocalProvider(LocalReducedMotion provides false) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101010)), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().height(88.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF18191E))
                                    .winterDockFrost(isDark = true)
                                    .padding(horizontal = 20.dp)
                            ) {
                                Text("Midnight Song — Auralis Artist", color = Color.White)
                            }
                            WinterDockSnowOverlay(
                                isDark = true,
                                backdropIsDark = true,
                                active = true,
                                reducedMotion = false,
                                cornerRadius = 0.dp,
                                entryBandHeight = 7.dp,
                                flakeCount = 26,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                }
            }
        }

        // 2. Desktop Light Mode dock check.
        val lightScene = ImageComposeScene(1040, 120, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = lightColorScheme(background = Color(0xFFF2F3F7), surface = Color(0xFFEAECEF))) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    Box(Modifier.fillMaxSize().background(Color(0xFFF2F3F7)), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().height(88.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFFEAECEF))
                                    .winterDockFrost(isDark = false)
                                    .padding(horizontal = 20.dp)
                            ) {
                                Text("Midnight Song — Auralis Artist", color = Color(0xFF1C1C20))
                            }
                            WinterDockSnowOverlay(
                                isDark = false,
                                backdropIsDark = false,
                                active = false,
                                reducedMotion = true,
                                cornerRadius = 0.dp,
                                entryBandHeight = 7.dp,
                                flakeCount = 26,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                }
            }
        }

        // 3. Rounded pill (Android MiniPlayer proportions) check.
        val pillShape = RoundedCornerShape(32.dp)
        val pillScene = ImageComposeScene(400, 100, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0D0E12)), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(370.dp).height(58.dp).padding(bottom = 6.dp)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(pillShape)
                                .background(Color(0xFF15171F))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), pillShape)
                                .winterDockFrost(isDark = true)
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text("Winter Track — Pill Preview", color = Color.White)
                        }
                        WinterDockSnowOverlay(
                            isDark = true,
                            backdropIsDark = true,
                            active = true,
                            reducedMotion = false,
                            cornerRadius = 32.dp,
                            entryBandHeight = 12.dp,
                            flakeCount = 16,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
            }
        }

        try {
            fun renderAndSave(scene: ImageComposeScene, fileName: String, frames: Int = 12): java.awt.image.BufferedImage {
                var lastPng = ByteArray(0)
                for (i in 0..frames) {
                    scene.render(i * 33_000_000L).use { img ->
                        if (i == frames) {
                            lastPng = img.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }
                        }
                    }
                }
                File(outDir, fileName).writeBytes(lastPng)
                return ImageIO.read(lastPng.inputStream())
            }

            val darkEarly = renderAndSave(darkScene, "winter-dock-dark-early.png", frames = 2)
            val darkLater = renderAndSave(darkScene, "winter-dock-dark.png", frames = 30)
            val lightImg = renderAndSave(lightScene, "winter-dock-light.png", frames = 4)
            val pillImg = renderAndSave(pillScene, "winter-pill-dark.png", frames = 16)

            // Verify bright snow cap pixels exist directly above the bar's top edge (y = 29..31 on a 120px canvas with 88px bottom bar -> bar starts at y=32).
            val barTopY = 32
            val capBrightPixels = (10 until 1030).count { x ->
                val rgb = darkLater.getRGB(x, barTopY - 2)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                r > 150 && g > 165 && b > 180
            }
            assertTrue(capBrightPixels > 300, "Expected sculpted snow cap along top border, found $capBrightPixels bright pixels")

            // Verify falling snow animates between frames without modifying layout.
            val changedAcrossFrames = (20 until 1020 step 2).sumOf { x ->
                (barTopY + 10 until 110 step 2).count { y ->
                    darkEarly.getRGB(x, y) != darkLater.getRGB(x, y)
                }
            }
            assertTrue(changedAcrossFrames > 0, "Expected animated snowflakes to move across rendered frames")

            // Verify light mode static snow cap renders with contrast against light background.
            val lightCapDelta = (40 until 1000).count { x ->
                darknessContrast(lightImg.getRGB(x, barTopY - 2), lightImg.getRGB(x, 5))
            }
            assertTrue(lightCapDelta > 200, "Expected visible snow cap in light mode, delta=$lightCapDelta")

            // Verify rounded pill snow cap tapers inside corner shoulders (far left corner shoulder at x=16 has no cap above bar).
            val pillBarTopY = 100 - 58 // 42
            val cornerLeftPixel = pillImg.getRGB(16, pillBarTopY - 3)
            val cr = (cornerLeftPixel shr 16) and 0xFF
            assertTrue(cr < 40, "Rounded corner shoulder should remain clear of hanging snow, got R=$cr")
        } finally {
            darkScene.close()
            lightScene.close()
            pillScene.close()
        }
    }

    private fun darknessContrast(rgbA: Int, rgbB: Int): Boolean {
        val dr = kotlin.math.abs(((rgbA shr 16) and 0xFF) - ((rgbB shr 16) and 0xFF))
        val dg = kotlin.math.abs(((rgbA shr 8) and 0xFF) - ((rgbB shr 8) and 0xFF))
        val db = kotlin.math.abs((rgbA and 0xFF) - (rgbB and 0xFF))
        return dr + dg + db > 12
    }
}

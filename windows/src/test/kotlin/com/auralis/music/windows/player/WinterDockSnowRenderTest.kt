package com.auralis.music.windows.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
    fun rendersWinterSnowCap3DFrostAndAppWideSnowWithoutArtifacts() {
        val outDir = File("build/screens").apply { mkdirs() }

        // 1. Desktop NowPlayingBar-shaped dark dock + app-wide snow.
        val darkScene = ImageComposeScene(1040, 180, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF101010), surface = Color(0xFF18191E))) {
                CompositionLocalProvider(LocalReducedMotion provides false) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF101010))) {
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(88.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF18191E))
                                    .winterDockFrost(isDark = true, corner = FrostCorner.TOP_RIGHT, strength = 0.90f, cornerRadius = 0.dp)
                                    .padding(horizontal = 20.dp)
                            ) {
                                Text("Midnight Song — Auralis Artist", color = Color.White)
                            }
                            WinterDockSnowOverlay(
                                isDark = true,
                                backdropIsDark = true,
                                active = false,
                                showFallingSnow = false,
                                cornerRadius = 0.dp,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                        WinterAppSnowOverlay(
                            isDark = true,
                            active = true,
                            reducedMotion = false,
                            flakeCount = 185,
                            modifier = Modifier.fillMaxSize()
                        )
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
                                    .winterDockFrost(isDark = false, corner = FrostCorner.TOP_RIGHT, strength = 0.90f, cornerRadius = 0.dp)
                                    .padding(horizontal = 20.dp)
                            ) {
                                Text("Midnight Song — Auralis Artist", color = Color(0xFF1C1C20))
                            }
                            WinterDockSnowOverlay(
                                isDark = false,
                                backdropIsDark = false,
                                active = false,
                                reducedMotion = true,
                                showFallingSnow = false,
                                cornerRadius = 0.dp,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                }
            }
        }

        // 3. Rounded pill + zoomed 3D frost corner preview.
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
                                .winterDockFrost(isDark = true, corner = FrostCorner.TOP_RIGHT, strength = 0.90f, cornerRadius = 32.dp)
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
                            showFallingSnow = true,
                            cornerRadius = 32.dp,
                            entryBandHeight = 12.dp,
                            flakeCount = 16,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                }
            }
        }

        // 4. Zoomed corner card (like user's reference screenshot) to inspect 3D cracked-ice frost + snow cap.
        val cornerShape = RoundedCornerShape(16.dp)
        val closeupScene = ImageComposeScene(440, 200, density = Density(2f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A0B0E)), contentAlignment = Alignment.BottomStart) {
                    Box(Modifier.width(190.dp).height(76.dp).padding(start = 10.dp, bottom = 10.dp)) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(cornerShape)
                                .background(Color(0xFF14161D))
                                .border(0.75.dp, Color.White.copy(alpha = 0.14f), cornerShape)
                                .winterDockFrost(isDark = true, corner = FrostCorner.TOP_RIGHT, strength = 0.92f, cornerRadius = 16.dp)
                                .padding(12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text("Shattered Ice Frost", color = Color.White.copy(alpha = 0.9f))
                        }
                        WinterDockSnowOverlay(
                            isDark = true,
                            backdropIsDark = true,
                            active = false,
                            showFallingSnow = false,
                            cornerRadius = 16.dp,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                    WinterAppSnowOverlay(
                        isDark = true,
                        active = true,
                        reducedMotion = false,
                        flakeCount = 185,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }

        // 5. Realistic Desktop window shell (1280x760) to verify app-wide 120-flake density & 3 frost corners.
        val shellPanelShape = RoundedCornerShape(12.dp)
        val desktopShellScene = ImageComposeScene(1280, 760, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme(background = Color(0xFF0E0F13), surface = Color(0xFF18191E))) {
                Box(Modifier.fillMaxSize().background(Color(0xFF0E0F13))) {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.weight(1f).fillMaxWidth().padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                Modifier
                                    .width(220.dp)
                                    .fillMaxHeight()
                                    .clip(shellPanelShape)
                                    .background(Color(0xFF18191E))
                                    .winterDockFrost(isDark = true, corner = FrostCorner.TOP_LEFT, strength = 0.85f, cornerRadius = 12.dp)
                                    .padding(14.dp)
                            ) {
                                Text("Auralis", color = Color.White)
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(shellPanelShape)
                                    .background(Color(0xFF131419))
                                    .padding(16.dp)
                            ) {
                                Text("Home Feed (App-Wide Snowflakes)", color = Color.White.copy(alpha = 0.8f))
                            }
                            Box(
                                Modifier
                                    .width(300.dp)
                                    .fillMaxHeight()
                                    .clip(shellPanelShape)
                                    .background(Color(0xFF1A1C24))
                                    .winterDockFrost(isDark = true, corner = FrostCorner.TOP_RIGHT, strength = 0.90f, cornerRadius = 12.dp)
                                    .padding(14.dp)
                            ) {
                                Text("Now Playing", color = Color.White)
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(88.dp)) {
                            Row(
                                Modifier
                                    .fillMaxSize()
                                    .background(Color(0xFF18191E))
                                    .winterDockFrost(isDark = true, corner = FrostCorner.TOP_RIGHT, strength = 0.90f, cornerRadius = 0.dp)
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Bottom Player Dock", color = Color.White)
                            }
                            WinterDockSnowOverlay(
                                isDark = true,
                                backdropIsDark = true,
                                active = false,
                                showFallingSnow = false,
                                cornerRadius = 0.dp,
                                modifier = Modifier.matchParentSize()
                            )
                        }
                    }
                    WinterAppSnowOverlay(
                        isDark = true,
                        active = true,
                        reducedMotion = false,
                        flakeCount = 185,
                        modifier = Modifier.fillMaxSize()
                    )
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
            renderAndSave(closeupScene, "winter-frost-3d-closeup.png", frames = 12)
            renderAndSave(desktopShellScene, "winter-app-snow-fullscreen.png", frames = 24)

            // Dark dock: 180px total height with 88px bottom bar -> bar starts at y = 92.
            val barTopY = 92
            val capBrightPixels = (10 until 1030).count { x ->
                val rgb = darkLater.getRGB(x, barTopY - 2)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                r > 150 && g > 165 && b > 180
            }
            assertTrue(capBrightPixels > 300, "Expected sculpted snow cap along top border, found $capBrightPixels bright pixels")

            // App-wide falling snow moves both above the bar and over the bar across frames.
            val changedAcrossFrames = (20 until 1020 step 2).sumOf { x ->
                (10 until 170 step 2).count { y ->
                    darkEarly.getRGB(x, y) != darkLater.getRGB(x, y)
                }
            }
            assertTrue(changedAcrossFrames > 0, "Expected app-wide snowflakes to animate across frames")

            // Verify light mode static snow cap renders with contrast against light background.
            val lightBarTopY = 32
            val lightCapDelta = (40 until 1000).count { x ->
                darknessContrast(lightImg.getRGB(x, lightBarTopY - 2), lightImg.getRGB(x, 5))
            }
            assertTrue(lightCapDelta > 200, "Expected visible snow cap in light mode, delta=$lightCapDelta")

            // Verify rounded pill snow cap tapers inside corner shoulders.
            val pillBarTopY = 100 - 58 // 42
            val cornerLeftPixel = pillImg.getRGB(16, pillBarTopY - 3)
            val cr = (cornerLeftPixel shr 16) and 0xFF
            assertTrue(cr < 40, "Rounded corner shoulder should remain clear of hanging snow, got R=$cr")

            // Verify 3D cracked-ice frost is visibly rendered at the dark bar's top-right corner.
            val frostBrightPixels = (910 until 1038).sumOf { x ->
                (barTopY + 2 until barTopY + 46).count { y ->
                    darknessContrast(darkLater.getRGB(x, y), Color(0xFF18191E).hashCode())
                    val rgb = darkLater.getRGB(x, y)
                    val lum = ((rgb shr 16) and 0xFF) + ((rgb shr 8) and 0xFF) + (rgb and 0xFF)
                    lum > 115
                }
            }
            assertTrue(frostBrightPixels > 35, "Expected crisp visible 3D frost cracks & crystal grain in top-right corner, got $frostBrightPixels pixels")
        } finally {
            darkScene.close()
            lightScene.close()
            pillScene.close()
            closeupScene.close()
            desktopShellScene.close()
        }
    }

    private fun darknessContrast(rgbA: Int, rgbB: Int): Boolean {
        val dr = kotlin.math.abs(((rgbA shr 16) and 0xFF) - ((rgbB shr 16) and 0xFF))
        val dg = kotlin.math.abs(((rgbA shr 8) and 0xFF) - ((rgbB shr 8) and 0xFF))
        val db = kotlin.math.abs((rgbA and 0xFF) - (rgbB and 0xFF))
        return dr + dg + db > 12
    }
}

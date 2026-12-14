package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.AuralisDynamicPalette
import com.auralis.music.ui.theme.DesktopTypography
import com.auralis.music.ui.theme.LocalAuralisDynamicPalette
import com.auralis.music.windows.player.WinterAppSnowOverlay
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class AuralisWordmarkRenderTest {

    @Test
    fun rendersStylishThemedWordmarkAcrossThemes() {
        val outDir = File("build/screens/wordmark").apply { mkdirs() }

        // 1. Dark Olive (matches user's reference screenshot) at 2x DPI with WinterAppSnowOverlay
        val oliveScheme = darkColorScheme(
            background = Color(0xFF1A1D17),
            surface = Color(0xFF393E33),
            onSurface = Color(0xFFF3F6F0),
            onSurfaceVariant = Color(0xFFC5CBC0),
            primary = Color(0xFFA9D692),
            tertiary = Color(0xFF8BD3D9),
        )
        val olivePalette = AuralisDynamicPalette(
            tintA = Color(0xFFA9D692),
            tintB = Color(0xFF8BD3D9),
            tintC = Color(0xFFE4F0C8),
            isDark = true
        )
        renderPanel(
            outFile = outDir.resolve("olive-2x.png"),
            width = 240,
            height = 240,
            density = 2f,
            scheme = oliveScheme,
            palette = olivePalette,
            isDark = true
        )
        renderPanel(
            outFile = outDir.resolve("olive-1x.png"),
            width = 240,
            height = 240,
            density = 1f,
            scheme = oliveScheme,
            palette = olivePalette,
            isDark = true
        )

        // 2. Midnight Violet/Gold Dynamic Theme + Light Theme side by side
        val midnightScheme = darkColorScheme(
            background = Color(0xFF0D0B12),
            surface = Color(0xFF171522),
            onSurface = Color(0xFFF2EFFA),
            onSurfaceVariant = Color(0xFFACA7C0),
            primary = Color(0xFFC7A4FF),
            tertiary = Color(0xFF7BE3FF),
        )
        val midnightPalette = AuralisDynamicPalette(
            tintA = Color(0xFFC7A4FF),
            tintB = Color(0xFF7BE3FF),
            isDark = true
        )
        renderPanel(
            outFile = outDir.resolve("midnight-2x.png"),
            width = 240,
            height = 240,
            density = 2f,
            scheme = midnightScheme,
            palette = midnightPalette,
            isDark = true
        )

        val lightScheme = lightColorScheme(
            background = Color(0xFFF1F4F9),
            surface = Color(0xFFE6ECF5),
            onSurface = Color(0xFF161D29),
            onSurfaceVariant = Color(0xFF4F5C70),
            primary = Color(0xFF2860A8),
            tertiary = Color(0xFF22889E),
        )
        val lightPalette = AuralisDynamicPalette(
            tintA = Color(0xFF2860A8),
            tintB = Color(0xFF22889E),
            isDark = false
        )
        renderPanel(
            outFile = outDir.resolve("light-2x.png"),
            width = 240,
            height = 240,
            density = 2f,
            scheme = lightScheme,
            palette = lightPalette,
            isDark = false
        )

        assertTrue(outDir.resolve("olive-2x.png").length() > 0)
        assertTrue(outDir.resolve("olive-1x.png").length() > 0)
        assertTrue(outDir.resolve("midnight-2x.png").length() > 0)
        assertTrue(outDir.resolve("light-2x.png").length() > 0)
    }

    private fun renderPanel(
        outFile: File,
        width: Int,
        height: Int,
        density: Float,
        scheme: androidx.compose.material3.ColorScheme,
        palette: AuralisDynamicPalette,
        isDark: Boolean,
    ) {
        val scene = ImageComposeScene(
            width = (width * density).toInt(),
            height = (height * density).toInt(),
            density = Density(density),
            coroutineContext = Dispatchers.Unconfined
        ) {
            MaterialTheme(colorScheme = scheme, typography = DesktopTypography) {
                CompositionLocalProvider(
                    LocalAuralisDynamicPalette provides palette,
                    androidx.compose.material3.LocalContentColor provides scheme.onSurface
                ) {
                    Box(Modifier.fillMaxSize().background(scheme.background).padding(8.dp)) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp))) {
                            NavigationSidebar(
                                selected = SidebarPage.HOME,
                                collapsed = false,
                                onToggle = {},
                                onSelect = {}
                            )
                        }
                        WinterAppSnowOverlay(
                            isDark = isDark,
                            active = true,
                            reducedMotion = false,
                            flakeCount = 120,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
        try {
            repeat(4) { scene.render(it * 33_000_000L).close() }
            scene.render(160_000_000L).use { image ->
                outFile.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        } finally {
            scene.close()
        }
    }
}

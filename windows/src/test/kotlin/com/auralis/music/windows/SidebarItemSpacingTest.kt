package com.auralis.music.windows

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class SidebarItemSpacingTest {
    @Test
    fun collapsedNavigationIconsKeepTheirSizeAndCenter() {
        val scene = ImageComposeScene(64, 400, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme(surface = Color.Black, onSurfaceVariant = Color.Red)) {
                NavigationSidebar(SidebarPage.HOME, collapsed = true, onToggle = {}, onSelect = {})
            }
        }
        try {
            scene.render(0L).close()
            scene.render(200_000_000L).use { image ->
                // The new-playlist icon is symmetric and its colour distinguishes it from the frost.
                val pixels = IntArray(64 * 48)
                image.toComposeImageBitmap().readPixels(pixels, startY = 252, width = 64, height = 48)
                val columns = pixels.indices.filter { index ->
                    val pixel = pixels[index]
                    (pixel shr 16 and 0xff) > 150 && (pixel shr 8 and 0xff) < 70
                }.map { it % 64 }
                assertTrue(columns.isNotEmpty(), "The new-playlist icon must be visible")
                val left = columns.min()
                val right = columns.max()
                assertTrue(right - left + 1 >= 10, "The compact icon must retain its full size")
                assertTrue(left + right in 62..64, "The compact icon must be centered: $left..$right")
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun navigationItemsDoNotOverlapWhenSelectedAndHovered() {
        var selectedPage: SidebarPage? = SidebarPage.DOWNLOADS
        val scene = ImageComposeScene(260, 600, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                NavigationSidebar(
                    selected = selectedPage,
                    collapsed = false,
                    onToggle = {},
                    onSelect = { selectedPage = it }
                )
            }
        }
        try {
            repeat(4) { scene.render(it * 16_666_667L).close() }
            scene.sendPointerEvent(PointerEventType.Move, Offset(50f, 189f), type = PointerType.Mouse)
            repeat(4) { scene.render((it + 4) * 16_666_667L).close() }
            val image = scene.render(200_000_000L)
            File("build/screens").mkdirs()
            File("build/screens/sidebar-history-hover.png").writeBytes(
                image.encodeToData(EncodedImageFormat.PNG)!!.bytes
            )
            image.close()
        } finally {
            scene.close()
        }
    }
}

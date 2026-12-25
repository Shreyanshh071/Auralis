package com.auralis.music.windows

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.auralis.music.windows.settings.SettingsGroup
import com.auralis.music.windows.settings.SettingSlider
import com.auralis.music.windows.settings.SettingToggle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse

class ScrollViewportTest {
    @Test fun scrollingInEitherDirectionRepaintsTranslucentRows() {
        val scroll = ScrollState(0)
        val list = LazyListState()
        val scene = ImageComposeScene(900, 390, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Row(Modifier.fillMaxSize().background(Brush.linearGradient(
                    listOf(Color(0xFF140F13), Color(0xFF933733))))) {
                    LazyColumn(Modifier.width(300.dp).fillMaxHeight(), state = list) {
                        items(30) { index ->
                            Text("Song $index", Modifier.fillMaxWidth().height(52.dp)
                                .background(Color.Black.copy(alpha = .21f)).padding(12.dp), color = Color.White)
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll)) {
                        SettingsGroup("Interface", Icons.Outlined.Tune) {
                            SettingSlider("Interface zoom", 1f, .75f..1.5f, { "100%" }) {}
                            repeat(20) { index -> SettingToggle("Setting $index", checked = index % 2 == 0) {} }
                        }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun capture(offset: Int): ByteArray {
                runBlocking {
                    scroll.scrollTo(offset)
                    list.scrollToItem(offset / 52, offset % 52)
                }
                return scene.render(frame++ * 16_666_667L).use { image ->
                    image.encodeToData(EncodedImageFormat.PNG)!!.use { it.bytes }
                }
            }
            repeat(3) { scene.render(frame++ * 16_666_667L).close() }
            val start = capture(0)
            val middle = capture(91)
            assertFalse(start.contentEquals(middle))
            for (offset in listOf(96, 118, 317, 250, 111, 94)) capture(offset)
            assertContentEquals(middle, capture(91))
            assertContentEquals(start, capture(0))
        } finally {
            scene.close()
        }
    }
}

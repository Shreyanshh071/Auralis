package com.auralis.music.windows

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.dp
import com.auralis.music.windows.browse.FloatingBrowseNavigation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

class FloatingBrowseNavigationTest {
    @Test fun titlePillSamplesTheScrollingPageAndJumpsBackToTheHero() {
        val list = LazyListState()
        val scenes = ImageComposeScene(600, 400, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                FloatingBrowseNavigation({}, title = "Auralis album", listState = list, heroIndex = 1,
                    artwork = { Box(Modifier.fillMaxSize().background(Color.Yellow)) }) {
                    LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                        item { Box(Modifier.fillMaxWidth().height(40.dp).background(Color.Red)) }
                        item { Box(Modifier.fillMaxWidth().height(250.dp).background(Color.Red)) }
                        items(20) { Box(Modifier.fillMaxWidth().height(64.dp).background(Color.Blue)) }
                    }
                }
            }
        }
        try {
            var time = 0L
            fun advance(frames: Int) = repeat(frames) { scenes.render(time).close(); time += 16_666_667L }
            fun picture(): java.awt.image.BufferedImage = scenes.render(time).use { image ->
                image.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
            }
            advance(6)
            val before = picture()
            val glassOverRed = Color(before.getRGB(25, 37))
            assertTrue(glassOverRed.red > glassOverRed.blue + .3f, "Back refracts the red hero underneath")
            assertEquals(Color.Red, Color(before.getRGB(100, 37)), "The title is hidden at the top")

            runBlocking { list.scrollToItem(3) }
            advance(18)
            val after = picture()
            File("build/screens/floating-browse-pill.png").apply { parentFile.mkdirs() }
                .let { ImageIO.write(after, "png", it) }
            val glassOverBlue = Color(after.getRGB(25, 37))
            assertTrue(glassOverBlue.blue > glassOverBlue.red + .3f, "Back follows the scrolling backdrop")
            assertEquals(Color.Yellow, Color(after.getRGB(100, 37)), "The title pill shows the page artwork")
            scenes.sendPointerEvent(PointerEventType.Press, Offset(115f, 37f))
            scenes.sendPointerEvent(PointerEventType.Release, Offset(115f, 37f))
            advance(45)
            assertEquals(0, list.firstVisibleItemIndex)
            assertEquals(0, list.firstVisibleItemScrollOffset)
            assertEquals(Color.Red, Color(picture().getRGB(100, 37)), "The pill leaves again at the top")
        } finally { scenes.close() }
    }

    @Test fun darkGlassBlursSharpBackdropDetailsInsteadOfStayingTransparent() {
        val list = LazyListState()
        val scenes = ImageComposeScene(600, 400, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) {
                Box(
                    Modifier.fillMaxSize().background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(Color(0xFF0E1B38), Color(0xFF1D102B), Color(0xFF52183C))
                        )
                    )
                ) {
                    FloatingBrowseNavigation({}, title = "gili gili", listState = list, heroIndex = 0,
                        artwork = { Box(Modifier.fillMaxSize().background(Color(0xFFE0A84B))) }) {
                        LazyColumn(state = list, modifier = Modifier.fillMaxSize().background(Color(0xFF101010).copy(alpha = 0.16f))) {
                            item { Box(Modifier.fillMaxWidth().height(260.dp).background(Color(0xFF28182E))) }
                            items(20) { row ->
                                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 24.dp),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Box(Modifier.size(36.dp).background(Color(0xFF39D98A)))
                                    Spacer(Modifier.width(12.dp))
                                    Text("Blue Hair $row", color = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }
        try {
            var time = 0L
            fun advance(frames: Int) = repeat(frames) { scenes.render(time).close(); time += 16_666_667L }
            advance(4)
            runBlocking { list.scrollToItem(2) }
            advance(18)
            val shot = scenes.render(time).use { image ->
                image.encodeToData()!!.use {
                    File("build/screens/floating-browse-dark-pill.png").apply { parentFile.mkdirs(); writeBytes(it.bytes) }
                    ImageIO.read(it.bytes.inputStream())
                }
            }
            // Sample across the glass body right of the artwork (where text/rows pass behind the pill).
            val samples = (130..185 step 2).map { x -> Color(shot.getRGB(x, 22)) }
            val maxChannelJump = samples.zipWithNext { a, b ->
                maxOf(kotlin.math.abs(a.red - b.red), kotlin.math.abs(a.green - b.green), kotlin.math.abs(a.blue - b.blue))
            }.max()
            assertTrue(maxChannelJump < 0.08f, "Glass must blur underlying text smoothly, maxJump=$maxChannelJump")
        } finally { scenes.close() }
    }

    @Test fun d3dLayerCheck() {
        val list = LazyListState()
        val latch = java.util.concurrent.CountDownLatch(1)
        var result = ""
        javax.swing.SwingUtilities.invokeLater {
            val window = androidx.compose.ui.awt.ComposeWindow()
            window.setSize(700, 500)
            window.setContent {
                MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) {
                    val popupGlass = com.auralis.music.windows.rememberPopupGlassSource()
                    Box(Modifier.fillMaxSize().background(Color(0xFF0E1B38)).then(
                        with(com.auralis.music.windows.LocalPopupGlassSource) { Modifier }
                    )) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            com.auralis.music.windows.LocalPopupGlassSource provides popupGlass
                        ) {
                            Box(Modifier.fillMaxSize().background(Color(0xFF101010).copy(alpha = 0.24f))) {
                                com.auralis.music.windows.PageHost(
                                    target = "playlist",
                                    motion = { _, _ -> com.auralis.music.windows.PageMotion.Switch },
                                    reduced = true,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    FloatingBrowseNavigation({}, title = "gili gili", listState = list, heroIndex = 0,
                                        artwork = { Box(Modifier.fillMaxSize().background(Color(0xFFE0A84B))) }) {
                                        LazyColumn(state = list, modifier = Modifier.fillMaxSize().background(Color(0xFF101010).copy(alpha = 0.16f))) {
                                            item { Box(Modifier.fillMaxWidth().height(260.dp).background(Color(0xFF28182E))) }
                                            items(20) { row ->
                                                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 24.dp),
                                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                    Box(Modifier.size(36.dp).background(Color(0xFF39D98A)))
                                                    Spacer(Modifier.width(12.dp))
                                                    Text("Every Breath $row", color = Color.White)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    kotlinx.coroutines.delay(500)
                    list.scrollToItem(3)
                    kotlinx.coroutines.delay(1000)
                    repeat(10) { androidx.compose.runtime.withFrameNanos {} }
                    fun findSkia(c: java.awt.Component): org.jetbrains.skiko.SkiaLayer? =
                        c as? org.jetbrains.skiko.SkiaLayer ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull(::findSkia)
                    val skia = findSkia(window)
                    val shot = skia?.screenshot()
                    if (shot != null) {
                        val bytes = org.jetbrains.skia.Image.makeFromBitmap(shot).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes
                        File("build/screens/d3d-skia-shot.png").apply { parentFile.mkdirs(); writeBytes(bytes) }
                    }
                    result = "api=${window.renderApi} shot=${shot?.width}x${shot?.height}"
                    window.dispose()
                    latch.countDown()
                }
            }
            window.isVisible = true
        }
        assertTrue(latch.await(15, java.util.concurrent.TimeUnit.SECONDS))
        println("D3D CHECK: $result")
    }

    @Test fun backRemainsClickableAtTheSamePositionAfterScrolling() {
        val scroll = ScrollState(0)
        var back = 0
        var rowClicks = 0
        val scene = ImageComposeScene(600, 400, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                FloatingBrowseNavigation({ back++ }) {
                    Column(Modifier.fillMaxSize().background(Color(0xFF35303F)).verticalScroll(scroll)) {
                        repeat(30) { row ->
                            Box(Modifier.fillMaxWidth().height(80.dp).clickable { rowClicks++ }.padding(24.dp)) {
                                Text("Album / artist content $row", color = Color.White)
                            }
                        }
                    }
                }
            }
        }
        try {
            scene.render(0L).close()
            runBlocking { scroll.scrollTo(1200) }
            repeat(3) { scene.render((it + 1) * 16_666_667L).close() }
            assertEquals(1200, scroll.value)
            val output = File("build/screens/floating-browse-back.png").apply { parentFile.mkdirs() }
            scene.render(66_666_668L).use { image -> image.encodeToData()!!.use { output.writeBytes(it.bytes) } }
            scene.sendPointerEvent(PointerEventType.Press, Offset(32f, 28f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(32f, 28f))
            assertEquals(1, back, "Back must remain in the viewport after the hero scrolls away")
            assertEquals(0, rowClicks, "The floating button must consume clicks above the song rows")
        } finally { scene.close() }
    }
}

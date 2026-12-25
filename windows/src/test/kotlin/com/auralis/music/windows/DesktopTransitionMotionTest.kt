package com.auralis.music.windows

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.auralis.music.domain.model.Playlist
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTransitionMotionTest {
    @Test
    fun cardExpansionKeepsPaceAtTwentyFiveFramesPerSecondInBothDirections() {
        var detail by mutableStateOf(false)
        val expansion = CardExpansion()
        var moving = false
        val scene = ImageComposeScene(480, 260, coroutineContext = Dispatchers.Unconfined) {
            PageHost(detail, { _, to -> if (to) PageMotion.Forward else PageMotion.Back },
                false, Modifier.fillMaxSize(), keepAlive = { true }, cardExpansion = expansion,
                onTransitioning = { moving = it }) {
                Box(Modifier.fillMaxSize())
            }
        }
        try {
            var time = 0L
            fun frame() {
                time += 40_000_000L
                scene.render(time).close()
            }
            frame()
            expansion.open(Rect(30f, 100f, 150f, 160f))
            for (target in listOf(true, false)) {
                detail = target
                repeat(3) { frame() }
                assertTrue(moving)
                repeat(8) { frame() }
                assertFalse(moving, "A 300 ms transition should finish within 11 frames including setup")
            }
        } finally { scene.close() }
    }

    @Test
    fun overlappingMenusReleaseOnlyTheirOwnPauseOnCancellation() = runBlocking {
        val gate = TransientVisualsGate()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.duringOverlayMotion { awaitCancellation() }
        }
        assertTrue(gate.paused.value)
        gate.duringOverlayMotion {
            first.cancelAndJoin()
            assertTrue(gate.paused.value)
            gate.setSidebarMoving(true)
        }
        assertTrue(gate.paused.value)
        gate.setSidebarMoving(false)
        assertFalse(gate.paused.value)
    }

    @Test
    fun shelfCoverTravelsBetweenCardAndHeaderAndReleasesBothEnds() {
        var inPlaylist by mutableStateOf(false)
        val expansion = CardExpansion()
        val playlist = Playlist("shelf-id", "Shelf")
        val scene = ImageComposeScene(480, 260, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                PageHost(inPlaylist, { _, _ -> PageMotion.Switch }, false,
                    Modifier.fillMaxSize(), keepAlive = { true }, cardExpansion = expansion) { detail ->
                    if (detail) {
                        Box(Modifier.offset(20.dp, 20.dp).size(120.dp).then(expansion.heroModifier(playlist.id)))
                    } else Box(Modifier.fillMaxSize())
                }
            }
        }
        try {
            var frame = 0L
            fun sample(): Int {
                return scene.render(frame++ * 16_666_667L).use { image ->
                    val line = IntArray(480)
                    image.toComposeImageBitmap().readPixels(line, startY = 80, width = 480, height = 1)
                    val first = line.indexOfFirst { it ushr 24 > 150 }
                    val last = line.indexOfLast { it ushr 24 > 150 }
                    (first + last) / 2
                }
            }
            sample()
            expansion.open(Rect(320f, 40f, 400f, 141f), playlist)
            inPlaylist = true
            val forward = List(28) { sample() }.filter { it >= 0 }
            assertTrue(forward.size >= 14 && forward.first() > 335 && forward.last() < 105, "$forward")
            assertTrue(forward.zipWithNext().all { (a, b) -> a >= b }, "$forward")
            assertEquals(null, expansion.movingCover)
            inPlaylist = false
            val back = List(28) { sample() }.filter { it >= 0 }
            assertTrue(back.size >= 14 && back.first() < 105 && back.last() > 335, "$back")
            assertTrue(back.zipWithNext().all { (a, b) -> a <= b }, "$back")
            assertEquals(null, expansion.movingCover)
        } finally { scene.close() }
    }

    @Test
    fun stalledFrameAndRapidThirdDestinationKeepVisibleContent() {
        var page by mutableStateOf(Color.Red)
        val scene = ImageComposeScene(200, 180, coroutineContext = Dispatchers.Unconfined) {
            PageHost(page, { _, _ -> PageMotion.Switch }, reduced = false, modifier = Modifier.fillMaxSize()) { color ->
                Canvas(Modifier.fillMaxSize()) { drawRect(color) }
            }
        }
        try {
            var time = 0L
            fun frame(ms: Long = 17): Int {
                time += ms * 1_000_000L
                return scene.render(time).use { image ->
                    val pixel = IntArray(1)
                    image.toComposeImageBitmap().readPixels(pixel, startX = 100, startY = 90, width = 1, height = 1)
                    pixel[0]
                }
            }
            frame()
            page = Color.Blue
            repeat(4) { frame() }
            val stalled = frame(205)
            assertTrue((stalled shr 16 and 255) > 30, "A long frame must not skip the outgoing page")
            repeat(8) { frame() }
            page = Color.Green
            repeat(3) {
                val blue = frame() and 255
                assertTrue(blue > 100, "Keep the first visit mounted during handoff (frame $it, blue $blue)")
            }
            repeat(20) { frame() }
            assertTrue((frame() shr 8 and 255) > 240)
        } finally {
            scene.close()
        }
    }

    @Test
    fun allRoutesFadeOnlyOneStationaryPageAtATime() {
        for (motion in PageMotion.entries) {
            var page by mutableStateOf(false)
            val scene = ImageComposeScene(301, 180, coroutineContext = Dispatchers.Unconfined) {
                PageHost(page, { _, _ -> motion }, false, Modifier.fillMaxSize(), keepAlive = { true }) { second ->
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(if (second) Color.Blue else Color.Red, alpha = .6f)
                        drawRect(Color.Yellow, Offset(63f, 0f), Size(12f, size.height))
                    }
                }
            }
            try {
                var time = 0L
                fun row(): IntArray = scene.render(time).use { image ->
                    time += 16_666_667L
                    IntArray(301).also { pixels ->
                        image.toComposeImageBitmap().readPixels(pixels, startY = 90, width = 301, height = 1)
                    }
                }
                val red = row().first()
                page = true
                val frames = List(27) { row() }
                assertEquals(red, frames.first().first())
                assertTrue((frames.last().first() and 255) > 240)
                val opacity = frames.map { pixels ->
                    val sample = pixels.first()
                    assertTrue((sample and 255) == 0 || (sample shr 16 and 255) == 0, "$motion mixed page colors")
                    assertTrue(pixels.indices.all { x -> x in 63..74 || pixels[x] == sample }, "$motion displaced content")
                    sample ushr 24
                }
                val minimum = opacity.indexOf(opacity.min())
                assertTrue(opacity[minimum] < 10)
                assertTrue(opacity.take(minimum + 1).zipWithNext().all { (a, b) -> a >= b })
                assertTrue(opacity.drop(minimum).zipWithNext().all { (a, b) -> a <= b })
                assertTrue(opacity.distinct().size >= 10, "$motion must draw intermediate opacity levels")
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun animatedModalSlotWaitsForExitAnimationAndReleasesGlassImmediatelyOnDismiss() {
        var visible by mutableStateOf(true)
        var dialogMounted = false
        lateinit var source: PopupGlassSource
        val scene = ImageComposeScene(700, 500, coroutineContext = Dispatchers.Unconfined) {
            source = rememberPopupGlassSource()
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalPopupGlassSource provides source) {
                    Canvas(Modifier.fillMaxSize().recordPopupGlass(source)) {
                        drawRect(Color(0xFF1E293B))
                    }
                    AnimatedModalSlot(visible = visible) { targetVisible, onExitComplete ->
                        DisposableEffect(Unit) {
                            dialogMounted = true
                            onDispose { dialogMounted = false }
                        }
                        GlassDialog(
                            onDismiss = { visible = false },
                            visible = targetVisible,
                            onExitComplete = onExitComplete
                        ) {
                            Surface(Modifier.size(260.dp, 160.dp), color = Color.White) {}
                        }
                    }
                }
            }
        }
        try {
            var time = 0L
            fun centerAlpha(t: Long): Int = scene.render(t).use { image ->
                val p = IntArray(1)
                image.toComposeImageBitmap().readPixels(p, startX = 350, startY = 250, width = 1, height = 1)
                p[0] ushr 24
            }

            // Settle entrance animation.
            repeat(16) {
                time += 16_666_667L
                centerAlpha(time)
            }
            assertTrue(dialogMounted)
            assertEquals(1, source.users.intValue)

            // Dismissing drops glass capture immediately while keeping the dialog mounted to fade out.
            visible = false
            repeat(2) {
                time += 16_666_667L
                centerAlpha(time)
            }
            assertEquals(0, source.users.intValue, "Glass capture must release immediately when closing begins")
            assertTrue(dialogMounted, "Dialog remains mounted during its exit animation")

            repeat(14) {
                time += 16_666_667L
                centerAlpha(time)
            }
            assertFalse(dialogMounted, "Dialog unmounts cleanly after exit animation finishes")
        } finally {
            scene.close()
        }
    }

    @Test
    fun transientVisualsGatePausesClocksWithoutRecomposingPages() {
        var page by mutableStateOf("home")
        val gate = TransientVisualsGate()
        val counts = CountsForTest()
        val scheme = darkColorScheme()
        val renderPage = @androidx.compose.runtime.Composable { current: String ->
            val pausedState = com.auralis.music.ui.player.LocalTransientVisualsPaused.current
            if (current == "home") counts.home++ else counts.library++
            Box(Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize()) {
                    val a = if (pausedState.value) 0.5f else 1f
                    drawRect(if (current == "home") Color.Red else Color.Blue, alpha = a)
                }
            }
        }
        val scene = ImageComposeScene(400, 260, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(
                    com.auralis.music.ui.player.LocalTransientVisualsPaused provides gate.paused
                ) {
                    PageHost(
                        target = page,
                        motion = { _, _ -> PageMotion.Switch },
                        reduced = false,
                        modifier = Modifier.fillMaxSize(),
                        keepAlive = { true },
                        onTransitioning = gate::setPageTransitioning,
                        content = remember { renderPage }
                    )
                }
            }
        }
        try {
            var time = 0L
            scene.render(time).close()
            assertEquals(1, counts.home)
            assertEquals(0, counts.library)

            // Switch to library (cold first visit).
            page = "library"
            repeat(24) {
                time += 16_666_667L
                scene.render(time).close()
            }
            assertEquals(1, counts.home, "Home stays kept alive without full-tree recomposition during transition")
            assertEquals(1, counts.library, "Library composes once and does not recompose on pause/unpause")

            // Switch back to home (now warm) and also toggle busy gate; still zero extra recompositions.
            gate.setBusy(true)
            page = "home"
            repeat(20) {
                time += 16_666_667L
                scene.render(time).close()
            }
            gate.setBusy(false)
            time += 16_666_667L
            scene.render(time).close()
            assertEquals(1, counts.home, "Warm return + gate toggle causes zero extra Home recompositions")
            assertEquals(1, counts.library, "Warm return + gate toggle causes zero extra Library recompositions")
        } finally {
            scene.close()
        }
    }
}

@Stable
private class CountsForTest(var home: Int = 0, var library: Int = 0)

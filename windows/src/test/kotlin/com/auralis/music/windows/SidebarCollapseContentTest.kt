package com.auralis.music.windows

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import java.io.File
import kotlin.test.*

class SidebarCollapseContentTest {
    @Test fun lateQueueRestoreOpensAtFullWidthWhileNewPlaybackAnimates() {
        for (initialSession in listOf(0L, 1L)) {
            var session by mutableStateOf(initialSession)
            var visible by mutableStateOf(false)
            lateinit var width: SidebarWidth
            val scene = ImageComposeScene(500, 200, coroutineContext = Dispatchers.Unconfined) {
                width = nowPlayingSidebarWidth(if (visible) 340.dp else 0.dp, 500, false, if (visible) session else 0L)
                Box(Modifier.panelWidth(width).fillMaxHeight())
            }
            try {
                scene.render(0L).close()
                visible = true
                scene.render(16_666_667L).close()
                assertEquals(if (session == 0L) 340.dp else 0.dp, width.value)
                if (session == 0L) {
                    width.startDrag(280.dp)
                    width.dragBy((-20).dp, 280.dp, 400.dp)
                    session = 1L
                    scene.render(33_333_334L).close()
                    assertTrue(width.dragging)
                    assertEquals(320.dp, width.value)
                }
            } finally {
                scene.close()
            }
        }
    }

    @Test fun dragCanReachTheRailAndReopenIt() {
        for ((compact, minimum, expanded) in listOf(Triple(64, 180, 232), Triple(40, 280, 340))) {
            val width = SidebarWidth(expanded.dp)
            width.startDrag(compact.dp)
            width.dragBy((-75).dp, compact.dp, expanded.dp)
            assertEquals((expanded - 75).dp, width.value)
            width.dragBy((-1000).dp, compact.dp, expanded.dp)
            assertEquals(compact.dp, width.value)
            assertEquals(compact.dp, width.finishDrag(minimum.dp, compact.dp))
            width.startDrag(compact.dp)
            width.dragBy((minimum - compact + 12).dp, compact.dp, expanded.dp)
            assertEquals((minimum + 12).dp, width.finishDrag(minimum.dp, compact.dp))
        }
    }

    @Test fun dividerKeepsTheMouseDragAsItMovesAcrossThePage() {
        val width = SidebarWidth(232.dp)
        val scene = ImageComposeScene(500, 200, coroutineContext = Dispatchers.Unconfined) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.panelWidth(width).fillMaxHeight())
                SidebarResizeHandle(
                    onDrag = { width.dragBy(it.dp, 64.dp, 320.dp) },
                    onDragging = { if (it) width.startDrag(64.dp) else width.finishDrag(180.dp, 64.dp) }
                )
            }
        }
        try {
            scene.render(0L).close()
            scene.sendPointerEvent(PointerEventType.Press, Offset(236f, 100f), type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Move, Offset(150f, 100f), type = PointerType.Mouse)
            scene.render(16_666_667L).close()
            scene.sendPointerEvent(PointerEventType.Move, Offset(48f, 100f), type = PointerType.Mouse)
            assertEquals(64.dp, width.value)
            scene.sendPointerEvent(PointerEventType.Release, Offset(48f, 100f), type = PointerType.Mouse)
            assertFalse(width.dragging)
        } finally { scene.close() }
    }

    @Test fun contentKeepsItsOwnWidthThroughoutCollapseExpansionAndReversal() {
        for ((expanded, compact) in listOf(232 to 64, 340 to 40)) {
            var collapsed by mutableStateOf(true)
            var viewportWidth = 0
            val widths = mutableMapOf<Boolean, Int>()
            val pageWidths = mutableSetOf<Int>()
            val textHeights = mutableListOf<Int>()
            val scene = ImageComposeScene(500, 400, coroutineContext = Dispatchers.Unconfined) {
                MaterialTheme {
                    val width = animatedSidebarWidth((if (collapsed) compact else expanded).dp, 500, false)
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.panelWidth(width).fillMaxHeight().onGloballyPositioned { viewportWidth = it.size.width }) {
                            SidebarCollapseContent(collapsed, expanded.dp, width, compact.dp, anchorRight = compact == 40) { compactMode ->
                                Column(Modifier.fillMaxSize().background(Color(0xFF35303F))
                                    .onGloballyPositioned { widths[compactMode] = it.size.width }) {
                                    if (!compactMode) Text("Auralis navigation", onTextLayout = { textHeights += it.lineCount })
                                    repeat(5) { Text(if (compactMode) "•" else "Shortcut $it") }
                                }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight().pageViewport(width, null)) {
                            Box(Modifier.fillMaxSize().onGloballyPositioned { pageWidths += it.size.width })
                        }
                    }
                }
            }
            try {
                var frame = 0L
                fun render() {
                    scene.render(frame++ * 16_666_667L).close()
                    widths[false]?.let { assertEquals(expanded, it, "Expanded content must never be squeezed into the animating viewport") }
                    widths[true]?.let { assertEquals(compact, it, "Compact covers must never stretch across the expanded panel") }
                    assertTrue(textHeights.all { it == 1 }, "Expanded labels must not wrap vertically")
                }
                repeat(4) { render() }
                assertEquals(compact, viewportWidth)
                collapsed = false
                repeat(6) { render() }
                assertTrue(viewportWidth in compact + 1 until expanded)
                val output = File("build/screens/sidebar-collapse-$compact.png").apply { parentFile.mkdirs() }
                scene.render(frame++ * 16_666_667L).use { image -> image.encodeToData()!!.use { output.writeBytes(it.bytes) } }
                val beforeReverse = viewportWidth
                collapsed = true
                render()
                assertTrue(kotlin.math.abs(viewportWidth - beforeReverse) < 60, "Reversal must continue from the current width")
                repeat(25) { render() }
                assertEquals(compact, viewportWidth)
                collapsed = false
                val opening = buildList { repeat(25) { render(); add(viewportWidth) } }
                assertEquals(expanded, viewportWidth)
                assertTrue(opening.zipWithNext().all { (a, b) -> b >= a })
                collapsed = true
                val closing = buildList { repeat(25) { render(); add(viewportWidth) } }
                assertEquals(compact, viewportWidth)
                assertTrue(closing.zipWithNext().all { (a, b) -> b <= a })
                assertEquals(setOf(false, true), widths.keys)
                assertEquals(setOf(500 - compact, 500 - expanded), pageWidths,
                    "The song list should only reflow at the two endpoints")
            } finally { scene.close() }
        }
    }
}

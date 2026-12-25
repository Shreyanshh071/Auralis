package com.auralis.music.windows.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.auralis.music.domain.model.LosslessSourceKind
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals

class LosslessPageTest {
    @Test fun tutorialCanBeOpenedAndClosed() {
        val expanded = mutableStateOf(false)
        val scene = ImageComposeScene(420, 500, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LosslessTutorial(expanded.value, { expanded.value = !expanded.value }, {}, {})
            }
        }
        try {
            repeat(3) { scene.render().close() }
            for (expected in listOf(true, false)) {
                for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(event, Offset(100f, 25f), type = PointerType.Mouse)
                }
                repeat(3) { scene.render().close() }
                assertEquals(expected, expanded.value)
            }
        } finally {
            scene.close()
        }
    }

    @Test fun sourceSelectionTravelsAcrossIntermediateFrames() {
        val selected = mutableStateOf(LosslessSourceKind.MUZO_DIRECT)
        val scene = ImageComposeScene(488, 48, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme(colorScheme = darkColorScheme()) {
                SourceTabs(selected.value, true) { selected.value = it }
            }
        }
        try {
            fun indicatorLeft(ms: Long): Int = scene.render(ms * 1_000_000L).use { image ->
                val row = IntArray(488)
                image.toComposeImageBitmap().readPixels(row, startY = 10, width = 488, height = 1)
                row.indexOfFirst { (it and 255) > 80 }
            }
            repeat(4) { indicatorLeft(it * 16L) }
            val start = indicatorLeft(100)
            selected.value = LosslessSourceKind.OPENSUBSONIC
            val frames = (0..25).map { indicatorLeft(120L + it * 16) }
            assertTrue(start in 0..16 && frames.last() in 320..340, frames.toString())
            assertTrue(frames.distinct().count { it in 20..315 } >= 5, frames.toString())
        } finally {
            scene.close()
        }
    }

    @Test fun backButtonWorksAtCompactAndStandardWidths() {
        for (width in listOf(400, 840)) {
            var exits = 0
            val scene = ImageComposeScene(width, 720, coroutineContext = Dispatchers.Unconfined) {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    DesktopLosslessSourcesPage { exits++ }
                }
            }
            try {
                repeat(3) { scene.render().close() }
                for (event in listOf(PointerEventType.Press, PointerEventType.Release)) {
                    scene.sendPointerEvent(event, Offset(42f, 30f), type = PointerType.Mouse)
                }
                scene.render().close()
                assertEquals(1, exits)
            } finally {
                scene.close()
            }
        }
    }
}

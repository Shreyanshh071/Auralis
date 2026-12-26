package com.auralis.music.windows.home

import com.auralis.music.windows.player.WheelMotion
import kotlin.test.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers

class ShelfMotionTest {
    @Test fun pagesFitAndStopAtTheLastColumn() {
        assertEquals(1146, shelfTarget(0f, 382, 12, 1134, 10, 1))
        assertEquals(764, shelfTarget(0f, 382, 12, 1134, 5, 1))
        assertEquals(0, shelfTarget(764f, 382, 12, 1134, 5, -1))
        assertEquals(0, shelfTarget(0f, 382, 12, 1134, 2, 1))
    }

    @Test fun motionIsIndependentOfFrameRateAndDoesNotOvershoot() {
        fun remaining(hz: Int): Float {
            val motion = WheelMotion(pending = 1000f)
            repeat(hz / 4) {
                val step = motion.nextStep(1f / hz, 20f)
                assertTrue(step in 0f..motion.pending)
                motion.pending -= step
            }
            return motion.pending
        }
        assertEquals(remaining(60), remaining(144), .01f)
        assertTrue(remaining(120) < 45f)
    }

    @Test fun releaseNeverReversesOrRestartsAfterHoldingStill() {
        assertEquals(0f, releaseSpeed(-3200f, 12f, 2, 1500f))
        assertEquals(0f, releaseSpeed(250f, 12f, 150, 1500f))
        assertEquals(-1500f, releaseSpeed(-3200f, -12f, 10, 1500f))
    }

    @Test fun sidewaysWheelGlidesAndRepeatedArrowsAdvanceTwoPages() {
        lateinit var list: LazyListState
        lateinit var page: (Int) -> Unit
        val scene = ImageComposeScene(400, 100, coroutineContext = Dispatchers.Unconfined) {
            list = rememberLazyListState()
            page = rememberShelfPage(list)
            LazyRow(state = list, modifier = Modifier.fillMaxSize().mouseDragScroll(list)) {
                items(20) { Box(Modifier.size(100.dp).shelfEdge(list, it)) }
            }
        }
        try {
            var frame = 0L
            fun render(): Int {
                scene.render(frame++ * 16_666_667L).close()
                return list.firstVisibleItemIndex * 100 + list.firstVisibleItemScrollOffset
            }
            repeat(3) { render() }
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(200f, 50f), scrollDelta = Offset(2f, 0f), type = PointerType.Mouse)
            val travel = List(30) { render() }
            assertTrue(travel.distinct().size > 4)
            assertTrue(travel.zipWithNext().all { (a,b) -> b >= a })
            assertEquals(96, travel.last())
            page(1)
            repeat(4) { render() }
            page(1)
            val glide = List(45) { render() }
            assertTrue(glide.zipWithNext().all { (a,b) -> b >= a })
            assertEquals(900, glide.last())
        } finally { scene.close() }
    }
}

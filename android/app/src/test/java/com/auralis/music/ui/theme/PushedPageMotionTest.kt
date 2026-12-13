package com.auralis.music.ui.theme

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Settings / section / Profile sub-page push timing, driven through the real
 * animateFloatAsState on Compose's frame clock (no device needed).
 */
class PushedPageMotionTest {

    @Test
    fun tileWindowExpandsFromEitherColumnAndWideCards() {
        val page = Size(720f, 1600f)
        val full = Rect(0f, 0f, 720f, 1600f)
        for (source in listOf(Rect(26f, 450f, 350f, 670f), Rect(370f, 450f, 694f, 670f),
            Rect(26f, 270f, 694f, 420f))) {
            assertEquals(source, tileBounds(source, page, 0f))
            val mid = tileBounds(source, page, .5f)
            assertEquals(source.left / 2f, mid.left)
            assertEquals(source.top / 2f, mid.top)
            assertEquals((source.width + page.width) / 2f, mid.width)
            assertEquals((source.height + page.height) / 2f, mid.height)
            assertEquals(full, tileBounds(source, page, 1f))
        }
    }

    @Test
    fun gridIsFullyVisibleThroughoutTheCardHandoff() {
        for (step in 0 until 100) {
            val p = step / 100f
            assertEquals(1f, tileGridAlpha(p))
            if (p >= TileHandoff) assertEquals(1f, tilePageAlpha(p))
        }
        assertEquals(0f, tilePageAlpha(0f))
        assertEquals(0f, tileGridAlpha(1f))
    }

    private class Harness(scope: TestScope, reducedMotion: Boolean) {
        val frameClock = BroadcastFrameClock()
        val recomposer = Recomposer(scope.coroutineContext + frameClock)
        val runner = scope.launch(frameClock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }, recomposer)
        val pushed = mutableStateOf(false)
        var progress: State<Float>? = null
        var nanos = 0L
        private val testScope = scope

        init {
            composition.setContent {
                CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
                    progress = rememberPushProgress(pushed.value)
                }
            }
        }

        fun frame(ms: Long = 16) {
            nanos += ms * 1_000_000L
            repeat(3) {
                Snapshot.sendApplyNotifications()
                testScope.runCurrent()
                frameClock.sendFrame(nanos)
                testScope.runCurrent()
            }
        }

        fun value() = progress!!.value

        suspend fun close() {
            composition.dispose()
            recomposer.cancel()
            runner.join()
        }
    }

    @Test
    fun pushSettlesSmoothlyAndPopReversesFromTheVisiblePosition() = runTest {
        val h = Harness(this, reducedMotion = false)
        try {
            h.frame()
            assertEquals(0f, h.value())

            val owner = h.progress as PushProgress
            val tile = Rect(20f, 40f, 300f, 220f)
            owner.tile = tile
            h.pushed.value = true
            h.frame()
            var previous = h.value()
            repeat(5) {
                h.frame()
                assertTrue("push progress must rise monotonically", h.value() >= previous)
                previous = h.value()
            }
            // Mid-flight: visibly moving, not a one-frame swap.
            assertTrue(h.value() in 0.2f..0.99f)

            // Back pressed mid-push: continues from where it is, no jump.
            val before = h.value()
            h.pushed.value = false
            h.frame(0)
            assertEquals(before, h.value(), 0.02f)
            assertEquals(tile, owner.tile)
            repeat(30) { h.frame() }
            // The page has faded, but the original card is still travelling home.
            assertTrue(h.value() > 0f)
            assertTrue(tilePageAlpha(h.value()) < .01f)
            assertEquals(tile, owner.tile)
            repeat(8) { h.frame() }
            assertEquals(0f, h.value())

            assertEquals(null, owner.tile)

            // The page is almost in place after 240 ms. Allow the spring tail to settle.
            h.pushed.value = true
            repeat(16) { h.frame() }
            assertTrue(h.value() in .93f..1f)
            repeat(14) { h.frame() }
            assertEquals(1f, h.value())
        } finally {
            h.close()
        }
    }

    @Test
    fun reducedMotionSwapsImmediately() = runTest {
        val h = Harness(this, reducedMotion = true)
        try {
            h.frame()
            h.pushed.value = true
            h.frame()
            h.frame()
            assertEquals(1f, h.value())
            h.pushed.value = false
            h.frame()
            h.frame()
            assertEquals(0f, h.value())
        } finally {
            h.close()
        }
    }
}

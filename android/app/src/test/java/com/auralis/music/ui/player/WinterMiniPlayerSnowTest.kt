package com.auralis.music.ui.player

import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WinterMiniPlayerSnowTest {

    @Test
    fun `snow flakes stay bounded and stratified across horizontal span`() {
        for (appWide in listOf(false, true)) {
            val count = if (appWide) 96 else 18
            val flakes = createMiniSnowFlakes(count, appWide = appWide)
            assertEquals(count, flakes.size)
            assertTrue(flakes.all { it.xFraction in 0.0f..1.0f })
            assertTrue(flakes.all { it.yPhase in 0.0f..1.0f })
            assertTrue(flakes.all { it.radiusDp in 0.7f..2.3f })
            assertTrue(flakes.all { it.speedDpPerSec > 0f && it.baseAlpha in 0.1f..0.85f })
            // Stratified sampling guarantees both halves have particles.
            assertTrue(flakes.count { it.xFraction < 0.5f } >= count / 3)
            assertTrue(flakes.count { it.xFraction >= 0.5f } >= count / 3)
        }
    }

    @Test
    fun `snow cap builds valid geometry across all mini player designs and tucked widths`() {
        val density = 3f
        // New/Material3 full width, Expanded, Classic, and tucked collapsed width.
        val cases = listOf(
            Triple(370f * density, 58f * density, 32f * density),
            Triple(300f * density, 56f * density, 32f * density),
            Triple(370f * density, 122f * density, 24f * density),
            Triple(374f * density, 62f * density, 12f * density),
            Triple(180f * density, 56f * density, 32f * density),
        )
        for ((w, h, r) in cases) {
            val cap = buildMiniSnowCap(Size(w, h), r, density)
            assertNotNull("Expected valid snow cap for ${w}x${h} r=$r", cap)
            assertTrue("Snow cap must rise above top edge (minY=${cap!!.minY})", cap.minY < 0f)
            assertTrue("Snow cap base must seat onto border (maxY=${cap.maxY})", cap.maxY >= 0f)
        }
    }

    @Test
    fun `rounded corner geometry rejects outside shoulder points and curves smoothly`() {
        val width = 360f
        val height = 58f
        val radius = 29f
        assertEquals(0f, roundedTopEdgeY(width / 2f, width, radius), 0.001f)
        assertTrue(roundedTopEdgeY(radius * 0.6f, width, radius) > 0f)
        assertFalse(isInsideRoundedRect(2f, 2f, width, height, radius))
        assertTrue(isInsideRoundedRect(width / 2f, height / 2f, width, height, radius))
    }
}

package com.auralis.music.desktop.playback

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull

class CanvasFrameTest {
    @Test fun reusedVlcBufferDoesNotChangeAnEarlierFrame() {
        val pixels = byteArrayOf(0, 0, -1, 0, -1, 0, 0, 0)
        val frame = assertNotNull(canvasFrame(pixels, 2, 1))
        pixels.fill(0)
        val result = IntArray(2)
        frame.readPixels(result)
        assertContentEquals(intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()), result)
    }
}

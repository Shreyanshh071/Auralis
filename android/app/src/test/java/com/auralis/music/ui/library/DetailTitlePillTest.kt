package com.auralis.music.ui.library

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailTitlePillTest {
    @Test
    fun waitsUntilTheContentBoundaryApproachesTheToolbar() {
        assertFalse(detailTitlePillVisible(1, 1, 260f, 72f, 16f))
        assertFalse(detailTitlePillVisible(1, 1, 89f, 72f, 16f))
        assertTrue(detailTitlePillVisible(1, 1, 88f, 72f, 16f))
        assertTrue(detailTitlePillVisible(1, 1, 60f, 72f, 16f))
        assertFalse(detailTitlePillVisible(1, 1, 89f, 72f, 16f))
    }

    @Test
    fun handlesMissingMeasurementsAndScrollJumps() {
        assertFalse(detailTitlePillVisible(0, 1, null, 72f, 16f))
        assertFalse(detailTitlePillVisible(1, 1, 60f, Float.NaN, 16f))
        assertTrue(detailTitlePillVisible(2, 1, null, 72f, 16f))
    }
}

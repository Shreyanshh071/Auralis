package com.auralis.music.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumTitleHandoffTest {
    @Test
    fun metadataFadesAsItReachesTheBar() {
        val barBottom = 100f
        val distance = 24f
        assertEquals(1f, albumMetadataAlpha(160f, barBottom, distance), 0f)
        assertEquals(0.5f, albumMetadataAlpha(112f, barBottom, distance), 0f)
        assertEquals(0f, albumMetadataAlpha(100f, barBottom, distance), 0f)
        assertEquals(0f, albumMetadataAlpha(88f, barBottom, distance), 0f)
    }

    @Test
    fun albumMetadataRemainsVisibleUntilTheHeaderIsMeasured() {
        assertEquals(1f, albumMetadataAlpha(Float.POSITIVE_INFINITY, 100f, 24f), 0f)
        assertEquals(1f, albumMetadataAlpha(100f, Float.NEGATIVE_INFINITY, 24f), 0f)
    }
}

package com.auralis.music.ui.lyrics

import com.auralis.music.domain.model.LyricLine
import com.auralis.music.domain.model.LyricWord
import com.auralis.music.ui.lyrics.share.liveLyricClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLyricClipTest {
    private val lyrics = listOf(
        LyricLine(1_000L, "First line"),
        LyricLine(3_000L, "Second line"),
        LyricLine(5_000L, "Third line", words = listOf(LyricWord("Third line", 5_000L, 600L))),
        LyricLine(8_000L, "Next line")
    )

    @Test
    fun selectionKeepsChronologicalOrderAndAppliesPlaybackOffset() {
        val clip = checkNotNull(liveLyricClip(lyrics, listOf(2, 0), true, 200L, 10_000L))
        assertEquals(listOf(lyrics[0], lyrics[2]), clip.lines)
        assertEquals(800L, clip.startMs)
        assertEquals(5_400L, clip.endMs)
        assertEquals(5_000L, clip.lyricTimeAt(4_000L))
    }

    @Test
    fun nextUnselectedLineBoundsAnUntimedEnd() {
        val clip = checkNotNull(liveLyricClip(lyrics, listOf(1), true, 0L, 10_000L))
        assertEquals(2_000L, clip.durationMs)
        assertEquals(5_000L, clip.endMs)
    }

    @Test
    fun spicyHoldsLeadUntilNextLeadButReleasesTheBackingVocal() {
        val lines = listOf(
            LyricLine(1_000L, "Lead", endTime = 2_000L),
            LyricLine(2_500L, "Backing", endTime = 2_800L, isBackground = true),
            LyricLine(3_000L, "Next lead")
        )
        val clip = checkNotNull(liveLyricClip(lines, listOf(0, 1), true, 0L, 10_000L))
        assertEquals(listOf(3_000L, 2_801L), clip.spicyActiveEndsMs)
        assertEquals(listOf(2_000L, 2_800L), clip.lineEndsMs)
    }

    @Test
    fun unsupportedSelectionCannotExportLive() {
        assertNull(liveLyricClip(lyrics, listOf(0), false, 0L, 10_000L))
        assertNull(liveLyricClip(lyrics, listOf(0), true, 0L, 900L))
    }
}

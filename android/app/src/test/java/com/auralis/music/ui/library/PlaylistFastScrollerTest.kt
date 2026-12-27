package com.auralis.music.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistFastScrollerTest {
    @Test fun draggingUpThroughTheFirstThreeSongsKeepsEachRowBesideTheHandle() {
        val songs = listOf(.015f, .007f, 0f).map { fastScrollSong(it, 143) }
        assertEquals(listOf(2, 1, 0), songs)
        for (song in songs) {
            val offset = fastScrollOffset(song, 143, 144, 334f, 1650f)
            assertEquals(334f + song * 1650f / 142, 72f - offset, .51f)
        }
    }

    @Test fun grabbingTheHandleAgainPreservesTheSongAcrossThePlaylist() {
        for (song in 0 until 143) {
            val offset = fastScrollOffset(song, 143, 144, 334f, 1650f)
            val first = (song - 2).coerceAtLeast(0)
            val fraction = fastScrollFraction(first, -offset - (song - first) * 144, 144, 334f, 1650f, 143)
            assertEquals(song, fastScrollSong(fraction, 143))
        }
        assertEquals(142, fastScrollSong(1f, 143))
    }
}

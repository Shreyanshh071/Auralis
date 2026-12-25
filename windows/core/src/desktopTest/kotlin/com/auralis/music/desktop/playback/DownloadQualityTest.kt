package com.auralis.music.desktop.playback

import java.io.File
import kotlin.test.*

class DownloadQualityTest {
    @Test fun aLowerQualityDownloadYieldsToBetterAudio() {
        val saved = DownloadAudio(File("track.m4a"), averageKbps(2_425_000, 150))
        assertEquals(128, saved.kbps)
        assertFalse(saved.preferLocal(streamKbps("https://example.org/song_320.mp4?token=value")))
        assertFalse(saved.preferLocal(streamKbps("?itag=774")))
        assertFalse(saved.preferLocal(streamKbps("?itag=251")))
        assertTrue(saved.preferLocal(streamKbps("?itag=140")))
        assertTrue(saved.preferLocal(streamKbps("?itag=250")))
        assertTrue(saved.preferLocal(null))
    }

    @Test fun localLosslessAndEqualBitrateWin() {
        assertTrue(DownloadAudio(File("track.flac"), null).preferLocal(320))
        assertTrue(DownloadAudio(File("track.mp3"), 320).preferLocal(320))
        assertNull(averageKbps(1024000, 0))
    }
}

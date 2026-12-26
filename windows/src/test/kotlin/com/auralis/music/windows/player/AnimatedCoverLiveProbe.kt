package com.auralis.music.windows.player

import com.auralis.music.domain.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/** Live (network) check of Apple animated covers; runs only with AURALIS_LIVE_COVERS=1. */
class AnimatedCoverLiveProbe {
    @Test fun artistHeaders() = runBlocking {
        assumeTrue(System.getenv("AURALIS_LIVE_COVERS") == "1")
        val vlc = checkNotNull(com.auralis.music.desktop.playback.VlcAudioPlayer.createOrNull(testVlcDirectory()))
        try {
            for (name in listOf("Arctic Monkeys", "Daft Punk", "The Walters", "Tame Impala")) {
                val art = CanvasLookup.artistMotion(name)
                val video = art?.header ?: art?.albumId?.let { CanvasLookup.albumMotion(name, it) }
                if (video == null) {
                    println("HEADER $name photo")
                    continue
                }
                val frames = java.util.concurrent.CountDownLatch(5)
                val stop = checkNotNull(com.auralis.music.desktop.playback.CanvasVideoEngine.play(
                    video, frameShortSide = 540, loop = true
                ) { frames.countDown() })
                try {
                    val playing = frames.await(8, java.util.concurrent.TimeUnit.SECONDS)
                    println("HEADER $name artist=${art?.header != null} decoded=$playing")
                    check(playing) { "No moving artwork frames for $name" }
                } finally {
                    stop()
                }
            }
        } finally {
            vlc.release()
        }
    }

    @Test fun graduationSongsHaveTheAlbumCover() = runBlocking {
        assumeTrue(System.getenv("AURALIS_LIVE_COVERS") == "1")
        System.setProperty("auralis.dataDir", kotlin.io.path.createTempDirectory("covers").toString())
        val songs = listOf(
            Track(title = "Flashing Lights", artist = "Kanye West, Dwele", album = "Graduation"),
            Track(title = "I Wonder", artist = "Kanye West", album = "Graduation"),
            Track(title = "Can't Tell Me Nothing", artist = "Kanye West", album = "Graduation"),
            Track(title = "Flashing Lights", artist = "Kanye West, Dwele", album = null),
            Track(title = "Ms. Jackson", artist = "Outkast", album = "Stankonia"),
        )
        for (t in songs) println("PROBE '${t.title}' by ${t.artist} [${t.album}] -> ${CanvasLookup.find(t, CanvasSource.APPLE)}")
    }
}

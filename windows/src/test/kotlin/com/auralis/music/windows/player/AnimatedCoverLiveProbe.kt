package com.auralis.music.windows.player

import com.auralis.music.domain.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/** Live (network) check of Apple animated covers; runs only with AURALIS_LIVE_COVERS=1. */
class AnimatedCoverLiveProbe {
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

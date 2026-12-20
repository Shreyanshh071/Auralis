package com.auralis.music

import com.auralis.music.data.download.forEachDownload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadWorkersTest {
    @Test fun slowSecondSongFinishesBeforeLaterSongsStart() = runTest {
        val events = mutableListOf<String>()
        forEachDownload(listOf("A", "B", "C", "D")) { index, song ->
            events.add("start $index")
            delay(if (song == "B") 5000L else 10L)
            events.add(song)
        }
        assertEquals(listOf("start 0", "A", "start 1", "B", "start 2", "C", "start 3", "D"), events)
    }

    @Test fun cancellationLeavesRemainingSongsUntouched() = runTest {
        val started = mutableListOf<Int>()
        val job = async {
            forEachDownload((0 until 100).toList()) { _, song ->
                started.add(song)
                if (song == 1) awaitCancellation()
            }
        }
        runCurrent()
        job.cancel()
        job.join()
        assertEquals(listOf(0, 1), started)
    }

    @Test fun emptyPlaylistDoesNotStartWork() = runTest {
        forEachDownload(emptyList<Int>()) { _, _ -> fail("Unexpected download") }
    }
}

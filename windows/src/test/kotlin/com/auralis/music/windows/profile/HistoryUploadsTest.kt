package com.auralis.music.windows.profile

import com.auralis.music.data.sync.ListenEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryUploadsTest {
    @Test fun measuredTimeWinsAndDifferentPlaysSurvive() {
        val event = ListenEvent("song", 500, 15000)
        val next = event.copy(startedAt = 30000, listenedMs = 0)
        assertEquals(listOf(event, next), historyBatch(listOf(event), listOf(event.copy(listenedMs = 0), next)))
        assertEquals(emptyList(), historyBatch(emptyList(), emptyList()))
    }

    @Test fun recentEditsCoalesceAndContinuousPlaybackStillCheckpoints() = runTest {
        val recents = MutableStateFlow(0)
        val measured = MutableStateFlow(0L)
        val calls = mutableListOf<Long>()
        backgroundScope.launch { historyUploads(recents, measured).collect { calls.add(currentTime) } }
        advanceTimeBy(1000)
        recents.value++
        advanceTimeBy(1000)
        recents.value++
        repeat(24) {
            measured.value += 5000L
            advanceTimeBy(5000)
        }
        assertEquals(listOf(7000L, 120000L), calls)
        advanceTimeBy(250000)
        assertEquals(2, calls.size)
    }
}

package com.auralis.music.data.sync

import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountSyncTimingTest {
    @Test fun skipsSettleIntoOneHistoryPushAndPlayTimeStaysBatched() = runTest {
        val events = MutableSharedFlow<Int>()
        val history = mutableListOf<Int>()
        val checkpoints = mutableListOf<Int>()
        backgroundScope.launch { events.historyChanges().collect { history += it } }
        backgroundScope.launch { events.playTimeCheckpoints().collect { checkpoints += it } }
        runCurrent()
        repeat(4) { events.emit(it); advanceTimeBy(1_000) }
        assertTrue(history.isEmpty())
        advanceTimeBy(4_100)
        assertEquals(listOf(3), history)
        assertTrue(checkpoints.isEmpty())
        advanceTimeBy(240_000)
        assertEquals(listOf(3), checkpoints)
    }

    @Test fun onlyOneUploadForPendingRecentAndMeasuredEvents() = runTest {
        val recent = ListenEvent("current", 100, 0)
        val measured = recent.copy(listenedMs = 4000)
        val previous = ListenEvent("previous", 50, 1000)
        val skipped = ListenEvent("skipped", 75, 0)
        val uploads = mutableListOf<List<ListenEvent>>()
        pushHistoryBatch(listOf(skipped, recent), listOf(previous, measured)) { uploads += it }
        pushHistoryBatch(emptyList(), emptyList()) { uploads += it }
        assertEquals(listOf(listOf(previous, measured, skipped)), uploads)
    }

    @Test fun receivedTimeDoesNotEchoButLaterGrowthStillSyncs() {
        val store = object : LibraryCloudStore {
            val files = mutableMapOf<Pair<String, String>, String?>()
            override fun read(uid: String, name: String) = files[uid to name]
            override fun write(uid: String, name: String, value: String?) { files[uid to name] = value }
        }
        val batcher = ListenBatcher(store)
        val remote = ListenEvent("song", 100, 3000, device = "pc")
        batcher.markSent("account", listOf(remote), 5000)
        val local = remote.copy(device = "phone")
        assertTrue(batcher.ready("account", listOf(local), 5000, includePlaying = true).isEmpty())
        val grown = local.copy(listenedMs = 4000)
        assertEquals(listOf(grown), batcher.ready("account", listOf(grown), 5000, includePlaying = true))
    }

    @Test fun invalidationsDoNotStarveEditsAndAFailedPushRetries() = runTest {
        val snapshots = MutableSharedFlow<String>()
        var attempts = 0
        backgroundScope.launch { snapshots.syncLibraryChanges { ++attempts > 1 } }
        runCurrent()
        repeat(6) {
            snapshots.emit("same edit")
            advanceTimeBy(200)
        }
        assertEquals(1, attempts)
        advanceTimeBy(2_000)
        assertEquals(2, attempts)
        snapshots.emit("next edit")
        advanceTimeBy(1_100)
        assertEquals(3, attempts)
    }

    @Test fun pendingLegacyWriteTimesOutWithoutAcknowledgingBackfill() = runTest {
        val result = runCatching { awaitLegacyHistory<Unit> { awaitCancellation() } }
        assertTrue(result.exceptionOrNull() is IOException)
        assertEquals(5_000L, testScheduler.currentTime)
        assertEquals("ok", awaitLegacyHistory { "ok" })
    }
}

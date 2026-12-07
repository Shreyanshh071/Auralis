package com.auralis.music.ui.player

import androidx.compose.runtime.mutableStateListOf
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.createQueueTrackItem
import org.junit.Assert.*
import org.junit.Test

class PlayerQueueReorderTest {
    private val queue = listOf("history", "playing", "a", "b", "c").map { Track(it, it, "Artist") }

    @Test
    fun draggingKeepsPlayingAndHistoryAnchoredAndCommitsOneMove() {
        val preview = mutableStateListOf(*queue.map(::createQueueTrackItem).toTypedArray())
        val picked = preview[2].instanceId
        val reorder = PlayerQueueReorder()
        val moves = mutableListOf<Pair<Int, Int>>()
        reorder.start(picked, queue, preview, 1, setOf(0))
        assertFalse(reorder.move(picked, preview[1].instanceId, preview))
        assertTrue(reorder.move(picked, preview[4].instanceId, preview))
        assertEquals(listOf("history", "playing", "b", "c", "a"), preview.map { it.track.id })
        assertEquals(1, reorder.currentIndex(2))
        assertEquals(setOf(0), reorder.listenedIndices(setOf(0, 1)))
        reorder.finish(picked, queue, preview, 1) { from, to -> moves.add(from to to) }
        assertEquals(listOf(2 to 4), moves)
        assertEquals(queue, reorder.pending)
        val moved = preview.map { it.track }
        reorder.sync(preview, moved)
        assertEquals(picked, preview.last().instanceId)
        assertNull(reorder.pending)
    }

    @Test
    fun playbackAdvanceCancelsAnOutdatedDrop() {
        val preview = mutableStateListOf(*queue.map(::createQueueTrackItem).toTypedArray())
        val picked = preview[2].instanceId
        val reorder = PlayerQueueReorder()
        reorder.start(picked, queue, preview, 1, setOf(0))
        assertTrue(reorder.move(picked, preview[4].instanceId, preview))
        reorder.finish(picked, queue, preview, 2) { _, _ -> fail("Outdated drop committed") }
        reorder.sync(preview, queue)
        assertEquals(queue, preview.map { it.track })
    }
}

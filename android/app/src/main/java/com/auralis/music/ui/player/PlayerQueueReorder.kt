package com.auralis.music.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.QueueTrackItem
import com.auralis.music.ui.components.syncLocalQueueWithSnapshot
import kotlinx.coroutines.delay

/** Keeps one optimistic queue order until the player publishes the result of the drop. */
internal class PlayerQueueReorder {
    private data class Drag(
        val key: Any?,
        val start: Int,
        val queue: List<Track>,
        val currentIndex: Int,
        val listened: Set<Int>
    )

    private var drag by mutableStateOf<Drag?>(null)
    var pending by mutableStateOf<List<Track>?>(null)
        private set
    val isDragging: Boolean get() = drag != null

    fun currentIndex(fallback: Int): Int = drag?.currentIndex ?: fallback
    fun listenedIndices(fallback: Set<Int>): Set<Int> = drag?.listened ?: fallback

    fun start(key: Any?, queue: List<Track>, items: List<QueueTrackItem>, currentIndex: Int, listened: Set<Int>) {
        val index = items.indexOfFirst { it.instanceId == key }
        if (!isDragging && pending == null && index > currentIndex && items.hasQueueOrder(queue)) {
            drag = Drag(key, index, queue, currentIndex, listened)
        }
    }

    fun move(fromKey: Any?, toKey: Any?, items: MutableList<QueueTrackItem>): Boolean {
        val active = drag?.takeIf { it.key == fromKey } ?: return false
        val from = items.indexOfFirst { it.instanceId == fromKey }
        val to = items.indexOfFirst { it.instanceId == toKey }
        if (from <= active.currentIndex || to <= active.currentIndex || from == to) return false
        Snapshot.withMutableSnapshot { items.add(to, items.removeAt(from)) }
        return true
    }

    fun finish(key: Any?, queue: List<Track>, items: List<QueueTrackItem>, currentIndex: Int, commit: ((Int, Int) -> Unit)?) {
        val active = drag?.takeIf { it.key == key } ?: return
        val target = items.indexOfFirst { it.instanceId == key }
        if (active.currentIndex == currentIndex && active.queue.hasSameOrder(queue) &&
            target >= 0 && target != active.start && commit != null) {
            pending = queue
            commit(active.start, target)
        }
        drag = null
    }

    fun sync(items: MutableList<QueueTrackItem>, queue: List<Track>) {
        if (isDragging) return
        Snapshot.withMutableSnapshot { syncLocalQueueWithSnapshot(items, queue, isDragging = false) }
        pending = null
    }
}

private fun List<QueueTrackItem>.hasQueueOrder(queue: List<Track>): Boolean =
    size == queue.size && indices.all { this[it].track.id == queue[it].id }

private fun List<Track>.hasSameOrder(other: List<Track>): Boolean =
    size == other.size && indices.all { this[it].id == other[it].id }

@Composable
internal fun SyncPlayerQueueOrder(
    reorder: PlayerQueueReorder,
    items: MutableList<QueueTrackItem>,
    queue: List<Track>
) {
    val dragging = reorder.isDragging
    val pending = reorder.pending
    LaunchedEffect(items, queue, dragging, pending) {
        if (dragging) return@LaunchedEffect
        // Room edits can take longer to be acknowledged. Keep the optimistic order meanwhile.
        if (pending?.hasSameOrder(queue) == true) delay(800)
        reorder.sync(items, queue)
    }
}

package com.auralis.music.data.sync

import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.withTimeoutOrNull

/** Batch a burst of skips after the last track change. A sustained listen only needs
 * occasional checkpoints because a track change also flushes pending play time. */
@OptIn(FlowPreview::class)
internal fun <T> Flow<T>.historyChanges() = distinctUntilChanged().debounce(5_000L)

@OptIn(FlowPreview::class)
internal fun <T> Flow<T>.playTimeCheckpoints() = distinctUntilChanged().sample(120_000L)

/** A measured listen already carries the recent entry when both have the same event key. */
internal suspend fun pushHistoryBatch(
    recent: List<ListenEvent>,
    measured: List<ListenEvent>,
    push: suspend (List<ListenEvent>) -> Unit,
) {
    if (recent.isEmpty() && measured.isEmpty()) return
    push(if (recent.isEmpty()) measured else (measured + recent).distinctBy { it.key })
}

/** Coalesce Room invalidations without cancelling a merge that has already started. */
@OptIn(FlowPreview::class)
internal suspend fun <T> Flow<T>.syncLibraryChanges(sync: suspend (T) -> Boolean) {
    distinctUntilChanged().debounce(1_000L).conflate().collect { snapshot ->
        // A failed push doesn't necessarily cause another database emission. Retry the
        // latest snapshot briefly, then leave recovery to reconnect/foreground sync.
        if (!sync(snapshot)) {
            delay(2_000L)
            if (!sync(snapshot)) {
                delay(5_000L)
                sync(snapshot)
            }
        }
    }
}

/** A legacy SDK task may keep retrying after a quota failure. Never acknowledge an
 * incomplete import/backfill, and always let cancellation of the caller propagate. */
internal suspend fun <T : Any> awaitLegacyHistory(block: suspend () -> T): T =
    withTimeoutOrNull(5_000L) { block() } ?: throw java.io.IOException("Legacy history sync timed out")

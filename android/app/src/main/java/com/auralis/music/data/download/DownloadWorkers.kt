package com.auralis.music.data.download

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Finish retries and persistence for one playlist entry before starting the next. */
internal suspend fun <T> forEachDownload(items: List<T>, download: suspend (Int, T) -> Unit) {
    items.forEachIndexed { index, item ->
        currentCoroutineContext().ensureActive()
        download(index, item)
    }
}

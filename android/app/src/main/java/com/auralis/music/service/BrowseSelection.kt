package com.auralis.music.service

import com.auralis.music.domain.model.Track

internal fun <T> List<T>.browsePage(page: Int, size: Int): List<T> {
    if (page < 0 || size <= 0) return emptyList()
    val start = page.toLong() * size
    if (start >= this.size) return emptyList()
    return subList(start.toInt(), minOf(start + size, this.size.toLong()).toInt())
}

internal fun matchingDownloads(tracks: List<Track>, query: String): List<Track> {
    val words = query.trim().split(Regex("""\s+"""))
    return tracks.filter { track ->
        val text = "${track.title} ${track.artist} ${track.album.orEmpty()}"
        words.all { text.contains(it, ignoreCase = true) }
    }.sortedByDescending { it.title.equals(query.trim(), ignoreCase = true) }
}

internal data class BrowseSelection(val queue: List<Track>, val index: Int, val allowAutoplay: Boolean = true, val shuffle: Boolean? = null) {
    val track get() = queue[index]
}

internal fun selectTrack(track: Track, queue: List<Track>): BrowseSelection {
    val index = queue.indexOfFirst { it.id == track.id }
    return if (index < 0) BrowseSelection(listOf(track), 0) else BrowseSelection(queue, index)
}

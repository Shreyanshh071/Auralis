package com.auralis.music.ui.lyrics.share

import com.auralis.music.domain.model.LyricLine

internal data class LiveLyricClip(
    val lines: List<LyricLine>,
    val startMs: Long,
    val endMs: Long,
    val lyricsOffsetMs: Long
) {
    val durationMs: Long get() = endMs - startMs

    fun lyricTimeAt(elapsedMs: Long): Long = startMs + elapsedMs + lyricsOffsetMs
}

internal fun liveLyricClip(
    lyrics: List<LyricLine>,
    selectedIndices: Collection<Int>,
    isSynced: Boolean,
    offsetMs: Long,
    trackDurationMs: Long
): LiveLyricClip? {
    if (!isSynced) return null
    val selected = selectedIndices.sorted().mapNotNull(lyrics::getOrNull)
        .filter { !it.isInstrumental && it.text.isNotBlank() }.sortedBy { it.time }
    val first = selected.firstOrNull() ?: return null
    val last = selected.last()
    val lastEnd = last.effectiveEndTime?.takeIf { it > last.time }
        ?: lyrics.firstOrNull { it.time > last.time }?.time
        ?: (last.time + 3_000L)
    val start = (first.time - offsetMs).coerceAtLeast(0L)
    val end = (lastEnd - offsetMs).coerceAtMost(trackDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    if (end <= start) return null
    return LiveLyricClip(selected, start, end, offsetMs)
}

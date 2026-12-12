package com.auralis.music.ui.lyrics.share

import com.auralis.music.domain.model.LyricLine
import com.auralis.music.ui.lyrics.SpicyLyricsPresentation

internal data class LiveLyricClip(
    val lines: List<LyricLine>,
    val startMs: Long,
    val endMs: Long,
    val lyricsOffsetMs: Long,
    val lineEndsMs: List<Long>,
    val spicyActiveEndsMs: List<Long>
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
    val indices = selectedIndices.sorted().filter { index ->
        lyrics.getOrNull(index)?.let { !it.isInstrumental && it.text.isNotBlank() } == true
    }.sortedBy { lyrics[it].time }
    val selected = indices.map { lyrics[it] }
    val first = selected.firstOrNull() ?: return null
    val lineEnds = selected.map { line ->
        line.effectiveEndTime?.takeIf { it > line.time }
            ?: lyrics.firstOrNull { it.time > line.time }?.time
            ?: (line.time + 3_000L)
    }
    val start = (first.time - offsetMs).coerceAtLeast(0L)
    val end = (lineEnds.max() - offsetMs).coerceAtMost(trackDurationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    if (end <= start) return null
    val spicyEnds = indices.map { SpicyLyricsPresentation.activeEndExclusive(lyrics, it) }
    return LiveLyricClip(selected, start, end, offsetMs, lineEnds, spicyEnds)
}

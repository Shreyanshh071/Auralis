package com.auralis.music.data.repository

import com.auralis.music.domain.model.Track
import kotlin.math.abs

/** Only collapse matching recordings; different releases and explicit alternate versions survive. */
internal fun samePlaylistRecording(first: Track, second: Track): Boolean {
    if (first.id == second.id) return true
    val album = first.album?.trim()?.takeIf { it.isNotBlank() } ?: return false
    if (first.title.isBlank() || first.artist.isBlank()) return false
    return first.title.trim().equals(second.title.trim(), ignoreCase = true) &&
        first.artist.trim().equals(second.artist.trim(), ignoreCase = true) &&
        album.equals(second.album?.trim(), ignoreCase = true) &&
        (first.duration <= 0 || second.duration <= 0 || abs(first.duration - second.duration) <= 3)
}

internal fun uniquePlaylistRecordings(tracks: List<Track>): List<Track> {
    val unique = mutableListOf<Track>()
    for (track in tracks) {
        val index = unique.indexOfFirst { samePlaylistRecording(it, track) }
        if (index < 0) {
            unique.add(track)
        } else if (unique[index].duration <= 0 && track.duration > 0) {
            // Preserve the first occurrence's position but prefer the fully identified recording.
            unique[index] = track
        }
    }
    return unique
}

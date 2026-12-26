package com.auralis.music.data.repository

import com.auralis.music.domain.model.Track
import kotlin.math.abs

/** Only collapse matching recordings; different releases and explicit alternate versions survive. */
private val creditSeparator = Regex("""\s+&\s+|,\s+""")

private fun credits(artist: String) = artist.lowercase().split(creditSeparator)
    .map { it.trim() }.filter { it.isNotEmpty() }.toSet()

// YouTube Music can list both a video and the album audio, with different credits.
private fun matchingImportCredits(first: Track, second: Track): Boolean {
    if (first.duration <= 0 || second.duration <= 0 || abs(first.duration - second.duration) > 1) return false
    if (!first.title.trim().equals(second.title.trim(), ignoreCase = true)) return false
    if (first.title.isBlank() || first.artist.trim().equals(second.artist.trim(), ignoreCase = true)) return false
    val left = credits(first.artist)
    val right = credits(second.artist)
    if (left.isEmpty() || right.isEmpty()) return false
    if (left == right) return true
    // One source may omit the composer from a singer's credit.
    val single = left.singleOrNull() ?: right.singleOrNull() ?: return false
    return (left.size == 2 && single in left) || (right.size == 2 && single in right)
}

internal fun samePlaylistRecording(first: Track, second: Track, youtubeImport: Boolean = false): Boolean {
    if (first.id == second.id) return true
    if (youtubeImport && matchingImportCredits(first, second)) return true
    val album = first.album?.trim()?.takeIf { it.isNotBlank() } ?: return false
    if (first.title.isBlank() || first.artist.isBlank()) return false
    return first.title.trim().equals(second.title.trim(), ignoreCase = true) &&
        first.artist.trim().equals(second.artist.trim(), ignoreCase = true) &&
        album.equals(second.album?.trim(), ignoreCase = true) &&
        (first.duration <= 0 || second.duration <= 0 || abs(first.duration - second.duration) <= 3)
}

internal fun uniquePlaylistRecordings(tracks: List<Track>, youtubeImport: Boolean = false): List<Track> {
    if (tracks.size < 2) return tracks
    val unique = ArrayList<Track>(tracks.size)
    // Keep all seen IDs, including aliases replaced by a better identified track.
    val byId = HashMap<String, Int>()
    val byTitle = HashMap<String, MutableList<Int>>()
    for (track in tracks) {
        val title = track.title.trim().lowercase()
        val index = byId[track.id] ?: byTitle[title]?.firstOrNull { samePlaylistRecording(unique[it], track, youtubeImport) }
        if (index == null) {
            byId[track.id] = unique.size
            byTitle.getOrPut(title) { mutableListOf() }.add(unique.size)
            unique.add(track)
        } else {
            byId[track.id] = index
            if (unique[index].duration <= 0 && track.duration > 0) unique[index] = track
        }
    }
    return unique
}

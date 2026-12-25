package com.auralis.music.ui.viewmodel

import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.search.SearchQueryMatcher

private val artistSeparators = Regex("""\s*(?:,|&|/|\s+(?:feat\.?|ft\.?|featuring|with)\s+)\s*""", RegexOption.IGNORE_CASE)

internal fun matchingArtistTracks(artist: Artist, tracks: List<Track>): List<Track> {
    val name = SearchQueryMatcher.normalize(artist.name)
    if (name.isBlank()) return emptyList()
    val channel = artist.id.takeIf { it.startsWith("UC") }
    return tracks.asSequence().filter { track ->
        if (track.id.isBlank() || track.id.startsWith("unavailable:")) return@filter false
        if (track.artists.isNotEmpty()) {
            track.artists.any { credit ->
                if (channel != null && credit.channelId?.startsWith("UC") == true) {
                    channel == credit.channelId
                } else SearchQueryMatcher.normalize(credit.name) == name
            }
        } else {
            SearchQueryMatcher.normalize(track.artist) == name ||
                track.artist.split(artistSeparators).any { SearchQueryMatcher.normalize(it) == name }
        }
    }.distinctBy { it.id }.take(20).toList()
}

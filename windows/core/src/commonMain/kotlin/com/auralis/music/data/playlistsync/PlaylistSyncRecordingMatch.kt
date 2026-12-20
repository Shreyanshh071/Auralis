package com.auralis.music.data.playlistsync

import com.auralis.music.data.network.SpicyRecording
import com.auralis.music.data.network.SpicyRecordingMatcher
import com.auralis.music.data.network.TitleCleaner
import com.auralis.music.data.network.provider.LyricsSearchQuery
import com.auralis.music.domain.model.Track
import kotlin.math.abs

/** Playlist matching keeps the strict recording checks used by lyrics, but ranks duplicate releases. */
internal object PlaylistSyncRecordingMatch {
    private fun primaryArtist(artist: String): String =
        TitleCleaner.cleanArtist(artist).split(Regex("(?i),|\\s+(?:feat\\.?|ft\\.?|featuring|with)\\s+"), limit = 2).first().trim()

    private fun normalized(value: String) = value.lowercase().replace(Regex("[^\\p{L}\\p{Nd}]"), "")

    fun queries(track: Track): List<String> = listOf(
        "${track.title} ${track.artist}",
        "${TitleCleaner.cleanCoreSongTitle(track.title)} ${primaryArtist(track.artist)}"
    ).distinct()

    fun choose(track: Track, candidates: List<Pair<String, Track>>): String? {
        val query = LyricsSearchQuery(track.title, track.artist, durationMs = track.duration * 1000, album = track.album)
        val primary = normalized(primaryArtist(track.artist))
        val features = TitleCleaner.extractFeaturedArtists(track.title, track.artist).map(::normalized).toSet()
        return candidates.filter { (_, song) ->
            val otherFeatures = TitleCleaner.extractFeaturedArtists(song.title, song.artist).map(::normalized).toSet()
            primary.isNotEmpty() && primary == normalized(primaryArtist(song.artist)) &&
                (features.isEmpty() || otherFeatures.isEmpty() || features == otherFeatures) &&
                SpicyRecordingMatcher.matches(query,
                    SpicyRecording("abcdefghijklmnopqrstuv", song.title, song.artist, song.duration * 1000, song.album))
        }.minWithOrNull(compareBy<Pair<String, Track>>(
            { if (!track.album.isNullOrBlank() && normalized(it.second.album.orEmpty()) == normalized(track.album.orEmpty())) 0 else 1 },
            { abs(track.duration - it.second.duration) }
        ))?.first
    }
}

package com.auralis.music.ui.viewmodel

import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.Track

/** Keep stored playlist membership and order available for offline editing. */
object OfflineLibrary {
    fun filter(state: LibraryUiState): LibraryUiState {
        val downloaded = state.downloadedTracks.associateBy { it.id }
        fun onlyDownloaded(tracks: List<Track>): List<Track> = tracks.mapNotNull { downloaded[it.id] }
        fun withDownloads(tracks: List<Track>) = tracks.map { downloaded[it.id] ?: it }
        fun playlist(p: Playlist) = p.copy(tracks = withDownloads(p.tracks))

        val downloadedAlbums = state.downloadedTracks
            .mapNotNull { it.album?.trim()?.lowercase()?.takeIf(String::isNotEmpty) }
            .toSet()
        val selected = state.selectedPlaylist?.let { open ->
            when (state.selectedSmartCollection) {
                null, SmartCollectionType.LIKED -> playlist(open)
                SmartCollectionType.DOWNLOADED -> open
                else -> open.copy(tracks = onlyDownloaded(open.tracks))
            }
        }
        return state.copy(
            playlists = state.playlists.map(::playlist),
            favorites = withDownloads(state.favorites),
            top50Tracks = onlyDownloaded(state.top50Tracks),
            weeklyMostTracks = onlyDownloaded(state.weeklyMostTracks),
            monthlyMostTracks = onlyDownloaded(state.monthlyMostTracks),
            // Streamed-cache songs and artist pages need the network.
            cachedTracks = emptyList(),
            savedArtists = emptyList(),
            savedAlbums = state.savedAlbums.filter { it.title.trim().lowercase() in downloadedAlbums },
            selectedPlaylist = selected
        )
    }
}

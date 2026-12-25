package com.auralis.music.windows.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.repository.LibraryRepository
import com.auralis.music.ui.viewmodel.LibraryUiState

// The library already filters every track. Reuse its live results across pages
// and popups, while keeping standalone windows bound to their own repository.
internal class DesktopLibraryData(val repository: LibraryRepository, state: State<LibraryUiState>) {
    val playlists = derivedStateOf(structuralEqualityPolicy()) { state.value.playlists }
    val favorites = derivedStateOf(structuralEqualityPolicy()) { state.value.favorites }
}

internal val LocalDesktopLibraryData = staticCompositionLocalOf<DesktopLibraryData?> { null }

@Composable
internal fun desktopPlaylists(library: LibraryRepository): State<List<Playlist>> {
    val shared = LocalDesktopLibraryData.current
    if (shared != null && shared.repository === library) return shared.playlists
    return remember(library) { library.getPlaylists() }.collectAsState(emptyList())
}

@Composable
internal fun desktopFavorites(library: LibraryRepository): State<List<Track>> {
    val shared = LocalDesktopLibraryData.current
    if (shared != null && shared.repository === library) return shared.favorites
    return remember(library) { library.getFavoriteTracks() }.collectAsState(emptyList())
}

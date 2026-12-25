package com.auralis.music.ui.tv

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.repository.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

internal val LocalTvLibraryRepository = staticCompositionLocalOf<LibraryRepository?> { null }

@Composable
internal fun CreateTvPlaylistButton(repository: LibraryRepository) {
    var editing by remember { mutableStateOf(false) }
    TvButton("New playlist", icon = Icons.Default.Add) { editing = true }
    if (editing) TvPlaylistNameDialog("New playlist", "", { editing = false }) { name ->
        repository.createPlaylist(name)
        editing = false
    }
}

@Composable
internal fun RenameTvPlaylistButton(id: String, title: String) {
    val repository = LocalTvLibraryRepository.current ?: return
    var editing by remember { mutableStateOf(false) }
    TvButton("Rename", icon = Icons.Default.Edit) { editing = true }
    if (editing) TvPlaylistNameDialog("Rename playlist", title, { editing = false }) { name ->
        val current = repository.getPlaylist(id).first() ?: error("Playlist is no longer available")
        repository.updatePlaylist(id, name, current.description, current.coverUrl)
        editing = false
    }
}

@Composable
internal fun TvPlaylistNameDialog(
    title: String, initial: String, dismiss: () -> Unit, submit: suspend (String) -> Unit
) {
    var name by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("Playlist name") }, singleLine = true, enabled = !busy)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TvButton(if (busy) "Saving…" else "Save", enabled = name.isNotBlank() && !busy) {
                scope.launch {
                    busy = true
                    error = null
                    try { submit(name.trim()) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: "Could not save playlist." }
                    finally { busy = false }
                }
            }
        },
        dismissButton = { TvButton("Back", enabled = !busy, onClick = dismiss) },
        containerColor = Panel
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
internal fun TvAddToPlaylistDialog(repository: LibraryRepository, song: Track, dismiss: () -> Unit) {
    val playlists by remember(repository) { repository.getPlaylists() }.collectAsState(initial = emptyList())
    var create by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    if (create) {
        TvPlaylistNameDialog("New playlist", "", { create = false }) { name ->
            val playlist = repository.createPlaylist(name)
            repository.addTrackToPlaylist(playlist.id, song)
            dismiss()
        }
    } else {
        AlertDialog(
            onDismissRequest = { if (!busy) dismiss() },
            title = { Text("Add to playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("New playlist", Modifier.focusRequester(focus), Icons.Default.Add, enabled = !busy) { create = true }
                    LazyColumn(Modifier.heightIn(max = 240.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(playlists, key = { it.id }) { playlist ->
                            val exists = playlist.tracks.any { it.id == song.id }
                            TvButton(playlist.title + if (exists) " · Added" else "", Modifier.fillMaxWidth(),
                                enabled = !busy && !exists) {
                                scope.launch {
                                    busy = true
                                    try {
                                        if (repository.addTrackToPlaylist(playlist.id, song)) dismiss()
                                        else status = "Song is already in this playlist."
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { status = e.message ?: "Could not add song." }
                                    finally { busy = false }
                                }
                            }
                        }
                    }
                    status?.let { Text(it, color = Color.White) }
                }
            },
            confirmButton = { TvButton("Back", enabled = !busy, onClick = dismiss) },
            containerColor = Panel
        )
        LaunchedEffect(Unit) { focus.requestFocus() }
    }
}

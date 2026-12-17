package com.auralis.music.windows.player

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.repository.LibraryRepository
import com.auralis.music.ui.components.CompactPlaylistPicker
import com.auralis.music.ui.components.CompactPlaylistPickerWidth
import com.auralis.music.ui.components.GlassAlertDialog
import com.auralis.music.ui.components.LocalPlatformActions
import com.auralis.music.windows.library.OptionsMenuPopup
import kotlinx.coroutines.*

internal val LocalPlayerPlaylists = staticCompositionLocalOf<LibraryRepository?> { null }

/** Direct playlist picker, shared by the bottom player and its floating popup. */
@Composable
internal fun PlayerPlaylistButton(track: Track, modifier: Modifier = Modifier,
    onMenuVisibilityChanged: (Boolean) -> Unit = {}) {
    val library = LocalPlayerPlaylists.current ?: return
    val platform = LocalPlatformActions.current
    val success = com.auralis.music.ui.components.LocalActionSuccess.current ?: platform::showPill
    val scope = rememberCoroutineScope()
    val creator = com.auralis.music.ui.library.LocalPlaylistCreation.current
    var anchor by remember { mutableStateOf<IntOffset?>(null) }
    var menu by remember(track.id) { mutableStateOf(false) }
    var create by remember(track.id) { mutableStateOf(false) }
    var name by remember(track.id) { mutableStateOf("") }
    var createdId by remember(track.id) { mutableStateOf<String?>(null) }
    var busy by remember(track.id) { mutableStateOf(false) }
    var error by remember(track.id) { mutableStateOf<String?>(null) }
    val visibility by rememberUpdatedState(onMenuVisibilityChanged)
    LaunchedEffect(menu, create, busy) { visibility(menu || create || busy) }
    DisposableEffect(track.id) { onDispose { visibility(false) } }
    fun perform(action: suspend () -> Unit) {
        busy = true; error = null
        scope.launch {
            try { withContext(Dispatchers.IO) { action() }; menu = false; create = false }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Could not add this song. Please try again." }
            finally { busy = false }
        }
    }
    Box(Modifier.onGloballyPositioned { val p = it.positionInWindow(); anchor = IntOffset(p.x.toInt(), (p.y + it.size.height).toInt()) }) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        IconButton(onClick = { menu = true }, modifier = modifier.size(22.dp), enabled = !busy) {
            Box(Modifier.size(14.dp).border(1.dp, Color.White.copy(alpha = .8f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, "Add to playlist", Modifier.size(9.dp), tint = Color.White.copy(alpha = .9f))
            }
        }
        }
        com.auralis.music.windows.AnimatedModalSlot(visible = menu) { targetVisible, onExitComplete ->
            val playlists by com.auralis.music.windows.library.desktopPlaylists(library)
            OptionsMenuPopup(
                onDismiss = { if (!busy) menu = false },
                anchorPosition = anchor,
                visible = targetVisible,
                onExitComplete = onExitComplete
            ) {
                // Keep the picker at the same density as the other desktop menu pages.
                PlayerPlaylistPickerContent(track, playlists, busy, error,
                    onCreate = { menu = false; if (creator != null) creator(com.auralis.music.ui.library.PlaylistCreationRequest(listOf(track))) else create = true },
                    onAdd = { playlist -> perform {
                            val added = library.addTrackToPlaylist(playlist.id, track)
                            withContext(Dispatchers.Main) {
                                if (added) success("Added to ${playlist.title}") else platform.showPill("Already in ${playlist.title}")
                            }
                    } })
            }
        }
        if (create) GlassAlertDialog(onDismissRequest = { if (!busy) create = false },
            title = { Text("Create playlist") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, enabled = !busy && createdId == null,
                        singleLine = true, label = { Text("Playlist name") })
                    Text("This song will be added to the new playlist.", style = MaterialTheme.typography.bodySmall)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = { Button(enabled = name.isNotBlank() && !busy, onClick = { perform {
                val id = createdId ?: library.createPlaylist(name.trim()).id.also { newId ->
                    withContext(Dispatchers.Main) { createdId = newId }
                }
                library.addTrackToPlaylist(id, track)
                withContext(Dispatchers.Main) { success("Created ${name.trim()} and added the song") }
            } }) { Text(if (busy) "Adding…" else "Create and add") } },
            dismissButton = { TextButton(onClick = { create = false }, enabled = !busy) { Text("Cancel") } })
    }
}

@Composable
internal fun PlayerPlaylistPickerContent(track: Track, playlists: List<Playlist>, busy: Boolean,
    error: String?, onCreate: () -> Unit, onAdd: (Playlist) -> Unit) {
    Column(Modifier.width(CompactPlaylistPickerWidth).padding(horizontal = 10.dp)) {
        CompactPlaylistPicker(
            playlists = playlists.filter { it.isCustom },
            onCreate = onCreate,
            onAdd = onAdd,
            isAdded = { playlist -> playlist.tracks.any { it.id == track.id } },
            enabled = !busy
        )
        error?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
    }
}

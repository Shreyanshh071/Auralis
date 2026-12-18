package com.auralis.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.service.CarMediaPreferences
import com.auralis.music.service.PinnedPlayback
import com.auralis.music.service.SearchPlayback
import com.auralis.music.service.SurfaceLibrary

@Composable
internal fun AndroidAutoSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val preferences = CarMediaPreferences
    LaunchedEffect(context) { preferences.load(context) }
    val options by preferences.options.collectAsState()
    val dao = remember(context) { AuralisDatabase.getInstance(context.applicationContext).playlistDao() }
    val playlists by dao.getAllPlaylistsFlow().collectAsState(initial = emptyList())
    val collections = listOf(
        SurfaceLibrary.FAVORITES to "Liked songs",
        SurfaceLibrary.DOWNLOADS to "Downloads",
        SurfaceLibrary.TOP_PLAYED to "Top played"
    ) + playlists.map { SurfaceLibrary.PLAYLIST_PREFIX + it.id to it.title }
    var dialog by remember { mutableStateOf<String?>(null) }
    var draftPins by remember { mutableStateOf(emptyList<String>()) }

    fun save(value: CarMediaPreferences.Options) {
        preferences.save(context, value)
        dialog = null
    }

    SettingsPage(title = "Android Auto", onBack = onBack) {
        item {
            SettingsGroup("Driving preferences") {
                SettingsNavRow(Icons.Default.PlaylistAdd, "Quick-add playlist",
                    playlists.firstOrNull { it.id == options.quickAddId }?.title ?: "Choose the playlist for Add to playlist") {
                    dialog = "quick"
                }
                SettingsNavRow(Icons.Default.PushPin, "Pinned driving playlists",
                    "Show favorite playlists first in Quick Picks · ${options.pinnedIds.size} of 6") {
                    draftPins = options.pinnedIds.filter { id -> collections.any { it.first == id } }
                    dialog = "pins"
                }
                SettingsNavRow(Icons.Default.PlayArrow, "Playlist playback", options.pinnedPlayback.label) { dialog = "playlist" }
                SettingsNavRow(Icons.Default.Search, "Search song playback", options.searchPlayback.label) { dialog = "search" }
            }
        }
    }

    when (dialog) {
        "quick" -> AutoChoiceDialog("Quick-add playlist", listOf(null to "None") + playlists.map { it.id to it.title }, options.quickAddId, { dialog = null }) {
            save(options.copy(quickAddId = it))
        }
        "playlist" -> AutoChoiceDialog("Playlist playback", PinnedPlayback.entries.map { it to it.label }, options.pinnedPlayback, { dialog = null }) {
            save(options.copy(pinnedPlayback = it))
        }
        "search" -> AutoChoiceDialog("Search song playback", SearchPlayback.entries.map { it to it.label }, options.searchPlayback, { dialog = null }) {
            save(options.copy(searchPlayback = it))
        }
        "pins" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Pinned driving playlists") },
            text = {
                Column {
                    Text("Choose up to six. Your selection order is preserved.")
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(collections, key = { it.first }) { (id, name) ->
                            val selected = id in draftPins
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = selected || draftPins.size < 6) {
                                    draftPins = if (selected) draftPins - id else draftPins + id
                                }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(selected, null, enabled = selected || draftPins.size < 6)
                                Text(name, Modifier.weight(1f).padding(start = 12.dp))
                                if (selected) Text((draftPins.indexOf(id) + 1).toString())
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { save(options.copy(pinnedIds = draftPins)) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun <T> AutoChoiceDialog(title: String, choices: List<Pair<T, String>>, selected: T, onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(choices) { (value, label) ->
                    Row(Modifier.fillMaxWidth().clickable { onSelect(value) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(value == selected, null)
                        Text(label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

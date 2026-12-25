package com.auralis.music.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.R
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.service.CarMediaPreferences
import com.auralis.music.service.PinnedPlayback
import com.auralis.music.service.SearchPlayback
import com.auralis.music.service.SurfaceLibrary
import com.auralis.music.ui.components.AuralisOptionRow
import com.auralis.music.ui.components.AuralisOptionSheet
import com.auralis.music.ui.i18n.str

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

    SettingsPage(title = "Android Auto", onBack = onBack, progressiveBlur = true, predictiveBack = dialog == null) {
        item {
            SettingsGroup("Driving playlists") {
                SettingsNavRow(Icons.Default.PlaylistAdd, "Quick-add playlist",
                    playlists.firstOrNull { it.id == options.quickAddId }?.title ?: "None selected") {
                    dialog = "quick"
                }
                SettingsNavRow(Icons.Default.PushPin, "Pinned driving playlists",
                    "${options.pinnedIds.size} of 6 pinned in Quick Picks") {
                    draftPins = options.pinnedIds.filter { id -> collections.any { it.first == id } }
                    dialog = "pins"
                }
            }
        }
        item {
            SettingsGroup("Playback") {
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
        "pins" -> AuralisOptionSheet(
            onDismiss = { dialog = null },
            title = {
                Column {
                    Text("Pinned driving playlists", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("Choose up to six in the order they should appear.", fontSize = 13.sp,
                        color = LocalContentColor.current.copy(alpha = .7f))
                }
            }
        ) { close ->
            LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(collections, key = { it.first }) { (id, name) ->
                    val order = draftPins.indexOf(id)
                    AuralisOptionRow(
                        label = name,
                        selected = order >= 0,
                        enabled = order >= 0 || draftPins.size < 6,
                        selectionOrder = (order + 1).takeIf { it > 0 },
                        onClick = { draftPins = if (order >= 0) draftPins - id else draftPins + id }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { close { dialog = null } }) { Text(str(R.string.cancel)) }
                Button(onClick = { close { save(options.copy(pinnedIds = draftPins)) } }) { Text(str(R.string.save)) }
            }
        }
    }
}

@Composable
private fun <T> AutoChoiceDialog(title: String, choices: List<Pair<T, String>>, selected: T, onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AuralisOptionSheet(
        onDismiss = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp) }
    ) { close ->
        LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(choices) { (value, label) ->
                AuralisOptionRow(label, value == selected, onClick = { close { onSelect(value) } })
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { close(onDismiss) }) { Text(str(R.string.cancel)) }
        }
    }
}

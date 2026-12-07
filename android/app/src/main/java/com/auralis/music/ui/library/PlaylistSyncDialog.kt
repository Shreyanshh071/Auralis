package com.auralis.music.ui.library

import com.auralis.music.ui.components.AuralisSwitch

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auralis.music.data.playlistsync.*
import com.auralis.music.domain.model.Playlist

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val LocalPlaylistSyncCreate = staticCompositionLocalOf<((String) -> Unit)?> { null }
val LocalPlaylistSync = staticCompositionLocalOf<((Playlist) -> Unit)?> { null }

@Composable
fun PlaylistSyncDialog(playlist: Playlist, engine: PlaylistSyncEngine, onDismiss: () -> Unit) {
    val links by engine.store.links.collectAsState()
    // Fixed when the dialog opens, so turning a link off doesn't swap to the setup dialog mid-way.
    val origin = remember(playlist.id) { engine.source(playlist.id) }
    if (origin == null) {
        // A locally created playlist has no import source to infer.
        PlaylistSyncSetupDialog(playlist, engine, onDismiss)
        return
    }
    val link = links.firstOrNull { it.localId == playlist.id && it.enabled }
    val enabled = link != null
    val status by engine.status.collectAsState()
    val stopped by engine.stopped.collectAsState()
    var busy by remember(playlist.id) { mutableStateOf(false) }
    var pending by remember(playlist.id) { mutableStateOf<Pair<SyncService, Boolean>?>(null) }
    var error by remember(playlist.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // The playlist's own service first, then the other one, which keeps a private copy there.
    val services = listOf(origin.first) + SyncService.entries.filter { it != origin.first }
    PlaylistSyncDialogLayout(playlistTitle = playlist.title,
        onDismissRequest = { if (!busy) onDismiss() },
        text = { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            PlaylistSyncConnection((link?.service ?: origin.first).label)
            PlaylistSyncSection {
            for (service in services) {
                val on = pending?.takeIf { it.first == service }?.second
                    ?: (link?.service == service && pending?.second != true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sync with ${service.label}", style = MaterialTheme.typography.titleSmall)
                        Text(if (service == origin.first) "The same ${service.label} playlist"
                            else "Keeps a private copy on ${service.label}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AuralisSwitch(checked = on, enabled = !busy, onCheckedChange = { turnOn ->
                        pending = service to turnOn; busy = true; error = null
                        scope.launch {
                            try {
                                if (turnOn) engine.connect(playlist.id, service)
                                else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.disable(playlist.id) }
                            } catch (e: CancellationException) { throw e }
                            catch (e: PlaylistNotInAccountException) {
                                // Same warning for YouTube Music and Spotify, in the glass pill (a dialog
                                // window would hide it), with the dialog out of the way.
                                onDismiss()
                                com.auralis.music.ui.components.AppPillManager.showPill(e.message.orEmpty(), durationMs = 5500L)
                            }
                            catch (e: Exception) { error = e.message ?: "Could not connect playlist sync. Your songs are kept." }
                            finally { busy = false; pending = null }
                        }
                    })
                }
            }
            Text("Syncs with one service at a time. Songs and playlist edits from either app appear on both.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (busy) PlaylistSyncStatus("Connecting playlist…", busy = true)
            else if (error != null) PlaylistSyncStatus(error!!, problem = true)
            else if (enabled) {
                val message = "${link!!.service.label}: " + (status[playlist.id] ?: if (link.interrupted)
                    "Sync pending${link.failure?.let { ": $it" }.orEmpty()}" else "Sync is on")
                PlaylistSyncStatus(message, problem = link?.interrupted == true ||
                    listOf("review", "fail", "error", "paused", "no longer", "isn't", "can't", "cannot", "expired", "rate-limit")
                        .any { message.contains(it, ignoreCase = true) })
                PlaylistSyncAuralisOnly(playlist, link)
            }
            // Turned itself off because the linked playlist is gone: the switch is off, the reason stays.
            else stopped[playlist.id]?.let { PlaylistSyncStatus(it, problem = true) }
            Text("Checks for changes every five seconds while Auralis is open. Turning sync off keeps both playlists.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }, confirmButton = { Button(onClick = onDismiss, enabled = !busy,
            modifier = Modifier.fillMaxWidth()) { Text("Done") } })
}

/** The songs this link keeps in Auralis only, each with why the service had no match. */
@Composable
private fun PlaylistSyncAuralisOnly(playlist: Playlist, link: PlaylistSyncLink) {
    val songs = playlist.tracks.filter { it.id in link.unmatchedIds }.distinctBy { it.id }
    if (songs.isEmpty()) return
    PlaylistSyncSection {
        Text("Kept in Auralis only · ${songs.size}", style = MaterialTheme.typography.titleSmall)
        Text("Not uploaded to ${link.service.label}. They stay in this playlist here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (song in songs) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${song.title} · ${song.artist}", style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(link.unmatchedReasons[song.id] ?: "Checking why…",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun PlaylistSyncSetupDialog(playlist: Playlist, engine: PlaylistSyncEngine, onDismiss: () -> Unit) {
    val links by engine.store.links.collectAsState()
    val link = links.firstOrNull { it.localId == playlist.id }
    val status by engine.status.collectAsState()
    val imported = remember(playlist.id) { PlaylistSyncStore.imported(playlist.id) }
    var service by remember { mutableStateOf(link?.service ?: imported?.first ?: SyncService.YOUTUBE) }
    var remoteId by remember { mutableStateOf(link?.remoteId ?: imported?.second.orEmpty()) }
    var createNew by remember { mutableStateOf(remoteId.isBlank()) }
    var preview by remember { mutableStateOf<PlaylistSyncPreview?>(null) }
    var choice by remember { mutableStateOf<SyncChoice?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun perform(action: suspend () -> Unit) {
        busy = true; error = null
        scope.launch { try { action() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "Could not sync. Your playlist is kept." }
            finally { busy = false } }
    }
    PlaylistSyncDialogLayout(playlistTitle = playlist.title, onDismissRequest = { if (!busy) onDismiss() },
        text = { Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Two-way sync keeps songs, order, title and description updated in both apps. Your connected account must be able to edit the playlist.",
                style = MaterialTheme.typography.bodySmall)
            if (link != null) {
                Text("Linked to ${link.service.label} · ${status[playlist.id] ?: if (link.interrupted) "Review needed" else "Sync enabled"}")
                if (link.syncedAt > 0) Text("Last synced: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(link.syncedAt))}",
                    style = MaterialTheme.typography.bodySmall)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SyncService.entries.forEach { item -> FilterChip(selected = service == item, enabled = !busy && link == null,
                    onClick = { service = item; preview = null; choice = null; remoteId = ""; createNew = true }, label = { Text(item.label) }) }
            }
            if (link == null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = createNew, enabled = !busy, onClick = { createNew = true; preview = null; choice = null }, label = { Text("Create private playlist") })
                    FilterChip(selected = !createNew, enabled = !busy, onClick = { createNew = false; preview = null; choice = null }, label = { Text("Link existing") })
                }
            }
            if (!createNew || link != null) OutlinedTextField(remoteId, { remoteId = it; preview = null; choice = null },
                label = { Text("${service.label} playlist link or ID") }, singleLine = true, enabled = !busy && link == null,
                modifier = Modifier.fillMaxWidth())
            Text("Turning sync off keeps both copies. Deleting a local playlist disconnects it; it does not delete the service playlist.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled = !busy && (createNew || remoteId.isNotBlank()), onClick = { perform {
                preview = engine.preview(playlist, service, if (createNew && link == null) null else remoteId.trim())
                choice = if (preview?.remote == null) SyncChoice.AURALIS else if (preview?.merged != null) SyncChoice.MERGE else null
            } }) { Text(if (busy) "Checking…" else "Preview changes / Sync now") }
            preview?.let { p ->
                HorizontalDivider()
                Text("Review before syncing", style = MaterialTheme.typography.titleSmall)
                Text("Auralis: ${p.localSnapshot.title} · ${p.localSnapshot.ids.size} songs")
                Text(p.remote?.let { "${service.label}: ${it.snapshot.title} · ${it.snapshot.ids.size} songs" }
                    ?: "A new private playlist will be created on ${service.label}.")
                if (p.remote != null) {
                    p.merged?.let { merge -> FilterChip(choice == SyncChoice.MERGE,
                        onClick = { choice = SyncChoice.MERGE }, enabled = !busy,
                        label = { Text("Merge independent changes · ${merge.ids.size} songs") }) }
                    FilterChip(choice == SyncChoice.AURALIS, onClick = { choice = SyncChoice.AURALIS }, enabled = !busy,
                        label = { Text("Use Auralis version on both sides") })
                    FilterChip(choice == SyncChoice.REMOTE, onClick = { choice = SyncChoice.REMOTE }, enabled = !busy,
                        label = { Text("Use ${service.label} version on both sides") })
                    if (p.merged == null) Text("Changes conflict. Choose which version to keep; nothing changes until you confirm.", style = MaterialTheme.typography.bodySmall)
                }
                val target = when (choice) { SyncChoice.AURALIS -> p.localSnapshot; SyncChoice.REMOTE -> p.remote?.snapshot
                    SyncChoice.MERGE -> p.merged; null -> null }
                target?.let { desired ->
                    val old = p.remote?.snapshot?.ids.orEmpty()
                    val oldCounts = old.groupingBy { it }.eachCount()
                    val newCounts = desired.ids.groupingBy { it }.eachCount()
                    val added = newCounts.entries.sumOf { (id, count) -> (count - (oldCounts[id] ?: 0)).coerceAtLeast(0) }
                    val removed = oldCounts.entries.sumOf { (id, count) -> (count - (newCounts[id] ?: 0)).coerceAtLeast(0) }
                    Text("Result: ${desired.title} · ${desired.ids.size} songs. $added additions, $removed removals on ${service.label}.",
                        style = MaterialTheme.typography.bodySmall)
                    Text("Description: ${desired.description.ifBlank { "None" }}", style = MaterialTheme.typography.bodySmall)
                    val names = p.mapping.mapNotNull { (localId, remoteId) -> p.local.tracks.find { it.id == localId }?.let { remoteId to it.title } }.toMap() +
                        p.remote?.tracks.orEmpty().zip(p.remote?.snapshot?.ids.orEmpty()).associate { (track, id) -> id to track.title }
                    Text("Song order", style = MaterialTheme.typography.labelLarge)
                    desired.ids.forEachIndexed { index, id ->
                        Text("${index + 1}. ${names[id] ?: id}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { Button(enabled = preview != null && choice != null && !busy, onClick = { perform {
            engine.apply(preview!!, choice!!); onDismiss()
        } }) { Text(if (busy) "Syncing…" else if (link == null) "Enable two-way sync" else "Apply sync") } },
        dismissButton = { Row {
            if (link != null) TextButton(enabled = !busy, onClick = { engine.disable(playlist.id); onDismiss() }) { Text("Turn sync off") }
            TextButton(enabled = !busy, onClick = onDismiss) { Text("Close") }
        } })
}

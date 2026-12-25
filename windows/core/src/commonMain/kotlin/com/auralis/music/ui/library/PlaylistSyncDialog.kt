package com.auralis.music.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import com.auralis.music.ui.components.ArtworkCard
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import com.auralis.music.ui.screens.ImportService
import com.auralis.music.ui.screens.ServiceLogo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auralis.music.data.playlistsync.*
import com.auralis.music.domain.model.Playlist
import com.auralis.music.ui.components.GlassAlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val LocalPlaylistSync = staticCompositionLocalOf<((Playlist) -> Unit)?> { null }

@Composable
private fun PlaylistHeading(playlist: Playlist) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(playlist.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${playlist.tracks.size} songs", color = Color.White.copy(.7f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun PlaylistSyncDialog(playlist: Playlist, engine: PlaylistSyncEngine, onDismiss: () -> Unit) {
    val links by engine.store.links.collectAsState()
    // Fixed when the dialog opens, so turning a link off doesn't swap to the setup dialog mid-way.
    val origin = remember(playlist.id) { engine.source(playlist.id) }
    var selectExisting by remember(playlist.id) { mutableStateOf<SyncService?>(null) }
    var candidates by remember(playlist.id) { mutableStateOf(emptyList<RemoteSyncPlaylist>()) }
    if (selectExisting != null) {
        PlaylistSyncSetupDialog(playlist, engine, onDismiss, selectExisting, candidates,
            onBack = { selectExisting = null })
        return
    }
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
    var pending by remember(playlist.id) { mutableStateOf<SyncService?>(null) }
    var error by remember(playlist.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun choose(service: SyncService) {
        pending = service
        busy = true
        error = null
        scope.launch {
            try {
                when {
                    link?.service == service -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        engine.disable(playlist.id)
                    }
                    service == SyncService.SPOTIFY -> {
                        candidates = engine.spotifyChoices(playlist)
                        selectExisting = service
                    }
                    else -> engine.connect(playlist.id, service)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: PlaylistNotInAccountException) {
                candidates = e.candidates
                selectExisting = service
            } catch (e: Exception) { error = e.message ?: "Could not load playlists. Try again." }
            finally { busy = false; pending = null }
        }
    }
    GlassAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Two-way sync") },
        text = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PlaylistHeading(playlist)
            for (service in listOf(origin.first) + SyncService.entries.filter { it != origin.first }) {
                val on = link?.service == service
                val brand = if (service == SyncService.SPOTIFY) ImportService.Spotify else ImportService.YouTube
                Surface(onClick = { choose(service) }, enabled = !busy, shape = RoundedCornerShape(14.dp),
                    color = if (on) brand.brand.copy(.16f) else Color.White.copy(.08f), contentColor = Color.White) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        ServiceLogo(brand, Modifier.size(30.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(service.label, style = MaterialTheme.typography.titleMedium)
                            Text(when {
                                pending == service -> if (on) "Disconnecting…" else "Checking playlists…"
                                on -> status[playlist.id] ?: if (link?.interrupted == true) "Sync paused" else "Sync on"
                                service == SyncService.SPOTIFY -> "Choose an existing playlist"
                                service == origin.first -> "Sync with the original playlist"
                                else -> "Find a matching playlist"
                            }, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(.75f))
                        }
                        if (pending == service) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text(if (on) "Turn off" else if (service == SyncService.SPOTIFY) "Choose" else "Connect",
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Text("Choose one service. Edits in either app sync while Auralis is open. Turning sync off keeps both playlists.",
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(.75f))
            if (!enabled) stopped[playlist.id]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Done") } })
}

@Composable
private fun PlaylistSyncSetupDialog(playlist: Playlist, engine: PlaylistSyncEngine, onDismiss: () -> Unit,
    existingService: SyncService? = null, candidates: List<RemoteSyncPlaylist> = emptyList(), onBack: () -> Unit = onDismiss) {
    val success = com.auralis.music.ui.components.LocalActionSuccess.current
    val links by engine.store.links.collectAsState()
    val link = links.firstOrNull { it.localId == playlist.id && (existingService == null || it.service == existingService) }
    val status by engine.status.collectAsState()
    val imported = remember(playlist.id) { PlaylistSyncStore.imported(playlist.id) }
    var service by remember { mutableStateOf(existingService ?: link?.service ?: imported?.first ?: SyncService.YOUTUBE) }
    var remoteId by remember { mutableStateOf(link?.remoteId ?: imported?.takeIf { it.first == service && existingService == null }?.second.orEmpty()) }
    var createNew by remember { mutableStateOf(false) }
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
    var paste by remember { mutableStateOf(candidates.isEmpty()) }
    var showSongs by remember { mutableStateOf(false) }
    fun select(id: String) {
        remoteId = id
        preview = null
        choice = null
        showSongs = false
    }
    fun review() { perform {
        preview = engine.preview(playlist, service, if (createNew && link == null) null else remoteId.trim(),
            switching = existingService != null).let { if (existingService != null) it.copy(ownCopy = true) else it }
        choice = if (preview?.remote == null) SyncChoice.AURALIS else if (preview?.merged != null) SyncChoice.MERGE else null
    } }
    // GlassDialog already scrolls its content. A second verticalScroll here gets infinite height.
    GlassAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = {
        Text(if (existingService == null) "Two-way sync" else "Choose a ${service.label} playlist")
    }, text = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PlaylistHeading(playlist)
            if (link != null) {
                Text("Linked to ${link.service.label} · ${status[playlist.id] ?: if (link.interrupted) "Review needed" else "Sync enabled"}")
                if (link.syncedAt > 0) Text("Last synced: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(link.syncedAt))}",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (existingService == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SyncService.entries.forEach { item -> FilterChip(selected = service == item, enabled = !busy && link == null,
                    onClick = { service = item; preview = null; choice = null; remoteId = ""; createNew = false }, label = { Text(item.label) }) }
            }
            if (existingService != null && preview == null) {
                if (candidates.isEmpty()) Text("Paste a link to a playlist you can edit.")
                candidates.forEach { item ->
                    val selected = !paste && remoteId == item.id
                    Surface(onClick = { paste = false; select(item.id) }, enabled = !busy,
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(.18f) else Color.White.copy(.08f),
                        shape = RoundedCornerShape(14.dp), contentColor = Color.White) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(7.dp))) {
                                if (!item.coverUrl.isNullOrBlank()) {
                                    ArtworkCard(url = item.coverUrl, fallbackTrack = item.tracks.firstOrNull(),
                                        modifier = Modifier.fillMaxSize(), cornerRadius = 7.dp,
                                        contentDescription = item.snapshot.title)
                                } else {
                                    PlaylistCoverArt(
                                        Playlist(id = item.id, title = item.snapshot.title, tracks = item.tracks),
                                        savedAlbums = emptyList(), cornerRadius = 7.dp
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(item.snapshot.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sample = item.tracks.take(3).joinToString(" · ") { it.title }
                                Text(sample.ifBlank { "Empty playlist" }, style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("${item.snapshot.ids.size} songs", style = MaterialTheme.typography.labelLarge)
                            RadioButton(selected, onClick = null)
                        }
                    }
                }
                if (!paste) TextButton(enabled = !busy, onClick = { paste = true; select("") }) { Text("Use a different playlist link") }
            } else if (link == null && existingService == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = createNew, enabled = !busy, onClick = { createNew = true; preview = null; choice = null }, label = { Text("Create private playlist") })
                    FilterChip(selected = !createNew, enabled = !busy, onClick = { createNew = false; preview = null; choice = null }, label = { Text("Link existing") })
                }
            }
            if ((existingService == null || preview == null) && paste && (!createNew || link != null)) OutlinedTextField(remoteId, ::select,
                label = { Text("${service.label} playlist link or ID") }, singleLine = true, enabled = !busy && link == null,
                modifier = Modifier.fillMaxWidth())
            if (preview == null) Text("Review changes before syncing. Nothing changes until you confirm.",
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(.75f))
            preview?.let { p ->
                HorizontalDivider()
                Text("Review changes", style = MaterialTheme.typography.titleMedium)
                if (existingService == null) Text("Auralis · ${p.localSnapshot.ids.size} songs")
                Text(p.remote?.let { "${service.label}: ${it.snapshot.title} · ${it.snapshot.ids.size} songs" }
                    ?: "A new private playlist will be created on ${service.label}.")
                if (p.unmatchedIds.isNotEmpty()) {
                    val missing = p.local.tracks.filter { it.id in p.unmatchedIds }.distinctBy { it.id }
                    Text("${missing.size} song${if (missing.size == 1) " isn't" else "s aren't"} on ${service.label}, so " +
                        "${if (missing.size == 1) "it stays" else "they stay"} in Auralis only and won't upload: " +
                        missing.take(5).joinToString { "‘${it.title}’" } + if (missing.size > 5) " and ${missing.size - 5} more." else ".",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (p.remote != null && (existingService == null || p.merged == null)) {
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
                    Text("${desired.ids.size} songs after sync · $added added, $removed removed on ${service.label}",
                        style = MaterialTheme.typography.bodySmall)
                    if (desired.description.isNotBlank()) Text(desired.description, style = MaterialTheme.typography.bodySmall)
                    val names = p.mapping.mapNotNull { (localId, remoteId) -> p.local.tracks.find { it.id == localId }?.let { remoteId to it.title } }.toMap() +
                        p.remote?.tracks.orEmpty().zip(p.remote?.snapshot?.ids.orEmpty()).associate { (track, id) -> id to track.title }
                    TextButton(onClick = { showSongs = !showSongs }) { Text(if (showSongs) "Hide songs" else "Show song order") }
                    if (showSongs) desired.ids.forEachIndexed { index, id ->
                        Text("${index + 1}. ${names[id] ?: id}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = {
            if (preview == null) Button(enabled = !busy && (createNew || remoteId.isNotBlank()), onClick = ::review) {
                Text(if (busy) "Checking…" else "Review changes")
            } else Button(enabled = choice != null && !busy, onClick = { perform {
            engine.apply(preview!!, choice!!)
            success?.invoke("Synced ${playlist.title}")
            onDismiss()
        } }) { Text(if (busy) "Syncing…" else if (link == null) "Enable two-way sync" else "Apply sync") } },
        dismissButton = { Row {
            if (link != null) TextButton(enabled = !busy, onClick = { engine.disable(playlist.id); onDismiss() }) { Text("Turn sync off") }
            TextButton(enabled = !busy, onClick = {
                if (existingService != null && preview != null) select(remoteId) else onBack()
            }) { Text(if (existingService != null) "Back" else "Close") }
        } })
}

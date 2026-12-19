package com.auralis.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.auralis.music.data.download.AuralisDownloadManager
import com.auralis.music.data.download.PlaylistDownloadCoordinator
import com.auralis.music.data.download.PlaylistDownloadJobEntity
import com.auralis.music.data.download.PlaylistDownloadStatus
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.TrackSource
import kotlinx.coroutines.launch

private val manager = AuralisDownloadManager
private val coordinator = PlaylistDownloadCoordinator

/** Only an explicit action invokes either download entry point on TV. */
@Composable
internal fun PlaylistDownloadAction(id: String, title: String, songs: List<Track>) {
    val context = LocalContext.current
    val jobs by coordinator.jobs.collectAsState()
    val saved by manager.downloadedTrackIds.collectAsState()
    val eligible = remember(songs) { songs.filter { it.source != TrackSource.LOCAL }.distinctBy { it.id } }
    if (eligible.isEmpty()) return
    val job = jobs[id]
    val complete = eligible.all { it.id in saved }
    var show by remember { mutableStateOf(false) }
    val running = job?.status == PlaylistDownloadStatus.DOWNLOADING.name
    ReleaseAction(
        when {
            running -> Icons.Default.Downloading
            complete -> Icons.Default.CheckCircle
            else -> Icons.Default.Download
        },
        when {
            running -> "Playlist download progress"
            complete -> "Playlist downloaded"
            else -> "Download playlist"
        }
    ) { show = true }
    if (show) {
        val remaining = eligible.count { it.id !in saved }
        val label = when {
            running -> "Cancel download"
            complete -> "Downloaded"
            else -> "Download $remaining songs"
        }
        DownloadDialog(
            title = title,
            description = if (running) "${eligible.size - remaining} of ${eligible.size} saved"
                else if (complete) "All songs are saved on this TV."
                else "Save $remaining songs on this TV for offline listening.",
            action = label, enabled = !complete,
            dismiss = { show = false }
        ) {
            if (running) coordinator.cancel(context, job.jobId)
            else coordinator.enqueue(context, id, title, eligible, askFirst = false)
            show = false
        }
    }
}

@Composable
internal fun TvSongDownloadMenu(song: Track, playlistId: String? = null, dismiss: () -> Unit) {
    val context = LocalContext.current
    val saved by manager.downloadedTrackIds.collectAsState()
    val active by manager.activeDownloads.collectAsState()
    val downloaded = song.id in saved
    val progress = active[song.id]
    val local = song.source == TrackSource.LOCAL
    val repository = LocalTvLibraryRepository.current
    var add by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    if (add && repository != null) {
        TvAddToPlaylistDialog(repository, song, dismiss)
        return
    }
    if (remove && repository != null && playlistId != null) {
        DownloadDialog(song.title, error ?: "Remove this song from the playlist?", "Remove song",
            enabled = !busy, dismiss = { if (!busy) remove = false }) {
            scope.launch {
                busy = true
                try { repository.removeTrackFromPlaylist(playlistId, song.id); dismiss() }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Could not remove song." }
                finally { busy = false }
            }
        }
        return
    }
    DownloadDialog(
        title = song.title,
        description = when {
            downloaded -> "Saved on this TV. Removing the offline copy keeps the song in your playlists."
            progress != null -> "Downloading · ${(progress * 100).toInt()}%"
            local -> "This is a local music file."
            else -> "Save this song on your TV for offline playback."
        },
        action = when {
            downloaded -> "Remove download"
            progress != null -> "Cancel download"
            else -> "Download song"
        },
        enabled = !local || downloaded,
        extra = {
            if (repository != null) {
                TvButton("Add to playlist", icon = Icons.Default.PlaylistAdd) { add = true }
                if (playlistId != null) TvButton("Remove from playlist", icon = Icons.Default.Delete) { remove = true }
            }
        },
        dismiss = dismiss
    ) {
        when {
            downloaded -> manager.removeDownload(song.id)
            progress != null -> manager.cancelActiveDownload(song.id)
            else -> manager.downloadTrack(song, context, askMetadata = false)
        }
        dismiss()
    }
}

@Composable
private fun DownloadDialog(
    title: String, description: String, action: String, enabled: Boolean = true,
    dismiss: () -> Unit, extra: @Composable () -> Unit = {}, confirm: () -> Unit
) {
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description)
                extra()
            }
        },
        confirmButton = {
            TvButton(action, Modifier.focusRequester(focus), enabled = enabled, onClick = confirm)
        },
        dismissButton = {
            TvButton("Back", if (enabled) Modifier else Modifier.focusRequester(focus), onClick = dismiss)
        },
        containerColor = Panel
    )
    LaunchedEffect(enabled) { focus.requestFocus() }
}

@Composable
internal fun TvDownloads(back: () -> Unit, play: (List<Track>, Int) -> Unit) {
    val context = LocalContext.current
    val tracks by manager.downloadedTracks.collectAsState()
    val active by manager.activeDownloads.collectAsState()
    val details by manager.activeTrackDetails.collectAsState()
    val jobs by coordinator.jobs.collectAsState()
    val focus = remember { FocusRequester() }
    var selectedTrack by remember { mutableStateOf<Track?>(null) }
    var selectedJob by remember { mutableStateOf<PlaylistDownloadJobEntity?>(null) }
    LaunchedEffect(Unit) {
        coordinator.init(context)
        manager.awaitInitialized(context)
        focus.requestFocus()
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Heading("Downloads")
                TvButton("Back", Modifier.focusRequester(focus), onClick = back)
            }
        }
        item {
            Text("${tracks.size} ${if (tracks.size == 1) "song" else "songs"} saved · Manual downloads only", color = Muted, fontSize = 14.sp)
        }
        if (jobs.isNotEmpty() || active.isNotEmpty()) {
            item { Text("Downloads in progress & playlists", color = Color.White, fontSize = 19.sp) }
            items(jobs.values.distinctBy { it.jobId }.sortedByDescending { it.createdAt }, key = { "job:" + it.jobId }) { job ->
                val count = remember(job.trackSnapshotJson) { coordinator.tracks(job).size }
                val savedCount = job.completedCount.coerceAtMost(count)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Frost).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(job.playlistName, color = Color.White, fontWeight = FontWeight.SemiBold)
                            val status = job.status.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
                            Text("$status · $savedCount/$count saved", color = Muted, fontSize = 13.sp)
                        }
                        when (job.status) {
                            PlaylistDownloadStatus.DOWNLOADING.name -> TvButton("Cancel") { coordinator.cancel(context, job.jobId) }
                            PlaylistDownloadStatus.COMPLETE.name, PlaylistDownloadStatus.ALREADY_DOWNLOADED.name -> Unit
                            else -> TvButton("Retry") { coordinator.retry(context, job.jobId) }
                        }
                        ActionIcon(Icons.Default.Delete, "Remove playlist downloads") { selectedJob = job }
                    }
                    if (count > 0 && job.status == PlaylistDownloadStatus.DOWNLOADING.name) {
                        LinearProgressIndicator(
                            progress = { savedCount.toFloat() / count },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                    }
                }
            }
            items(active.entries.toList(), key = { "active:" + it.key }) { (id, fraction) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Frost).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(details[id]?.title ?: "Song download", color = Color.White, maxLines = 1)
                        LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                    Text("${(fraction * 100).toInt()}%", color = Muted)
                    TvButton("Cancel") { manager.cancelActiveDownload(id) }
                }
            }
        }
        item { Text("Downloaded songs", color = Color.White, fontSize = 19.sp) }
        if (tracks.isEmpty()) item { Text("No songs saved on this TV yet.", color = Muted) }
        items(tracks, key = { "song:" + it.id }) { track ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                var focused by remember { mutableStateOf(false) }
                val ink = if (focused) Night else Color.White
                Row(Modifier.weight(1f).height(51.dp).clip(RoundedCornerShape(9.dp))
                    .background(if (focused) Color.White else Frost)
                    .onFocusChanged { focused = it.isFocused }
                    .clickable {
                        val index = tracks.indexOfFirst { it.id == track.id }
                        if (index >= 0) play(tracks, index)
                    }.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AsyncImage(track.thumbnail, null, Modifier.size(38.dp).clip(RoundedCornerShape(5.dp)),
                        contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f)) {
                        Text(track.title, color = ink, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, color = ink.copy(.72f), fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                ActionIcon(Icons.Default.Delete, "Remove download") { selectedTrack = track }
            }
        }
    }
    selectedTrack?.let { track ->
        DownloadDialog(track.title, "Remove this offline copy from the TV?", "Remove download",
            dismiss = { selectedTrack = null }) {
            manager.removeDownload(track.id)
            selectedTrack = null
        }
    }
    selectedJob?.let { job ->
        DownloadDialog(job.playlistName, "Remove the downloaded playlist copies from the TV?", "Remove downloads",
            dismiss = { selectedJob = null }) {
            coordinator.removePlaylistDownloads(context, job.jobId)
            selectedJob = null
        }
    }
}

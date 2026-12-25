package com.auralis.music.ui.library

import com.auralis.music.ui.player.playerStatusBarInsets
import com.auralis.music.ui.glass.ScrollHeaderBlur
import com.auralis.music.ui.glass.rememberScrollHeaderBlur
import com.auralis.music.ui.glass.scrollHeaderSource
import com.auralis.music.ui.components.rubberBandOverscroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

import com.auralis.music.data.download.DownloadTrackOrder
import com.auralis.music.data.download.downloadedFolderMembership
import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.download.AuralisDownloadManager
import com.auralis.music.data.download.PlaylistDownloadCoordinator
import com.auralis.music.data.download.PlaylistDownloadJobEntity
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.ArtworkCard
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicOnBackground
import com.auralis.music.ui.theme.dynamicOnSurface
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.dynamicSurface
import com.auralis.music.ui.components.bottomChromePadding

private data class DownloadFolderItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val totalCount: Int,
    val downloadedTracks: List<Track>,
    val status: String,
    val completedCount: Int,
    val failedCount: Int,
    val worthRetrying: Boolean = true,
    val jobId: String? = null,
    val coverUrl: String? = null,
    /** The library playlist this folder downloads, so its card shows that playlist's own cover. */
    val playlist: Playlist? = null,
    val isAllSongs: Boolean = false,
    val isIndividualSongs: Boolean = false,
    val currentDownloadId: String? = null,
    val currentDownloadTitle: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadedHubView(
    downloadedTracks: List<Track>,
    downloadedJobs: List<PlaylistDownloadJobEntity>,
    userPlaylists: List<Playlist>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onOpenFolder: (Playlist) -> Unit,
    onPlayTracks: (Track, List<Track>) -> Unit,
    onDeleteJob: (String) -> Unit,
    onRetryJob: (String) -> Unit,
    onClearAllDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    downloadTrackOrders: Map<String, List<String>> = emptyMap()
) {
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    var jobToDelete by remember { mutableStateOf<String?>(null) }

    // A download keeps the song list from when it started, so songs added to the playlist later
    // were never fetched and its folder read as complete, 2 songs short.
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    androidx.compose.runtime.LaunchedEffect(downloadedJobs, userPlaylists) {
        downloadedJobs.filter { it.status == "COMPLETE" && it.offlineEnabled }.forEach { job ->
            val playlist = userPlaylists.firstOrNull { it.id == job.playlistId } ?: return@forEach
            val saved = PlaylistDownloadCoordinator.tracks(job).mapTo(mutableSetOf()) { it.id }
            val current = playlist.tracks.filterNot { it.id.startsWith("unavailable:") }
            if (current.mapTo(mutableSetOf()) { it.id } != saved) {
                PlaylistDownloadCoordinator.enqueue(appContext, job.playlistId, playlist.title, current, askFirst = false)
            }
        }
    }

    val orderedDownloads = remember(downloadedTracks, downloadTrackOrders) {
        DownloadTrackOrder.apply(downloadedTracks, downloadTrackOrders["smart_downloaded_all"])
    }

    val individualIds by AuralisDownloadManager.individualDownloadIds.collectAsState()
    // Build the list of folders from verified live downloads, not historical job counts.
    val folders = remember(downloadedTracks, downloadedJobs, userPlaylists, downloadTrackOrders, individualIds) {
        val list = mutableListOf<DownloadFolderItem>()
        val accountedTrackIds = mutableSetOf<String>()
        val downloadedIds = downloadedTracks.mapTo(mutableSetOf()) { it.id }
        val downloadedById = downloadedTracks.associateBy { it.id }

        // 1. Jobs from PlaylistDownloadCoordinator, newest first by when they started. Jobs arrive
        // by last update, which made folders swap places every time one finished a song.
        for (job in downloadedJobs.sortedWith(compareByDescending<PlaylistDownloadJobEntity> { it.createdAt }.thenBy { it.jobId })) {
            val allTracks = PlaylistDownloadCoordinator.tracks(job)
            val membership = downloadedFolderMembership(
                allTracks.map { it.id }, PlaylistDownloadCoordinator.results(job),
                downloadedIds, individualIds, job.status == "DOWNLOADING" || job.status == PlaylistDownloadCoordinator.PAUSED
            )
            val downloadedForJob = allTracks.filter { track ->
                track.id in membership.downloadedIds
            }.map { downloadedById[it.id] ?: it }

            val notOnYouTube = PlaylistDownloadCoordinator.results(job).count { AuralisDownloadManager.isNotOnYouTubeError(it.error) }
            if (membership.visible) {
                // Every downloaded song of this playlist belongs to it, even before the job has
                // recorded its result: a song is saved a moment before the job copies it to the
                // public folder and records it, and in that gap it showed up as a one-song
                // "Individual Songs" folder that flashed in and out for every track.
                accountedTrackIds.addAll(membership.accountedIds)
                val originalPlaylist = userPlaylists.firstOrNull {
                    it.id == job.playlistId || it.title.equals(job.playlistName, ignoreCase = true)
                }
                val resolvedCoverUrl = if (downloadedForJob.any { it.thumbnail == com.auralis.music.data.download.DownloadArtworkPolicy.HIDDEN }) {
                    downloadedForJob.firstOrNull { it.thumbnail.isNotBlank() && it.thumbnail != com.auralis.music.data.download.DownloadArtworkPolicy.HIDDEN }?.thumbnail
                        ?: com.auralis.music.data.download.DownloadArtworkPolicy.HIDDEN
                } else originalPlaylist?.coverUrl?.takeIf { it.isNotBlank() }

                list.add(
                    DownloadFolderItem(
                        id = job.jobId,
                        title = job.playlistName,
                        subtitle = when (job.status) {
                            "DOWNLOADING" -> str(R.string.downloading_x_of_x_songs, downloadedForJob.size, allTracks.size)
                            PlaylistDownloadCoordinator.PAUSED -> str(R.string.paused_x_of_x_songs, downloadedForJob.size, allTracks.size)
                            "PARTIAL_FAILURE" -> when {
                                notOnYouTube == 0 -> str(R.string.x_of_x_downloaded_x_failed, downloadedForJob.size, allTracks.size, job.failedCount)
                                notOnYouTube >= job.failedCount -> str(R.string.x_of_x_downloaded_x_not_on_youtube, downloadedForJob.size, allTracks.size, notOnYouTube)
                                else -> str(R.string.x_of_x_downloaded_x_failed_x_not_on_youtube, downloadedForJob.size, allTracks.size, job.failedCount - notOnYouTube, notOnYouTube)
                            }
                            else -> "${downloadedForJob.size} songs â€¢ Offline"
                        },
                        totalCount = allTracks.size,
                        downloadedTracks = DownloadTrackOrder.apply(
                            downloadedForJob, downloadTrackOrders["smart_downloaded_folder_${job.jobId}"]),
                        status = job.status,
                        completedCount = downloadedForJob.size,
                        failedCount = job.failedCount,
                        worthRetrying = job.failedCount > notOnYouTube,
                        jobId = job.jobId,
                        coverUrl = resolvedCoverUrl,
                        playlist = originalPlaylist,
                        currentDownloadId = job.currentTrackId,
                        currentDownloadTitle = allTracks.firstOrNull { it.id == job.currentTrackId }?.title
                    )
                )
            }
        }

        // 2. Individual downloads (tracks not belonging to any downloaded playlist folder)
        val individualTracks = downloadedTracks.filter { it.id !in accountedTrackIds }
        if (individualTracks.isNotEmpty()) {
            list.add(
                DownloadFolderItem(
                    id = "individual_downloads",
                    title = str(R.string.individual_songs),
                    subtitle = str(R.string.x_songs_downloaded_directly, individualTracks.size),
                    totalCount = individualTracks.size,
                    downloadedTracks = DownloadTrackOrder.apply(
                        individualTracks, downloadTrackOrders["smart_downloaded_folder_individual_downloads"]),
                    status = "COMPLETE",
                    completedCount = individualTracks.size,
                    failedCount = 0,
                    jobId = null,
                    coverUrl = null,
                    isIndividualSongs = true
                )
            )
        }

        list
    }

    val filteredFolders = remember(folders, searchQuery) {
        if (searchQuery.isBlank()) folders
        else folders.filter {
            it.title.contains(searchQuery, ignoreCase = true) ||
                it.downloadedTracks.any { track ->
                    track.title.contains(searchQuery, ignoreCase = true) ||
                        track.artist.contains(searchQuery, ignoreCase = true)
                }
        }
    }

    // Like the other pages, it paints its own colour behind the status bar: left to the strip,
    // that showed whichever page drew last, a lighter band above this one.
    com.auralis.music.ui.glass.OptionalGlassPage(
        background = MaterialTheme.dynamicBackground,
        accent = MaterialTheme.dynamicPrimary,
        modifier = modifier.fillMaxSize().background(MaterialTheme.dynamicBackground)
    ) {
    val headerBlur = rememberScrollHeaderBlur()
    val floatHeader = headerBlur != null &&
        (downloadedTracks.isNotEmpty() || downloadedJobs.any { it.status == "DOWNLOADING" })
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(132.dp) }
    val header: @Composable () -> Unit = {
        Column(Modifier.onSizeChanged { size -> headerHeight = with(density) { size.height.toDp() } }) {
            com.auralis.music.ui.glass.PageHeading(
                title = str(R.string.downloaded),
                onBack = onBack,
                subtitle = str(R.string.x_offline_songs_x_folders, downloadedTracks.size, folders.size)
            ) {
                // Search Toggle
                IconButton(onClick = {
                    isSearchActive = !isSearchActive
                    if (!isSearchActive) searchQuery = ""
                }) {
                    Icon(
                        imageVector = if (isSearchActive) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = str(R.string.search),
                        tint = MaterialTheme.dynamicOnBackground
                    )
                }

                // Overflow Menu (Clear All)
                var showMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = str(R.string.options),
                            tint = MaterialTheme.dynamicOnBackground
                        )
                    }
                    com.auralis.music.ui.components.AuralisDropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        // Every playlist download at once: Pause while any runs, Resume while any waits.
                        val anyRunning = downloadedJobs.any { it.status == "DOWNLOADING" && !it.cancelRequested }
                        val anyPaused = downloadedJobs.any { it.status == PlaylistDownloadCoordinator.PAUSED }
                        if (anyRunning || anyPaused) {
                            DropdownMenuItem(
                                text = { Text(str(if (anyRunning) R.string.pause_downloads else R.string.resume_downloads)) },
                                leadingIcon = { Icon(if (anyRunning) Icons.Default.Pause else Icons.Default.Download, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    if (anyRunning) PlaylistDownloadCoordinator.pauseAll(appContext)
                                    else PlaylistDownloadCoordinator.resumeAll(appContext)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(str(R.string.clear_all_downloads), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            },
                            onClick = {
                                showMenu = false
                                showClearDialog = true
                            }
                        )
                    }
                }
            
            }

            if (isSearchActive) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(str(R.string.search_folders_or_tracks), color = MaterialTheme.dynamicOnSurface.copy(alpha = 0.6f)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.dynamicPrimary,
                        unfocusedBorderColor = MaterialTheme.dynamicPrimary.copy(alpha = 0.3f),
                        focusedContainerColor = MaterialTheme.dynamicSurface,
                        unfocusedContainerColor = MaterialTheme.dynamicSurface,
                        focusedTextColor = MaterialTheme.dynamicOnSurface,
                        unfocusedTextColor = MaterialTheme.dynamicOnSurface
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }
    }
    Box(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(playerStatusBarInsets)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!floatHeader) header()

            // â”€â”€ EMPTY STATE â”€â”€
            if (downloadedTracks.isEmpty() && downloadedJobs.none { it.status == "DOWNLOADING" || it.status == PlaylistDownloadCoordinator.PAUSED }) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = MaterialTheme.dynamicPrimary.copy(alpha = 0.7f),
                            modifier = Modifier.size(64.dp)
                        )
                        Text(
                            text = str(R.string.no_offline_downloads_yet),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.dynamicOnBackground
                        )
                        Text(
                            text = str(R.string.download_your_favorite_playlists_and_son),
                            fontSize = 13.sp,
                            color = MaterialTheme.dynamicOnBackground.copy(alpha = 0.6f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                // Play follows the device-wide shuffle switch; Shuffle turns it on and plays.
                val shuffleControl = com.auralis.music.ui.player.LocalShuffleControl.current
                fun playAll(list: List<Track>) {
                    if (shuffleControl != null) shuffleControl.playAll(list, onPlayTracks)
                    else list.firstOrNull()?.let { onPlayTracks(it, list) }
                }
                fun shufflePlay(list: List<Track>) {
                    if (shuffleControl != null) shuffleControl.shufflePlay(list, onPlayTracks)
                    else list.shuffled().firstOrNull()?.let { onPlayTracks(it, list) }
                }
                val downloadsScroll = rememberLazyListState()
                LazyColumn(
                    state = downloadsScroll,
                    contentPadding = bottomChromePadding(start = 16.dp, end = 16.dp, top = if (floatHeader) headerHeight else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize().scrollHeaderSource(headerBlur.takeIf { floatHeader })
                        .rubberBandOverscroll(downloadsScroll)
                ) {
                    // â”€â”€ QUICK PLAY BANNER: ALL DOWNLOADED SONGS â”€â”€
                    if (searchQuery.isBlank() && downloadedTracks.isNotEmpty()) {
                        item(key = "all_downloaded_banner") {
                            AllDownloadedSongsCard(
                                totalTracks = downloadedTracks.size,
                                onPlayAll = { playAll(orderedDownloads) },
                                onShuffle = { shufflePlay(orderedDownloads) },
                                onClick = {
                                    onOpenFolder(
                                        Playlist(
                                            id = "smart_downloaded_all",
                                            title = str(R.string.all_downloaded_songs),
                                            description = str(R.string.x_offline_songs, downloadedTracks.size),
                                            coverUrl = null,
                                            tracks = orderedDownloads
                                        )
                                    )
                                }
                            )
                        }
                    }

                    // â”€â”€ SECTION HEADER: FOLDERS & PLAYLISTS â”€â”€
                    if (filteredFolders.isNotEmpty()) {
                        item(key = "folders_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.dynamicPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(R.string.downloaded_folders_x, filteredFolders.size),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.dynamicOnBackground.copy(alpha = 0.85f)
                                )
                            }
                        }

                        // â”€â”€ FOLDER ITEMS â”€â”€
                        items(filteredFolders, key = { it.id }) { folder ->
                            FolderCardItem(
                                folder = folder,
                                onClick = {
                                    onOpenFolder(
                                        Playlist(
                                            id = "smart_downloaded_folder_${folder.id}",
                                            title = folder.title,
                                            description = "${folder.downloadedTracks.size} of ${folder.totalCount} offline songs",
                                            coverUrl = folder.coverUrl,
                                            tracks = folder.downloadedTracks
                                        )
                                    )
                                },
                                onPlayAll = { playAll(folder.downloadedTracks) },
                                onShuffle = { shufflePlay(folder.downloadedTracks) },
                                onRetry = {
                                    folder.jobId?.let { onRetryJob(it) }
                                },
                                onDelete = {
                                    folder.jobId?.let { jobToDelete = it }
                                },
                                onPause = { folder.jobId?.let { PlaylistDownloadCoordinator.pause(appContext, it) } },
                                onResume = { folder.jobId?.let { PlaylistDownloadCoordinator.retry(appContext, it) } }
                            )
                        }
                    }
                }
            }
        }
        if (floatHeader) {
            ScrollHeaderBlur(headerBlur, MaterialTheme.dynamicBackground, headerHeight = headerHeight)
            header()
        }
    }

    }

    // â”€â”€ CLEAR ALL DOWNLOADS DIALOG â”€â”€
    if (showClearDialog) {
        val anyRunning = downloadedJobs.any { it.status == "DOWNLOADING" }
        com.auralis.music.ui.components.AuralisConfirmDialog(
            title = if (anyRunning) str(R.string.playlist_still_downloading) else str(R.string.clear_all_downloads_2),
            message = if (anyRunning) str(R.string.stop_all_or_keep_downloading) else str(R.string.this_will_remove_all_downloaded_offline),
            confirmLabel = if (anyRunning) str(R.string.stop_and_delete) else str(R.string.clear_all),
            dismissLabel = if (anyRunning) str(R.string.keep_downloading) else null,
            onDismiss = { showClearDialog = false },
            onConfirm = {
                        showClearDialog = false
                        onClearAllDownloads()
                    },
        )
    }

    // â”€â”€ DELETE SINGLE PLAYLIST FOLDER DIALOG â”€â”€
    jobToDelete?.let { jobId ->
        // Still downloading: say so, and name the two outcomes instead of Delete / Cancel.
        val running = downloadedJobs.firstOrNull { it.jobId == jobId }?.status == "DOWNLOADING"
        com.auralis.music.ui.components.AuralisConfirmDialog(
            title = if (running) str(R.string.playlist_still_downloading) else str(R.string.delete_playlist_downloads),
            message = if (running) str(R.string.stop_or_keep_downloading) else str(R.string.remove_downloaded_tracks_for_this_playli),
            confirmLabel = if (running) str(R.string.stop_and_delete) else str(R.string.delete),
            dismissLabel = if (running) str(R.string.keep_downloading) else null,
            onDismiss = { jobToDelete = null },
            onConfirm = {
                        onDeleteJob(jobId)
                        jobToDelete = null
                    },
        )
    }
}

@Composable
private fun AllDownloadedSongsCard(
    totalTracks: Int,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onClick: () -> Unit
) {
    val gradientBrush = Brush.horizontalGradient(
        colors = listOf(
            MaterialTheme.dynamicPrimary.copy(alpha = 0.22f),
            MaterialTheme.dynamicSurface.copy(alpha = 0.85f)
        )
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.dynamicPrimary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.dynamicSurface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradientBrush)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.dynamicPrimary.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CloudDone,
                        contentDescription = null,
                        tint = MaterialTheme.dynamicPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.all_downloaded_songs),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.dynamicOnBackground
                    )
                    Text(
                        text = str(R.string.x_offline_songs_available, totalTracks),
                        fontSize = 12.sp,
                        color = MaterialTheme.dynamicOnBackground.copy(alpha = 0.65f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    IconButton(
                        onClick = onShuffle,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.dynamicPrimary.copy(alpha = 0.15f))
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = str(R.string.shuffle),
                            tint = MaterialTheme.dynamicPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = onPlayAll,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.dynamicPrimary)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = str(R.string.play_all),
                            tint = MaterialTheme.dynamicSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderCardItem(
    folder: DownloadFolderItem,
    onClick: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {}
) {
    val art = com.auralis.music.ui.theme.rememberArtworkOpeningSource("download:${folder.id}")
    val displayArt = folder.coverUrl
        ?: folder.downloadedTracks.firstOrNull { it.thumbnail.isNotBlank() && it.thumbnail != com.auralis.music.data.download.DownloadArtworkPolicy.HIDDEN }?.thumbnail
    var showMenu by remember { mutableStateOf(false) }
    val isDownloading = folder.status == "DOWNLOADING"
    val isPaused = folder.status == PlaylistDownloadCoordinator.PAUSED
    val isFailedOrPartial = folder.status in setOf("PARTIAL_FAILURE", "FAILED")

    val infiniteTransition = rememberInfiniteTransition(label = "downloadingSpin")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "rotation"
    )

    val gradientBrush = Brush.horizontalGradient(
        colors = listOf(
            MaterialTheme.dynamicPrimary.copy(alpha = 0.12f),
            MaterialTheme.dynamicSurface.copy(alpha = 0.85f)
        )
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = 1.dp,
                color = if (isDownloading) MaterialTheme.dynamicPrimary.copy(alpha = 0.55f)
                else MaterialTheme.dynamicPrimary.copy(alpha = 0.20f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable {
                if (folder.playlist != null || !displayArt.isNullOrBlank()) {
                    val key = com.auralis.music.ui.theme.playlistArtworkKey("smart_downloaded_folder_${folder.id}")
                    art.start(key, 10.dp) {
                        if (folder.playlist != null) {
                            PlaylistCoverArt(folder.playlist, emptyList(), 0.dp, crossfade = false)
                        } else {
                            ArtworkCard(displayArt, Modifier.fillMaxSize(), cornerRadius = 0.dp, crossfade = false)
                        }
                    }
                }
                onClick()
            },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.dynamicSurface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradientBrush)
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // â”€â”€ FOLDER ARTWORK / ICON â”€â”€
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .then(art.modifier)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.dynamicPrimary.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        // A playlist's folder wears the playlist's cover from the first moment, as its
                        // page shows it, not the art of whichever songs have finished so far.
                        if (folder.playlist != null || !displayArt.isNullOrBlank()) {
                            if (folder.playlist != null) {
                                PlaylistCoverArt(folder.playlist, savedAlbums = emptyList(), cornerRadius = 10.dp)
                            } else ArtworkCard(
                                url = displayArt,
                                contentDescription = folder.title,
                                modifier = Modifier.fillMaxSize()
                            )
                            // Folder Badge Overlay
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(20.dp)
                                    .clip(RoundedCornerShape(topStart = 6.dp))
                                    .background(MaterialTheme.dynamicSurface.copy(alpha = 0.90f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.dynamicPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        } else {
                            Icon(
                                imageVector = if (folder.isIndividualSongs) Icons.Default.MusicNote else Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.dynamicPrimary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    // â”€â”€ FOLDER TITLE & SUBTITLE â”€â”€
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.title,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.dynamicOnBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = folder.subtitle,
                            fontSize = 12.sp,
                            color = if (isFailedOrPartial && folder.worthRetrying) MaterialTheme.colorScheme.error
                            else if (isDownloading) MaterialTheme.dynamicPrimary
                            else MaterialTheme.dynamicOnBackground.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // â”€â”€ STATUS INDICATOR OR RETRY â”€â”€
                    if (isDownloading) {
                        Icon(
                            imageVector = Icons.Default.Sync,
                            contentDescription = str(R.string.downloading),
                            tint = MaterialTheme.dynamicPrimary,
                            modifier = Modifier
                                .size(22.dp)
                                .rotate(rotation)
                        )
                    } else if (isFailedOrPartial && folder.worthRetrying && folder.jobId != null) {
                        IconButton(onClick = onRetry, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = str(R.string.retry),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // â”€â”€ OVERFLOW MENU â”€â”€
                    Box {
                        IconButton(onClick = { showMenu = true }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = str(R.string.folder_options),
                                tint = MaterialTheme.dynamicOnBackground.copy(alpha = 0.7f),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        com.auralis.music.ui.components.AuralisDropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(str(R.string.play_all)) },
                                leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onPlayAll()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(str(R.string.shuffle)) },
                                leadingIcon = { Icon(Icons.Default.Shuffle, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onShuffle()
                                }
                            )
                            if (isDownloading && folder.jobId != null) {
                                DropdownMenuItem(
                                    text = { Text(str(R.string.pause_download)) },
                                    leadingIcon = { Icon(Icons.Default.Pause, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onPause()
                                    }
                                )
                            }
                            if (isPaused && folder.jobId != null) {
                                DropdownMenuItem(
                                    text = { Text(str(R.string.resume_download)) },
                                    leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onResume()
                                    }
                                )
                            }
                            if (isFailedOrPartial && folder.jobId != null) {
                                DropdownMenuItem(
                                    text = { Text(str(R.string.retry_download)) },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onRetry()
                                    }
                                )
                            }
                            if (folder.jobId != null) {
                                DropdownMenuItem(
                                    text = { Text(str(R.string.delete_downloads), color = MaterialTheme.colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        showMenu = false
                                        onDelete()
                                    }
                                )
                            }
                        }
                    }
                }

                // â”€â”€ LIVE PROGRESS BAR (if currently downloading) â”€â”€
                if ((isDownloading || isPaused) && folder.totalCount > 0) {
                    if (isDownloading && folder.currentDownloadTitle != null) {
                        val transfers by AuralisDownloadManager.activeDownloads.collectAsState()
                        val transfer = transfers[folder.currentDownloadId] ?: 0f
                        val percent = (((transfer - 0.15f) / 0.8f).coerceIn(0f, 1f) * 100).toInt()
                        Text(
                            text = "${folder.currentDownloadTitle} · $percent%",
                            fontSize = 11.sp,
                            color = MaterialTheme.dynamicOnBackground.copy(alpha = 0.7f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    val progress = (folder.completedCount.toFloat() / folder.totalCount.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.dynamicPrimary,
                        trackColor = MaterialTheme.dynamicPrimary.copy(alpha = 0.15f)
                    )
                }
            }
        }
    }
}

package com.auralis.music.ui.components

import com.auralis.music.ui.i18n.Strings

import com.auralis.music.ui.i18n.str

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.network.AlbumMetadataResolver
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.launch

data class SongPresentationActions(
    val openAmbient: (Track) -> Unit,
    val openLyrics: (Track) -> Unit,
    /** Lyrics for this song are on screen right now, so the menu offers to hide them. */
    val isLyricsShown: (Track) -> Boolean = { false },
    val hideLyrics: (Track) -> Unit = {},
    /** Ambient mode and lyrics only make sense for the song that is playing. */
    val isNowPlaying: (Track) -> Boolean = { false },
    val openListenTogether: ((Track) -> Unit)? = null
)

val LocalSongPresentationActions = staticCompositionLocalOf<SongPresentationActions?> { null }

/** Song ratings, playback actions, and the playlist picker share the same menu host. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackOptionsMenu(
    track: Track,
    isFavorite: Boolean,
    userPlaylists: List<Playlist>,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onRemoveFromQueue: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onStartRadio: (() -> Unit)? = null,
    onPinToSpeedDial: (() -> Unit)? = null,
    isPinned: Boolean = false,
    onGoToArtist: ((String) -> Unit)? = null,
    onGoToAlbum: ((albumId: String?, albumTitle: String, albumArtist: String?, albumArt: String?) -> Unit)? = null,
    onAddToPlaylist: (Playlist) -> Unit,
    onCreatePlaylistAndAdd: (String) -> Unit,
    isInListenTogetherRoom: Boolean = false,
    onRecommendToRoom: ((Track) -> Unit)? = null,
    onDismiss: () -> Unit,
    queueReferenceStyle: Boolean = false,
    sheetState: SheetState? = null,
    sheetBackground: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val presentationActions = LocalSongPresentationActions.current
    val platform = LocalPlatformActions.current
    val coroutineScope = rememberCoroutineScope()
    val dynamicSurface = MaterialTheme.colorScheme.surface
    val dynamicPrimary = MaterialTheme.colorScheme.primary
    // The sheet always sits on the song's own colour field (the immersive player's backdrop,
    // built from this song's cover); the cards are translucent so it reads through them.
    val background: @Composable () -> Unit = sheetBackground ?: { CoverSheetBackground(track.thumbnail) }
    // Long-pressed in liquid glass mode: the small glass menu pops from the song instead.
    val glassAnchor = rememberContextMenuAnchor()
    val desktopMenu = LocalTrackContextMenu.current
    val optionsHost = LocalOptionsSheetHost.current
    var useGlassMenu by remember(glassAnchor, desktopMenu, optionsHost) {
        mutableStateOf(optionsHost == null && (glassAnchor != null || desktopMenu != null))
    }

    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showArtistPicker by remember(track.id) { mutableStateOf(false) }
    val creditedArtists = remember(track.artist) {
        com.auralis.music.domain.recommendations.SimilarSeedPlanner.splitArtistCredit(track.artist)
    }
    fun viewArtist() {
        if (onGoToArtist == null) return
        if (creditedArtists.size > 1) {
            showArtistPicker = true
        } else {
            onGoToArtist(creditedArtists.firstOrNull() ?: track.artist)
            onDismiss()
        }
    }
    fun selectArtist(name: String) {
        onGoToArtist?.invoke(name)
        onDismiss()
    }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    val ratings = LocalSongRatings.current
    val liked = ratings?.liked?.contains(track.id) ?: isFavorite
    var localIsFavorite by remember(track.id, liked) { mutableStateOf(liked) }
    val disliked = ratings?.disliked?.contains(track.id) == true
    var localIsPinned by remember(track.id, isPinned) { mutableStateOf(isPinned) }

    // Authentic Album Resolution (Apple Music / iTunes query for true parent album)
    val cachedAlbum = remember(track.id, track.title, track.artist) {
                AlbumMetadataResolver.getCached(track.title, track.artist, track.album)
    }
    val isRedundantTrackAlbum = remember(track.album, track.title) {
        AlbumMetadataResolver.needsResolving(track.album, track.title)
    }

    val initialAlbumName = when {
        !isRedundantTrackAlbum && !track.album.isNullOrBlank() -> track.album
        cachedAlbum != null && !cachedAlbum.albumTitle.isNullOrBlank() && !cachedAlbum.isSingle -> cachedAlbum.albumTitle
        else -> null
    }
    val initialAlbumId = when {
        !isRedundantTrackAlbum && !track.albumId.isNullOrBlank() -> track.albumId
        cachedAlbum != null && !cachedAlbum.albumId.isNullOrBlank() && !cachedAlbum.isSingle -> cachedAlbum.albumId
        else -> null
    }

    var resolvedAlbumName by remember(track.id) { mutableStateOf(initialAlbumName) }
    var resolvedAlbumId by remember(track.id) { mutableStateOf(initialAlbumId) }
    var resolvedArtistName by remember(track.id) { mutableStateOf(cachedAlbum?.artistName) }
    var resolvedAlbumArt by remember(track.id) { mutableStateOf(cachedAlbum?.albumArt) }
    // Whether the album lookup has finished (or wasn't needed), and whether it found a single.
    var albumLookupDone by remember(track.id) { mutableStateOf(initialAlbumName != null && initialAlbumId != null) }
    var isKnownSingle by remember(track.id) { mutableStateOf(cachedAlbum?.isSingle == true) }

    LaunchedEffect(track.id, track.title, track.artist, track.album) {
        if (resolvedAlbumName.isNullOrBlank() || resolvedAlbumId.isNullOrBlank() ||
            AlbumMetadataResolver.isRedundantOrSingle(resolvedAlbumName, track.title)) {
            val resolved = AlbumMetadataResolver.resolveAlbum(
                trackTitle = track.title,
                artistName = track.artist,
                knownAlbum = track.album
            )
            if (resolved?.isSingle == true) isKnownSingle = true
            if (resolved != null && !resolved.albumTitle.isNullOrBlank() && !resolved.isSingle) {
                val keepExistingTitle = !isRedundantTrackAlbum && !track.album.isNullOrBlank()
                if (!keepExistingTitle || resolved.albumTitle.contains(track.album!!, ignoreCase = true) || track.album!!.contains(resolved.albumTitle, ignoreCase = true)) {
                    resolvedAlbumName = resolved.albumTitle
                }
                resolvedAlbumId = resolved.albumId
                resolvedArtistName = resolved.artistName
                resolvedAlbumArt = resolved.albumArt
            }
        }
        if (resolvedAlbumName.isNullOrBlank() && AlbumMetadataResolver.needsResolving(track.album, track.title)) {
            // No parent album found. Ask YouTube Music which release this exact video belongs to
            // when the track arrived without one (radio, queue restore); iTunes often doesn't list
            // the song at all, so "nothing found" there proves nothing.
            val release = if (track.album.isNullOrBlank()) runCatching {
                com.auralis.music.data.network.InnerTubeClient().getQueue(listOf(track.id)).firstOrNull()
            }.getOrNull() else null
            val releaseTitle = release?.album ?: track.album
            when {
                releaseTitle.isNullOrBlank() -> Unit
                // A release named after the song is the song's own single.
                AlbumMetadataResolver.isRedundantOrSingle(releaseTitle, track.title) -> isKnownSingle = true
                !AlbumMetadataResolver.isCompilation(releaseTitle) && release?.albumId != null -> {
                    resolvedAlbumName = releaseTitle
                    resolvedAlbumId = release.albumId
                }
            }
        }
        albumLookupDone = true
    }

    // null = no real album. Never a placeholder: "Album" used to be opened as a search for an
    // album literally called "Album", showing some unrelated record.
    val displayAlbum: String? = resolvedAlbumName
        ?: track.album.takeIf { !it.isNullOrBlank() && !AlbumMetadataResolver.isRedundantOrSingle(it, track.title) }

    fun shareTrack() {
        platform.shareText(
            subject = track.title,
            text = "Listen to '${track.title}' by ${track.artist} on Auralis Music\nhttps://music.youtube.com/watch?v=${track.id}\n\nDownload Auralis App: https://auralis-self-nu.vercel.app/",
            chooserTitle = str(Strings.share_track)
        )
    }

    fun toggleFavorite() {
        val newFav = !localIsFavorite
        localIsFavorite = newFav
        if (ratings != null) ratings.like(track, newFav) else onToggleFavorite()
    }

    fun toggleDislike() {
        if (ratings == null) return
        if (!disliked) localIsFavorite = false
        ratings.toggleDislike(track)
    }

    fun togglePin() {
        val nextPinned = !localIsPinned
        localIsPinned = nextPinned
        val msg = if (nextPinned) str(Strings.pinned_to_speed_dial) else str(Strings.unpinned_from_speed_dial)
        platform.showMessage(msg)
        onPinToSpeedDial?.invoke()
    }

    fun openAlbum() {
        val albumTitle = displayAlbum ?: return
        val targetAlbumId = resolvedAlbumId
            ?: track.albumId.takeIf { !AlbumMetadataResolver.isRedundantOrSingle(track.album, track.title) }
        onGoToAlbum?.invoke(
            targetAlbumId,
            albumTitle,
            resolvedArtistName ?: track.artist,
            resolvedAlbumArt ?: track.thumbnail
        )
    }

    if (useGlassMenu && !showPlaylistPicker && (glassAnchor != null || desktopMenu != null)) {
        val download = platform.songDownloadStatus(track.id)
        val isDownloaded = download == SongDownloadStatus.AVAILABLE
        val isDownloading = download == SongDownloadStatus.DOWNLOADING
        val glassItems = buildList {
            add(GlassMenuItem(str(Strings.play_next), Icons.AutoMirrored.Filled.PlaylistPlay) { onPlayNext() })
            add(GlassMenuItem(str(Strings.add_to_queue), Icons.AutoMirrored.Filled.QueueMusic) { onAddToQueue() })
            if (onRemoveFromQueue != null) {
                add(GlassMenuItem(str(Strings.remove_from_queue), Icons.Default.RemoveCircleOutline) { onRemoveFromQueue() })
            }
            if (onRemoveFromPlaylist != null) {
                add(GlassMenuItem(
                    str(Strings.remove_from_playlist),
                    Icons.Default.DeleteOutline,
                    tint = MaterialTheme.colorScheme.error
                ) { onRemoveFromPlaylist() })
            }
            // Hands over to the regular sheet's playlist picker.
            add(GlassMenuItem(str(Strings.add_to_playlist), Icons.AutoMirrored.Filled.PlaylistAdd, dismisses = false) {
                showPlaylistPicker = true
                useGlassMenu = desktopMenu != null
            })
            add(GlassMenuItem(if (localIsFavorite) str(Strings.unlike) else str(Strings.like),
                if (localIsFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                tint = if (localIsFavorite) Color(0xFFFF698A) else null) { toggleFavorite() })
            if (ratings != null) add(GlassMenuItem(if (disliked) "Undo dislike" else "Dislike",
                Icons.Default.ThumbDown, tint = if (disliked) Color(0xFFFF947D) else null) { toggleDislike() })
            add(GlassMenuItem(
                if (isDownloaded) str(Strings.remove_download) else if (isDownloading) str(Strings.downloading_2) else str(Strings.download),
                if (isDownloaded) Icons.Default.DownloadDone else if (isDownloading) Icons.Default.CloudDownload else Icons.Default.Download,
                tint = if (isDownloaded) Color(0xFF4CAF50) else null
            ) {
                if (isDownloaded) platform.removeDownload(track.id) else platform.downloadTrack(track)
            })
            add(GlassMenuItem(str(Strings.view_album), Icons.Default.Album, enabled = displayAlbum != null) { openAlbum() })
            add(GlassMenuItem(str(Strings.view_artist), Icons.Default.Person,
                enabled = onGoToArtist != null, dismisses = false) { viewArtist() })
            if (!queueReferenceStyle) {
                add(GlassMenuItem(
                    if (localIsPinned) str(Strings.unpin_from_speed_dial) else str(Strings.pin_to_speed_dial),
                    if (localIsPinned) Icons.Default.PushPin else Icons.Default.Add
                ) { togglePin() })
            }
            presentationActions?.takeIf { it.isNowPlaying(track) }?.let { actions ->
                actions.openListenTogether?.let { open ->
                    add(GlassMenuItem(str(Strings.listen_together), Icons.Default.Groups) { open(track) })
                }
                add(GlassMenuItem(str(Strings.ambient_mode), Icons.Default.Fullscreen) { actions.openAmbient(track) })
                val lyricsShown = actions.isLyricsShown(track)
                add(GlassMenuItem(str(if (lyricsShown) Strings.hide_lyrics else Strings.show_lyrics), Icons.Default.Lyrics) {
                    if (lyricsShown) actions.hideLyrics(track) else actions.openLyrics(track)
                })
            }
            if (isInListenTogetherRoom && onRecommendToRoom != null) {
                add(GlassMenuItem(str(Strings.add_to_room_queue), Icons.Default.Group) { onRecommendToRoom(track) })
            }
            add(GlassMenuItem(str(Strings.share), Icons.Default.Share) { shareTrack() })
        }
        val page = if (showArtistPicker) {
            listOf(GlassMenuItem(str(Strings.back), Icons.AutoMirrored.Filled.ArrowBack, dismisses = false) {
                showArtistPicker = false
            }) + creditedArtists.map { name ->
                GlassMenuItem(name, Icons.Default.Person, dismisses = false) { selectArtist(name) }
            }
        } else glassItems
        if (desktopMenu != null) {
            desktopMenu(page, background, onDismiss)
        } else if (glassAnchor != null) {
            GlassContextMenu(anchor = glassAnchor, items = page, onDismiss = onDismiss)
        }
    } else CoverSheetTheme {

    com.auralis.music.ui.components.OptionsModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CoverSheetFloor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = modifier
    ) {
        val compactMenu = LocalOptionsSheetInMenu.current
        val actionCardColor = if (compactMenu) Color.Transparent else Color.White.copy(alpha = .08f)
        val actionShape = RoundedCornerShape(if (compactMenu) 10.dp else 16.dp)
        val menuWidth = if (compactMenu) Modifier.width(CompactPlaylistPickerWidth)
            else Modifier.fillMaxWidth()
        Box(modifier = menuWidth) {
        // The colour field fills the sheet behind the content; the sheet's shape clips it.
        Box(modifier = Modifier.matchParentSize()) { background() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = if (compactMenu) 10.dp else 20.dp)
        ) {
            // ── DRAG HANDLE ── (not in the Windows menu)
            if (!com.auralis.music.ui.components.LocalOptionsSheetInMenu.current) Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f))
                )
            }

            if (showArtistPicker) {
                Box(Modifier.fillMaxWidth().height(36.dp)) {
                    IconButton(onClick = { showArtistPicker = false },
                        modifier = Modifier.align(Alignment.CenterStart).size(36.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, str(Strings.back), Modifier.size(17.dp))
                    }
                    Text(str(Strings.choose_artist), Modifier.align(Alignment.Center).padding(horizontal = 38.dp),
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .12f))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(creditedArtists) { name ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = { selectArtist(name) })
                            .heightIn(min = 42.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Person, null, Modifier.size(18.dp))
                            Text(name, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp).alpha(.6f))
                        }
                    }
                }
            } else if (!showPlaylistPicker) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (compactMenu) 4.dp else 0.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkCard(
                        url = track.thumbnail,
                        modifier = Modifier
                            .size(if (compactMenu) 50.dp else 54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(10.dp)),
                        cornerRadius = 10.dp,
                        sizeToConstraints = compactMenu,
                        contentDescription = track.title
                    )

                    Spacer(modifier = Modifier.width(if (compactMenu) 10.dp else 14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = track.artist.ifBlank { str(Strings.unknown_artist) },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    modifier = Modifier.padding(top = 5.dp, bottom = if (compactMenu) 8.dp else 14.dp)
                )

                // ── SCROLLABLE ACTIONS CONTENT ──
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(if (compactMenu) 2.dp else 10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RatingButton(if (localIsFavorite) str(Strings.liked) else str(Strings.like),
                            if (localIsFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            localIsFavorite, Color(0xFFFF698A)) { toggleFavorite() }
                        RatingButton(if (disliked) "Disliked" else "Dislike", Icons.Default.ThumbDown,
                            disliked, Color(0xFFFF947D), enabled = ratings != null) { toggleDislike() }
                    }
                    TrackOptionRow(Icons.AutoMirrored.Filled.PlaylistAdd, str(Strings.add_to_playlist)) {
                        showPlaylistPicker = true
                    }
                    TrackOptionRow(Icons.AutoMirrored.Filled.PlaylistPlay, str(Strings.play_next)) {
                        onPlayNext()
                        onDismiss()
                    }

                    // ── GROUP 1: ADD TO QUEUE ──
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(actionCardColor)
                    ) {
                        TrackOptionRow(
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            title = str(Strings.add_to_queue),
                            subtitle = str(Strings.add_to_the_bottom_of_your_queue),
                            onClick = {
                                onAddToQueue()
                                onDismiss()
                            }
                        )

                        if (onRemoveFromQueue != null) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            TrackOptionRow(
                                icon = Icons.Default.RemoveCircleOutline,
                                title = str(Strings.remove_from_queue),
                                subtitle = str(Strings.take_this_song_out_of_up_next),
                                onClick = {
                                    onRemoveFromQueue()
                                    onDismiss()
                                }
                            )
                        }
                    }

                    // ── GROUP 2: PIN TO SPEED DIAL ──
                    if (!queueReferenceStyle) Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(actionCardColor)
                    ) {
                        TrackOptionRow(
                            icon = if (localIsPinned) Icons.Default.PushPin else Icons.Default.Add,
                            title = if (localIsPinned) str(Strings.unpin_from_speed_dial) else str(Strings.pin_to_speed_dial),
                            subtitle = null,
                            onClick = {
                                onDismiss()
                                togglePin()
                            }
                        )
                    }

                    TrackOptionRow(Icons.Default.Share, str(Strings.share)) {
                        shareTrack()
                        onDismiss()
                    }

                    // ── GROUP 3B: REMOVE FROM PLAYLIST (WHEN IN PLAYLIST CONTEXT) ──
                    if (onRemoveFromPlaylist != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(actionShape)
                                .background(actionCardColor)
                        ) {
                            TrackOptionRow(
                                icon = Icons.Default.DeleteOutline,
                                title = str(Strings.remove_from_playlist),
                                subtitle = str(Strings.take_this_song_out_of_this_playlist),
                                iconTint = MaterialTheme.colorScheme.error,
                                titleColor = MaterialTheme.colorScheme.error,
                                onClick = {
                                    onRemoveFromPlaylist()
                                    onDismiss()
                                }
                            )
                        }
                    }

                    // ── GROUP 4: DOWNLOAD ──
                    presentationActions?.takeIf { it.isNowPlaying(track) }?.let { actions ->
                        Column(Modifier.fillMaxWidth().clip(actionShape).background(actionCardColor)) {
                            actions.openListenTogether?.let { open ->
                                TrackOptionRow(icon = Icons.Default.Groups, title = str(Strings.listen_together), subtitle = null,
                                    onClick = { onDismiss(); open(track) })
                            }
                            TrackOptionRow(icon = Icons.Default.Fullscreen, title = str(Strings.ambient_mode), subtitle = null,
                                onClick = { onDismiss(); actions.openAmbient(track) })
                            val lyricsShown = actions.isLyricsShown(track)
                            TrackOptionRow(icon = Icons.Default.Lyrics, title = str(if (lyricsShown) Strings.hide_lyrics else Strings.show_lyrics), subtitle = null,
                                onClick = { onDismiss(); if (lyricsShown) actions.hideLyrics(track) else actions.openLyrics(track) })
                        }
                    }

                    val download = platform.songDownloadStatus(track.id)
                    val isDownloaded = download == SongDownloadStatus.AVAILABLE
                    val isDownloading = download == SongDownloadStatus.DOWNLOADING

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(actionCardColor)
                    ) {
                        TrackOptionRow(
                            icon = if (isDownloaded) Icons.Default.DownloadDone else if (isDownloading) Icons.Default.CloudDownload else Icons.Default.Download,
                            title = if (isDownloaded) str(Strings.remove_download) else if (isDownloading) str(Strings.downloading_2) else str(Strings.download),
                            subtitle = if (isDownloaded) str(Strings.downloaded_to_device) else if (isDownloading) str(Strings.saving_for_offline_playback) else str(Strings.make_available_for_offline_playback),
                            iconTint = if (isDownloaded) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                            titleColor = if (isDownloaded) Color(0xFF4CAF50) else MaterialTheme.colorScheme.onSurface,
                            onClick = {
                                if (isDownloaded) {
                                    platform.removeDownload(track.id)
                                } else {
                                    platform.downloadTrack(track)
                                }
                                onDismiss()
                            }
                        )
                    }

                    // ── GROUP 5: VIEW ARTIST, VIEW ALBUM ──
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(actionCardColor)
                    ) {
                        TrackOptionRow(
                            icon = Icons.Default.Person,
                            title = str(Strings.view_artist),
                            subtitle = track.artist.ifBlank { str(Strings.unknown_artist) },
                            enabled = onGoToArtist != null,
                            onClick = { viewArtist() }
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        TrackOptionRow(
                            icon = Icons.Default.Album,
                            title = str(Strings.view_album),
                            subtitle = displayAlbum ?: when {
                                !albumLookupDone -> str(Strings.finding_album)
                                isKnownSingle -> str(Strings.single_not_part_of_an_album)
                                else -> str(Strings.no_album_for_this_song)
                            },
                            enabled = displayAlbum != null,
                            onClick = {
                                if (displayAlbum == null) return@TrackOptionRow
                                openAlbum()
                                onDismiss()
                            }
                        )
                    }

                    // ── GROUP 6: LISTEN TOGETHER (IF IN ROOM) ──
                    if (isInListenTogetherRoom && onRecommendToRoom != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(actionShape)
                                .background(actionCardColor)
                        ) {
                            TrackOptionRow(
                                icon = Icons.Default.Group,
                                title = str(Strings.add_to_room_queue),
                                subtitle = str(Strings.adds_it_for_everyone_or_asks_the_host_fi),
                                onClick = {
                                    onRecommendToRoom(track)
                                    onDismiss()
                                }
                            )
                        }
                    }

                    if (!com.auralis.music.ui.components.LocalOptionsSheetInMenu.current) Spacer(modifier = Modifier.height(18.dp))
                }
            } else if (compactMenu) {
                CompactPlaylistPicker(
                    playlists = userPlaylists,
                    onBack = { showPlaylistPicker = false },
                    onCreate = { showCreatePlaylistDialog = true },
                    isAdded = { playlist -> playlist.tracks.any { it.id == track.id } },
                    onAdd = { playlist ->
                        onAddToPlaylist(playlist)
                        showPlaylistPicker = false
                        onDismiss()
                    }
                )
            } else {
                // ── PLAYLIST PICKER VIEW ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { showPlaylistPicker = false }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = str(Strings.back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = str(Strings.save_to_playlist),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(onClick = { showCreatePlaylistDialog = true }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = str(Strings.new_playlist),
                            tint = dynamicPrimary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (userPlaylists.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = str(Strings.no_custom_playlists_yet),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = { showCreatePlaylistDialog = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = dynamicPrimary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(str(Strings.create_playlist), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(userPlaylists, key = { it.id }) { playlist ->
                            val alreadyInPlaylist = playlist.tracks.any { it.id == track.id }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (alreadyInPlaylist) {
                                            platform.showPill(str(Strings.already_in_x, playlist.title))
                                        } else {
                                            onAddToPlaylist(playlist)
                                            showPlaylistPicker = false
                                            onDismiss()
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkCard(
                                    url = playlist.coverUrl ?: playlist.tracks.firstOrNull()?.thumbnail,
                                    modifier = Modifier.size(42.dp),
                                    cornerRadius = 8.dp,
                                    contentDescription = playlist.title
                                )
                                Spacer(modifier = Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = str(Strings.x_songs, playlist.tracks.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                    )
                                }
                                Icon(
                                    imageVector = if (alreadyInPlaylist) Icons.Default.Check else Icons.Default.Add,
                                    contentDescription = if (alreadyInPlaylist) str(Strings.already_in_playlist) else str(Strings.add),
                                    tint = if (alreadyInPlaylist) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                if (!com.auralis.music.ui.components.LocalOptionsSheetInMenu.current) Spacer(modifier = Modifier.height(16.dp))
            }
        }
        }
    }
    }

    // ── CREATE PLAYLIST DIALOG ──
    val playlistCreator = com.auralis.music.ui.library.LocalPlaylistCreation.current
    if (showCreatePlaylistDialog && playlistCreator != null) {
        LaunchedEffect(Unit) {
            showCreatePlaylistDialog = false
            playlistCreator(com.auralis.music.ui.library.PlaylistCreationRequest(listOf(track))); onDismiss()
        }
    } else if (showCreatePlaylistDialog) {
        DesktopAlertDialog(
            onDismissRequest = {
                showCreatePlaylistDialog = false
                newPlaylistName = ""
            },
            title = {
                Text(str(Strings.new_playlist), fontWeight = FontWeight.Bold)
            },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    label = { Text(str(Strings.playlist_name)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = dynamicPrimary,
                        focusedLabelColor = dynamicPrimary
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            onCreatePlaylistAndAdd(newPlaylistName.trim())
                            newPlaylistName = ""
                            showCreatePlaylistDialog = false
                            showPlaylistPicker = false
                            onDismiss()
                        }
                    },
                    enabled = newPlaylistName.isNotBlank()
                ) {
                    Text(str(Strings.create_add), fontWeight = FontWeight.Bold, color = dynamicPrimary)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showCreatePlaylistDialog = false
                    newPlaylistName = ""
                }) {
                    Text(str(Strings.cancel))
                }
            },
            containerColor = dynamicSurface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun RowScope.RatingButton(
    label: String, icon: ImageVector, selected: Boolean, accent: Color,
    enabled: Boolean = true, onClick: () -> Unit
) {
    val tint = if (selected) accent else Color.White
    Row(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(11.dp))
        .background(if (selected) accent.copy(alpha = .14f) else Color.White.copy(alpha = .08f))
        .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
        .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        SoftSwapIcon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Text(label, color = tint, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TrackOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    if (com.auralis.music.ui.components.LocalOptionsSheetInMenu.current) {
        com.auralis.music.ui.components.CompactOptionRow(icon, title, iconTint, titleColor, enabled,
            detail = subtitle.takeIf { icon == Icons.Default.Person || icon == Icons.Default.Album },
            onClick = onClick)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

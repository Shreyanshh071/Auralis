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
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.PlaylistResult

/**
 * YouTube Music & Spotify style Modal Bottom Sheet for Album / Single Options,
 * matching Image 2 reference pixel-for-pixel:
 * - Handle bar
 * - Artwork, Title, Subtitle (Album • Artist / Single • Artist), Favorite heart
 * - Quick Action Buttons: Shuffle and Share
 * - Action Group 1: Play next, Add to queue, Add to playlist
 * - Action Group 2: Pin to Speed dial
 * - Action Group 3: Download
 * - Action Group 4: View artist
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumOptionsMenu(
    album: PlaylistResult,
    isSingleOrEp: Boolean = false,
    isFavorite: Boolean,
    userPlaylists: List<Playlist>,
    onToggleFavorite: () -> Unit,
    onShuffle: () -> Unit,
    onShare: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: (Playlist) -> Unit,
    onCreatePlaylistAndAdd: (String) -> Unit,
    onPinToSpeedDial: () -> Unit,
    isPinned: Boolean = false,
    onDownload: () -> Unit,
    onViewArtist: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    sheetState: SheetState? = null,
    modifier: Modifier = Modifier
) {
    val platform = LocalPlatformActions.current
    val dynamicSurface = MaterialTheme.colorScheme.surface
    val dynamicPrimary = MaterialTheme.colorScheme.primary
    // The sheet sits on the album cover's own colour field; cards are translucent over it.
    val actionCardColor = Color.White.copy(alpha = 0.08f)
    // Long-pressed in liquid glass mode: the small glass menu pops from the album instead.
    val glassAnchor = rememberContextMenuAnchor()
    val optionsHost = LocalOptionsSheetHost.current
    var useGlassMenu by remember(glassAnchor, optionsHost) {
        mutableStateOf(optionsHost == null && glassAnchor != null)
    }

    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }
    var localIsFavorite by remember(isFavorite) { mutableStateOf(isFavorite) }
    var localIsPinned by remember(isPinned) { mutableStateOf(isPinned) }

    if (useGlassMenu && glassAnchor != null) {
        val items = buildList {
            add(GlassMenuItem(str(Strings.play_next), Icons.AutoMirrored.Filled.QueueMusic) { onPlayNext() })
            add(GlassMenuItem(str(Strings.add_to_queue), Icons.AutoMirrored.Filled.QueueMusic) { onAddToQueue() })
            add(GlassMenuItem(str(Strings.shuffle), Icons.Default.Shuffle) { onShuffle() })
            add(GlassMenuItem(str(Strings.add_to_playlist), Icons.AutoMirrored.Filled.PlaylistAdd) { onCreatePlaylistAndAdd(album.title) })
            // Hands over to the regular sheet's playlist picker.
            add(GlassMenuItem(str(Strings.add_to_other_playlist), Icons.Default.Add, dismisses = false) {
                showPlaylistPicker = true
                useGlassMenu = false
            })
            add(GlassMenuItem(
                if (localIsFavorite) str(Strings.remove_from_library) else str(Strings.add_to_library),
                if (localIsFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                tint = if (localIsFavorite) Color(0xFFFF4081) else null
            ) {
                val newFav = !localIsFavorite
                localIsFavorite = newFav
                onToggleFavorite()
                platform.showMessage(if (newFav) str(Strings.saved_to_library) else str(Strings.removed_from_library))
            })
            add(GlassMenuItem(
                if (localIsPinned) str(Strings.unpin_from_speed_dial) else str(Strings.pin_to_speed_dial),
                if (localIsPinned) Icons.Default.PushPin else Icons.Default.Add
            ) {
                localIsPinned = !localIsPinned
                onPinToSpeedDial()
            })
            add(GlassMenuItem(str(Strings.download), Icons.Default.Download) { onDownload() })
            if (!album.author.isNullOrBlank() && onViewArtist != null) {
                add(GlassMenuItem(str(Strings.view_artist), Icons.Default.Person) { onViewArtist() })
            }
            add(GlassMenuItem(str(Strings.share), Icons.Default.Share) { onShare() })
        }
        GlassContextMenu(anchor = glassAnchor, items = items, onDismiss = onDismiss)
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
        val rowColor = if (compactMenu) Color.Transparent else actionCardColor
        val actionShape = RoundedCornerShape(if (compactMenu) 10.dp else 16.dp)
        val menuWidth = if (compactMenu && showPlaylistPicker) Modifier.width(CompactPlaylistPickerWidth)
            else Modifier.fillMaxWidth()
        Box(modifier = menuWidth) {
        // The album cover's own colours fill the sheet behind its content.
        Box(modifier = Modifier.matchParentSize()) { CoverSheetBackground(album.thumbnail) }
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

            if (!showPlaylistPicker) {
                // ── HEADER ROW (Artwork, Title, Subtitle, Favorite Heart) ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkCard(
                        url = album.thumbnail,
                        modifier = Modifier
                            .size(if (compactMenu) 42.dp else 54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), RoundedCornerShape(10.dp)),
                        cornerRadius = 10.dp,
                        sizeToConstraints = compactMenu,
                        contentDescription = album.title
                    )

                    Spacer(modifier = Modifier.width(if (compactMenu) 10.dp else 14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = album.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        val typePrefix = if (isSingleOrEp) str(Strings.single) else str(Strings.album)
                        val artistName = album.author ?: ""
                        val subtitle = if (artistName.isNotBlank()) "$typePrefix • $artistName" else typePrefix
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = {
                            val newFav = !localIsFavorite
                            localIsFavorite = newFav
                            onToggleFavorite()
                            platform.showMessage(if (newFav) str(Strings.saved_to_library) else str(Strings.removed_from_library))
                        },
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(
                            imageVector = if (localIsFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = if (localIsFavorite) str(Strings.saved) else str(Strings.save),
                            tint = if (localIsFavorite) Color(0xFFFF4081) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                            modifier = Modifier.size(24.dp)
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
                    // ── QUICK ACTIONS ROW: SHUFFLE & SHARE PILLS ──
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Shuffle Pill
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (compactMenu) 40.dp else 48.dp)
                                .clip(actionShape)
                                .background(actionCardColor)
                                .clickable {
                                    onShuffle()
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = str(Strings.shuffle),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(if (compactMenu) 17.dp else 20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(Strings.shuffle),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = if (compactMenu) 14.sp else 15.sp
                                )
                            }
                        }

                        // Share Pill
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(if (compactMenu) 40.dp else 48.dp)
                                .clip(actionShape)
                                .background(actionCardColor)
                                .clickable {
                                    onShare()
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = str(Strings.share),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(if (compactMenu) 17.dp else 20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(Strings.share),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = if (compactMenu) 14.sp else 15.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    // ── GROUP 1: PLAY NEXT, ADD TO QUEUE, ADD TO PLAYLIST ──
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(rowColor)
                    ) {
                        AlbumOptionRow(
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            title = str(Strings.play_next),
                            subtitle = str(Strings.add_to_the_top_of_your_queue),
                            onClick = {
                                onPlayNext()
                                onDismiss()
                            }
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        AlbumOptionRow(
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            title = str(Strings.add_to_queue),
                            subtitle = str(Strings.add_to_the_bottom_of_your_queue),
                            onClick = {
                                onAddToQueue()
                                onDismiss()
                            }
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        AlbumOptionRow(
                            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                            title = str(Strings.add_to_playlist),
                            subtitle = str(Strings.directly_add_album_playlist_to_library),
                            onClick = {
                                onCreatePlaylistAndAdd(album.title)
                                onDismiss()
                            }
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        AlbumOptionRow(
                            icon = Icons.Default.Add,
                            title = str(Strings.add_to_other_playlist),
                            subtitle = str(Strings.add_album_tracks_to_an_existing_playlist),
                            onClick = {
                                showPlaylistPicker = true
                            }
                        )
                    }

                    // ── GROUP 2: PIN TO SPEED DIAL ──
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(rowColor)
                    ) {
                        AlbumOptionRow(
                            icon = if (localIsPinned) Icons.Default.PushPin else Icons.Default.Add,
                            title = if (localIsPinned) str(Strings.unpin_from_speed_dial) else str(Strings.pin_to_speed_dial),
                            subtitle = if (localIsPinned) str(Strings.remove_from_home_speed_dial) else str(Strings.add_to_home_speed_dial),
                            onClick = {
                                localIsPinned = !localIsPinned
                                onPinToSpeedDial()
                            }
                        )
                    }

                    // ── GROUP 3: DOWNLOAD ──
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(actionShape)
                            .background(rowColor)
                    ) {
                        AlbumOptionRow(
                            icon = Icons.Default.Download,
                            title = str(Strings.download),
                            subtitle = str(Strings.make_available_for_offline_playback),
                            onClick = {
                                onDownload()
                                onDismiss()
                            }
                        )
                    }

                    // ── GROUP 4: VIEW ARTIST ──
                    val artistName = album.author
                    if (!artistName.isNullOrBlank() && onViewArtist != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(actionShape)
                                .background(rowColor)
                        ) {
                            AlbumOptionRow(
                                icon = Icons.Default.Person,
                                title = str(Strings.view_artist),
                                subtitle = artistName,
                                onClick = {
                                    onViewArtist()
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
                        text = str(Strings.add_album_to_playlist),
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
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onAddToPlaylist(playlist)
                                        showPlaylistPicker = false
                                        onDismiss()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ArtworkCard(
                                    url = playlist.coverUrl,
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

    val playlistCreator = com.auralis.music.ui.library.LocalPlaylistCreation.current
    if (showCreatePlaylistDialog && playlistCreator != null) {
        LaunchedEffect(Unit) {
            showCreatePlaylistDialog = false
            playlistCreator(com.auralis.music.ui.library.PlaylistCreationRequest(onCreated = { onAddToPlaylist(it); onDismiss() }))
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
private fun AlbumOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit
) {
    if (com.auralis.music.ui.components.LocalOptionsSheetInMenu.current) {
        com.auralis.music.ui.components.CompactOptionRow(icon, title, MaterialTheme.colorScheme.onSurface.copy(alpha = .9f),
            MaterialTheme.colorScheme.onSurface, detail = subtitle.takeIf { icon == Icons.Default.Person }, onClick = onClick)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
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

package com.auralis.music.ui.library

import com.auralis.music.ui.glass.ScrollHeaderBlur
import com.auralis.music.ui.glass.frostInset
import com.auralis.music.ui.glass.rememberScrollHeaderBlur
import com.auralis.music.ui.glass.scrollHeaderSource

import com.auralis.music.ui.glass.clipToBoundsBelowStatusBar

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.CheckCircle
import com.auralis.music.ui.components.contextMenuAnchor
import com.auralis.music.ui.components.tapMenuAnchor
import com.auralis.music.ui.components.captureForTap
import com.auralis.music.ui.components.GlassContextMenu
import com.auralis.music.ui.components.GlassMenuItem
import com.auralis.music.ui.components.AuralisRefreshBox
import com.auralis.music.ui.components.rubberBandOverscroll
import com.auralis.music.ui.i18n.str

import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import com.auralis.music.data.download.DownloadTrackOrder
import com.auralis.music.ui.components.LocalTrackSwipeNeighborMotion
import com.auralis.music.ui.components.ProvideTrackSwipeNeighborMotion
import com.auralis.music.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.components.smoothScrollToTop
import com.auralis.music.ui.theme.AuralisDuration
import com.auralis.music.ui.theme.AuralisEasing
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.theme.auralisDetailBackwardEnter
import com.auralis.music.ui.theme.auralisDetailBackwardExit
import com.auralis.music.ui.theme.auralisDetailForwardEnter
import com.auralis.music.ui.theme.auralisDetailForwardExit
import com.auralis.music.ui.theme.detailPageTransition
import com.auralis.music.ui.theme.LocalDetailArtworkMotion
import com.auralis.music.ui.theme.artistArtworkKey
import com.auralis.music.ui.theme.detailArtworkArrival
import com.auralis.music.ui.theme.playlistArtworkKey
import com.auralis.music.ui.theme.rememberArtworkOpeningSource
import com.auralis.music.ui.theme.auralisNavigationEnter
import com.auralis.music.ui.theme.auralisNavigationExit
import com.auralis.music.ui.theme.dynamicOnBackground
import com.auralis.music.ui.theme.motionTween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import com.auralis.music.ui.glass.underStatusBar
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.ui.unit.Dp
import com.auralis.music.ui.components.LiquidGlassPageHeader
import com.auralis.music.ui.components.LiquidGlassPageTitle
import com.auralis.music.ui.components.rememberPageHeaderGlass
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Pause
import com.auralis.music.ui.glass.LiquidGlassContext
import com.auralis.music.ui.glass.liquidGlass
import com.auralis.music.ui.glass.rememberDetailHeaderBackdrop
import com.auralis.music.ui.glass.liquidGlassDialog
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.isActive
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.SavedAlbum
import com.auralis.music.domain.model.SavedArtist
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.ArtworkCard
import com.auralis.music.ui.components.EqualizerBars
import com.auralis.music.ui.components.TrackOptionsMenu
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.theme.AuralisPrimary
import com.auralis.music.ui.theme.AuralisSurfaceElevated
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.dynamicSurface
import com.auralis.music.ui.viewmodel.LibraryFilter
import com.auralis.music.ui.viewmodel.LibraryUiState
import com.auralis.music.ui.viewmodel.SmartCollectionType
import com.auralis.music.ui.components.bottomChromePadding
import java.util.Locale

val CREAM_ICON_COLOR: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
val CARD_DARK_BG: Color @Composable get() = MaterialTheme.dynamicSurface
val LIME_TEXT: Color @Composable get() = MaterialTheme.dynamicPrimary

internal fun sortedPlaylistTracks(tracks: List<Track>, sortOption: PlaylistSortOption): List<Track> =
    when (sortOption) {
        PlaylistSortOption.CUSTOM -> tracks
        PlaylistSortOption.NEWEST -> tracks.reversed()
        PlaylistSortOption.OLDEST -> tracks
        PlaylistSortOption.ALPHABETICAL -> tracks.sortedBy { it.title.lowercase() }
        PlaylistSortOption.BY_ARTIST -> tracks.sortedBy { it.artist.lowercase() }
    }

enum class PlaylistSortOption(val label: String) {
    CUSTOM("Custom order"),
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    ALPHABETICAL("Alphabetical (A-Z)"),
    BY_ARTIST("Artist (A-Z)")
}

internal fun sortLibraryPlaylists(
    playlists: List<Playlist>,
    order: String,
    recentPlayedAtByTrackId: Map<String, Long>
): List<Playlist> {
    val byTitle = compareBy<Playlist> { it.title.lowercase(Locale.ROOT) }.thenBy { it.id }
    return when (order) {
        "Recently played" -> playlists.sortedWith(
            compareByDescending<Playlist> { playlist ->
                playlist.tracks.maxOfOrNull { recentPlayedAtByTrackId[it.id] ?: 0L } ?: 0L
            }.then(byTitle)
        )
        "Alphabetical (A to Z)" -> playlists.sortedWith(byTitle)
        "Alphabetical (Z to A)" -> playlists.sortedWith(byTitle.reversed())
        "Track count" -> playlists.sortedWith(
            compareByDescending<Playlist> { it.tracks.size }.then(byTitle)
        )
        else -> playlists.sortedWith(
            compareByDescending<Playlist> { it.createdAt }.then(byTitle)
        )
    }
}

private fun smartCollectionTypeFor(id: String): SmartCollectionType? = when (id) {
    "smart_liked" -> SmartCollectionType.LIKED
    "smart_downloaded" -> SmartCollectionType.DOWNLOADED
    "smart_top_50" -> SmartCollectionType.MY_TOP_50
    "smart_weekly_most" -> SmartCollectionType.WEEKLY_MOST
    "smart_monthly_most" -> SmartCollectionType.MONTHLY_MOST
    "smart_cached" -> SmartCollectionType.CACHED
    else -> null
}

private fun isRemovableMostPlayedPlaylist(id: String) =
    id == "smart_top_50" || id == "smart_weekly_most" || id == "smart_monthly_most"

/**
 * Pure Jetpack Compose Library Screen with top App Bar (Library title, History, Listen Together, Profile),
 * "Date added ↓" sorting bar, Grid vs List toggle, Search filtering, 2-column grid or single-column list of Liked default playlist
 * + user & synced playlists with 4-cover collages, and bottom right floating '+' button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    uiState: LibraryUiState,
    onRefresh: suspend () -> Unit = {},
    currentTrackId: String?,
    isPlaying: Boolean,
    userName: String = "You",
    userAvatarUrl: String? = null,
    onFilterSelect: (LibraryFilter) -> Unit = {},
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlaylistSelect: (Playlist?) -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onFavoriteToggle: (Track) -> Unit,
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    onRemoveFromPlaylist: (String, String) -> Unit = { _, _ -> },
    onImportYouTubePlaylist: (String) -> Unit = {},
    onImportSpotifyPlaylist: (String) -> Unit = {},
    onExportBackup: suspend () -> String = { "" },
    onImportBackup: (String) -> Unit = {},
    onSmartCollectionClick: (SmartCollectionType) -> Unit = {},
    onSortChange: (String) -> Unit = {},
    onToggleGridView: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenListenTogether: () -> Unit = {},
    onSyncPlaylist: (Playlist) -> Unit = {},
    onEditPlaylist: (String, String, String?, String?) -> Unit = { _, _, _, _ -> },
    onAddToQueue: (List<Track>) -> Unit = {},
    onPlayNext: (Track) -> Unit = {},
    onAddToQueueTrack: (Track) -> Unit = {},
    onStartRadio: (Track) -> Unit = {},
    onOpenArtist: (Artist) -> Unit = {},
    onOpenAlbum: ((com.auralis.music.domain.model.PlaylistResult) -> Unit)? = null,
    isInListenTogetherRoom: Boolean = false,
    onRecommendToRoom: ((Track) -> Unit)? = null,
    onReorderPlaylistTracks: ((String, Int, Int) -> Unit)? = null,
    onSetPlaylistOrder: ((String, List<Track>) -> Unit)? = null,
    isExternalCreateDialogOpen: Boolean = false,
    onCloseExternalCreateDialog: () -> Unit = {},
    onCloseSmartCollection: () -> Unit = {},
    onDeletePlaylistJob: (String) -> Unit = {},
    onRetryPlaylistJob: (String) -> Unit = {},
    isTrackPinned: ((String) -> Boolean)? = null,
    onPinTrackToSpeedDial: ((Track) -> Unit)? = null,
    floatingHeaderState: com.auralis.music.ui.components.LiquidGlassHeaderPageState? = null,
    /** No network: [uiState] already holds only downloads; empty collections are hidden too. */
    isOffline: Boolean = false,
    modifier: Modifier = Modifier,
    animateDetailNavigation: Boolean = true
) {
    val appearanceContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val appearanceStore = remember {
        com.auralis.music.data.datastore.AppearanceSettingsDataStore(appearanceContext)
    }
    val appearanceScope = rememberCoroutineScope()
    fun removePlaylist(id: String) {
        if (isRemovableMostPlayedPlaylist(id)) {
            appearanceScope.launch { appearanceStore.hideMostPlayedPlaylist(id) }
        } else {
            onDeletePlaylist(id)
        }
    }
    val themePrimary = MaterialTheme.colorScheme.primary
    var isGridView by remember { mutableStateOf(uiState.isGridView) }
    var layoutSwitchedAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(isExternalCreateDialogOpen) {
        if (isExternalCreateDialogOpen) {
            showCreateDialog = true
            onCloseExternalCreateDialog()
        }
    }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectedTrackForMenu by remember { mutableStateOf<Track?>(null) }
    var selectedPlaylistForMenu by remember { mutableStateOf<Playlist?>(null) }

    val likedPlaylist = remember(uiState.favorites) {
        Playlist(
            id = "smart_liked",
            title = str(R.string.liked),
            description = str(R.string.auto_saved_tracks),
            tracks = uiState.favorites,
            createdAt = Long.MAX_VALUE
        )
    }
    val downloadedPlaylist = remember(uiState.downloadedTracks) {
        Playlist(
            id = "smart_downloaded",
            title = str(R.string.downloaded),
            description = "${uiState.downloadedTracks.size} offline songs",
            tracks = uiState.downloadedTracks,
            createdAt = Long.MAX_VALUE - 1
        )
    }
    val activeDownloads by com.auralis.music.data.download.AuralisDownloadManager.activeDownloads.collectAsState()
    val isJobDownloading = activeDownloads.isNotEmpty() || uiState.downloadedJobs.any { it.status == "DOWNLOADING" }
    val hasDownloads = uiState.downloadedTracks.isNotEmpty() || isJobDownloading
    val top50Playlist = remember(uiState.top50Tracks) {
        Playlist(
            id = "smart_top_50",
            title = str(R.string.top_most_played),
            description = str(R.string.your_most_played_tracks),
            tracks = uiState.top50Tracks,
            createdAt = Long.MAX_VALUE - 2
        )
    }
    val weeklyMostPlaylist = remember(uiState.weeklyMostTracks) {
        Playlist(
            id = "smart_weekly_most",
            title = str(R.string.weekly_most_played),
            description = str(R.string.most_played_in_the_last_7_days),
            tracks = uiState.weeklyMostTracks,
            createdAt = Long.MAX_VALUE - 4
        )
    }
    val monthlyMostPlaylist = remember(uiState.monthlyMostTracks) {
        Playlist(
            id = "smart_monthly_most",
            title = str(R.string.monthly_most_played),
            description = str(R.string.most_played_in_the_last_30_days),
            tracks = uiState.monthlyMostTracks,
            createdAt = Long.MAX_VALUE - 5
        )
    }
    val cachedPlaylist = remember(uiState.cachedTracks) {
        Playlist(
            id = "smart_cached",
            title = str(R.string.cached_streamed),
            description = str(R.string.locally_buffered_tracks),
            tracks = uiState.cachedTracks,
            createdAt = Long.MAX_VALUE - 3
        )
    }

    val artworkMotion = LocalDetailArtworkMotion.current
    val reducedArtworkMotion = LocalReducedMotion.current
    val closePlaylist: () -> Unit = {
        if (!reducedArtworkMotion) artworkMotion?.close(uiState.selectedPlaylist?.id?.let(::playlistArtworkKey))
        onPlaylistSelect(null)
    }
    androidx.activity.compose.BackHandler(
        enabled = uiState.selectedPlaylist != null || uiState.selectedSmartCollection == SmartCollectionType.DOWNLOADED || isSearchActive || showSortMenu || showCreateDialog || selectedPlaylistForMenu != null
    ) {
        if (selectedPlaylistForMenu != null) selectedPlaylistForMenu = null
        else if (showCreateDialog) showCreateDialog = false
        else if (showSortMenu) showSortMenu = false
        else if (isSearchActive) {
            isSearchActive = false
            searchQuery = ""
        } else if (uiState.selectedPlaylist != null) {
            closePlaylist()
        } else if (uiState.selectedSmartCollection == SmartCollectionType.DOWNLOADED) {
            onCloseSmartCollection()
        }
    }

    val detailForwardEnter = auralisDetailForwardEnter()
    val detailForwardExit = auralisDetailForwardExit()
    val detailBackwardEnter = auralisDetailBackwardEnter()
    val detailBackwardExit = auralisDetailBackwardExit()
    val detailMotion = com.auralis.music.ui.theme.LocalInterfaceMotion.current
    val reducedDetailMotion = LocalReducedMotion.current || !animateDetailNavigation
    val artworkOpening = artworkMotion?.opening

    // ── STATE PRESERVATION: SaveableStateHolder keeps playlist detail scroll
    // state alive when navigating back to the library list. ──
    val librarySaveableStateHolder = rememberSaveableStateHolder()

    AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        targetState = when {
            uiState.selectedPlaylist != null -> "playlist_${uiState.selectedPlaylist.id}"
            uiState.selectedSmartCollection == SmartCollectionType.DOWNLOADED -> "downloaded_hub"
            else -> null
        },
        transitionSpec = {
            // Library, then Downloaded, then a playlist: moving up that ladder is going back,
            // including from a downloaded playlist to Downloaded.
            fun depth(key: String?) = when (key) {
                null -> 0
                "downloaded_hub" -> 1
                else -> 2
            }
            if (targetState?.startsWith("playlist_") == true || initialState?.startsWith("playlist_") == true) {
                detailPageTransition(
                    isBack = depth(targetState) < depth(initialState),
                    reducedMotion = reducedDetailMotion,
                    motion = detailMotion,
                    hasArtworkOpening = artworkOpening?.let { artwork ->
                        val route = if (artwork.reversing) initialState else targetState
                        route?.removePrefix("playlist_")?.let(::playlistArtworkKey) == artwork.key
                    } == true
                )
            } else if (depth(targetState) < depth(initialState)) {
                (detailBackwardEnter togetherWith detailBackwardExit).using(null)
            } else {
                (detailForwardEnter togetherWith detailForwardExit).using(null)
            }
        },
        label = "PlaylistDetailTransition"
    ) { screenKey ->
        librarySaveableStateHolder.SaveableStateProvider(screenKey ?: "library_root") {
        if (screenKey != null && screenKey.startsWith("playlist_")) {
            val targetPlaylistId = screenKey.removePrefix("playlist_")
            val selectedPl = rememberPlaylistForExit(targetPlaylistId, uiState.selectedPlaylist, uiState.playlists)
            if (selectedPl != null) {
com.auralis.music.ui.theme.ArtworkThemed(selectedPl.coverUrl ?: selectedPl.tracks.firstOrNull()?.thumbnail) {
                ProvideTrackSwipeNeighborMotion(selectedPl.id) {
                    PlaylistDetailView(
                        playlist = selectedPl,
                        openingArtworkActive = uiState.selectedPlaylist?.id == selectedPl.id,
                        savedAlbums = uiState.savedAlbums,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        userName = userName,
                        userAvatarUrl = userAvatarUrl,
                        onBack = closePlaylist,
                        onPlayTrack = { track, list -> onTrackClick(track, list) },
                        onRemoveTrack = { trackId -> onRemoveFromPlaylist(selectedPl.id, trackId) },
                        onDeletePlaylist = {
                            removePlaylist(selectedPl.id)
                            onPlaylistSelect(null)
                        },
                        onSyncPlaylist = onSyncPlaylist,
                        onEditPlaylist = onEditPlaylist,
                        onAddToQueue = onAddToQueue,
                        onPlayNextTrack = onPlayNext,
                        onAddToQueueTrack = onAddToQueueTrack,
                        onReorderTracks = { from, to ->
                            onReorderPlaylistTracks?.invoke(selectedPl.id, from, to)
                        },
                        onSetTrackOrder = { tracks ->
                            onSetPlaylistOrder?.invoke(selectedPl.id, tracks)
                        },
                        onMenuClick = { track -> selectedTrackForMenu = track }
                    )
                }
}

                // Render Track Options Menu for playlist tracks
                selectedTrackForMenu?.let { track ->
                    val isFav = uiState.favorites.any { it.id == track.id }
                    val isCustomPl = !selectedPl.id.startsWith("smart_")

                    TrackOptionsMenu(
                        track = track,
                        isFavorite = isFav,
                        userPlaylists = uiState.playlists,
                        onToggleFavorite = { onFavoriteToggle(track) },
                        isPinned = isTrackPinned?.invoke(track.id) == true,
                        onPinToSpeedDial = { onPinTrackToSpeedDial?.invoke(track) },
                        onPlayNext = {
                            onPlayNext(track)
                            selectedTrackForMenu = null
                        },
                        onAddToQueue = {
                            onAddToQueueTrack(track)
                            selectedTrackForMenu = null
                        },
                        onRemoveFromPlaylist = if (isCustomPl) {
                            {
                                onRemoveFromPlaylist(selectedPl.id, track.id)
                                selectedTrackForMenu = null
                            }
                        } else null,
                        onStartRadio = {
                            onStartRadio(track)
                            selectedTrackForMenu = null
                        },
                        onGoToArtist = { artistName ->
                            onOpenArtist(Artist(id = "", name = artistName))
                            selectedTrackForMenu = null
                        },
                        onGoToAlbum = { albumId, albumTitle, albumArtist, albumArt ->
            val cached = com.auralis.music.data.network.AlbumMetadataResolver.getCached(track.title, track.artist, track.album)
                            onOpenAlbum?.invoke(
                                com.auralis.music.domain.model.PlaylistResult(
                                    id = albumId ?: cached?.albumId ?: "album-${track.id}",
                                    title = albumTitle,
                                    author = albumArtist ?: cached?.artistName ?: track.artist,
                                    thumbnail = albumArt ?: cached?.albumArt ?: track.thumbnail
                                )
                            )
                            selectedTrackForMenu = null
                        },
                        onAddToPlaylist = { playlist ->
                            onAddToPlaylist(playlist.id, track)
                            selectedTrackForMenu = null
                        },
                        onCreatePlaylistAndAdd = { title ->
                            onCreatePlaylist(title)
                            selectedTrackForMenu = null
                        },
                        isInListenTogetherRoom = isInListenTogetherRoom,
                        onRecommendToRoom = { trk ->
                            onRecommendToRoom?.invoke(trk)
                            selectedTrackForMenu = null
                        },
                        onDismiss = { selectedTrackForMenu = null }
                    )
                }
            }
        } else if (screenKey == "downloaded_hub") {
            DownloadedHubView(
                downloadedTracks = uiState.downloadedTracks,
                downloadedJobs = uiState.downloadedJobs,
                downloadTrackOrders = uiState.downloadTrackOrders,
                userPlaylists = uiState.playlists,
                currentTrackId = currentTrackId,
                isPlaying = isPlaying,
                onBack = onCloseSmartCollection,
                onOpenFolder = { folderPl -> onPlaylistSelect(folderPl) },
                onPlayTracks = { track, list -> onTrackClick(track, list) },
                onDeleteJob = onDeletePlaylistJob,
                onRetryJob = onRetryPlaylistJob,
                onClearAllDownloads = {
                    com.auralis.music.data.download.AuralisDownloadManager.clearAllDownloads()
                }
            )
        } else {

    val gridScrollState = rememberLazyGridState()
    val listScrollState = rememberLazyListState()
    val reducedScrollMotion = LocalReducedMotion.current
    val headerScope = rememberCoroutineScope()
    val libraryBackground = MaterialTheme.dynamicBackground
    val headerBackdropDraw: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit =
        remember(libraryBackground, isGridView, gridScrollState, listScrollState) {
            {
                // Reading scroll offset establishes a Compose snapshot dependency so this layer
                // automatically re-records and updates the header glass as content scrolls
                @Suppress("UNUSED_VARIABLE")
                val scrollOffset = if (isGridView) gridScrollState.firstVisibleItemScrollOffset else listScrollState.firstVisibleItemScrollOffset
                @Suppress("UNUSED_VARIABLE")
                val scrollIndex = if (isGridView) gridScrollState.firstVisibleItemIndex else listScrollState.firstVisibleItemIndex
                drawContent()
            }
        }
    val headerBlur = rememberScrollHeaderBlur()
    val headerBackdrop = rememberLayerBackdrop(onDraw = headerBackdropDraw)
    val headerGlass = rememberPageHeaderGlass(headerBackdrop)
    var sourceFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<LibrarySourceFilter?>(null) }
    var pageOrigin by remember { mutableStateOf(Offset.Zero) }
    val filterOrigin = remember { mutableStateOf<Offset?>(null) }
    // A lazy item's anchor changes every scroll pixel. Only presence belongs in
    // composition; read its position during placement, or the whole Library
    // (including playlist filtering and cards) recomposes on every drag frame.
    val filterVisible by remember { androidx.compose.runtime.derivedStateOf { filterOrigin.value != null } }
    var filterHeight by remember { mutableStateOf(48.dp) }
    val filterDensity = androidx.compose.ui.platform.LocalDensity.current
    com.auralis.music.ui.glass.OptionalGlassPage(
        background = libraryBackground,
        accent = LIME_TEXT,
        glowBehindStatusBar = true,
        modifier = modifier
            .fillMaxSize()
            // Clips like clipToBounds but leaves the status-bar strip, which this page paints itself.
            .clipToBoundsBelowStatusBar()
            .onGloballyPositioned { pageOrigin = it.positionInRoot() }
            .background(libraryBackground)
    ) {
        androidx.compose.runtime.DisposableEffect(floatingHeaderState, headerGlass) {
            floatingHeaderState?.glass = headerGlass
            onDispose { floatingHeaderState?.glass = null }
        }
        androidx.compose.runtime.SideEffect {
            floatingHeaderState?.scrollToTop = {
                headerScope.launch {
                    if (isGridView) {
                        if (reducedScrollMotion) gridScrollState.scrollToItem(0) else gridScrollState.smoothScrollToTop()
                    } else {
                        if (reducedScrollMotion) listScrollState.scrollToItem(0) else listScrollState.smoothScrollToTop()
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
        ) {
            val browseHeader: @Composable () -> Unit = {
                Column {
                    // ================================================================
                    // 1. TOP APP BAR: "Library" Title + 3 Action Icons
                    // ================================================================
                    if (headerGlass != null) {
                        LiquidGlassPageTitle(
                            str(R.string.library),
                            scrollOffsetPx = {
                                if (isGridView) {
                                    if (gridScrollState.firstVisibleItemIndex == 0) gridScrollState.firstVisibleItemScrollOffset
                                    else Int.MAX_VALUE
                                } else {
                                    if (listScrollState.firstVisibleItemIndex == 0) listScrollState.firstVisibleItemScrollOffset
                                    else Int.MAX_VALUE
                                }
                            }
                        )
                    } else {
                        val themeOnBackground = MaterialTheme.dynamicOnBackground
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .padding(start = 16.dp, end = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_auralis_header_logo),
                                    contentDescription = str(R.string.auralis_logo),
                                    colorFilter = ColorFilter.tint(themeOnBackground),
                                    modifier = Modifier.size(28.dp)
                                )
                                Text(
                                    text = str(R.string.library),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = themeOnBackground,
                                    fontSize = 26.sp
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = onOpenHistory,
                                    modifier = Modifier.tactileBounce(scaleDown = 0.90f)
                                ) {
                                    Icon(Icons.Default.History, contentDescription = str(R.string.history), tint = themeOnBackground.copy(alpha = 0.85f))
                                }
                                IconButton(
                                    onClick = onOpenListenTogether,
                                    modifier = Modifier.tactileBounce(scaleDown = 0.90f)
                                ) {
                                    Icon(Icons.Default.Groups, contentDescription = str(R.string.listen_together), tint = themeOnBackground.copy(alpha = 0.85f))
                                }
                                IconButton(
                                    onClick = onOpenProfile,
                                    modifier = Modifier.tactileBounce(scaleDown = 0.90f)
                                ) {
                                    Icon(Icons.Default.AccountCircle, contentDescription = str(R.string.profile), tint = themeOnBackground.copy(alpha = 0.85f))
                                }
                            }
                        }

                    }

                    // Source filter pills sit above the sort / search / layout row.
                    if (headerGlass != null) {
                        // Keep only a layout anchor in the recorded scrolling layer.
                        // The glass row is drawn below as a sibling of that layer.
                        androidx.compose.runtime.DisposableEffect(Unit) {
                            onDispose { filterOrigin.value = null }
                        }
                        Spacer(Modifier.fillMaxWidth().height(filterHeight).onGloballyPositioned {
                            filterOrigin.value = it.positionInRoot()
                        })
                    } else {
                        LibrarySourcePills(
                            selected = sourceFilter,
                            onSelect = { tapped -> sourceFilter = if (sourceFilter == tapped) null else tapped }
                        )
                    }

                    // ================================================================
                    // 2. SORTING & CONTROLS BAR ("Date added ↓", Search & Grid/List Toggle)
                    // ================================================================
                    AnimatedContent(
                        targetState = isSearchActive,
                        transitionSpec = {
                            if (targetState) {
                                (fadeIn(tween(220, delayMillis = 60)) + expandHorizontally(tween(320, easing = FastOutSlowInEasing), Alignment.End))
                                    .togetherWith(fadeOut(tween(120)))
                            } else {
                                fadeIn(tween(220, delayMillis = 80))
                                    .togetherWith(fadeOut(tween(180)) + shrinkHorizontally(tween(280, easing = FastOutSlowInEasing), Alignment.End))
                            }.using(SizeTransform(clip = false))
                        },
                        contentAlignment = Alignment.CenterEnd,
                        label = "librarySearchBar"
                    ) { searching ->
                        if (searching) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = if (headerGlass != null) 0.dp else 16.dp, end = if (headerGlass != null) 0.dp else 16.dp, top = 16.dp, bottom = 14.dp)
                                    .height(48.dp)
                                    .frostInset(CircleShape, libraryRowFill())
                                    .padding(horizontal = 16.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        tint = LIME_TEXT,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Box(
                                        modifier = Modifier.weight(1f),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                text = str(R.string.search_library),
                                                style = TextStyle(
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Normal
                                                )
                                            )
                                        }
                                        BasicTextField(
                                            value = searchQuery,
                                            onValueChange = { searchQuery = it },
                                            textStyle = TextStyle(
                                                color = MaterialTheme.colorScheme.onBackground,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Normal
                                            ),
                                            cursorBrush = SolidColor(LIME_TEXT),
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            if (searchQuery.isNotEmpty()) {
                                                searchQuery = ""
                                            } else {
                                                isSearchActive = false
                                            }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = str(R.string.clear),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                    
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = if (headerGlass != null) 0.dp else 16.dp,
                                        end = if (headerGlass != null) 0.dp else 16.dp,
                                        top = 12.dp,
                                        bottom = if (headerGlass != null) 2.dp else 8.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box {
                                    Row(
                                        modifier = Modifier
                                            .frostInset(CircleShape, libraryRowFill())
                                            .clickable { showSortMenu = true }
                                            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Sort,
                                            contentDescription = null,
                                            tint = LIME_TEXT,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = com.auralis.music.ui.i18n.UiLabels.of(uiState.sortOrder),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            fontSize = 14.sp
                                        )
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    LibrarySortMenu(
                                        expanded = showSortMenu,
                                        selected = uiState.sortOrder,
                                        onSelect = {
                                            onSortChange(it)
                                            showSortMenu = false
                                        },
                                        onDismiss = { showSortMenu = false }
                                    )
                                }

                                Row(Modifier.frostInset(CircleShape, libraryRowFill())) {
                                    IconButton(onClick = { isSearchActive = true }, modifier = Modifier.size(44.dp)) {
                                        Icon(
                                            imageVector = Icons.Default.Search,
                                            contentDescription = str(R.string.search_library_2),
                                            tint = MaterialTheme.colorScheme.onBackground,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            layoutSwitchedAt = android.os.SystemClock.uptimeMillis()
                                            isGridView = !isGridView
                                            onToggleGridView()
                                        },
                                        modifier = Modifier.size(44.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isGridView) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                                            contentDescription = if (isGridView) str(R.string.switch_to_list_view) else str(R.string.switch_to_grid_view),
                                            tint = LIME_TEXT,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                            }
                    
                        }
                    }

                    if (headerGlass == null) Spacer(modifier = Modifier.height(6.dp))

                }
            }
            if (headerGlass == null) browseHeader()

            val appearance = com.auralis.music.ui.theme.LocalAppearanceSettings.current
            val displayedPlaylists = sortLibraryPlaylists(
                playlists = buildList {
                    if (searchQuery.isBlank()) {
                        if (appearance.showLikedPlaylist && !(isOffline && uiState.favorites.isEmpty())) add(likedPlaylist)
                        if (appearance.showDownloadedPlaylist && hasDownloads) add(downloadedPlaylist)
                        if (appearance.showTopPlaylist && uiState.top50Tracks.isNotEmpty()) add(top50Playlist)
                        // Empty unless Settings → Content → Wrapped → Most playlists is on (see LibraryViewModel).
                        if (appearance.showWeeklyMostPlaylist && uiState.weeklyMostTracks.isNotEmpty()) add(weeklyMostPlaylist)
                        if (appearance.showMonthlyMostPlaylist && uiState.monthlyMostTracks.isNotEmpty()) add(monthlyMostPlaylist)
                        if (appearance.showCachedPlaylist && uiState.cachedTracks.isNotEmpty()) add(cachedPlaylist)
                    }
                    addAll(uiState.playlists.filter { it.title.contains(searchQuery, ignoreCase = true) })
                }.filter { playlist ->
                    val filter = sourceFilter ?: return@filter true
                    val isSmart = smartCollectionTypeFor(playlist.id) != null
                    when (filter) {
                        LibrarySourceFilter.PLAYLISTS -> isSmart || !isAlbumPlaylist(playlist, uiState.savedAlbums)
                        LibrarySourceFilter.ALBUMS -> !isSmart && isAlbumPlaylist(playlist, uiState.savedAlbums)
                        LibrarySourceFilter.ARTISTS -> false
                        LibrarySourceFilter.SPOTIFY -> isSpotifyImport(playlist)
                        LibrarySourceFilter.YOUTUBE -> isYouTubeMusicImport(playlist)
                    }
                },
                order = uiState.sortOrder,
                recentPlayedAtByTrackId = uiState.recentPlayedAtByTrackId
            )
            // Saved artists belong to "All" as well as the Artists pill (as on Windows), after the
            // playlists, matching the library search and sort order.
            val displayedArtists = if (sourceFilter == null || sourceFilter == LibrarySourceFilter.ARTISTS)
                uiState.savedArtists.filter { it.name.contains(searchQuery, ignoreCase = true) }.distinctBy { it.id }.let { artists ->
                    when (uiState.sortOrder) {
                        "Alphabetical (A to Z)" -> artists.sortedBy { it.name.lowercase(Locale.ROOT) }
                        "Alphabetical (Z to A)" -> artists.sortedByDescending { it.name.lowercase(Locale.ROOT) }
                        else -> artists.sortedByDescending { it.savedAt }
                    }
                } else emptyList()
            val artistsHeading = sourceFilter == null && displayedArtists.isNotEmpty()
            val pinContext = androidx.compose.ui.platform.LocalContext.current
            remember { LibraryPinStore.load(pinContext) }
            val pinnedIds by LibraryPinStore.pinned
            val pinnedPlaylists = pinnedIds.mapNotNull { id -> displayedPlaylists.firstOrNull { it.id == id } }
            val libraryPlaylists = displayedPlaylists.filter { it.id !in pinnedIds }
            val showCollectionShelf = pinnedPlaylists.isNotEmpty()
            // Liked songs and the other automatic lists open their own pages.
            val openLibraryItem: (Playlist) -> Unit = { playlist ->
                smartCollectionTypeFor(playlist.id)?.let(onSmartCollectionClick) ?: onPlaylistSelect(playlist)
            }
            val collectionShelf: @Composable () -> Unit = {
                LibraryCollectionShelf(
                    pinned = pinnedPlaylists,
                    savedAlbums = uiState.savedAlbums,
                    onOpenPinned = openLibraryItem,
                    onOptions = { selectedPlaylistForMenu = it }
                )
            }
            val gridAnimate = !LocalReducedMotion.current
            
            val minGridSize = when (appearance.gridCellSize) {
                "Small" -> 135.dp
                "Large" -> 195.dp
                else -> 160.dp
            }


            AuralisRefreshBox(
                refresh = onRefresh,
                indicatorTopInset = if (headerGlass != null) com.auralis.music.ui.components.LiquidGlassHeaderHeight else 0.dp,
                modifier = Modifier.fillMaxSize()
                    .then(
                        if (headerGlass != null) Modifier.layerBackdrop(headerBackdrop).graphicsLayer {
                            // All filter pills sample this same list while it scrolls under them.
                            if (filterVisible) compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                        } else Modifier.background(libraryBackground)
                    )
                    .scrollHeaderSource(headerBlur)
            ) {
                AnimatedContent(
                    targetState = isGridView,
                    transitionSpec = {
                        // No fade: the header lives in both lists and mustn't ghost. The cards animate instead.
                        EnterTransition.None togetherWith ExitTransition.None
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "libraryLayoutMode"
                ) { gridMode ->
                    if (gridMode) {
                        LazyVerticalGrid(
                            state = gridScrollState,
                            columns = GridCells.Adaptive(minSize = minGridSize),
                            contentPadding = bottomChromePadding(start = 16.dp, end = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.fillMaxSize().rubberBandOverscroll(gridScrollState)
                        ) {
                            if (headerGlass != null) {
                                item(key = "library_glass_header", span = { GridItemSpan(maxLineSpan) }) {
                                    // The grid adds 16dp between rows. Leave just 4dp after the controls.
                                    Box(Modifier.layout { measurable, constraints ->
                                        val header = measurable.measure(constraints)
                                        layout(header.width, (header.height - 12.dp.roundToPx()).coerceAtLeast(0)) {
                                            header.placeRelative(0, 0)
                                        }
                                    }) { browseHeader() }
                                }
                            }
                            if (showCollectionShelf) {
                                item(key = "library_collections", span = { GridItemSpan(maxLineSpan) }) { collectionShelf() }
                            }
                            gridItemsIndexed(libraryPlaylists, key = { _, it -> it.id }, contentType = { _, _ -> "playlist" }) { index, playlist ->
                                Box(modifier = (if (gridAnimate) Modifier.animateItem() else Modifier).layoutSwitchEntrance(index, layoutSwitchedAt)) {
                                    UserPlaylistGridCard(
                                        playlist = playlist,
                                        savedAlbums = uiState.savedAlbums,
                                        onClick = { openLibraryItem(playlist) },
                                        onLongClick = { selectedPlaylistForMenu = playlist }
                                    )
                                }
                            }
                            if (artistsHeading) {
                                item(key = "library_artists_heading", span = { GridItemSpan(maxLineSpan) }) { LibraryArtistsHeading(displayedArtists.size) }
                            }
                            items(displayedArtists, key = { "artist_${it.id}" }, contentType = { "artist" }) { artist ->
                                LibraryArtistGridCard(artist) { onOpenArtist(Artist(id = artist.id, name = artist.name, thumbnail = artist.thumbnail)) }
                            }
                        }
                    } else {
                        // ============================================================
                        // 📋 1-COLUMN LIST VIEW
                        // ============================================================
                        LazyColumn(
                            state = listScrollState,
                            modifier = Modifier.fillMaxSize().rubberBandOverscroll(listScrollState),
                            contentPadding = bottomChromePadding(start = 16.dp, end = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (headerGlass != null) {
                                item(key = "library_glass_header") {
                                    // The list adds 10dp between rows. Leave the same 4dp as the grid.
                                    Box(Modifier.layout { measurable, constraints ->
                                        val header = measurable.measure(constraints)
                                        layout(header.width, (header.height - 6.dp.roundToPx()).coerceAtLeast(0)) {
                                            header.placeRelative(0, 0)
                                        }
                                    }) { browseHeader() }
                                }
                            }
                            if (showCollectionShelf) {
                                item(key = "library_collections", contentType = "collections") { collectionShelf() }
                            }
                            itemsIndexed(
                                items = libraryPlaylists,
                                key = { _, it -> it.id },
                                contentType = { _, _ -> "playlist" }
                            ) { index, playlist ->
                                Box(modifier = (if (gridAnimate) Modifier.animateItem() else Modifier).layoutSwitchEntrance(index, layoutSwitchedAt)) {
                                    UserPlaylistListRow(
                                        playlist = playlist,
                                        savedAlbums = uiState.savedAlbums,
                                        onClick = { openLibraryItem(playlist) },
                                        onLongClick = { selectedPlaylistForMenu = playlist }
                                    )
                                }
                            }
                            if (artistsHeading) item(key = "library_artists_heading", contentType = "heading") { LibraryArtistsHeading(displayedArtists.size) }
                            items(displayedArtists, key = { "artist_${it.id}" }, contentType = { "artist" }) { artist ->
                                LibraryArtistRow(artist) { onOpenArtist(Artist(id = artist.id, name = artist.name, thumbnail = artist.thumbnail)) }
                            }
                        }
                    }
                }
            }
        }
        ScrollHeaderBlur(headerBlur, libraryBackground)
        // Never put a glass consumer inside its own recorded backdrop, even via
        // a cached lazy-item graphics layer: that creates a RenderNode cycle.
        if (filterVisible) {
            headerGlass?.let { glass ->
                // Give the lazy row its final viewport on its first measure.
                // A transient zero-width viewport can scroll its first pill
                // out of view before the anchor's measured width arrives.
                Box(Modifier.fillMaxWidth().offset {
                    IntOffset(0, ((filterOrigin.value?.y ?: pageOrigin.y) - pageOrigin.y).toInt())
                }.clipToBounds().onSizeChanged {
                    filterHeight = with(filterDensity) { it.height.toDp() }
                }) {
                    LibrarySourcePills(
                        selected = sourceFilter,
                        glass = glass,
                        onSelect = { tapped -> sourceFilter = if (sourceFilter == tapped) null else tapped }
                    )
                }
            }
        }
        if (floatingHeaderState == null) headerGlass?.let { glass ->
            LiquidGlassPageHeader(
                glass = glass,
                onLogoClick = {
                    headerScope.launch {
                        if (isGridView) {
                            if (reducedScrollMotion) gridScrollState.scrollToItem(0) else gridScrollState.smoothScrollToTop()
                        } else {
                            if (reducedScrollMotion) listScrollState.scrollToItem(0) else listScrollState.smoothScrollToTop()
                        }
                    }
                },
                onOpenProfile = onOpenProfile,
                onOpenHistory = onOpenHistory,
                onOpenListenTogether = onOpenListenTogether,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }

    // Create New Playlist Dialog
    val playlistCreator = LocalPlaylistCreation.current
    if (showCreateDialog && playlistCreator != null) {
        LaunchedEffect(Unit) { showCreateDialog = false; playlistCreator(PlaylistCreationRequest()) }
    } else if (showCreateDialog) {
        var playlistInput by remember { mutableStateOf("") }
        val syncCreate = LocalPlaylistSyncCreate.current
        var setupSync by remember { mutableStateOf(false) }
        val dialogShape = RoundedCornerShape(28.dp)
        val pageView = androidx.compose.ui.platform.LocalView.current

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            modifier = if (headerGlass != null) Modifier.liquidGlassDialog(headerGlass, dialogShape, pageView) else Modifier,
            shape = if (headerGlass != null) dialogShape else AlertDialogDefaults.shape,
            containerColor = if (headerGlass != null) Color.Transparent else CARD_DARK_BG,
            tonalElevation = if (headerGlass != null) 0.dp else AlertDialogDefaults.TonalElevation,
            title = {
                Text(
                    text = str(R.string.new_playlist),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            },
            text = {
                Column {
                    OutlinedTextField(
                        value = playlistInput,
                        onValueChange = { playlistInput = it },
                        placeholder = {
                            Text(
                                str(R.string.playlist_title),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = LIME_TEXT,
                            unfocusedBorderColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f),
                            focusedTextColor = MaterialTheme.colorScheme.onBackground,
                            unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                            cursorColor = LIME_TEXT
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (syncCreate != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(setupSync, { setupSync = it })
                        Text("Set up two-way playlist sync", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (playlistInput.isNotBlank()) {
                            if (setupSync && syncCreate != null) syncCreate(playlistInput.trim())
                            else onCreatePlaylist(playlistInput.trim())
                            showCreateDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LIME_TEXT
                    )
                ) {
                    Text(
                        text = str(R.string.create),
                        color = Color.Black,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text(str(R.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    // Playlist Options Bottom Sheet (when holding a playlist in Library)
    selectedPlaylistForMenu?.let { pl ->
        PlaylistOptionsBottomSheet(
            playlist = pl,
            onDismiss = { selectedPlaylistForMenu = null },
            onEditPlaylist = onEditPlaylist,
            onAddToQueue = onAddToQueue,
            onDeletePlaylist = {
                removePlaylist(pl.id)
                selectedPlaylistForMenu = null
            },
            onClearAllDownloads = {
                com.auralis.music.data.download.AuralisDownloadManager.clearAllDownloads()
                selectedPlaylistForMenu = null
            }
        )
    }
    }
} // SaveableStateProvider
} // AnimatedContent lambda
} // AnimatedContent call

/**
 * A playlist's cover exactly as its page shows it: the album art for an album, the chosen photo,
 * the 4-cover collage, or the first song's art. The edit dialog previews through this too, so
 * what it shows is what saving gives.
 */
@Composable
internal fun PlaylistCoverArt(
    playlist: Playlist,
    savedAlbums: List<SavedAlbum>,
    cornerRadius: Dp,
    crossfade: Boolean = true
) {
    val firstCoverTrack = remember(playlist.tracks) {
        playlist.tracks.firstOrNull { it.thumbnail.isNotBlank() || it.id.isNotBlank() }
    }
    val detailDistinctTracks = remember(playlist.tracks) {
        getDistinctArtworkTracks(playlist.tracks, limit = 4)
    }

    val isAlbum = remember(playlist.id, playlist.title, playlist.description, playlist.tracks, savedAlbums) {
        isAlbumPlaylist(playlist, savedAlbums)
    }

    if (isAlbum) {
        val albumCoverUrl = remember(playlist.coverUrl, playlist.tracks, savedAlbums) {
            resolveAlbumArtworkUrl(playlist, savedAlbums)
        }
        ArtworkCard(
            url = albumCoverUrl,
            fallbackTrack = firstCoverTrack ?: playlist.tracks.firstOrNull(),
            modifier = Modifier.fillMaxSize(),
            cornerRadius = cornerRadius,
            crossfade = crossfade,
            contentDescription = playlist.title
        )
    } else if (!playlist.coverUrl.isNullOrBlank() && !usesTrackCollage(playlist, detailDistinctTracks.size)) {
        ArtworkCard(
            url = playlist.coverUrl,
            fallbackTrack = firstCoverTrack,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = cornerRadius,
            crossfade = crossfade,
            retainArtworkOnReload = true,
            contentDescription = playlist.title
        )
    } else if (detailDistinctTracks.size >= 4) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                ArtworkCard(
                    url = detailDistinctTracks[0].thumbnail,
                    fallbackTrack = detailDistinctTracks[0],
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    cornerRadius = 0.dp,
                    crossfade = crossfade,
                    contentDescription = null
                )
                ArtworkCard(
                    url = detailDistinctTracks[1].thumbnail,
                    fallbackTrack = detailDistinctTracks[1],
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    cornerRadius = 0.dp,
                    crossfade = crossfade,
                    contentDescription = null
                )
            }
            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                ArtworkCard(
                    url = detailDistinctTracks[2].thumbnail,
                    fallbackTrack = detailDistinctTracks[2],
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    cornerRadius = 0.dp,
                    crossfade = crossfade,
                    contentDescription = null
                )
                ArtworkCard(
                    url = detailDistinctTracks[3].thumbnail,
                    fallbackTrack = detailDistinctTracks[3],
                    modifier = Modifier.weight(1f).fillMaxSize(),
                    cornerRadius = 0.dp,
                    crossfade = crossfade,
                    contentDescription = null
                )
            }
        }
    } else if (firstCoverTrack != null) {
        ArtworkCard(
            url = firstCoverTrack.thumbnail,
            fallbackTrack = firstCoverTrack,
            modifier = Modifier.fillMaxSize(),
            cornerRadius = cornerRadius,
            crossfade = crossfade,
            contentDescription = playlist.title
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = LIME_TEXT,
                modifier = Modifier.size(64.dp)
            )
        }
    }
}

// ============================================================================
// 🔲 SMART LIBRARY CARD (Liked, Downloaded, Cached, My Top 50, Uploaded)
// ============================================================================

/**
 * Deduplicates tracks to find distinct album/artwork representations.
 * If all tracks share the same album or thumbnail (e.g. an added album),
 * this returns a list of size 1 so that a single full-size album artwork
 * is displayed rather than a 4-quadrant collage of identical images.
 */
internal fun getDistinctArtworkTracks(tracks: List<Track>, limit: Int = Int.MAX_VALUE): List<Track> {
    val seenArtworkKeys = mutableSetOf<String>()
    val result = mutableListOf<Track>()
    for (track in tracks) {
        if (track.thumbnail.isBlank() && track.id.isBlank()) continue
        val cleanThumb = track.thumbnail.substringBefore("=").substringBefore("?").trim()
        val albumKey = when {
            !track.albumId.isNullOrBlank() -> "albumId:${track.albumId}"
            !track.album.isNullOrBlank() && !track.album.equals("Single", ignoreCase = true) -> "album:${track.album!!.trim().lowercase()}"
            else -> null
        }
        val thumbKey = if (cleanThumb.isNotBlank()) "thumb:$cleanThumb" else null
        val idKey = "track:${track.id}"

        // A shared album label does not make two different track covers identical.
        val hasMatch = if (thumbKey != null) thumbKey in seenArtworkKeys
            else albumKey != null && albumKey in seenArtworkKeys

        if (!hasMatch) {
            albumKey?.let { seenArtworkKeys.add(it) }
            thumbKey?.let { seenArtworkKeys.add(it) }
            seenArtworkKeys.add(idKey)
            result.add(track)
            if (result.size >= limit) break
        }
    }
    return result
}

internal fun usesTrackCollage(playlist: Playlist, distinctCoverCount: Int): Boolean {
    if (distinctCoverCount < 4) return false
    val cover = playlist.coverUrl.orEmpty()
    if (cover.isBlank()) return true
    // Spotify account imports have a playlist cover chosen by the owner. Show that
    // artwork instead of replacing it with a collage of the playlist's songs.
    if (isSpotifyImport(playlist)) return false
    // The editor stores chosen photos as data/content/file URIs. Network covers come from
    // imports or automatic artwork and should not hide a mixed playlist's four song covers.
    return !cover.startsWith("data:") && !cover.startsWith("content:") && !cover.startsWith("file:")
}

/**
 * Determines whether a playlist item represents an album rather than a user collection/playlist.
 */
internal fun isAlbumPlaylist(
    playlist: Playlist,
    savedAlbums: List<SavedAlbum> = emptyList()
): Boolean {
    val id = playlist.id
    // 1. YouTube Music album browse ID or Auralis synthetic album ID
    if (id.startsWith("album-") || id.startsWith("album:") || id.startsWith("MPREb_") || id.startsWith("OLAK5uy_") || id.startsWith("VLOLAK5uy_")) {
        return true
    }
    if (com.auralis.music.domain.recommendations.SpeedDialIdHelper.isAlbumId(id) && !id.startsWith("VLPL") && !id.startsWith("PL")) {
        return true
    }

    // 2. Description explicitly created by Auralis album-addition or album import
    val desc = playlist.description?.trim()
    if (desc != null && (desc.startsWith("Album by ", ignoreCase = true) ||
            desc.startsWith("Album •", ignoreCase = true) ||
            desc.equals("Album", ignoreCase = true) ||
            desc.startsWith("EP by ", ignoreCase = true) ||
            desc.startsWith("Single by ", ignoreCase = true))) {
        return true
    }

    // A playlist imported from an account keeps its playlist identity even when its title
    // matches a saved album or all of its tracks happen to come from one album.
    if (id.startsWith("imported:spotify:") || id.startsWith("imported:youtube_music:") || id.startsWith("sp_")) {
        return false
    }

    // 3. Matched against user's saved albums
    if (savedAlbums.isNotEmpty()) {
        val cleanTitle = playlist.title.trim()
        if (savedAlbums.any { it.id == id || it.title.equals(cleanTitle, ignoreCase = true) }) {
            return true
        }
    }

    // 4. Track album metadata consistency
    if (playlist.tracks.isNotEmpty()) {
        val cleanPlaylistTitle = playlist.title.trim()

        // Check if all tracks with albumId share the same albumId
        val albumIds = playlist.tracks.mapNotNull { it.albumId?.trim()?.takeIf { aId -> aId.isNotBlank() } }
        if (albumIds.isNotEmpty() && albumIds.all { it == albumIds.first() }) {
            return true
        }

        // Check if all tracks with album name belong to the same album
        val meaningfulAlbums = playlist.tracks.mapNotNull {
            it.album?.trim()?.takeIf { a -> a.isNotBlank() && !a.equals("Single", ignoreCase = true) }
        }
        if (meaningfulAlbums.isNotEmpty() &&
            meaningfulAlbums.all { it.equals(meaningfulAlbums.first(), ignoreCase = true) } &&
            meaningfulAlbums.size >= (playlist.tracks.size / 2).coerceAtLeast(1)) {
            return true
        }

        // Check if the playlist title matches the album of the tracks
        if (playlist.tracks.any { it.album?.trim()?.equals(cleanPlaylistTitle, ignoreCase = true) == true }) {
            return true
        }
    }

    return false
}

/**
 * Resolves the canonical single album artwork URL using canonical Auralis metadata sources.
 */
internal fun resolveAlbumArtworkUrl(
    playlist: Playlist,
    savedAlbums: List<SavedAlbum> = emptyList()
): String? {
    // 1. Direct album cover if set
    if (!playlist.coverUrl.isNullOrBlank()) {
        return playlist.coverUrl
    }

    // 2. SavedAlbum thumbnail if present
    if (savedAlbums.isNotEmpty()) {
        val cleanTitle = playlist.title.trim()
        val matchingSaved = savedAlbums.firstOrNull { it.id == playlist.id || it.title.equals(cleanTitle, ignoreCase = true) }
        if (!matchingSaved?.thumbnail.isNullOrBlank()) {
            return matchingSaved?.thumbnail
        }
    }

    // 3. Track's thumbnail if tracks are present (album tracks inherently carry the official album thumbnail)
    val trackThumb = playlist.tracks.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
    if (!trackThumb.isNullOrBlank()) {
        return trackThumb
    }

    // 4. Cached album artwork in AlbumMetadataResolver across tracks ONLY IF the cached album title matches the playlist title!
    val cleanPlaylistTitle = playlist.title.trim()
    for (track in playlist.tracks) {
                val cached = com.auralis.music.data.network.AlbumMetadataResolver.getCached(track.title, track.artist, track.album)
        if (!cached?.albumArt.isNullOrBlank() &&
            !cached?.albumTitle.isNullOrBlank() &&
            (cached.albumTitle.equals(cleanPlaylistTitle, ignoreCase = true) ||
             cleanPlaylistTitle.contains(cached.albumTitle, ignoreCase = true) ||
             cached.albumTitle.contains(cleanPlaylistTitle, ignoreCase = true))) {
            return cached.albumArt
        }
    }

    // 5. Cached artwork in ArtworkResolver across tracks
    for (track in playlist.tracks) {
        val art = com.auralis.music.data.network.ArtworkResolver.getArtwork(track)
        if (!art.isNullOrBlank()) {
            return art
        }
    }

    return null
}

/**
 * The fill behind library rows and controls. These live inside the recorded page, so they can't
 * be real glass (that would sample itself), and a list of glass cards would stutter on scroll.
 * A tint rather than the surface colour, which sits too close to the page to show as a card.
 */
@Composable
private fun libraryRowFill(): Color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.07f)

@Composable
private fun LibraryCollectionShelf(
    pinned: List<Playlist>,
    savedAlbums: List<SavedAlbum>,
    onOpenPinned: (Playlist) -> Unit,
    onOptions: (Playlist) -> Unit
) {
    androidx.compose.foundation.lazy.LazyRow(
        // The page pads its list by 16dp; the shelf scrolls out to the screen edges.
        modifier = Modifier.layout { measurable, constraints ->
            val bleed = 32.dp.roundToPx()
            val width = constraints.maxWidth + bleed
            val shelf = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
            layout(constraints.maxWidth, shelf.height) { shelf.placeRelative(-bleed / 2, 0) }
        },
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(pinned, key = { "pinned_${it.id}" }, contentType = { "shelf_card" }) { playlist ->
            val art = rememberArtworkOpeningSource("pinned:${playlist.id}")
            LibraryShelfCard(
                modifier = art.modifier,
                title = playlist.title,
                subtitle = libraryPlaylistSubtitle(playlist, savedAlbums),
                icon = Icons.Default.PushPin,
                onClick = {
                    art.start(playlistArtworkKey(playlist.id), 26.dp) { PlaylistCoverArt(playlist, savedAlbums, 0.dp, crossfade = false) }
                    onOpenPinned(playlist)
                },
                onLongClick = { onOptions(playlist) }
            ) {
                // Match the overlay's centre crop, including four-image collages.
                Box(Modifier.align(Alignment.Center).requiredSize(204.dp)) {
                    PlaylistCoverArt(playlist, savedAlbums, 0.dp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryShelfCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    cover: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .size(width = 164.dp, height = 204.dp)
            .contextMenuAnchor(onClick)
            .clip(RoundedCornerShape(26.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        cover()
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))
            )
        )
        Box(
            modifier = Modifier
                .padding(12.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The playlist's cover, marked when it came from Spotify or YouTube Music. */
@Composable
private fun LibraryPlaylistCover(
    playlist: Playlist,
    savedAlbums: List<SavedAlbum>,
    cornerRadius: Dp,
    modifier: Modifier = Modifier
) {
    // One rounded clip for the whole cover: a second on each image cost a slow draw per card.
    Box(modifier.clip(RoundedCornerShape(cornerRadius))) {
        PlaylistCoverArt(playlist, savedAlbums, 0.dp)
        val spotify = remember(playlist.id) { isSpotifyImport(playlist) }
        val youTube = remember(playlist.id) { isYouTubeMusicImport(playlist) }
        if (spotify || youTube) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center
            ) {
                if (spotify) com.auralis.music.ui.profile.SpotifyLogoIcon(Modifier.size(15.dp))
                else YouTubeMusicMark(Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun libraryPlaylistSubtitle(playlist: Playlist, savedAlbums: List<SavedAlbum>): String {
    val isAlbum = remember(playlist.id, playlist.title, playlist.description, playlist.tracks, savedAlbums) {
        isAlbumPlaylist(playlist, savedAlbums)
    }
    val songs = str(R.string.x_songs, playlist.tracks.size)
    return if (isAlbum) "${str(R.string.album)} · $songs" else songs
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserPlaylistGridCard(
    playlist: Playlist,
    savedAlbums: List<SavedAlbum> = emptyList(),
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val art = rememberArtworkOpeningSource("grid:${playlist.id}")
    val open = {
        art.start(playlistArtworkKey(playlist.id), 24.dp) { PlaylistCoverArt(playlist, savedAlbums, 0.dp, crossfade = false) }
        onClick()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .contextMenuAnchor(open)
            .combinedClickable(onClick = open, onLongClick = onLongClick)
    ) {
        LibraryPlaylistCover(playlist, savedAlbums, 24.dp, Modifier.fillMaxWidth().aspectRatio(1f).then(art.modifier))
        Spacer(modifier = Modifier.height(9.dp))
        // Inset, because the hold preview rounds this whole card and would clip the corner text.
        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = libraryPlaylistSubtitle(playlist, savedAlbums),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserPlaylistListRow(
    playlist: Playlist,
    savedAlbums: List<SavedAlbum> = emptyList(),
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val art = rememberArtworkOpeningSource("list:${playlist.id}")
    val open = {
        art.start(playlistArtworkKey(playlist.id), 15.dp) { PlaylistCoverArt(playlist, savedAlbums, 0.dp, crossfade = false) }
        onClick()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .contextMenuAnchor(open)
            .clip(RoundedCornerShape(22.dp))
            .background(libraryRowFill())
            .combinedClickable(onClick = open, onLongClick = onLongClick)
            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LibraryPlaylistCover(playlist, savedAlbums, 15.dp, Modifier.size(68.dp).then(art.modifier))
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = libraryPlaylistSubtitle(playlist, savedAlbums),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1
            )
        }
        if (onLongClick != null) {
            IconButton(onClick = onLongClick) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = str(R.string.options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

// ============================================================================
// 📑 PLAYLIST DETAIL VIEW (Matching Photos 2, 3, and 4)
// ============================================================================

// ============================================================================
// 🔄 PLAYLIST REORDER SWAP LOGIC & STALE-LAYOUT HYSTERESIS PROTECTION
// ============================================================================

internal data class PlaylistReorderItemInfo(
    val key: Any,
    val offset: Int,
    val size: Int
)

internal class PlaylistDragReorderState(
    var lastSwappedItemId: String? = null,
    var lastSwapDirection: Int = 0 // -1 for UP, 1 for DOWN
) {
    fun reset() {
        lastSwappedItemId = null
        lastSwapDirection = 0
    }
}

internal data class SwapAction(
    val fromIndex: Int,
    val toIndex: Int,
    val swappedItemId: String,
    val direction: Int // -1 for UP, 1 for DOWN
)

internal fun evaluateTargetSwap(
    currentId: String,
    localItemIds: List<String>,
    visibleSongItems: List<PlaylistReorderItemInfo>,
    pointerY: Float,
    grabOffsetY: Float,
    fallbackItemHeight: Float,
    swapHysteresisPx: Float,
    reorderState: PlaylistDragReorderState
): SwapAction? {
    val currIdx = localItemIds.indexOfFirst { it == currentId }
    if (currIdx == -1) return null

    val draggedItemInfo = visibleSongItems.find { it.key == currentId }
    val itemHeight = draggedItemInfo?.size?.toFloat() ?: fallbackItemHeight
    val draggedCenterY = pointerY - grabOffsetY + (itemHeight / 2f)

    // Check swap with item ABOVE (currIdx - 1) -> UPWARD SWAP (direction = -1)
    if (currIdx > 0) {
        val prevInstanceId = localItemIds[currIdx - 1]
        val prevItemInfo = visibleSongItems.find { it.key == prevInstanceId }
        if (prevItemInfo != null) {
            val isReversingJustSwapped = (prevInstanceId == reorderState.lastSwappedItemId && reorderState.lastSwapDirection == 1)
            val isLayoutStale = isReversingJustSwapped && (draggedItemInfo == null || draggedItemInfo.offset <= prevItemInfo.offset)
            if (!isLayoutStale) {
                val prevCenterY = prevItemInfo.offset + (prevItemInfo.size / 2f)
                if (draggedCenterY < prevCenterY - swapHysteresisPx) {
                    return SwapAction(
                        fromIndex = currIdx,
                        toIndex = currIdx - 1,
                        swappedItemId = prevInstanceId,
                        direction = -1
                    )
                }
            }
        }
    }

    // Check swap with item BELOW (currIdx + 1) -> DOWNWARD SWAP (direction = 1)
    if (currIdx < localItemIds.lastIndex) {
        val nextInstanceId = localItemIds[currIdx + 1]
        val nextItemInfo = visibleSongItems.find { it.key == nextInstanceId }
        if (nextItemInfo != null) {
            val isReversingJustSwapped = (nextInstanceId == reorderState.lastSwappedItemId && reorderState.lastSwapDirection == -1)
            val isLayoutStale = isReversingJustSwapped && (draggedItemInfo == null || draggedItemInfo.offset >= nextItemInfo.offset)
            if (!isLayoutStale) {
                val nextCenterY = nextItemInfo.offset + (nextItemInfo.size / 2f)
                if (draggedCenterY > nextCenterY + swapHysteresisPx) {
                    return SwapAction(
                        fromIndex = currIdx,
                        toIndex = currIdx + 1,
                        swappedItemId = nextInstanceId,
                        direction = 1
                    )
                }
            }
        }
    }

    return null
}

internal fun <T> applyTargetSwap(
    currentId: String,
    localItems: MutableList<T>,
    idSelector: (T) -> String,
    visibleSongItems: List<PlaylistReorderItemInfo>,
    pointerY: Float,
    grabOffsetY: Float,
    fallbackItemHeight: Float,
    swapHysteresisPx: Float,
    reorderState: PlaylistDragReorderState,
    onHaptic: (() -> Unit)? = null
): Boolean {
    val action = evaluateTargetSwap(
        currentId = currentId,
        localItemIds = localItems.map(idSelector),
        visibleSongItems = visibleSongItems,
        pointerY = pointerY,
        grabOffsetY = grabOffsetY,
        fallbackItemHeight = fallbackItemHeight,
        swapHysteresisPx = swapHysteresisPx,
        reorderState = reorderState
    ) ?: return false

    java.util.Collections.swap(localItems, action.fromIndex, action.toIndex)
    reorderState.lastSwappedItemId = action.swappedItemId
    reorderState.lastSwapDirection = action.direction
    onHaptic?.invoke()
    return true
}

@OptIn(ExperimentalMaterial3Api::class)
internal data class PlaylistTrackItem(
    val instanceId: String,
    val track: Track
)

@Composable
private fun PlaylistDetailView(
    playlist: Playlist,
    openingArtworkActive: Boolean,
    savedAlbums: List<SavedAlbum> = emptyList(),
    currentTrackId: String?,
    isPlaying: Boolean,
    userName: String = "You",
    userAvatarUrl: String? = null,
    onBack: () -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onDeletePlaylist: () -> Unit,
    onSyncPlaylist: ((Playlist) -> Unit)? = null,
    onEditPlaylist: ((String, String, String?, String?) -> Unit)? = null,
    onAddToQueue: ((List<Track>) -> Unit)? = null,
    onPlayNextTrack: ((Track) -> Unit)? = null,
    onAddToQueueTrack: ((Track) -> Unit)? = null,
    onReorderTracks: ((Int, Int) -> Unit)? = null,
    onSetTrackOrder: ((List<Track>) -> Unit)? = null,
    onMenuClick: (Track) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    var showOptionsMenu by remember { mutableStateOf(false) }
    var initialMenuDialog by remember { mutableStateOf<PlaylistDialogType?>(null) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOption by remember { mutableStateOf(PlaylistSortOption.CUSTOM) }
    var showSortMenu by remember { mutableStateOf(false) }

    val validPlaylistTracks = remember(playlist.tracks) {
        playlist.tracks.filter { !it.title.startsWith("Track ") && it.title.isNotBlank() }
    }

    val supportsCustomOrder = !playlist.id.startsWith("smart_") ||
        DownloadTrackOrder.supports(playlist.id)
    val isCustomSort = sortOption == PlaylistSortOption.CUSTOM && searchQuery.isBlank() && supportsCustomOrder
    // Custom order is locked until the lock beside "Custom order" is opened: only then do the
    // drag handles show and a held row drag. Locked, holding a song opens its menu.
    var orderUnlocked by remember(playlist.id) { mutableStateOf(false) }
    val canReorder = isCustomSort && orderUnlocked
    val localItems = remember(playlist.id) {
        androidx.compose.runtime.mutableStateListOf<PlaylistTrackItem>()
    }

    var draggingInstanceId by remember { mutableStateOf<String?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var originalDragIndex by remember { mutableStateOf(-1) }
    var currentPointerY by remember { mutableStateOf(0f) }
    var grabOffsetY by remember { mutableStateOf(0f) }
    var listTopInRoot by remember { mutableStateOf(0f) }
    val reorderState = remember { PlaylistDragReorderState() }
    // Songs ticked while the order is unlocked. Dragging any ticked song moves all of them.
    val selectedIds = remember(playlist.id) { androidx.compose.runtime.mutableStateListOf<String>() }
    // The other ticked songs, lifted out of the list while the group is dragged.
    var groupBefore by remember { mutableStateOf<List<PlaylistTrackItem>>(emptyList()) }
    var groupAfter by remember { mutableStateOf<List<PlaylistTrackItem>>(emptyList()) }
    // The order this screen just saved. Saving writes the songs and then their order, so the
    // database briefly reports the old order in between; until the saved order comes back (or a
    // few seconds pass) other orders are ignored instead of snapping the list back.
    var pendingOrder by remember { mutableStateOf<List<String>?>(null) }
    var pendingOrderAt by remember { mutableStateOf(0L) }
    // Briefly true after a drop or a Top / Bottom move, so the rows glide to their new places.
    var settling by remember { mutableStateOf(false) }
    var landedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var settleTick by remember { mutableStateOf(0) }
    LaunchedEffect(settleTick) {
        if (settleTick == 0) return@LaunchedEffect
        settling = true
        kotlinx.coroutines.delay(420)
        settling = false
        landedIds = emptySet()
    }
    // playlistListState preserved for scroll position retention
    val playlistListState = androidx.compose.runtime.saveable.rememberSaveable(
        playlist.id,
        saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) {
        androidx.compose.foundation.lazy.LazyListState()
    }
    val cascade = rememberPlaylistCascade()
    val reducedMotion = LocalReducedMotion.current
    val pageScope = rememberCoroutineScope()
    LaunchedEffect(playlist.id) {
        if (openingArtworkActive && !reducedMotion &&
            playlistListState.firstVisibleItemIndex == 0 && playlistListState.firstVisibleItemScrollOffset == 0
        ) {
            cascade.play(includeHeader = false)
        }
    }
    var jumpJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun jumpToTop() {
        if (jumpJob?.isActive == true) return
        jumpJob = pageScope.launch {
            if (playlistListState.firstVisibleItemIndex > 15) {
                // A long way down: land at the top at once and let the page ripple back in.
                playlistListState.scrollToItem(0)
                if (!reducedMotion) cascade.play()
            } else {
                // The animated scroll estimates rows it hasn't measured (the header is much
                // taller than a song), so it could stop short partway up. Finish the job if so.
                runCatching { playlistListState.animateScrollToItem(0) }
                if (playlistListState.firstVisibleItemIndex != 0 || playlistListState.firstVisibleItemScrollOffset != 0) {
                    playlistListState.animateScrollBy(-playlistListState.playlistHeaderScrollPx().coerceAtMost(4000f))
                    playlistListState.scrollToItem(0)
                }
            }
        }
    }

    // Rows keep their ids when the playlist is reloaded, so ticks and keys survive a save.
    fun syncLocalItems(tracks: List<Track>) {
        val synced = PlaylistGroupMove.reconcile(localItems.toList(), tracks)
        localItems.clear()
        localItems.addAll(synced)
        val alive = synced.mapTo(HashSet()) { it.instanceId }
        selectedIds.retainAll { it in alive }
    }

    fun rememberSavedOrder() {
        pendingOrder = localItems.map { it.track.id }
        pendingOrderAt = System.currentTimeMillis()
    }

    LaunchedEffect(validPlaylistTracks) {
        if (localItems.isNotEmpty() && !isDragging && draggingInstanceId == null) {
            val incoming = validPlaylistTracks.map { it.id }
            val pending = pendingOrder
            if (pending != null) {
                when (PlaylistGroupMove.judgeReload(incoming, pending, System.currentTimeMillis() - pendingOrderAt)) {
                    // The in-between old order of the save (it can arrive after the new order
                    // already did): keep showing the new one.
                    PlaylistGroupMove.Reload.IGNORE -> return@LaunchedEffect
                    PlaylistGroupMove.Reload.ACCEPT -> Unit
                    PlaylistGroupMove.Reload.ACCEPT_AND_FORGET -> pendingOrder = null
                }
            }
            val tracksDiffer = localItems.size != validPlaylistTracks.size ||
                    localItems.indices.any { localItems[it].track.id != validPlaylistTracks[it].id }
            if (tracksDiffer) syncLocalItems(validPlaylistTracks)
        }
    }

    fun ensureLocalItems() {
        if (localItems.isEmpty() || localItems.size != validPlaylistTracks.size) {
            syncLocalItems(validPlaylistTracks)
        }
    }
    LaunchedEffect(canReorder) {
        if (canReorder) ensureLocalItems() else selectedIds.clear()
    }

    fun moveSelection(toTop: Boolean) {
        ensureLocalItems()
        val picked: (PlaylistTrackItem) -> Boolean = { it.instanceId in selectedIds }
        val moved = if (toTop) PlaylistGroupMove.toTop(localItems.toList(), picked)
            else PlaylistGroupMove.toBottom(localItems.toList(), picked)
        if (moved.map { it.instanceId } == localItems.map { it.instanceId }) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        settling = true
        settleTick++
        localItems.clear()
        localItems.addAll(moved)
        rememberSavedOrder()
        onSetTrackOrder?.invoke(moved.map { it.track })
    }

    fun checkTargetSwap(pointerY: Float) {
        val currentId = draggingInstanceId ?: return
        val visibleSongItems = playlistListState.layoutInfo.visibleItemsInfo
            .filter { it.contentType == "song" }
            .map { PlaylistReorderItemInfo(key = it.key, offset = it.offset, size = it.size) }
        if (visibleSongItems.isEmpty()) return

        val firstVisibleIndex = playlistListState.firstVisibleItemIndex
        val firstVisibleOffset = playlistListState.firstVisibleItemScrollOffset
        val firstVisibleKey = playlistListState.layoutInfo.visibleItemsInfo.firstOrNull()?.key

        val swapped = applyTargetSwap(
            currentId = currentId,
            localItems = localItems,
            idSelector = { it.instanceId },
            visibleSongItems = visibleSongItems,
            pointerY = pointerY,
            grabOffsetY = grabOffsetY,
            fallbackItemHeight = density.run { 56.dp.toPx() },
            swapHysteresisPx = density.run { 10.dp.toPx() },
            reorderState = reorderState,
            onHaptic = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
        )
        // LazyColumn keeps the first visible item's *key* on screen. When that item is one of the
        // swapped pair (dragging near the top), the whole list shifts a row instead, every row's
        // placement animation restarts, and during auto-scroll they never catch up: rows overlap
        // and bounce. Pin the index instead, as the queue's reorder library does.
        if (swapped && (firstVisibleKey == currentId || firstVisibleKey == reorderState.lastSwappedItemId)) {
            playlistListState.requestScrollToItem(firstVisibleIndex, firstVisibleOffset)
        }
    }

    // Frame-synced auto-scroll: uses withFrameNanos (Choreographer/vsync) for 120fps smooth scrolling
    LaunchedEffect(isDragging) {
        if (!isDragging) return@LaunchedEffect
        val edgeZonePx = density.run { 160.dp.toPx() }
        val maxSpeedPxPerSec = density.run { 750.dp.toPx() }

        var lastFrameNanos = 0L

        while (isDragging && isActive) {
            val frameNanos = withFrameNanos { it }

            if (lastFrameNanos == 0L) {
                lastFrameNanos = frameNanos
                continue
            }

            val dtSec = (frameNanos - lastFrameNanos).coerceAtMost(32_000_000L) / 1_000_000_000f
            lastFrameNanos = frameNanos

            val viewportHeight = playlistListState.layoutInfo.viewportSize.height.toFloat()
            if (viewportHeight <= 0f) continue

            val pointerY = currentPointerY
            val firstSongInfo = playlistListState.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == "song" }
            val isFirstTrackAtTop = firstSongInfo != null && firstSongInfo.key == localItems.firstOrNull()?.instanceId && firstSongInfo.offset >= 0

            val scrollDelta = when {
                pointerY < edgeZonePx && playlistListState.canScrollBackward && !isFirstTrackAtTop -> {
                    val factor = ((edgeZonePx - pointerY) / edgeZonePx).coerceIn(0f, 1f)
                    -(factor * maxSpeedPxPerSec * dtSec)
                }
                pointerY > (viewportHeight - edgeZonePx) && playlistListState.canScrollForward -> {
                    val factor = ((pointerY - (viewportHeight - edgeZonePx)) / edgeZonePx).coerceIn(0f, 1f)
                    factor * maxSpeedPxPerSec * dtSec
                }
                else -> 0f
            }

            if (scrollDelta != 0f) {
                playlistListState.scrollBy(scrollDelta)
                checkTargetSwap(pointerY)
            }
        }
    }

    // Group drag as a train: the other ticked songs gather behind the dragged one and follow it,
    // each chasing the car ahead on a soft spring, so they trail and swing a little (wobble) when
    // the finger moves and bunch up again when it stops.
    val trainCars = remember { androidx.compose.runtime.mutableStateListOf<PlaylistTrainCar>() }
    var leaderTilt by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(isDragging) {
        if (!isDragging) {
            leaderTilt = 0f
            trainCars.clear()
            return@LaunchedEffect
        }
        val gap = density.run { 6.dp.toPx() }
        var last = 0L
        var lastLeaderY = currentPointerY - grabOffsetY
        var leaderVelocity = 0f
        while (isDragging && isActive) {
            val now = withFrameNanos { it }
            if (last == 0L) { last = now; continue }
            val dt = (now - last).coerceAtMost(32_000_000L) / 1_000_000_000f
            last = now
            if (dt <= 0f) continue
            val leaderY = currentPointerY - grabOffsetY
            val instant = (leaderY - lastLeaderY) / dt
            lastLeaderY = leaderY
            leaderVelocity += (instant - leaderVelocity) * (dt * 14f).coerceAtMost(1f)
            leaderTilt = PlaylistTrainPhysics.tilt(leaderVelocity, maxDegrees = 1.2f)
            var aheadY = leaderY
            trainCars.forEachIndexed { i, car ->
                PlaylistTrainPhysics.step(car, target = aheadY + gap, carIndex = i, dt = dt)
                aheadY = car.y
            }
        }
    }

    val displayedItems: List<PlaylistTrackItem> = remember(isCustomSort, localItems.size, sortOption, validPlaylistTracks, searchQuery) {
        if (isCustomSort && localItems.isNotEmpty()) {
            localItems
        } else {
            val sortedTracks = sortedPlaylistTracks(validPlaylistTracks, sortOption)
            val searchFiltered = if (searchQuery.isBlank()) {
                sortedTracks
            } else {
                sortedTracks.filter {
                    it.title.contains(searchQuery, ignoreCase = true) ||
                    it.artist.contains(searchQuery, ignoreCase = true)
                }
            }
            searchFiltered.mapIndexed { index, track ->
                PlaylistTrackItem(instanceId = "${track.id}_$index", track = track)
            }
        }
    }

    val displayedTracks = remember(displayedItems) { displayedItems.map { it.track } }
    val onPlayTrackWithList: (Track) -> Unit = remember(displayedTracks) {
        { track -> onPlayTrack(track, displayedTracks) }
    }

    val durationFormatted = remember(playlist.tracks) {
        val totalSeconds = playlist.tracks.sumOf { it.duration }
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        if (hours > 0) {
            String.format("%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format("%d:%02d", minutes, seconds)
        }
    }

    androidx.activity.compose.BackHandler(enabled = true) {
        if (showOptionsMenu) {
            showOptionsMenu = false
        } else if (selectedIds.isNotEmpty()) {
            selectedIds.clear()
        } else if (isSearchActive) {
            isSearchActive = false
            searchQuery = ""
        } else {
            onBack()
        }
    }

    // The cover fills the top of the page edge to edge and fades into it, with the back / search
    // buttons floating over it. Searching collapses the header and puts them in a plain bar.
    val glassHero = true
    val heroMode = glassHero && !isSearchActive
    // The hero cover is recorded on its own, so the buttons over and under it can render it as
    // liquid glass (the page's own backdrop can't be used here: these buttons are part of it).
    val heroBackdrop = rememberLayerBackdrop()
    val heroGlass = com.auralis.music.ui.components.rememberPageHeaderGlass(heroBackdrop)?.takeIf { heroMode }
    // The back / search buttons float over the whole scrolling page, so they refract the list
    // itself. With only the cover recorded they went blank once it scrolled out from under them.
    // The page colour is drawn into the recording, and reading the scroll position re-records it
    // as the list moves.
    val barBackdrop = rememberDetailHeaderBackdrop(MaterialTheme.dynamicBackground, playlistListState)
    val playlistHeaderBlur = rememberScrollHeaderBlur()
    // Stays on while searching: the search bar keeps the app's glass (or frost) look instead of
    // snapping to a flat fill.
    val barGlass = com.auralis.music.ui.components.rememberPageHeaderGlass(barBackdrop)
    val topBarButton: Modifier = if (barGlass != null) {
        Modifier.liquidGlass(barGlass, CircleShape, tint = com.auralis.music.ui.glass.glassBarTint(barGlass.isDark),
            blurRadius = com.auralis.music.ui.glass.ARTWORK_GLASS_BLUR, vibrant = false)
    } else Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
    val topBarIcon = if (barGlass != null) Color.White else MaterialTheme.colorScheme.onSurface

    // Liquid glass: the bar always floats in the same place, so opening search never moves the
    // buttons. It fades in a solid page-coloured backing while searching, and the list makes room
    // under it with a gap that grows as the header folds away.
    // Every part of the open / close (field, backing, gap, header fold) shares one duration and
    // curve, so nothing finishes early and drags the rest.
    val playlistMotion = com.auralis.music.ui.theme.LocalInterfaceMotion.current
    val searchMotionMs = playlistMotion.duration(420)
    val searchEasing = com.auralis.music.ui.theme.AuralisEasing.Standard
    val searchBarBacking by animateFloatAsState(if (glassHero && isSearchActive) 1f else 0f, tween(searchMotionMs, easing = searchEasing), label = "searchBarBacking")
    val searchBarGap by animateDpAsState(if (glassHero && isSearchActive) 58.dp else 0.dp, tween(searchMotionMs, easing = searchEasing), label = "searchBarGap")
    val pageColor = MaterialTheme.dynamicBackground
    // The page runs up behind the status bar so the cover continues under it (no band of page
    // colour above the artwork); the buttons and the search bar stay below it.
    val statusBarInset = com.auralis.music.ui.player.playerStatusBarInsets.asPaddingValues().calculateTopPadding()
    // The hero cover is a full-width square; the title sits 72dp above its bottom edge.
    val cascadeRisePx = with(density) { 22.dp.toPx() }
    var toolbarBottom by remember { androidx.compose.runtime.mutableFloatStateOf(Float.NaN) }
    var sortRowHeight by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val headerCollapsed by rememberDetailTitlePillVisibility(
        listState = playlistListState,
        headerKey = PLAYLIST_HEADER_KEY,
        headerIndex = if (glassHero) 1 else 0,
        listTopInRoot = { listTopInRoot },
        toolbarBottomInRoot = { toolbarBottom },
        trailingHeaderContentPx = { sortRowHeight }
    )
    val topBar: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (playlistHeaderBlur != null || searchBarBacking <= 0f) return@drawBehind
                    if (barGlass != null) {
                        // Glass / frost: the list stays visible behind the floating field, fading
                        // out only under the status bar so text never runs into the clock.
                        val solidUntil = (statusBarInset.toPx() / size.height).coerceIn(0f, 1f)
                        drawRect(
                            Brush.verticalGradient(
                                0f to pageColor.copy(alpha = searchBarBacking),
                                solidUntil to pageColor.copy(alpha = searchBarBacking * 0.9f),
                                1f to Color.Transparent
                            )
                        )
                    } else drawRect(pageColor.copy(alpha = searchBarBacking))
                }
                .padding(top = if (glassHero) statusBarInset else 0.dp)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)
                .onGloballyPositioned { toolbarBottom = it.positionInRoot().y + it.size.height },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            com.auralis.music.ui.glass.FloatingPageButton(
                Icons.AutoMirrored.Filled.ArrowBack, str(R.string.back), barBackdrop,
                overArtwork = glassHero, onClick = onBack
            )
            // The search field grows out of the search button.
            AnimatedVisibility(
                visible = isSearchActive,
                enter = fadeIn(tween(playlistMotion.duration(240), delayMillis = playlistMotion.duration(40), easing = searchEasing)) +
                    expandHorizontally(tween(searchMotionMs, easing = searchEasing), expandFrom = Alignment.End, clip = false) +
                    scaleIn(tween(searchMotionMs, easing = searchEasing), initialScale = 0.9f,
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)),
                exit = fadeOut(tween(playlistMotion.duration(180), easing = searchEasing)) +
                    shrinkHorizontally(tween(playlistMotion.duration(340), easing = searchEasing), shrinkTowards = Alignment.End, clip = false) +
                    scaleOut(tween(playlistMotion.duration(340), easing = searchEasing), targetScale = 0.9f,
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)),
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
            ) {
                PlaylistSearchField(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    resultCount = if (searchQuery.isBlank()) null else displayedItems.size,
                    glass = barGlass,
                    // Keyboard comes up once the field has mostly grown, so the two don't fight
                    // over the same frames.
                    focusDelayMs = (searchMotionMs * 0.6f).toLong()
                )
            }
            IconButton(
                onClick = {
                    isSearchActive = !isSearchActive
                    if (!isSearchActive) searchQuery = ""
                },
                modifier = Modifier.size(46.dp).tactileBounce(scaleDown = 0.88f).then(topBarButton)
            ) {
                // The magnifier turns into the close mark instead of swapping in one frame.
                Crossfade(isSearchActive, animationSpec = tween(playlistMotion.duration(260), easing = searchEasing), label = "searchIcon") { active ->
                    Icon(
                        imageVector = if (active) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = str(R.string.search),
                        tint = if (active) LIME_TEXT else topBarIcon,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .then(if (glassHero) Modifier.underStatusBar() else Modifier)
            .fillMaxSize()
            .background(MaterialTheme.dynamicBackground)
    ) {
    Column(modifier = Modifier.fillMaxSize()) {
        // ================================================================
        // 1. TOP APP BAR: Back Arrow (Left) + Search Icon (Right)
        // ================================================================
        if (!glassHero) topBar()

        // Opening search leaves the list where it is. Only typing jumps to the top, where the
        // filtered results start (the row being looked at may have been filtered out).
        LaunchedEffect(searchQuery) {
            if (isSearchActive && searchQuery.isNotBlank()) playlistListState.scrollToItem(0)
        }

        // ================================================================
        // 2. MAIN SCROLLABLE BODY
        // ================================================================
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                state = playlistListState,
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { listTopInRoot = it.positionInRoot().y }
                    .rubberBandOverscroll(playlistListState, enabled = !isDragging)
                    .then(if (glassHero) Modifier.layerBackdrop(barBackdrop) else Modifier)
                    .scrollHeaderSource(playlistHeaderBlur),
                contentPadding = bottomChromePadding()
            ) {
                if (glassHero) {
                    // While searching, results start below the status bar as well as the search bar.
                    item(key = "search_bar_gap", contentType = "gap") {
                        Spacer(Modifier.height(searchBarGap + statusBarInset * (searchBarGap / 58.dp)))
                    }
                }
                // Header Content
                item(key = PLAYLIST_HEADER_KEY, contentType = "header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .playlistCascadeLayer(cascade, { if (cascade.includesHeader) 0 else -1 }, cascadeRisePx)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Searching folds the cover, title and buttons away so results sit right under
                        // the search bar; closing search unfolds them again.
                        AnimatedVisibility(
                            visible = !isSearchActive,
                            enter = expandVertically(tween(searchMotionMs, easing = searchEasing), expandFrom = Alignment.Top) +
                                fadeIn(tween(playlistMotion.duration(300), delayMillis = playlistMotion.duration(60), easing = searchEasing)),
                            exit = shrinkVertically(tween(searchMotionMs, easing = searchEasing), shrinkTowards = Alignment.Top) +
                                fadeOut(tween(playlistMotion.duration(220), easing = searchEasing)) +
                                scaleOut(tween(searchMotionMs, easing = searchEasing), targetScale = 0.92f,
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)),
                            // Spans the full screen width: the animation clips to its own bounds, and
                            // inside the page's 24dp padding it cut the edge-to-edge cover short,
                            // leaving a dark bar down each side.
                            modifier = Modifier.layout { measurable, constraints ->
                                val side = 24.dp.roundToPx()
                                val placeable = measurable.measure(
                                    constraints.copy(
                                        minWidth = constraints.minWidth + side * 2,
                                        maxWidth = constraints.maxWidth + side * 2
                                    )
                                )
                                layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
                            }
                        ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.Start
                        ) {
                        // Centered Hero Cover (210dp x 210dp) with Custom Cover or 4-Quadrant Collage.
                        // Liquid glass: full-bleed square cover fading into the page instead.
                        val heroOverlapPx = with(LocalDensity.current) { 72.dp.roundToPx() }
                        Box(
                            modifier = if (glassHero) {
                                Modifier
                                    .layout { measurable, constraints ->
                                        val sidePad = 20.dp.roundToPx()
                                        val width = constraints.maxWidth + sidePad * 2
                                        val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(width, width))
                                        // Reports less height than it draws, so the title sits on the faded bottom.
                                        layout(constraints.maxWidth, (width - heroOverlapPx).coerceAtLeast(0)) {
                                            placeable.place(-sidePad, 0)
                                        }
                                    }
                                    // Trails the page as it scrolls, softening as it goes.
                                    .playlistHeroDrift(playlistListState, playlistMotion)
                                    .background(CARD_DARK_BG)
                                    .layerBackdrop(heroBackdrop)
                            } else Modifier
                                .size(210.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(CARD_DARK_BG)
                        ) {
                            val artworkCorner = if (glassHero) 0.dp else 18.dp
                            val pageBackground = MaterialTheme.dynamicBackground
                            val artworkScrim = if (glassHero) remember(pageBackground) {
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.30f),
                                    0.22f to Color.Transparent,
                                    0.55f to Color.Transparent,
                                    1f to pageBackground
                                )
                            } else null
                            Box(Modifier.matchParentSize().then(detailArtworkArrival(
                                playlistArtworkKey(playlist.id),
                                corner = artworkCorner,
                                active = openingArtworkActive,
                                scrim = artworkScrim
                            ))) {
                                PlaylistCoverArt(playlist, savedAlbums, cornerRadius = artworkCorner, crossfade = false)
                                if (artworkScrim != null) Box(Modifier.matchParentSize().background(artworkScrim))
                            }

                            // Edit Pencil Overlay in bottom right corner (Opens Edit Photo & Name dialog)
                            if (!playlist.id.startsWith("smart_")) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(
                                            end = if (glassHero) 20.dp else 8.dp,
                                            bottom = if (glassHero) 84.dp else 8.dp,
                                            start = 8.dp, top = 8.dp
                                        )
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.75f))
                                        .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                                        .clickable {
                                            initialMenuDialog = PlaylistDialogType.EDIT
                                            showOptionsMenu = true
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = str(R.string.edit_playlist_photo_and_name),
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(if (glassHero) 0.dp else 16.dp))

                        // Playlist Title
                        Text(
                            text = playlist.title,
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 34.sp,
                            lineHeight = 38.sp,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Subtitle: Track count, duration
                        val trackCountStr = "${playlist.tracks.size} ${if (playlist.tracks.size == 1) "track" else "tracks"}"
                        val subtitle = if (playlist.tracks.isNotEmpty()) "$trackCountStr • $durationFormatted" else trackCountStr

                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Author Row
                        val authorName = if (userName.isNotBlank() && !userName.contains("listener", ignoreCase = true)) userName else "You"
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!userAvatarUrl.isNullOrBlank()) {
                                    ArtworkCard(
                                        url = userAvatarUrl,
                                        fallbackTrack = null,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 11.dp,
                                        contentDescription = authorName
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = authorName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Description text (if any)
                        if (!playlist.description.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = playlist.description!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // ========================================================
                        // 3. ACTION BUTTONS ROW
                        // ========================================================
                        val onAccentColor = if (heroGlass != null) com.auralis.music.ui.glass.glassContentColor(heroGlass.isDark) else MaterialTheme.colorScheme.onPrimary
                        val roundFill: Modifier = if (heroGlass != null) {
                            Modifier.liquidGlass(heroGlass, CircleShape, tint = com.auralis.music.ui.glass.glassBarTint(heroGlass.isDark))
                        } else Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        val roundTint = if (heroGlass != null) onAccentColor else MaterialTheme.colorScheme.onSurface
                        val shuffleControl = com.auralis.music.ui.player.LocalShuffleControl.current
                        val shuffleLitFill: Modifier = if (heroGlass != null) {
                            Modifier.liquidGlass(heroGlass, CircleShape, tint = LIME_TEXT.copy(alpha = if (heroGlass.isDark) .34f else .24f))
                        } else Modifier.clip(CircleShape).background(LIME_TEXT.copy(alpha = .22f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .then(
                                        if (heroGlass != null) Modifier.liquidGlass(
                                            heroGlass, RoundedCornerShape(26.dp),
                                            tint = LIME_TEXT.copy(alpha = if (heroGlass.isDark) .34f else .24f)
                                        )
                                        else Modifier.clip(RoundedCornerShape(26.dp)).background(LIME_TEXT)
                                    )
                                    .tactileBounce(scaleDown = 0.95f) {
                                        if (displayedTracks.isNotEmpty()) {
                                            val start = shuffleControl?.startIndex(displayedTracks) ?: 0
                                            onPlayTrack(displayedTracks[start], displayedTracks)
                                        }
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.PlayArrow, null, tint = onAccentColor, modifier = Modifier.size(24.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(str(R.string.play), color = onAccentColor, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                            // The device-wide shuffle switch (lit with a dot while on, like Spotify).
                            val shuffleOn = shuffleControl?.isOn == true
                            Box(
                                modifier = Modifier.size(52.dp)
                                    .then(if (shuffleOn) shuffleLitFill else roundFill)
                                    .tactileBounce(scaleDown = 0.90f) { shuffleControl?.toggle?.invoke() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Shuffle, str(R.string.shuffle), tint = if (shuffleOn) LIME_TEXT else roundTint, modifier = Modifier.size(22.dp))
                                if (shuffleOn) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp).size(4.dp).background(LIME_TEXT, CircleShape))
                            }
                            Box(
                                modifier = Modifier.size(52.dp).then(roundFill).tactileBounce(scaleDown = 0.90f) { showOptionsMenu = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.MoreVert, str(R.string.playlist_options), tint = roundTint, modifier = Modifier.size(22.dp))
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                        }
                        }

                        // ========================================================
                        // Sort Order Dropdown Menu
                        // ========================================================
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onSizeChanged { sortRowHeight = it.height }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Sort Order Dropdown
                            Box {
                                // Liquid glass: the same glass popup as long-pressing a song or playlist.
                                val sortGlass = com.auralis.music.ui.glass.LocalLiquidGlass.current
                                val sortAnchor = remember { com.auralis.music.ui.components.ContextMenuAnchor() }
                                val sortScope = rememberCoroutineScope()
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .then(if (sortGlass != null) Modifier.tapMenuAnchor(sortAnchor) else Modifier)
                                        .clickable {
                                            if (sortGlass != null) sortAnchor.captureForTap(sortScope)
                                            showSortMenu = true
                                        }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = sortOption.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 14.sp
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = str(R.string.sort_options),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                if (sortGlass != null) {
                                    if (showSortMenu) {
                                        val tick = MaterialTheme.colorScheme.primary
                                        GlassContextMenu(
                                            anchor = sortAnchor,
                                            items = PlaylistSortOption.values().map { option ->
                                                GlassMenuItem(
                                                    label = com.auralis.music.ui.i18n.UiLabels.of(option.label),
                                                    icon = if (sortOption == option) Icons.Default.Check else null,
                                                    tint = if (sortOption == option) tick else null
                                                ) { sortOption = option }
                                            },
                                            onDismiss = { showSortMenu = false }
                                        )
                                    }
                                } else com.auralis.music.ui.components.AuralisDropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.surface)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                ) {
                                    PlaylistSortOption.values().forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = com.auralis.music.ui.i18n.UiLabels.of(option.label),
                                                    color = if (sortOption == option) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (sortOption == option) FontWeight.Bold else FontWeight.Normal,
                                                    fontSize = 14.sp
                                                )
                                            },
                                            onClick = {
                                                sortOption = option
                                                showSortMenu = false
                                            },
                                            trailingIcon = {
                                                if (sortOption == option) {
                                                    Icon(
                                                        imageVector = Icons.Default.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            if (isCustomSort) {
                                val lockContext = androidx.compose.ui.platform.LocalContext.current
                                IconButton(
                                    onClick = {
                                        orderUnlocked = !orderUnlocked
                                        Toast.makeText(
                                            lockContext,
                                            if (orderUnlocked) str(R.string.playlist_order_unlocked_select) else str(R.string.playlist_order_locked),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(
                                        imageVector = if (orderUnlocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                        contentDescription = if (orderUnlocked) str(R.string.lock_playlist_order) else str(R.string.unlock_playlist_order),
                                        tint = if (orderUnlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // ================================================================
                // 4. TRACKS LIST
                // ================================================================
                itemsIndexed(
                    items = displayedItems,
                    key = { _, item -> item.instanceId },
                    contentType = { _, _ -> "song" }
                ) { songIndex, item ->
                    val track = item.track
                    val isCurrent = track.id == currentTrackId
                    val isItemBeingDragged = draggingInstanceId == item.instanceId

                    PlaylistTrackRow(
                        track = track,
                        rowIndex = songIndex,
                        isCurrent = isCurrent,
                        isPlaying = isPlaying,
                        isCustomSort = canReorder,
                        isItemBeingDragged = isItemBeingDragged,
                        isDragging = isDragging,
                        isSettling = settling,
                        isLanding = item.instanceId in landedIds,
                        isSelected = item.instanceId in selectedIds,
                        isSelecting = selectedIds.isNotEmpty(),
                        onToggleSelect = {
                            if (!isDragging) {
                                if (!selectedIds.remove(item.instanceId)) selectedIds.add(item.instanceId)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onPlayTrack = onPlayTrackWithList,
                        onMenuClick = onMenuClick,
                        onPlayNext = onPlayNextTrack,
                        onAddToQueue = onAddToQueueTrack,
                        listTopInRoot = listTopInRoot,
                        onReorderDragStart = { pointerY ->
                            ensureLocalItems()
                            val index = localItems.indexOfFirst { it.instanceId == item.instanceId }
                            val visibleItem = playlistListState.layoutInfo.visibleItemsInfo
                                .firstOrNull { it.key == item.instanceId }
                            if (index >= 0 && visibleItem != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                originalDragIndex = index
                                draggingInstanceId = item.instanceId
                                grabOffsetY = pointerY - visibleItem.offset
                                currentPointerY = pointerY
                                reorderState.reset()
                                // Dragging a ticked song carries every ticked song: the others
                                // leave the list now and land around it on release.
                                if (item.instanceId in selectedIds && selectedIds.size > 1) {
                                    val anchor = localItems[index]
                                    val (before, after) = PlaylistGroupMove.splitAroundAnchor(
                                        localItems.toList(), anchor
                                    ) { it.instanceId in selectedIds }
                                    groupBefore = before
                                    groupAfter = after
                                    // The nearest few ride visibly behind the dragged song, each
                                    // starting from where it sits now (off-screen ones fly in
                                    // from that edge).
                                    val leaderY = pointerY - grabOffsetY
                                    val viewport = playlistListState.layoutInfo.viewportSize.height.toFloat()
                                    val positions = (before + after).mapNotNull { carried ->
                                        val at = localItems.indexOf(carried)
                                        if (at < 0) null else carried to at
                                    }.sortedBy { (_, at) -> kotlin.math.abs(at - index) }
                                    trainCars.clear()
                                    positions.take(PlaylistTrainPhysics.VISIBLE_CARS).forEach { (carried, at) ->
                                        val onScreen = playlistListState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == carried.instanceId }?.offset?.toFloat()
                                        val startY = onScreen
                                            ?: if (at < index) leaderY - viewport * 0.3f else leaderY + viewport * 0.3f
                                        trainCars.add(PlaylistTrainCar(carried, startY))
                                    }
                                    val lifted = (before + after).map { it.instanceId }.toSet()
                                    localItems.removeAll { it.instanceId in lifted }
                                } else {
                                    groupBefore = emptyList()
                                    groupAfter = emptyList()
                                }
                                isDragging = true
                            }
                        },
                        onReorderDrag = { deltaY ->
                            if (isDragging) {
                                currentPointerY += deltaY
                                checkTargetSwap(currentPointerY)
                            }
                        },
                        onReorderDragEnd = {
                            val finalIndex = localItems.indexOfFirst { it.instanceId == draggingInstanceId }
                            val startIndex = originalDragIndex
                            val before = groupBefore
                            val after = groupAfter
                            val anchor = localItems.getOrNull(finalIndex)
                            if (anchor != null && (before.isNotEmpty() || after.isNotEmpty())) {
                                // Where the dragged song sits now, so it stays put once the songs
                                // that rode with it go back above it (otherwise it slid down a
                                // second time after landing).
                                val anchorInfo = playlistListState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { it.key == anchor.instanceId }
                                val regrouped = PlaylistGroupMove.insertAroundAnchor(localItems.toList(), anchor, before, after)
                                landedIds = (before + after).mapTo(HashSet()) { it.instanceId }
                                localItems.clear()
                                localItems.addAll(regrouped)
                                if (anchorInfo != null && before.isNotEmpty() && anchorInfo.size > 0) {
                                    val firstSongLazyIndex = anchorInfo.index - finalIndex
                                    PlaylistGroupMove.scrollToKeepAnchor(
                                        anchorLazyIndex = anchorInfo.index + before.size,
                                        anchorTop = anchorInfo.offset,
                                        rowHeight = anchorInfo.size,
                                        firstSongLazyIndex = firstSongLazyIndex
                                    )?.let { (item, offset) ->
                                        playlistListState.requestScrollToItem(item, offset)
                                    }
                                }
                            }
                            groupBefore = emptyList()
                            groupAfter = emptyList()
                            val grouped = before.isNotEmpty() || after.isNotEmpty()
                            if (grouped) {
                                settling = true
                                settleTick++
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            isDragging = false
                            draggingInstanceId = null
                            originalDragIndex = -1
                            reorderState.reset()
                            if (grouped) {
                                rememberSavedOrder()
                                onSetTrackOrder?.invoke(localItems.map { it.track })
                            } else if (startIndex >= 0 && finalIndex >= 0 && startIndex != finalIndex) {
                                rememberSavedOrder()
                                onReorderTracks?.invoke(startIndex, finalIndex)
                            }
                        },
                        onReorderDragCancel = {
                            // Lifted songs come back with their ids, so they stay ticked.
                            val lifted = groupBefore + groupAfter
                            if (lifted.isNotEmpty()) localItems.addAll(lifted)
                            syncLocalItems(validPlaylistTracks)
                            groupBefore = emptyList()
                            groupAfter = emptyList()
                            isDragging = false
                            draggingInstanceId = null
                            originalDragIndex = -1
                            reorderState.reset()
                        },
                        onRemoveFromPlaylist = { trackId ->
                            val removed = localItems.filter { it.track.id == trackId }.map { it.instanceId }.toSet()
                            selectedIds.removeAll { it in removed }
                            localItems.removeAll { it.track.id == trackId }
                            onRemoveTrack(trackId)
                        },
                        modifier = Modifier.playlistCascadeLayer(cascade, { songIndex + 1 }, cascadeRisePx)
                    )
                }

                // The selection bar floats over the end of the list: make room so the last songs
                // can still scroll out from under it.
                item(key = "selection_bar_room", contentType = "gap") {
                    val room by animateDpAsState(
                        if (canReorder && selectedIds.isNotEmpty()) 76.dp else 0.dp,
                        tween(260, easing = FastOutSlowInEasing), label = "selectionBarRoom"
                    )
                    Spacer(Modifier.height(room))
                }
            }

            // A fast scroller for long playlists: slides in while scrolling; hold and drag the handle.
            if (displayedItems.size > 40 && !isDragging) {
                val chromePadding = bottomChromePadding()
                PlaylistFastScroller(
                    state = playlistListState,
                    songCount = displayedItems.size,
                    // The songs follow the header (and the search-bar gap when the glass header is on).
                    firstSongIndex = if (glassHero) 2 else 1,
                    songAt = { displayedItems.getOrNull(it)?.track },
                    listTopInRoot = { listTopInRoot },
                    // The list is this glass's backdrop and the scroller sits outside it, so it can be a lens.
                    glass = barGlass,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(
                            top = statusBarInset + 72.dp,
                            bottom = chromePadding.calculateBottomPadding() + 8.dp
                        )
                )
            }

            // ================================================================
            // FLOATING DRAGGED CARD OVERLAY (and, for ticked songs, the train behind it)
            // ================================================================
            val draggedTrack = localItems.find { it.instanceId == draggingInstanceId }?.track
            if (isDragging && draggedTrack != null) {
                val carried = groupBefore.size + groupAfter.size
                val grouped = carried > 0
                // Farthest car first, so each car sits under the one ahead of it.
                trainCars.indices.reversed().forEach { i ->
                    val car = trainCars[i]
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .offset { IntOffset(0, car.y.roundToInt()) }
                            .zIndex(990f - i)
                            .graphicsLayer {
                                val shrink = 1f - 0.035f * (i + 1)
                                scaleX = shrink
                                scaleY = shrink
                                rotationZ = car.tilt
                                alpha = (1f - 0.14f * i).coerceAtLeast(0.4f)
                            }
                    ) {
                        PlaylistDraggedRowVisual(
                            track = car.item.track,
                            ticked = true,
                            carried = 0,
                            asCard = true
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .offset {
                            IntOffset(
                                x = 0,
                                y = (currentPointerY - grabOffsetY).roundToInt()
                            )
                        }
                        .zIndex(999f)
                        .graphicsLayer { if (grouped) rotationZ = leaderTilt }
                ) {
                    // A single dragged row looks exactly like a normal row (no card or lift): it
                    // just follows the finger. Leading a group it becomes a card, so the songs
                    // trailing behind it read as one stack.
                    PlaylistDraggedRowVisual(
                        track = draggedTrack,
                        ticked = draggingInstanceId in selectedIds,
                        carried = carried,
                        asCard = grouped
                    )
                }
            }

            // ================================================================
            // SELECTION BAR: ticked songs can jump to the top or bottom together
            // ================================================================
            if (canReorder && selectedIds.isNotEmpty() && !isDragging) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottomChromePadding(start = 16.dp, end = 16.dp, gap = 8.dp))
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = str(R.string.playlist_songs_selected, selectedIds.size),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { moveSelection(toTop = true) }) {
                        Icon(
                            imageVector = Icons.Default.VerticalAlignTop,
                            contentDescription = str(R.string.playlist_move_selected_to_top),
                            tint = LIME_TEXT,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(str(R.string.playlist_move_to_top), color = LIME_TEXT)
                    }
                    TextButton(onClick = { moveSelection(toTop = false) }) {
                        Icon(
                            imageVector = Icons.Default.VerticalAlignBottom,
                            contentDescription = str(R.string.playlist_move_selected_to_bottom),
                            tint = LIME_TEXT,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(str(R.string.playlist_move_to_bottom), color = LIME_TEXT)
                    }
                    // Done finishes arranging: clears the ticks and locks the order again, so the
                    // circles go away without having to press back.
                    Text(
                        text = str(R.string.done),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .padding(start = 4.dp, end = 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(LIME_TEXT)
                            .clickable {
                                selectedIds.clear()
                                orderUnlocked = false
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
    ScrollHeaderBlur(playlistHeaderBlur, pageColor, headerHeight = statusBarInset + 58.dp)
    // Drawn before the top bar so the back button covers the chip's tucked position.
    if (glassHero) {
        val chipModifier: Modifier = if (barGlass != null) {
            Modifier.liquidGlass(barGlass, RoundedCornerShape(23.dp), tint = com.auralis.music.ui.glass.glassBarTint(barGlass.isDark),
                blurRadius = com.auralis.music.ui.glass.ARTWORK_GLASS_BLUR, vibrant = false)
        } else Modifier.clip(RoundedCornerShape(23.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        CollapsedArtworkTitle(
            visible = headerCollapsed && !isSearchActive,
            title = playlist.title,
            chipModifier = chipModifier,
            textColor = topBarIcon,
            onClick = { jumpToTop() },
            cover = { PlaylistCoverArt(playlist, savedAlbums, cornerRadius = 9.dp) },
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp + 46.dp + 10.dp, top = statusBarInset + 12.dp)
        )
    }
    // Floats over the hero cover in liquid glass mode.
    if (glassHero) topBar()
    }

    if (showOptionsMenu) {
        PlaylistOptionsBottomSheet(
            playlist = playlist,
            initialDialog = initialMenuDialog,
            downloadTracks = sortedPlaylistTracks(playlist.tracks, sortOption),
            onDismiss = {
                showOptionsMenu = false
                initialMenuDialog = null
            },
            onEditPlaylist = onEditPlaylist,
            onAddToQueue = onAddToQueue,
            onDeletePlaylist = {
                showOptionsMenu = false
                initialMenuDialog = null
                onDeletePlaylist()
            },
            onClearAllDownloads = {
                showOptionsMenu = false
                initialMenuDialog = null
                com.auralis.music.data.download.AuralisDownloadManager.clearAllDownloads()
            }
        )
    }
}

// ============================================================================
// 📑 PLAYLIST OPTIONS BOTTOM SHEET & DIALOGS
// ============================================================================

internal enum class PlaylistDialogType {
    EDIT, EXPORT, DELETE, DELETE_ALL_DOWNLOADS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistOptionsBottomSheet(
    playlist: Playlist,
    initialDialog: PlaylistDialogType? = null,
    downloadTracks: List<Track> = playlist.tracks,
    onDismiss: () -> Unit,
    onEditPlaylist: ((String, String, String?, String?) -> Unit)? = null,
    onAddToQueue: ((List<Track>) -> Unit)? = null,
    onDeletePlaylist: (() -> Unit)? = null,
    onClearAllDownloads: (() -> Unit)? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val syncPlaylist = LocalPlaylistSync.current
    var activeDialog by remember { mutableStateOf(initialDialog) }

    var editTitle by remember(playlist.title) { mutableStateOf(playlist.title) }
    var editDesc by remember(playlist.description) { mutableStateOf(playlist.description ?: "") }
    var editCoverUrl by remember(playlist.coverUrl) { mutableStateOf(playlist.coverUrl ?: "") }
    var selectedExportFormat by remember { mutableStateOf("CSV") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                val encoded = com.auralis.music.util.ArtworkProcessor.encodeImageUriToDataUri(context, uri.toString())
                withContext(Dispatchers.Main) {
                    editCoverUrl = encoded ?: uri.toString()
                }
            }
        }
    }

    val isSmartPlaylistMenu = playlist.id.startsWith("smart_")
    // Same rule as the Library card: the playlist's own cover unless the card shows a song collage
    // (blank cover, or one that's replaced by its songs), then that collage's first song. A blank
    // saved cover used to slip past `?:` and leave a music note with no background.
    val coverUrl = remember(playlist.coverUrl, playlist.tracks) {
        val distinct = getDistinctArtworkTracks(playlist.tracks)
        playlist.coverUrl?.takeIf { it.isNotBlank() && !usesTrackCollage(playlist, distinct.size) }
            ?: distinct.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
            ?: playlist.tracks.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
            ?: playlist.coverUrl?.takeIf { it.isNotBlank() }
    }
    fun addPlaylistToQueue() {
        onAddToQueue?.invoke(playlist.tracks)
        Toast.makeText(context, str(R.string.added_x_tracks_to_queue, playlist.tracks.size), Toast.LENGTH_SHORT).show()
    }
    fun sharePlaylist() {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, playlist.title)
            putExtra(
                Intent.EXTRA_TEXT,
                str(R.string.listen_to_x_on_auralis_music_x_songs_dow, playlist.title, playlist.tracks.size)
            )
        }
        context.startActivity(Intent.createChooser(shareIntent, str(R.string.share_playlist)))
    }
    fun downloadPlaylist() {
        com.auralis.music.data.download.PlaylistDownloadCoordinator.enqueue(
            context = context,
            playlistId = playlist.id,
            playlistName = playlist.title,
            tracks = downloadTracks
        )
    }
    // A playlist downloading or paused offers Pause / Resume in place of Download, in both menus.
    val downloadJobs by com.auralis.music.data.download.PlaylistDownloadCoordinator.jobs.collectAsState()
    val downloadJob = downloadJobs[playlist.id]
    val offlineIds by com.auralis.music.data.download.AuralisDownloadManager.downloadedTrackIds.collectAsState()
    val queuedTracks = remember(downloadJob?.trackSnapshotJson) {
        downloadJob?.let { com.auralis.music.data.download.PlaylistDownloadCoordinator.tracks(it) }.orEmpty()
    }
    val downloadRunning = downloadJob?.status == "DOWNLOADING" && !downloadJob.cancelRequested
    val downloadPaused = downloadJob?.status == com.auralis.music.data.download.PlaylistDownloadCoordinator.PAUSED
    val anyDownloadRunning = downloadJobs.values.any { it.status == "DOWNLOADING" && !it.cancelRequested }
    val anyDownloadPaused = downloadJobs.values.any { it.status == com.auralis.music.data.download.PlaylistDownloadCoordinator.PAUSED }
    // The Downloaded collection's menu pauses or resumes every playlist download at once.
    fun pauseOrResumeAllDownloads() {
        if (anyDownloadRunning) com.auralis.music.data.download.PlaylistDownloadCoordinator.pauseAll(context)
        else com.auralis.music.data.download.PlaylistDownloadCoordinator.resumeAll(context)
    }
    fun pauseOrResumeDownload() {
        val job = downloadJob ?: return
        if (downloadRunning) com.auralis.music.data.download.PlaylistDownloadCoordinator.pause(context, job.jobId)
        else com.auralis.music.data.download.PlaylistDownloadCoordinator.retry(context, job.jobId)
    }

    // Long-pressed in liquid glass mode: a small glass menu pops from the playlist instead.
    val glassAnchor = com.auralis.music.ui.components.rememberContextMenuAnchor()
    if (activeDialog == null && glassAnchor != null) {
        val isAllDownloaded = playlist.tracks.isNotEmpty() && playlist.tracks.all { com.auralis.music.data.download.AuralisDownloadManager.isDownloaded(it.id) }
        val items = buildList {
            if (!isSmartPlaylistMenu) {
                LibraryPinStore.load(context)
                val pinnedToLibrary = playlist.id in LibraryPinStore.pinned.value
                add(com.auralis.music.ui.components.GlassMenuItem(
                    str(if (pinnedToLibrary) R.string.unpin_from_library else R.string.pin_to_library),
                    Icons.Default.PushPin
                ) { LibraryPinStore.toggle(context, playlist.id) })
            }
            if (!isSmartPlaylistMenu && syncPlaylist != null) add(com.auralis.music.ui.components.GlassMenuItem("Playlist sync", Icons.Default.Sync) {
                onDismiss(); syncPlaylist(playlist)
            })
            add(com.auralis.music.ui.components.GlassMenuItem(str(R.string.add_to_queue), Icons.Default.PlaylistAdd) { addPlaylistToQueue() })
            if (!isSmartPlaylistMenu) {
                add(com.auralis.music.ui.components.GlassMenuItem(str(R.string.edit), Icons.Default.Edit, dismisses = false) {
                    editTitle = playlist.title
                    editDesc = playlist.description ?: ""
                    editCoverUrl = playlist.coverUrl ?: ""
                    activeDialog = PlaylistDialogType.EDIT
                })
            }
            add(com.auralis.music.ui.components.GlassMenuItem(str(R.string.export_playlist), Icons.Default.Share, dismisses = false) {
                activeDialog = PlaylistDialogType.EXPORT
            })
            if (playlist.id != "smart_downloaded" && (downloadRunning || downloadPaused)) {
                add(com.auralis.music.ui.components.GlassMenuItem(
                    str(if (downloadRunning) R.string.pause_download else R.string.resume_download),
                    if (downloadRunning) Icons.Default.Pause else Icons.Default.Download
                ) { pauseOrResumeDownload() })
            } else if (playlist.id != "smart_downloaded") {
                add(com.auralis.music.ui.components.GlassMenuItem(
                    if (isAllDownloaded) str(R.string.downloaded) else str(R.string.download_playlist),
                    if (isAllDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                    tint = if (isAllDownloaded) Color(0xFF4CAF50) else null
                ) { downloadPlaylist() })
            }
            add(com.auralis.music.ui.components.GlassMenuItem(str(R.string.share), Icons.Default.Share) { sharePlaylist() })
            if (playlist.id == "smart_downloaded" && (anyDownloadRunning || anyDownloadPaused)) {
                add(com.auralis.music.ui.components.GlassMenuItem(
                    str(if (anyDownloadRunning) R.string.pause_downloads else R.string.resume_downloads),
                    if (anyDownloadRunning) Icons.Default.Pause else Icons.Default.Download
                ) { pauseOrResumeAllDownloads() })
            }
            if (playlist.id == "smart_downloaded") {
                add(com.auralis.music.ui.components.GlassMenuItem(str(R.string.delete_all_downloads), Icons.Default.Delete, tint = Color(0xFFFF5252), dismisses = false) {
                    activeDialog = PlaylistDialogType.DELETE_ALL_DOWNLOADS
                })
            } else if (!isSmartPlaylistMenu || isRemovableMostPlayedPlaylist(playlist.id)) {
                add(com.auralis.music.ui.components.GlassMenuItem(str(R.string.delete), Icons.Default.Delete, tint = Color(0xFFFF5252), dismisses = false) {
                    activeDialog = PlaylistDialogType.DELETE
                })
            }
        }
        com.auralis.music.ui.components.GlassContextMenu(anchor = glassAnchor, items = items, onDismiss = onDismiss)
    } else if (activeDialog == null) com.auralis.music.ui.components.CoverSheetTheme {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            containerColor = com.auralis.music.ui.components.CoverSheetFloor,
            contentColor = Color.White,
            dragHandle = null,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
            // The playlist's own cover colours fill the sheet behind its content.
            Box(modifier = Modifier.matchParentSize()) {
                com.auralis.music.ui.components.CoverSheetBackground(coverUrl)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
            ) {
                // ── DRAG HANDLE ──
                Box(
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
                            .background(Color.White.copy(alpha = 0.35f))
                    )
                }

                // ── HEADER: PLAYLIST INFO ──
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkCard(
                        url = coverUrl,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp)),
                        cornerRadius = 10.dp,
                        contentDescription = playlist.title
                    )

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = str(R.string.x_songs, playlist.tracks.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider(
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier.padding(top = 8.dp, bottom = 14.dp)
                )

                val isSmartPlaylist = playlist.id.startsWith("smart_")

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // ── QUICK ACTIONS ROW: ADD TO QUEUE & SHARE PILLS ──
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Add to queue Pill
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    onDismiss()
                                    addPlaylistToQueue()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlaylistAdd,
                                    contentDescription = str(R.string.add_to_queue),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(R.string.add_to_queue),
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                            }
                        }

                        // Share Pill
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable {
                                    onDismiss()
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, playlist.title)
                                        putExtra(
                                            Intent.EXTRA_TEXT,
                                            str(R.string.listen_to_x_on_auralis_music_x_songs_dow, playlist.title, playlist.tracks.size)
                                        )
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, str(R.string.share_playlist)))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = str(R.string.share),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = str(R.string.share),
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    // ── GROUP 0: PIN & SYNC ──
                    if (!isSmartPlaylist) {
                        LibraryPinStore.load(context)
                        val pinnedToLibrary = playlist.id in LibraryPinStore.pinned.value
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            PlaylistActionRow(
                                icon = Icons.Default.PushPin,
                                title = str(if (pinnedToLibrary) R.string.unpin_from_library else R.string.pin_to_library),
                                onClick = {
                                    LibraryPinStore.toggle(context, playlist.id)
                                    onDismiss()
                                }
                            )
                            if (syncPlaylist != null) {
                                HorizontalDivider(
                                    color = Color.White.copy(alpha = 0.05f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                PlaylistActionRow(icon = Icons.Default.Sync,
                                    title = "Playlist sync", subtitle = "YouTube Music or Spotify · two-way sync",
                                    onClick = { onDismiss(); syncPlaylist(playlist) })
                            }
                        }
                    }
                    // ── GROUP 1: EDIT & EXPORT ──
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        if (!isSmartPlaylist) {
                            PlaylistActionRow(
                                icon = Icons.Default.Edit,
                                title = str(R.string.edit),
                                subtitle = str(R.string.edit_playlist_name_and_cover),
                                onClick = {
                                    editTitle = playlist.title
                                    editDesc = playlist.description ?: ""
                                    editCoverUrl = playlist.coverUrl ?: ""
                                    activeDialog = PlaylistDialogType.EDIT
                                }
                            )

                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.05f),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }

                        PlaylistActionRow(
                            icon = Icons.Default.Share,
                            title = str(R.string.export_playlist),
                            subtitle = str(R.string.export_tracks_to_file),
                            onClick = {
                                activeDialog = PlaylistDialogType.EXPORT
                            }
                        )
                    }

                    // ── GROUP 2: DOWNLOAD ──
                    if (playlist.id != "smart_downloaded") {
                        val isAllDownloaded = playlist.tracks.isNotEmpty() && playlist.tracks.all { com.auralis.music.data.download.AuralisDownloadManager.isDownloaded(it.id) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            if (downloadRunning || downloadPaused) PlaylistActionRow(
                                icon = if (downloadRunning) Icons.Default.Pause else Icons.Default.Download,
                                title = str(if (downloadRunning) R.string.pause_download else R.string.resume_download),
                                subtitle = str(if (downloadRunning) R.string.downloading_x_of_x_songs else R.string.paused_x_of_x_songs,
                                    queuedTracks.count { it.id in offlineIds }, queuedTracks.size),
                                iconTint = Color.White.copy(alpha = 0.9f),
                                titleColor = Color.White,
                                onClick = {
                                    onDismiss()
                                    pauseOrResumeDownload()
                                }
                            ) else PlaylistActionRow(
                                icon = if (isAllDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                                title = if (isAllDownloaded) str(R.string.downloaded) else str(R.string.download_playlist),
                                subtitle = if (isAllDownloaded) str(R.string.all_x_songs_are_available_offline, playlist.tracks.size) else str(R.string.download_all_songs_for_offline_playback),
                                iconTint = if (isAllDownloaded) Color(0xFF4CAF50) else Color.White.copy(alpha = 0.9f),
                                titleColor = if (isAllDownloaded) Color(0xFF4CAF50) else Color.White,
                                onClick = {
                                    onDismiss()
                                    downloadPlaylist()
                                }
                            )
                        }
                    }

                    // ── GROUP 2b: PAUSE / RESUME EVERY PLAYLIST DOWNLOAD ──
                    if (playlist.id == "smart_downloaded" && (anyDownloadRunning || anyDownloadPaused)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            PlaylistActionRow(
                                icon = if (anyDownloadRunning) Icons.Default.Pause else Icons.Default.Download,
                                title = str(if (anyDownloadRunning) R.string.pause_downloads else R.string.resume_downloads),
                                subtitle = str(if (anyDownloadRunning) R.string.pause_downloads_subtitle else R.string.resume_downloads_subtitle),
                                iconTint = Color.White.copy(alpha = 0.9f),
                                titleColor = Color.White,
                                onClick = {
                                    onDismiss()
                                    pauseOrResumeAllDownloads()
                                }
                            )
                        }
                    }

                    // ── GROUP 3: DELETE ──
                    if (playlist.id == "smart_downloaded") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            PlaylistActionRow(
                                icon = Icons.Default.Delete,
                                title = str(R.string.delete_all_downloads),
                                subtitle = str(R.string.remove_all_x_downloaded_songs_from_devic, playlist.tracks.size),
                                iconTint = Color(0xFFFF5252),
                                titleColor = Color(0xFFFF5252),
                                onClick = {
                                    activeDialog = PlaylistDialogType.DELETE_ALL_DOWNLOADS
                                }
                            )
                        }
                    } else if (!isSmartPlaylist || isRemovableMostPlayedPlaylist(playlist.id)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            PlaylistActionRow(
                                icon = Icons.Default.Delete,
                                title = str(R.string.delete),
                                subtitle = if (isSmartPlaylist) str(R.string.hide_generated_playlist_from_library)
                                    else str(R.string.remove_this_playlist_permanently),
                                iconTint = Color(0xFFFF5252),
                                titleColor = Color(0xFFFF5252),
                                onClick = {
                                    activeDialog = PlaylistDialogType.DELETE
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                }
            }
        }
        }
    }

    when (activeDialog) {
        PlaylistDialogType.EDIT -> {
            com.auralis.music.ui.components.AuralisAlertDialog(
                onDismissRequest = {
                    activeDialog = null
                    onDismiss()
                },
                title = {
                    Text(
                        text = str(R.string.edit_playlist),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 20.sp
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Cover Photo Preview with Tap-to-Change badge
                        Box(
                            modifier = Modifier
                                .size(120.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.5.dp, if (editCoverUrl.isNotBlank()) LIME_TEXT else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f), RoundedCornerShape(16.dp))
                                .clickable { photoPickerLauncher.launch("image/*") },
                            contentAlignment = Alignment.Center
                        ) {
                            // What the page will show once saved (a reset cover falls back to the
                            // collage when the playlist has four different covers, not the first song's art).
                            PlaylistCoverArt(
                                playlist = playlist.copy(coverUrl = editCoverUrl.ifBlank { null }),
                                savedAlbums = emptyList(),
                                cornerRadius = 16.dp
                            )
                            // Camera overlay badge
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.40f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PhotoCamera,
                                        contentDescription = str(R.string.change_photo),
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = str(R.string.change_photo_2),
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        // Action buttons for Photo: Choose Photo or Reset
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { photoPickerLauncher.launch("image/*") }
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp), tint = LIME_TEXT)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(str(R.string.choose_photo), color = LIME_TEXT, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (editCoverUrl.isNotBlank()) {
                                TextButton(
                                    onClick = { editCoverUrl = "" }
                                ) {
                                    Text(str(R.string.reset_photo), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                }
                            }
                        }
                        // Playlist Name TextField
                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text(str(R.string.playlist_name), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                focusedTextColor = MaterialTheme.colorScheme.onBackground,
                                unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                                focusedIndicatorColor = LIME_TEXT,
                                unfocusedIndicatorColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        // Playlist Description TextField
                        OutlinedTextField(
                            value = editDesc,
                            onValueChange = { editDesc = it },
                            label = { Text(str(R.string.description_optional), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                focusedTextColor = MaterialTheme.colorScheme.onBackground,
                                unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                                focusedIndicatorColor = LIME_TEXT,
                                unfocusedIndicatorColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.15f)
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (editTitle.isNotBlank()) {
                                onEditPlaylist?.invoke(playlist.id, editTitle, editDesc, editCoverUrl.ifBlank { null })
                                Toast.makeText(context, str(R.string.playlist_updated), Toast.LENGTH_SHORT).show()
                            }
                            activeDialog = null
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = LIME_TEXT),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(str(R.string.save), color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        activeDialog = null
                        onDismiss()
                    }) {
                        Text(str(R.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            )
        }
        PlaylistDialogType.EXPORT -> {
            com.auralis.music.ui.components.AuralisAlertDialog(
                onDismissRequest = {
                    activeDialog = null
                    onDismiss()
                },
                title = {
                    Text(
                        text = str(R.string.export_playlist),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 20.sp
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        // Radio Button 1: Export as CSV
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedExportFormat = "CSV" }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (selectedExportFormat == "CSV") Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (selectedExportFormat == "CSV") LIME_TEXT else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = str(R.string.export_as_csv),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        // Radio Button 2: Export as M3U
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedExportFormat = "M3U" }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (selectedExportFormat == "M3U") Icons.Default.RadioButtonChecked else Icons.Default.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (selectedExportFormat == "M3U") LIME_TEXT else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Text(
                                text = str(R.string.export_as_m3u),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                },
                confirmButton = {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = {
                            activeDialog = null
                            onDismiss()
                        }) {
                            Text(str(R.string.cancel), color = LIME_TEXT, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        TextButton(onClick = {
                            val cleanTitle = playlist.title.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                            val fileName = if (selectedExportFormat == "CSV") "$cleanTitle.csv" else "$cleanTitle.m3u"
                            val content = if (selectedExportFormat == "CSV") {
                                buildString {
                                    appendLine("Title,Artist,Album,Duration")
                                    playlist.tracks.forEach { t ->
                                        val albumStr = (t.album ?: "").replace("\"", "\"\"")
                                        appendLine("\"${t.title.replace("\"", "\"\"")}\",\"${t.artist.replace("\"", "\"\"")}\",\"$albumStr\",${t.duration}"
            )
                                    }
                                }
                            } else {
                                buildString {
                                    appendLine("#EXTM3U")
                                    appendLine("#PLAYLIST:${playlist.title}")
                                    playlist.tracks.forEach { t ->
                                        appendLine("#EXTINF:${t.duration},${t.artist} - ${t.title}")
                                        appendLine("https://music.youtube.com/watch?v=${t.id}")
                                    }
                                }
                            }

                            try {
                                val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                val file = java.io.File(downloadsDir, fileName)
                                file.writeText(content)
                                Toast.makeText(context, str(R.string.saved_to_downloads_x, fileName), Toast.LENGTH_LONG).show()
                            } catch (e: Exception) {
                                try {
                                    val file = java.io.File(context.getExternalFilesDir(null), fileName)
                                    file.writeText(content)
                                    Toast.makeText(context, str(R.string.saved_x, file.absolutePath), Toast.LENGTH_LONG).show()
                                } catch (e2: Exception) {
                                    Toast.makeText(context, str(R.string.error_saving_x, e2.localizedMessage), Toast.LENGTH_SHORT).show()
                                }
                            }
                            activeDialog = null
                            onDismiss()
                        }) {
                            Text(str(R.string.save_to_documents), color = LIME_TEXT, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        TextButton(onClick = {
                            val content = if (selectedExportFormat == "CSV") {
                                buildString {
                                    appendLine("Title,Artist,Album,Duration")
                                    playlist.tracks.forEach { t ->
                                        val albumStr = (t.album ?: "").replace("\"", "\"\"")
                                        appendLine("\"${t.title.replace("\"", "\"\"")}\",\"${t.artist.replace("\"", "\"\"")}\",\"$albumStr\",${t.duration}")
                                    }
                                }
                            } else {
                                buildString {
                                    appendLine("#EXTM3U")
                                    appendLine("#PLAYLIST:${playlist.title}")
                                    playlist.tracks.forEach { t ->
                                        appendLine("#EXTINF:${t.duration},${t.artist} - ${t.title}")
                                        appendLine("https://music.youtube.com/watch?v=${t.id}")
                                    }
                                }
                            }
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Playlist Export: ${playlist.title}")
                                putExtra(Intent.EXTRA_TEXT, content)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, str(R.string.share_playlist_export)))
                            activeDialog = null
                            onDismiss()
                        }) {
                            Text(str(R.string.share), color = LIME_TEXT, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                dismissButton = {}
            )
        }
        PlaylistDialogType.DELETE -> {
            val hidesGenerated = isRemovableMostPlayedPlaylist(playlist.id)
            com.auralis.music.ui.components.AuralisConfirmDialog(
                title = if (hidesGenerated) str(R.string.remove_playlist_from_library) else str(R.string.delete_playlist),
                message = if (hidesGenerated) str(R.string.hide_generated_playlist_confirmation, playlist.title)
                    else str(R.string.are_you_sure_you_want_to_delete_x, playlist.title),
                confirmLabel = if (hidesGenerated) str(R.string.remove) else str(R.string.delete),
                onConfirm = {
                    activeDialog = null
                    onDismiss()
                    onDeletePlaylist?.invoke()
                },
                onDismiss = {
                    activeDialog = null
                    onDismiss()
                }
            )
        }
        PlaylistDialogType.DELETE_ALL_DOWNLOADS -> {
            com.auralis.music.ui.components.AuralisConfirmDialog(
                title = if (anyDownloadRunning) str(R.string.playlist_still_downloading) else str(R.string.delete_all_downloads_2),
                message = if (anyDownloadRunning) str(R.string.stop_all_or_keep_downloading)
                    else str(R.string.are_you_sure_you_want_to_delete_all_x_do, playlist.tracks.size),
                confirmLabel = if (anyDownloadRunning) str(R.string.stop_and_delete) else str(R.string.delete_all),
                dismissLabel = if (anyDownloadRunning) str(R.string.keep_downloading) else null,
                onConfirm = {
                    activeDialog = null
                    onDismiss()
                    onClearAllDownloads?.invoke()
                },
                onDismiss = {
                    activeDialog = null
                    onDismiss()
                }
            )
        }
        null -> {}
    }
}

// ============================================================================
// 🔘 PLAYLIST ACTION ROW (For Playlist Options Bottom Sheet)
// ============================================================================

@Composable
private fun PlaylistActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color = Color.White.copy(alpha = 0.9f),
    titleColor: Color = Color.White,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// ============================================================================
// 🎵 PLAYLIST TRACK ROW (Isolated Composable with Skip-table for 120fps scroll)
// ============================================================================

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.PlaylistTrackRow(
    track: Track,
    rowIndex: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isCustomSort: Boolean,
    isItemBeingDragged: Boolean,
    isDragging: Boolean,
    isSettling: Boolean,
    isLanding: Boolean,
    isSelected: Boolean,
    isSelecting: Boolean,
    onToggleSelect: () -> Unit,
    onPlayTrack: (Track) -> Unit,
    onMenuClick: (Track) -> Unit,
    onPlayNext: ((Track) -> Unit)?,
    onAddToQueue: ((Track) -> Unit)?,
    listTopInRoot: Float,
    onReorderDragStart: (Float) -> Unit,
    onReorderDrag: (Float) -> Unit,
    onReorderDragEnd: () -> Unit,
    onReorderDragCancel: () -> Unit,
    onRemoveFromPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val trackMin = track.duration / 60
    val trackSec = track.duration % 60
    val trackDurationStr = remember(track.duration) { "$trackMin:${if (trackSec < 10) "0" else ""}$trackSec" }
    val subtitleText = remember(track.artist, track.duration) {
        if (track.duration > 0 && track.duration != 210L) {
            "${track.artist} • $trackDurationStr"
        } else {
            track.artist
        }
    }
    var handleTopInRoot by remember { mutableStateOf(0f) }
    val selectedFill by animateFloatAsState(if (isCustomSort && isSelected) 1f else 0f, tween(180), label = "rowSelected")
    val selectedTint = LIME_TEXT
    val currentListTop by androidx.compose.runtime.rememberUpdatedState(listTopInRoot)
    val currentDragStart by androidx.compose.runtime.rememberUpdatedState(onReorderDragStart)
    val currentDrag by androidx.compose.runtime.rememberUpdatedState(onReorderDrag)
    val currentDragEnd by androidx.compose.runtime.rememberUpdatedState(onReorderDragEnd)
    val currentDragCancel by androidx.compose.runtime.rememberUpdatedState(onReorderDragCancel)
    // The drag gesture lives on this row's handle. If auto-scroll (or a fast flick) carries the
    // row past the list's edge, the list would dispose it, which kills the gesture and cancels
    // the drag midway. Keep the row alive for as long as it is being dragged.
    val pinnable = androidx.compose.ui.layout.LocalPinnableContainer.current
    androidx.compose.runtime.DisposableEffect(isItemBeingDragged, pinnable) {
        val handle = if (isItemBeingDragged) pinnable?.pin() else null
        onDispose { handle?.release() }
    }

    com.auralis.music.ui.components.SwipeableTrackContainer(
        onPlayNext = onPlayNext?.let { { it(track) } },
        onAddToQueue = onAddToQueue?.let { { it(track) } },
        onRemoveFromPlaylist = { onRemoveFromPlaylist(track.id) },
        isPlaylistContext = true,
        neighborMotion = LocalTrackSwipeNeighborMotion.current.takeUnless { isDragging || isSettling || isSelecting },
        rowIndex = rowIndex,
        modifier = modifier
            .then(
                when {
                    isDragging && !isItemBeingDragged -> Modifier.animateItem(
                        fadeInSpec = null,
                        placementSpec = tween(durationMillis = 100, easing = LinearOutSlowInEasing),
                        fadeOutSpec = null
                    )
                    // The songs that rode the train appear straight in their new places (no
                    // second slide from where they used to be).
                    isSettling && isLanding -> Modifier.animateItem(
                        fadeInSpec = tween(220),
                        placementSpec = null,
                        fadeOutSpec = null
                    )
                    // While the order is unlocked every row always carries its glide: the list
                    // only knows where a row was if it was already animated, so switching the
                    // glide on at the drop came a frame late and the rows jumped. Now the songs
                    // on either side of a drop (or a Top / Bottom move) slide apart smoothly.
                    isCustomSort && !isItemBeingDragged -> Modifier.animateItem(
                        fadeInSpec = tween(200),
                        placementSpec = tween(320, easing = FastOutSlowInEasing),
                        fadeOutSpec = null
                    )
                    else -> Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .then(
                // Hidden (not ghosted) while its copy is being dragged, so it reads as the row moving.
                if (isItemBeingDragged) {
                    Modifier.graphicsLayer { alpha = 0f }
                } else Modifier
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!isCustomSort) Modifier.contextMenuAnchor { onPlayTrack(track) } else Modifier)
                .clip(RoundedCornerShape(12.dp))
                .drawBehind {
                    if (selectedFill > 0f) drawRect(selectedTint.copy(alpha = 0.10f * selectedFill))
                }
                .combinedClickable(
                    onClick = {
                        if (!isDragging) {
                            // While songs are ticked, a tap ticks or unticks instead of playing.
                            if (isCustomSort && isSelecting) onToggleSelect() else onPlayTrack(track)
                        }
                    },
                    // While unlocked, a long press on the row ticks it; the handle owns its
                    // own long press for dragging.
                    onLongClick = if (!isCustomSort) { { onMenuClick(track) } } else { { onToggleSelect() } }
                )
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedVisibility(
                visible = isCustomSort,
                enter = expandHorizontally(tween(260, easing = FastOutSlowInEasing), expandFrom = Alignment.Start) +
                    fadeIn(tween(200, delayMillis = 60)),
                exit = shrinkHorizontally(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Start) +
                    fadeOut(tween(120))
            ) {
                PlaylistSelectTick(
                    selected = isSelected,
                    onClick = onToggleSelect,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }
            ArtworkCard(
                sizeToConstraints = true,
                url = track.thumbnail,
                modifier = Modifier.size(48.dp),
                cornerRadius = 8.dp,
                contentDescription = track.title,
                fallbackTrack = track
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isCurrent) LIME_TEXT else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isCurrent) {
                EqualizerBars(
                    isPlaying = isPlaying,
                    modifier = Modifier.size(18.dp),
                    color = LIME_TEXT
                )
                Spacer(modifier = Modifier.width(8.dp))
            }

            if (isCustomSort) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .onGloballyPositioned { handleTopInRoot = it.positionInRoot().y }
                        .pointerInput(isCustomSort) {
                            // Not detectDragGesturesAfterLongPress: that gives up the moment any
                            // other handler consumes the move (or the system cuts the touch), so
                            // a drag passing over the status bar or the navigation bar was
                            // cancelled and the song snapped back. This follows the finger until
                            // it lifts, and a touch the system ends drops the song where it is.
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                                currentDragStart(handleTopInRoot - currentListTop + held.position.y)
                                var finished = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == held.id } ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        val dy = change.position.y - change.previousPosition.y
                                        if (dy != 0f) currentDrag(dy)
                                        change.consume()
                                    }
                                    finished = true
                                    currentDragEnd()
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    if (!finished) currentDragCancel()
                                    throw e
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DragHandle,
                        contentDescription = str(R.string.drag_to_reorder_song),
                        tint = Color.White.copy(alpha = 0.45f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            IconButton(onClick = { onMenuClick(track) }) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = str(R.string.options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** Library pill filters. No pill selected shows everything. */
enum class LibrarySourceFilter { PLAYLISTS, ALBUMS, ARTISTS, SPOTIFY, YOUTUBE }

/** Imported playlists carry their source in their ID; older Spotify imports used an "sp_" prefix. */
internal fun isSpotifyImport(playlist: Playlist): Boolean =
    playlist.id.startsWith("imported:spotify:") || playlist.id.startsWith("sp_")

internal fun isYouTubeMusicImport(playlist: Playlist): Boolean =
    playlist.id.startsWith("imported:youtube_music:")

@Composable
private fun LibrarySourcePills(
    selected: LibrarySourceFilter?,
    glass: LiquidGlassContext? = null,
    horizontalPadding: Dp = 16.dp,
    onSelect: (LibrarySourceFilter) -> Unit
) {
    androidx.compose.foundation.lazy.LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = 4.dp, bottom = 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(LibrarySourceFilter.entries.toList(), key = { it.name }) { filter ->
            val isSelected = filter == selected
            val label = when (filter) {
                LibrarySourceFilter.PLAYLISTS -> "Playlists"
                LibrarySourceFilter.ALBUMS -> "Albums"
                LibrarySourceFilter.ARTISTS -> "Artists"
                LibrarySourceFilter.SPOTIFY -> str(R.string.spotify)
                LibrarySourceFilter.YOUTUBE -> "YouTube Music"
            }
            val container = if (isSelected) LIME_TEXT else MaterialTheme.colorScheme.surfaceContainerHigh
            val content = if (glass != null) MaterialTheme.colorScheme.onSurface
                else if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val reducedMotion = LocalReducedMotion.current
            val pressFill = androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (pressed) 1f else 0f,
                animationSpec = if (reducedMotion) androidx.compose.animation.core.snap()
                    else androidx.compose.animation.core.tween(
                        durationMillis = if (pressed) 450 else 220,
                        easing = androidx.compose.animation.core.FastOutSlowInEasing
                    ),
                label = "libraryPillPressFill"
            )
            val pillModifier = if (glass != null) {
                val glassModifier = if (isSelected) Modifier.liquidGlass(glass, CircleShape, tint = com.auralis.music.ui.glass.glassIndicatorTint(glass.isDark))
                    else Modifier.liquidGlass(glass, CircleShape, tint = com.auralis.music.ui.glass.glassBarTint(glass.isDark))
                // Draw the pressed fill with the actual outline. The platform
                // ripple can ignore the glass layer's clip and paint a rectangle.
                glassModifier.drawWithContent {
                    drawContent()
                    if (pressFill.value > 0f) drawOutline(
                        CircleShape.createOutline(size, layoutDirection, this),
                        content.copy(alpha = 0.12f * pressFill.value)
                    )
                }
            } else Modifier.clip(CircleShape)
            androidx.compose.material3.Surface(
                modifier = pillModifier.clickable(
                    interactionSource = interactionSource,
                    indication = if (glass != null) null else LocalIndication.current,
                    role = Role.Button,
                    onClick = { onSelect(filter) }
                ),
                shape = CircleShape,
                color = if (glass != null) Color.Transparent else container,
                border = if (glass != null || isSelected) null else androidx.compose.foundation.BorderStroke(
                    1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    when (filter) {
                        LibrarySourceFilter.PLAYLISTS -> Icon(
                            Icons.AutoMirrored.Filled.QueueMusic, null, tint = content, modifier = Modifier.size(18.dp)
                        )
                        LibrarySourceFilter.ALBUMS -> Icon(
                            Icons.Rounded.Album, null, tint = content, modifier = Modifier.size(18.dp)
                        )
                        LibrarySourceFilter.ARTISTS -> Icon(
                            Icons.Default.Person, null, tint = content, modifier = Modifier.size(18.dp)
                        )
                        LibrarySourceFilter.SPOTIFY -> com.auralis.music.ui.profile.SpotifyLogoIcon(Modifier.size(18.dp))
                        LibrarySourceFilter.YOUTUBE -> YouTubeMusicMark(Modifier.size(18.dp))
                    }
                    Text(
                        text = label,
                        color = content,
                        fontSize = 14.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/** Red circle with a white play triangle, marking YouTube Music imports. */
@Composable
private fun YouTubeMusicMark(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val w = size.width
        drawCircle(Color(0xFFFF0033))
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.40f, w * 0.30f)
            lineTo(w * 0.72f, w * 0.50f)
            lineTo(w * 0.40f, w * 0.70f)
            close()
        }
        drawPath(path, Color.White)
    }
}

/**
 * The playlist's search pill: grows out of the search button, focuses itself so the keyboard
 * opens, lights its rim in the accent colour while focused, and shows how many songs match.
 */
@Composable
private fun PlaylistSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    resultCount: Int?,
    modifier: Modifier = Modifier,
    /** Liquid glass or frost (the context carries which); null keeps the plain filled field. */
    glass: LiquidGlassContext? = null,
    focusDelayMs: Long = 0L
) {
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (focusDelayMs > 0) kotlinx.coroutines.delay(focusDelayMs)
        runCatching { focusRequester.requestFocus() }
    }
    val onBg = if (glass != null) com.auralis.music.ui.glass.glassContentColor(glass.isDark) else MaterialTheme.colorScheme.onBackground
    val accent = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(50)
    // Glass draws its own rim (specular on liquid glass, hairline on frost); focus adds a soft
    // accent ring over it instead of replacing it.
    val rim by animateColorAsState(
        when {
            focused -> accent.copy(alpha = if (glass != null) 0.55f else 0.75f)
            glass != null -> Color.Transparent
            else -> onBg.copy(alpha = 0.10f)
        },
        tween(240), label = "searchRim"
    )
    val surface: Modifier = if (glass != null) {
        Modifier.liquidGlass(
            glass, shape,
            tint = com.auralis.music.ui.glass.glassBarTint(glass.isDark),
            blurRadius = 14.dp,
            vibrant = false
        )
    } else Modifier.clip(shape).background(onBg.copy(alpha = 0.08f))

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .then(surface)
            .clip(shape)
            .border(1.dp, rim, shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                runCatching { focusRequester.requestFocus() }
            }
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = if (focused) accent else onBg.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = str(R.string.search_in_playlist),
                    color = onBg.copy(alpha = 0.45f),
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                textStyle = TextStyle(color = onBg, fontSize = 15.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(accent),
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { focused = it.isFocused }
            )
        }
        AnimatedVisibility(
            visible = resultCount != null,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(120))
        ) {
            Text(
                text = (resultCount ?: 0).toString(),
                color = onBg.copy(alpha = 0.5f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
        AnimatedVisibility(
            visible = query.isNotEmpty(),
            enter = fadeIn(tween(140)) + scaleIn(tween(180), initialScale = 0.6f),
            exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.6f)
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(onBg.copy(alpha = 0.14f))
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = str(R.string.clear),
                    tint = onBg.copy(alpha = 0.85f),
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/** One card rising into place after the layout changes; cards scrolled in later just appear. */
@Composable
private fun Modifier.layoutSwitchEntrance(index: Int, switchedAt: Long): Modifier {
    val animate = remember {
        switchedAt != 0L && android.os.SystemClock.uptimeMillis() - switchedAt < 400L
    }
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    if (animate) {
        LaunchedEffect(Unit) { progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing)) }
    }
    // Cards start mostly visible and together: the old layout is already gone, so a card waiting
    // at alpha 0 leaves the page empty for a moment.
    return graphicsLayer {
        val hidden = 1f - progress.value
        alpha = 1f - hidden * .4f
        scaleX = 1f - hidden * .02f
        scaleY = 1f - hidden * .02f
    }
}

@Composable
private fun LibrarySortMenu(
    expanded: Boolean,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val glass = com.auralis.music.ui.glass.LocalLiquidGlass.current
    val foreground = glass?.let { com.auralis.music.ui.glass.glassContentColor(it.isDark) } ?: MaterialTheme.colorScheme.onSurface
    com.auralis.music.ui.components.AuralisDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        offset = androidx.compose.ui.unit.DpOffset(0.dp, 8.dp),
        modifier = Modifier.width(250.dp)
    ) {
        listOf(
            "Date added" to Icons.Default.Schedule,
            "Recently played" to Icons.Default.History,
            "Alphabetical (A to Z)" to Icons.Default.SortByAlpha,
            "Alphabetical (Z to A)" to Icons.Default.SortByAlpha,
            "Track count" to Icons.AutoMirrored.Filled.QueueMusic
        ).forEach { (option, icon) ->
            val isSelected = option == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isSelected) LIME_TEXT.copy(alpha = .16f) else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = if (isSelected) LIME_TEXT else foreground.copy(alpha = .7f), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    text = com.auralis.music.ui.i18n.UiLabels.of(option),
                    color = foreground,
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) Icon(Icons.Default.Check, null, tint = LIME_TEXT, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Separates saved artists from the playlists above them under "All". */
@Composable
private fun LibraryArtistsHeading(count: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text("Artists", color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.width(8.dp))
        Text("$count", color = MaterialTheme.colorScheme.onBackground.copy(alpha = .55f), fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 2.dp))
    }
}

/** A saved artist in the grid: round photo over the name. */
@Composable
private fun LibraryArtistGridCard(artist: com.auralis.music.domain.model.SavedArtist, onClick: () -> Unit) {
    val art = rememberArtworkOpeningSource("artist:grid:${artist.id}")
    val open = {
        if (!artist.thumbnail.isNullOrBlank()) {
            art.start(artistArtworkKey(artist.id, artist.name), 400.dp) {
                ArtworkCard(artist.thumbnail, Modifier.fillMaxSize(), cornerRadius = 0.dp, crossfade = false)
            }
        }
        onClick()
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = open).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        com.auralis.music.ui.components.ArtworkCard(
            url = artist.thumbnail,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f).then(art.modifier),
            cornerRadius = 400.dp,
            contentDescription = artist.name
        )
        Spacer(Modifier.height(10.dp))
        Text(artist.name, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold,
            fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** A saved artist in the list. */
@Composable
private fun LibraryArtistRow(artist: com.auralis.music.domain.model.SavedArtist, onClick: () -> Unit) {
    val art = rememberArtworkOpeningSource("artist:list:${artist.id}")
    val open = {
        if (!artist.thumbnail.isNullOrBlank()) {
            art.start(artistArtworkKey(artist.id, artist.name), 28.dp) {
                ArtworkCard(artist.thumbnail, Modifier.fillMaxSize(), cornerRadius = 0.dp, crossfade = false)
            }
        }
        onClick()
    }
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(libraryRowFill())
            .clickable(onClick = open).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.auralis.music.ui.components.ArtworkCard(
            url = artist.thumbnail,
            modifier = Modifier.size(56.dp).then(art.modifier),
            cornerRadius = 28.dp,
            contentDescription = artist.name
        )
        Spacer(Modifier.width(14.dp))
        Text(artist.name, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

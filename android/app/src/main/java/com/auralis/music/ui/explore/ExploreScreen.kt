package com.auralis.music.ui.explore

import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.theme.LocalDetailArtworkMotion
import com.auralis.music.ui.theme.artistArtworkKey
import com.auralis.music.ui.theme.detailPageTransition
import com.auralis.music.ui.theme.rememberArtworkOpeningSource
import com.auralis.music.ui.glass.ScrollHeaderBlur
import com.auralis.music.ui.glass.rememberScrollHeaderBlur
import com.auralis.music.ui.glass.scrollHeaderSource
import com.auralis.music.ui.components.rubberBandOverscroll
import androidx.compose.foundation.lazy.rememberLazyListState

import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import com.auralis.music.ui.theme.dynamicPrimary
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.auralis.music.domain.model.SearchTopResult
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.PlaylistResult
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.recognition.RecognitionMode
import com.auralis.music.domain.recognition.RecognitionState
import com.auralis.music.ui.components.ArtworkCard
import com.auralis.music.ui.components.EqualizerBars
import com.auralis.music.ui.components.TrackOptionsMenu
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.search.VoiceAndMusicRecognitionModal
import com.auralis.music.ui.theme.GlassBorderHairline
import com.auralis.music.ui.screens.ArtistScreen
import com.auralis.music.ui.theme.AuralisDuration
import com.auralis.music.ui.theme.AuralisEasing
import com.auralis.music.ui.theme.auralisContentEnter
import com.auralis.music.ui.theme.auralisContentExit
import com.auralis.music.ui.theme.auralisIconSwapEnter
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.viewmodel.SearchUiState
import com.auralis.music.ui.components.bottomChromePadding

private enum class SearchBodyState { SEARCHING, RESULTS, SUGGESTIONS }

/**
 * Pure Jetpack Compose Search Screen matching the exact reference:
 * Minimalist top search bar ("Search Auralis...", Back arrow, Globe icon),
 * interactive history items with clock icon, clear cross, and diagonal insert arrow (↖),
 * live autocomplete suggestions, category filter pills, and bottom right voice / music recognition button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ExploreScreen(
    uiState: SearchUiState,
    onRefresh: suspend () -> Unit = {},
    recognitionState: RecognitionState = RecognitionState(),
    currentTrackId: String?,
    isPlaying: Boolean,
    userPlaylists: List<Playlist> = emptyList(),
    favoriteTracks: List<Track> = emptyList(),
    onQueryChange: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onTrackClick: (Track, List<Track>) -> Unit,
    onFavoriteToggle: (Track) -> Unit,
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    onCreatePlaylistAndAdd: (String, Track) -> Unit = { _, _ -> },
    onPlayNext: (Track) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    onStartRadio: (Track) -> Unit = {},
    onStartArtistRadio: (com.auralis.music.domain.recommendations.ArtistAffinity) -> Unit = {},
    onRemoveRecentQuery: (String) -> Unit = {},
    onClearRecentQueries: () -> Unit = {},
    /** Newest first; shown on the empty search screen. */
    recentlyPlayed: List<Track> = emptyList(),
    onOpenRecognition: (RecognitionMode) -> Unit = {},
    onCloseRecognition: () -> Unit = {},
    onModeSelect: (RecognitionMode) -> Unit = {},
    savedArtists: List<com.auralis.music.domain.model.SavedArtist> = emptyList(),
    savedAlbums: List<com.auralis.music.domain.model.SavedAlbum> = emptyList(),
    onToggleSubscribe: (com.auralis.music.domain.model.SavedArtist) -> Unit = {},
    onToggleSaveAlbum: (com.auralis.music.domain.model.SavedAlbum) -> Unit = {},
    onPlayNextAlbum: ((PlaylistResult) -> Unit)? = null,
    onAddToQueueAlbum: ((PlaylistResult) -> Unit)? = null,
    onShuffleAlbum: ((PlaylistResult) -> Unit)? = null,
    onDownloadAlbum: ((PlaylistResult) -> Unit)? = null,
    onAddAlbumToPlaylist: ((String, PlaylistResult) -> Unit)? = null,
    onCreatePlaylistAndAddAlbum: ((String, PlaylistResult) -> Unit)? = null,
    isAlbumPinned: ((String) -> Boolean)? = null,
    pinnedSpeedDialIds: Set<String> = emptySet(),
    onPinAlbumToSpeedDial: ((PlaylistResult) -> Unit)? = null,
    isTrackPinned: ((String) -> Boolean)? = null,
    onPinTrackToSpeedDial: ((Track) -> Unit)? = null,
    onStartListening: () -> Unit = {},
    onStopListening: () -> Unit = {},
    onOpenArtist: (Artist) -> Unit = {},
    onCloseArtist: () -> Unit = {},
    onOpenAlbum: (PlaylistResult) -> Unit = {},
    onCloseAlbum: () -> Unit = {},
    onAlbumClick: (PlaylistResult) -> Unit = {},
    onBack: () -> Unit = {},
    isInListenTogetherRoom: Boolean = false,
    onRecommendToRoom: ((Track) -> Unit)? = null,
    /** Explore sections under recent searches and recently played (see [searchExploreSections]). */
    exploreChips: List<com.auralis.music.domain.model.HomeChip> = emptyList(),
    quickPicks: List<Track> = emptyList(),
    topArtists: List<com.auralis.music.domain.recommendations.ArtistAffinity> = emptyList(),
    homeSections: List<com.auralis.music.domain.model.HomeSection> = emptyList(),
    loadChipSections: (suspend (com.auralis.music.domain.model.HomeChip) -> List<com.auralis.music.domain.model.HomeSection>)? = null,
    modifier: Modifier = Modifier,
    animateDetailNavigation: Boolean = true
) {
    val themePrimary = MaterialTheme.dynamicPrimary
    val themeBackground = MaterialTheme.dynamicBackground
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val retryScope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var selectedTrackForMenu by remember { mutableStateOf<Track?>(null) }
    // The search page's own mood chip; Home keeps its own selection.
    var exploreChipTitle by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val exploreChip = exploreChips.firstOrNull { it.title == exploreChipTitle }
    val exploreChipSections by androidx.compose.runtime.produceState<List<com.auralis.music.domain.model.HomeSection>?>(null, exploreChip) {
        value = null
        val chip = exploreChip ?: return@produceState
        value = runCatching { loadChipSections?.invoke(chip) }.getOrNull().orEmpty()
    }

    val handleTrackClick: (Track, List<Track>) -> Unit = { track, list ->
        if (!uiState.isSearching) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            onTrackClick(track, list)
        }
    }

    val handleOpenArtist: (Artist) -> Unit = { artist ->
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onOpenArtist(artist)
    }

    val handleOpenAlbum: (PlaylistResult) -> Unit = { album ->
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onOpenAlbum(album)
    }

    val handleAlbumClick: (PlaylistResult) -> Unit = { album ->
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onAlbumClick(album)
    }

    val detailMotion = com.auralis.music.ui.theme.LocalInterfaceMotion.current
    val reducedDetailMotion = LocalReducedMotion.current || !animateDetailNavigation
    val artworkOpening = LocalDetailArtworkMotion.current?.opening

    val currentDetail = uiState.detailStack.lastOrNull() ?: when {
        uiState.selectedArtistPage != null -> com.auralis.music.ui.viewmodel.ExploreDetail.Artist(uiState.selectedArtistPage, uiState.isLoadingArtist)
        uiState.selectedAlbum != null -> com.auralis.music.ui.viewmodel.ExploreDetail.Album(uiState.selectedAlbum, uiState.selectedAlbumTracks, uiState.isLoadingAlbum)
        else -> null
    }

    // ── PERF FIX #1: Extract stable navigation identity from ExploreDetail ──
    val detailKey: String? = currentDetail?.key

    LaunchedEffect(detailKey) {
        if (detailKey != null) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    // ── STATE PRESERVATION: SaveableStateHolder keeps each screen's saveable
    // state (scroll position, expanded sections, etc.) alive even when
    // AnimatedContent removes the composable from the tree. ──
    val saveableStateHolder = rememberSaveableStateHolder()

    // Cache of recent details by key so exiting composables render their genuine content
    val detailMap = remember { mutableMapOf<String, com.auralis.music.ui.viewmodel.ExploreDetail>() }
    val depthMap = remember { mutableMapOf<String?, Int>() }
    depthMap[null] = 0

    uiState.detailStack.forEachIndexed { index, detail ->
        detailMap[detail.key] = detail
        depthMap[detail.key] = index + 1
    }
    if (uiState.selectedArtistPage != null) {
        val d = com.auralis.music.ui.viewmodel.ExploreDetail.Artist(uiState.selectedArtistPage, uiState.isLoadingArtist)
        detailMap[d.key] = d
        if (!depthMap.containsKey(d.key)) depthMap[d.key] = 1
    }
    if (uiState.selectedAlbum != null) {
        val d = com.auralis.music.ui.viewmodel.ExploreDetail.Album(uiState.selectedAlbum, uiState.selectedAlbumTracks, uiState.isLoadingAlbum)
        detailMap[d.key] = d
        if (!depthMap.containsKey(d.key)) depthMap[d.key] = 2
    }

    AnimatedContent(
        modifier = Modifier.fillMaxSize(),
        targetState = detailKey,
        transitionSpec = {
            val initialDepth = depthMap[initialState] ?: 0
            val targetDepth = depthMap[targetState] ?: 0
            val isNavigatingBack = targetDepth < initialDepth || (targetState == null && initialState != null)

            detailPageTransition(
                isBack = isNavigatingBack,
                reducedMotion = reducedDetailMotion,
                motion = detailMotion,
                hasArtworkOpening = artworkOpening?.let {
                    (if (it.reversing) initialState else targetState) == it.key
                } == true
            )
        },
        label = "SearchDetailTransition"
    ) { targetKey ->
        val renderedDetail = if (targetKey != null) {
            uiState.detailStack.lastOrNull { it.key == targetKey } ?: detailMap[targetKey]
        } else null

        // Wrap each branch in SaveableStateProvider so scroll state survives navigation
        saveableStateHolder.SaveableStateProvider(targetKey ?: "explore_root") {
            com.auralis.music.ui.components.AuralisRefreshBox(refresh = onRefresh) {
                when (renderedDetail) {
                    is com.auralis.music.ui.viewmodel.ExploreDetail.Artist -> {
// The photo on the card that was tapped: the banner only arrives with the page.
com.auralis.music.ui.theme.ArtworkThemed(renderedDetail.artistPage.artist.thumbnail?.takeIf(String::isNotBlank) ?: renderedDetail.artistPage.bannerUrl) {
                        ArtistScreen(
                            artistPage = renderedDetail.artistPage,
                            artworkIdentity = renderedDetail.key,
                            isLoading = renderedDetail.isLoading,
                            loadFailed = renderedDetail.loadFailed,
                            onRetry = { retryScope.launch { onRefresh() } },
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            userPlaylists = userPlaylists,
                            favoriteTracks = favoriteTracks,
                            savedArtists = savedArtists,
                            savedAlbums = savedAlbums,
                            onToggleSubscribe = onToggleSubscribe,
                            onToggleSaveAlbum = onToggleSaveAlbum,
                            onTrackClick = handleTrackClick,
                            onFavoriteToggle = onFavoriteToggle,
                            onAddToPlaylist = onAddToPlaylist,
                            onCreatePlaylistAndAdd = onCreatePlaylistAndAdd,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onPlayNextAlbum = onPlayNextAlbum,
                            onAddToQueueAlbum = onAddToQueueAlbum,
                            onShuffleAlbum = onShuffleAlbum,
                            onDownloadAlbum = onDownloadAlbum,
                            onAddAlbumToPlaylist = onAddAlbumToPlaylist,
                            onCreatePlaylistAndAddAlbum = onCreatePlaylistAndAddAlbum,
                            isAlbumPinned = isAlbumPinned,
                            pinnedSpeedDialIds = pinnedSpeedDialIds,
                            onPinAlbumToSpeedDial = onPinAlbumToSpeedDial,
                            isTrackPinned = isTrackPinned,
                            onPinTrackToSpeedDial = onPinTrackToSpeedDial,
                            onStartRadio = onStartRadio,
                            onOpenArtist = handleOpenArtist,
                            onAlbumClick = handleOpenAlbum,
                            onBack = onCloseArtist,
                            isInListenTogetherRoom = isInListenTogetherRoom,
                            onRecommendToRoom = onRecommendToRoom,
                            modifier = modifier
                        )
}
                    }
                    is com.auralis.music.ui.viewmodel.ExploreDetail.Album -> {
com.auralis.music.ui.theme.ArtworkThemed(renderedDetail.album.thumbnail) {
                        com.auralis.music.ui.screens.AlbumScreen(
                            album = renderedDetail.album,
                            tracks = renderedDetail.tracks,
                            isLoading = renderedDetail.isLoading,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            userPlaylists = userPlaylists,
                            favoriteTracks = favoriteTracks,
                            savedAlbums = savedAlbums,
                            onToggleSaveAlbum = onToggleSaveAlbum,
                            onPlayNextAlbum = onPlayNextAlbum,
                            onAddToQueueAlbum = onAddToQueueAlbum,
                            onShuffleAlbum = onShuffleAlbum,
                            onDownloadAlbum = onDownloadAlbum,
                            onAddAlbumToPlaylist = onAddAlbumToPlaylist,
                            onCreatePlaylistAndAddAlbum = onCreatePlaylistAndAddAlbum,
                            isAlbumPinned = isAlbumPinned,
                            pinnedSpeedDialIds = pinnedSpeedDialIds,
                            onPinAlbumToSpeedDial = onPinAlbumToSpeedDial,
                            isTrackPinned = isTrackPinned,
                            onPinTrackToSpeedDial = onPinTrackToSpeedDial,
                            onTrackClick = handleTrackClick,
                            onFavoriteToggle = onFavoriteToggle,
                            onAddToPlaylist = onAddToPlaylist,
                            onCreatePlaylistAndAdd = onCreatePlaylistAndAdd,
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onStartRadio = onStartRadio,
                            onOpenArtist = handleOpenArtist,
                            onBack = onCloseAlbum,
                            isInListenTogetherRoom = isInListenTogetherRoom,
                            onRecommendToRoom = onRecommendToRoom,
                            modifier = modifier
                        )
}
                    }
                    else -> {
                val hasResults = uiState.query.isNotBlank() && (
                    uiState.searchResults.songs.isNotEmpty() ||
                    uiState.searchResults.artists.isNotEmpty() ||
                    uiState.searchResults.playlists.isNotEmpty()
                )

                androidx.activity.compose.BackHandler(
                    enabled = uiState.isRecognitionOpen || uiState.query.isNotEmpty() || hasResults
                ) {
                    if (uiState.isRecognitionOpen) {
                        onCloseRecognition()
                    } else if (uiState.query.isNotEmpty() || hasResults) {
                        onClearSearch()
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                    }
                }

                com.auralis.music.ui.glass.OptionalGlassPage(
                    background = themeBackground,
                    accent = MaterialTheme.dynamicPrimary,
                    glowBehindStatusBar = true,
                    modifier = modifier
                        .fillMaxSize()
                        .background(themeBackground)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                }
                            )
                        }
                ) {
            val headerBlur = rememberScrollHeaderBlur()
            val searchBarHeight = 64.dp
            val searchHeader: @Composable () -> Unit = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Back Arrow Button
                    IconButton(
                        onClick = {
                            if (uiState.isRecognitionOpen) {
                                onCloseRecognition()
                            } else if (uiState.query.isNotEmpty() || hasResults) {
                                onClearSearch()
                                focusManager.clearFocus()
                            } else {
                                focusManager.clearFocus()
                                onBack()
                            }
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = str(R.string.back),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    com.auralis.music.ui.glass.OptionalGlassCard(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = null,
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(start = 16.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.size(22.dp)
                    )

                    // Search Input Field
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                focusRequester.requestFocus()
                                keyboardController?.show()
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (uiState.query.isEmpty()) {
                            Text(
                                text = str(R.string.search_auralis),
                                style = TextStyle(
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.50f),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal
                                )
                            )
                        }

                        BasicTextField(
                            value = uiState.query,
                            onValueChange = onQueryChange,
                            textStyle = TextStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    focusManager.clearFocus()
                                    onSearch(uiState.query)
                                }
                            ),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )
                    }

                    // Dynamic Trailing Button: Clear Cross when query/results exist; else Microphone button for quick Speak & Search
                    val showClear = uiState.query.isNotEmpty() || hasResults
                    val searchIconEnter = auralisIconSwapEnter()
                    val searchIconExit = auralisContentExit()
                    AnimatedContent(
                        targetState = showClear,
                        transitionSpec = { searchIconEnter togetherWith searchIconExit },
                        label = "searchTrailingIcon"
                    ) { isClear ->
                        if (isClear) {
                            IconButton(
                                onClick = {
                                    onClearSearch()
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = str(R.string.clear_search),
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    onOpenRecognition(RecognitionMode.VOICE_SEARCH)
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Mic,
                                    contentDescription = str(R.string.speak_to_search),
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    }
                    }
                }

            }
            Column(Modifier.fillMaxSize()) {
                if (headerBlur == null) searchHeader()
                val catalogStatus by com.auralis.music.data.datastore.CatalogSettingsStore.status.collectAsState()
                val showCatalogStatus = uiState.hasSubmittedSearch && catalogStatus != null
                if (showCatalogStatus) {
                    if (headerBlur != null) Spacer(Modifier.height(searchBarHeight))
                    Text(catalogStatus.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
                }
                if (headerBlur == null || showCatalogStatus) Spacer(Modifier.height(6.dp))
                val bodyTopPadding = if (headerBlur != null && !showCatalogStatus) searchBarHeight + 6.dp else 0.dp

                // ================================================================
                // 2. SEARCH BODY: SPINNER | RESULTS | LIVE SUGGESTIONS
                // ================================================================
                val bodyState = when {
                    uiState.isSearching -> SearchBodyState.SEARCHING
                    uiState.hasSubmittedSearch -> SearchBodyState.RESULTS
                    else -> SearchBodyState.SUGGESTIONS
                }

                val bodyEnter = auralisContentEnter()
                val bodyExit = auralisContentExit()

                AnimatedContent(
                    targetState = bodyState,
                    transitionSpec = { bodyEnter togetherWith bodyExit using SizeTransform(clip = false) },
                    modifier = Modifier.fillMaxSize().scrollHeaderSource(headerBlur),
                    label = "searchBodyTransition"
                ) { targetBody ->
                    val isCurrentTarget = targetBody == bodyState
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (!isCurrentTarget) {
                                    Modifier.pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                } else Modifier
                            )
                    ) {
                        when (targetBody) {
                        SearchBodyState.SEARCHING -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 40.dp + bodyTopPadding),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        SearchBodyState.RESULTS -> {
                            SearchResultsView(
                                results = uiState.searchResults,
                                query = uiState.query,
                                searchFailed = uiState.searchFailed,
                                onRetry = { onSearch(uiState.query) },
                                currentTrackId = currentTrackId,
                                isPlaying = isPlaying,
                                onTrackClick = handleTrackClick,
                                onPlayNext = onPlayNext,
                                onAddToQueue = onAddToQueue,
                                onMenuClick = { track -> selectedTrackForMenu = track },
                                onArtistClick = handleOpenArtist,
                                onPlaylistClick = handleOpenAlbum,
                                topPadding = bodyTopPadding
                            )
                        }
                        SearchBodyState.SUGGESTIONS -> {
                            val animateItems = !LocalReducedMotion.current
                            val suggestionsScroll = rememberLazyListState()
                            LazyColumn(
                                state = suggestionsScroll,
                                modifier = Modifier.fillMaxSize().rubberBandOverscroll(suggestionsScroll),
                                contentPadding = bottomChromePadding(start = 16.dp, end = 16.dp, top = 8.dp + bodyTopPadding),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // 1. Live Autocomplete Text Suggestions
                                if (uiState.query.isNotBlank() && uiState.suggestions.isNotEmpty()) {
                                    items(
                                        items = uiState.suggestions.take(6),
                                        key = { "sug_$it" }
                                    ) { suggestion ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .then(if (animateItems) Modifier.animateItem() else Modifier)
                                                .clip(RoundedCornerShape(16.dp))
                                                .clickable {
                                                    focusManager.clearFocus(force = true)
                                                    keyboardController?.hide()
                                                    onSearch(suggestion)
                                                }
                                                .padding(vertical = 6.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            SearchRowIcon(Icons.Default.Search, null)

                                            Spacer(modifier = Modifier.width(14.dp))

                                            Text(
                                                text = suggestion,
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onBackground,
                                                fontSize = 16.sp,
                                                modifier = Modifier.weight(1f)
                                            )

                                            IconButton(
                                                onClick = { onQueryChange(suggestion) },
                                                modifier = Modifier.size(32.dp)
                                            ) {
                                                DiagonalInsertArrow()
                                            }
                                        }
                                    }
                                }

                                // 1b. Matching artists, straight to their page
                                if (uiState.query.isNotBlank() && uiState.liveArtistSuggestions.isNotEmpty()) {
                                    items(
                                        items = uiState.liveArtistSuggestions,
                                        key = { artist -> "sug_artist_${artist.id}" }
                                    ) { artist ->
                                        SuggestedArtistRow(
                                            artist = artist,
                                            onClick = { handleOpenArtist(artist) },
                                            modifier = if (animateItems) Modifier.animateItem() else Modifier
                                        )
                                    }
                                }

                                // 2. Direct Live Song Recommendations (Top Songs section right below text suggestions)
                                if (uiState.query.isNotBlank() && uiState.liveSongRecommendations.isNotEmpty()) {
                                    item(key = "header_top_songs") {
                                        SearchSectionTitle(str(R.string.top_result))
                                    }

                                    items(
                                        items = uiState.liveSongRecommendations,
                                        key = { trk -> "live_song_${trk.id}" }
                                    ) { track ->
                                        val isCurrent = track.id == currentTrackId
                                        TrackRowItem(
                                            track = track,
                                            isCurrent = isCurrent,
                                            isPlaying = isPlaying,
                                            playlist = listOf(track),
                                            onTrackClick = handleTrackClick,
                                            onPlayNext = onPlayNext,
                                            onAddToQueue = onAddToQueue,
                                            onMenuClick = { selectedTrackForMenu = track }
                                        )
                                    }
                                }

                                // 3. Empty query: recent searches, then what you played lately.
                                if (uiState.query.isBlank()) {
                                    val recentTracks = recentlyPlayed.distinctBy { it.id }.take(12)
                                    if (uiState.recentQueries.isEmpty() && recentTracks.isEmpty()) {
                                        item(key = "search_empty_hint") {
                                            SearchEmptyHint()
                                        }
                                    }
                                    if (uiState.recentQueries.isNotEmpty()) {
                                        item(key = "header_recent") {
                                            SearchSectionHeader(
                                                title = str(R.string.search_recent_searches),
                                                action = str(R.string.clear_all),
                                                onAction = onClearRecentQueries
                                            )
                                        }
                                        items(
                                            items = uiState.recentQueries.take(6),
                                            key = { "recent_$it" }
                                        ) { query ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .then(if (animateItems) Modifier.animateItem() else Modifier)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .clickable {
                                                        focusManager.clearFocus(force = true)
                                                        keyboardController?.hide()
                                                        onSearch(query)
                                                    }
                                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                SearchRowIcon(Icons.Default.History, str(R.string.history))
                                                Spacer(modifier = Modifier.width(14.dp))
                                                Text(
                                                    text = query,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    fontSize = 16.sp,
                                                    maxLines = 1,
                                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                IconButton(
                                                    onClick = { onRemoveRecentQuery(query) },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Close,
                                                        contentDescription = str(R.string.remove),
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                Spacer(modifier = Modifier.width(4.dp))
                                                IconButton(
                                                    onClick = { onQueryChange(query) },
                                                    modifier = Modifier.size(32.dp)
                                                ) {
                                                    DiagonalInsertArrow(tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                    if (recentTracks.isNotEmpty()) {
                                        item(key = "header_recently_played") {
                                            SearchSectionHeader(title = str(R.string.search_recently_played))
                                        }
                                        item(key = "recently_played_row") {
                                            androidx.compose.foundation.lazy.LazyRow(
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                items(recentTracks, key = { "rp_${it.id}" }) { track ->
                                                    RecentlyPlayedCard(
                                                        track = track,
                                                        isCurrent = track.id == currentTrackId,
                                                        isPlaying = isPlaying,
                                                        onClick = { handleTrackClick(track, recentTracks) },
                                                        onLongClick = { selectedTrackForMenu = track }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    searchExploreSections(
                                        content = SearchExploreContent(
                                            chips = exploreChips,
                                            selectedChip = exploreChip,
                                            chipSections = exploreChipSections,
                                            quickPicks = quickPicks,
                                            topArtists = topArtists,
                                            homeSections = homeSections
                                        ),
                                        actions = SearchExploreActions(
                                            onChip = { exploreChipTitle = it?.title },
                                            onPlay = handleTrackClick,
                                            onTrackMenu = { selectedTrackForMenu = it },
                                            onStartArtistRadio = onStartArtistRadio,
                                            onOpenArtist = handleOpenArtist,
                                            onOpenAlbum = handleOpenAlbum
                                        ),
                                        currentTrackId = currentTrackId,
                                        isPlaying = isPlaying
                                    )
                                }
                            }
                        }
                    }
                }
    }
    }
    if (headerBlur != null) {
        ScrollHeaderBlur(headerBlur, themeBackground, headerHeight = searchBarHeight)
        searchHeader()
    }
    }
    }
    }
            }
} // SaveableStateProvider
} // AnimatedContent

    // Options Menu
    selectedTrackForMenu?.let { track ->
        val isFav = favoriteTracks.any { it.id == track.id }
        val isPinned = isTrackPinned?.invoke(track.id) ?: pinnedSpeedDialIds.contains(track.id)
        TrackOptionsMenu(
            track = track,
            isFavorite = isFav,
            userPlaylists = userPlaylists,
            onToggleFavorite = { onFavoriteToggle(track) },
            onPlayNext = { onPlayNext(track) },
            onAddToQueue = { onAddToQueue(track) },
            onStartRadio = { onStartRadio(track) },
            isPinned = isPinned,
            onPinToSpeedDial = { onPinTrackToSpeedDial?.invoke(track) },
            onGoToArtist = { artistName ->
                onOpenArtist(Artist(id = "", name = artistName))
            },
            onGoToAlbum = { albumId, albumTitle, albumArtist, albumArt ->
                val cached = com.auralis.music.data.network.AlbumMetadataResolver.getCached(track.title, track.artist, track.album)
                onAlbumClick(
                    com.auralis.music.domain.model.PlaylistResult(
                        id = albumId ?: cached?.albumId ?: "album-${track.id}",
                        title = albumTitle,
                        author = albumArtist ?: cached?.artistName ?: track.artist,
                        thumbnail = albumArt ?: cached?.albumArt ?: track.thumbnail
                    )
                )
            },
            onAddToPlaylist = { playlist -> onAddToPlaylist(playlist.id, track) },
            onCreatePlaylistAndAdd = { title -> onCreatePlaylistAndAdd(title, track) },
            isInListenTogetherRoom = isInListenTogetherRoom,
            onRecommendToRoom = onRecommendToRoom,
            onDismiss = { selectedTrackForMenu = null }
        )
    }
}

/**
 * Custom 60fps canvas-rendered diagonal insert arrow (↖) matching YouTube Music.
 */
@Composable
private fun DiagonalInsertArrow(
    modifier: Modifier = Modifier,
    tint: Color = Color.White.copy(alpha = 0.60f)
) {
    Canvas(modifier = modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()

        // Main diagonal arrow shaft
        drawLine(
            color = tint,
            start = Offset(w * 0.82f, h * 0.82f),
            end = Offset(w * 0.18f, h * 0.18f),
            strokeWidth = stroke
        )
        // Top horizontal arrow bar
        drawLine(
            color = tint,
            start = Offset(w * 0.18f, h * 0.18f),
            end = Offset(w * 0.68f, h * 0.18f),
            strokeWidth = stroke
        )
        // Left vertical arrow bar
        drawLine(
            color = tint,
            start = Offset(w * 0.18f, h * 0.18f),
            end = Offset(w * 0.18f, h * 0.68f),
            strokeWidth = stroke
        )
    }
}

// ============================================================================
// 🎯 SEARCH RESULTS VIEW
// ============================================================================

private enum class SearchResultFilter(val label: Int) {
    ALL(R.string.search_filter_all),
    TRACKS(R.string.tracks),
    VIDEOS(R.string.search_filter_videos),
    ALBUMS(R.string.albums),
    ARTISTS(R.string.artists),
    PLAYLISTS(R.string.playlists)
}

@Composable
private fun SearchResultsView(
    results: com.auralis.music.domain.model.SearchResults,
    query: String = "",
    searchFailed: Boolean = false,
    onRetry: () -> Unit = {},
    currentTrackId: String?,
    isPlaying: Boolean,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: ((Track) -> Unit)? = null,
    onAddToQueue: ((Track) -> Unit)? = null,
    onMenuClick: (Track) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onPlaylistClick: (PlaylistResult) -> Unit,
    topPadding: androidx.compose.ui.unit.Dp = 0.dp
) {
    var filter by rememberSaveable(query) { mutableStateOf(SearchResultFilter.ALL) }
    val showAll = filter == SearchResultFilter.ALL
    val limit = if (showAll) 5 else Int.MAX_VALUE
    val allArtists = (listOfNotNull(results.primaryArtist) + results.artists).distinctBy { it.id }
    val allAlbums = (listOfNotNull(results.primaryAlbum?.takeIf { !results.primarySingle }) + results.albums).distinctBy { it.id }
    val featuredIds = listOfNotNull(results.topResult, results.runnerUp)
        .filterIsInstance<SearchTopResult.SongResult>().mapTo(hashSetOf()) { it.track.id }
    val videoIds = results.videos.mapTo(hashSetOf()) { it.id }
    val tracks = if (showAll) results.songsBelowFeatured() else {
        (results.songs + listOfNotNull(results.topResult, results.runnerUp)
            .filterIsInstance<SearchTopResult.SongResult>().map { it.track }).distinctBy { it.id }
    }
    val videos = if (showAll) results.videos.filterNot { it.id in featuredIds } else results.videos
    val visibleTracks = tracks.filterNot { it.id in videoIds }
    val primaryArtist = results.primaryArtist ?: results.artists.firstOrNull()
    val primaryAlbum = results.primaryAlbum?.takeIf { album ->
        primaryArtist == null || com.auralis.music.domain.search.SearchQueryMatcher.isAuthorMatch(album.author, primaryArtist.name)
    }
    val isSingleRelease = primaryAlbum != null && results.primarySingle
    val isArtistSearch = results.topResult is SearchTopResult.ArtistResult ||
        (results.primaryArtist != null && query.isNotBlank() &&
            com.auralis.music.domain.search.SearchQueryMatcher.isAuthorMatch(results.primaryArtist!!.name, query))

    fun LazyListScope.trackRows(header: Int, key: String, rows: List<Track>) {
        if (rows.isEmpty()) return
        item(key = "header_$key") { SearchSectionTitle(str(header)) }
        items(rows.take(limit), key = { "${key}_${it.id}" }, contentType = { "song" }) { track ->
            TrackRowItem(
                track = track,
                releaseTypes = results.releaseTypes,
                isCurrent = track.id == currentTrackId,
                isPlaying = isPlaying,
                playlist = listOf(track),
                onTrackClick = onTrackClick,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onMenuClick = onMenuClick
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    val resultsScroll = rememberLazyListState()
    LazyColumn(
        state = resultsScroll,
        modifier = Modifier.fillMaxSize().rubberBandOverscroll(resultsScroll),
        contentPadding = bottomChromePadding(start = 16.dp, end = 16.dp, top = 4.dp + topPadding),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "search_filters") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(SearchResultFilter.entries, key = { it.name }) { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { filter = option },
                        label = { Text(str(option.label)) }
                    )
                }
            }
        }
        // A real failure stays visible; still-loading details don't get a row of their own.
        if (searchFailed && results.isNotEmpty()) {
            item(key = "search_completion_status") {
                TextButton(onClick = onRetry) { Text("Some results could not load. Retry") }
            }
        }
        // ====================================================================
        // STEP 1 — TOP RESULT
        // ====================================================================
        if (showAll && results.topResult != null) {
            item(key = "header_top_result") {
                SearchSectionTitle("Top result")
            }

            val topResultKey = when (val tr = results.topResult) {
                is SearchTopResult.SongResult -> "card_top_song_${tr.track.id}"
                is SearchTopResult.ArtistResult -> "card_top_artist_${tr.artist.id}"
                is SearchTopResult.AlbumResult -> "card_top_album_${tr.album.id}"
                else -> "card_top_none"
            }
            item(key = topResultKey) {
                SearchHeroCard(
                    result = results.topResult!!,
                    albumPlays = (results.topResult as? SearchTopResult.AlbumResult)?.let {
                        results.albumPlayCounts[it.album.id]
                    } ?: results.albumPlays,
                    currentTrackId = currentTrackId,
                    onTrackClick = onTrackClick,
                    onArtistClick = onArtistClick,
                    onPlaylistClick = onPlaylistClick
                )
            }
        }


        if (showAll) results.runnerUp?.let { runnerUp ->
            item(key = "header_also_matching") {
                SearchSectionTitle("Also matching")
            }
            item(key = "card_also_matching") {
                SearchHeroCard(
                    result = runnerUp,
                    albumPlays = (runnerUp as? SearchTopResult.AlbumResult)?.let {
                        results.albumPlayCounts[it.album.id]
                    } ?: results.albumPlays,
                    currentTrackId = currentTrackId,
                    onTrackClick = onTrackClick,
                    onArtistClick = onArtistClick,
                    onPlaylistClick = onPlaylistClick
                )
            }
        }

        if (showAll || filter == SearchResultFilter.TRACKS) {
            trackRows(R.string.tracks, "tracks", visibleTracks)
        }
        if (showAll || filter == SearchResultFilter.VIDEOS) {
            trackRows(R.string.search_filter_videos, "videos", videos)
        }

        if (showAll && !isArtistSearch && (primaryArtist != null || primaryAlbum != null)) {
            item(key = "header_artist_album") {
                val headerTitle = when {
                    primaryArtist != null && primaryAlbum != null -> if (isSingleRelease) "Artist & Single" else "Artist & Album"
                    primaryAlbum != null -> if (isSingleRelease) "Single" else "Album"
                    else -> "Artist"
                }
                SearchSectionTitle(headerTitle)
            }

            item(key = "row_artist_album") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    primaryArtist?.let { artist ->
                        SearchMiniCard(
                            label = "ARTIST",
                            title = artist.name,
                            subtitle = if (primaryAlbum != null) "Top songs & info" else "Top songs & albums",
                            artworkUrl = artist.thumbnail?.takeUnless { it.contains("i.ytimg.com/vi/") },
                            round = true,
                            onClick = { onArtistClick(artist) },
                            modifier = Modifier.weight(1f),
                            artistKey = artistArtworkKey(artist.id, artist.name)
                        )
                    }
                    primaryAlbum?.let { album ->
                        SearchMiniCard(
                            label = if (isSingleRelease) "SINGLE" else "ALBUM",
                            title = album.title,
                            subtitle = album.author ?: "Album",
                            artworkUrl = album.thumbnail,
                            round = false,
                            onClick = if (isSingleRelease) null else ({ onPlaylistClick(album) }),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if ((showAll || filter == SearchResultFilter.ALBUMS) && allAlbums.isNotEmpty()) {
            item(key = "header_albums") { SearchSectionTitle(str(R.string.albums)) }
            items(allAlbums.take(limit), key = { "album_${it.id}" }) { album ->
                AlbumRowItem(album, results.albumPlayCounts[album.id] ?: 0L) { onPlaylistClick(album) }
            }
        }
        if ((showAll || filter == SearchResultFilter.ARTISTS) && allArtists.isNotEmpty()) {
            item(key = "header_artists") { SearchSectionTitle(str(R.string.artists)) }
            items(allArtists.take(limit), key = { "artist_${it.id}" }) { artist ->
                SuggestedArtistRow(artist, onClick = { onArtistClick(artist) })
            }
        }
        if ((showAll || filter == SearchResultFilter.PLAYLISTS) && results.playlists.isNotEmpty()) {
            item(key = "header_playlists") { SearchSectionTitle(str(R.string.playlists)) }
            items(results.playlists.distinctBy { it.id }.take(limit), key = { "playlist_${it.id}" }) { playlist ->
                AlbumRowItem(playlist, 0L) { onPlaylistClick(playlist) }
            }
        }

        val empty = when (filter) {
            SearchResultFilter.ALL -> results.isEmpty()
            SearchResultFilter.TRACKS -> visibleTracks.isEmpty()
            SearchResultFilter.VIDEOS -> videos.isEmpty()
            SearchResultFilter.ALBUMS -> allAlbums.isEmpty()
            SearchResultFilter.ARTISTS -> allArtists.isEmpty()
            SearchResultFilter.PLAYLISTS -> results.playlists.isEmpty()
        }
        if (empty && results.isComplete) {
            item(key = "empty_search_filter") {
                Text(str(R.string.search_no_matching_results), modifier = Modifier.padding(vertical = 24.dp))
            }
        }
        if (showAll) {
            trackRows(R.string.recommendations, "recommendations",
                results.recommendations.filterNot { it.id in featuredIds }.take(3))
        }
    }
    // While the ranked results are still on their way (partial results on screen), a thin line at
    // the top says so without moving anything.
    if (!results.isComplete && !searchFailed) {
        androidx.compose.material3.LinearProgressIndicator(
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().height(2.dp)
        )
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumRowItem(album: PlaylistResult, plays: Long, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkCard(
            sizeToConstraints = true,
            url = album.thumbnail,
            modifier = Modifier.size(50.dp),
            cornerRadius = 8.dp,
            contentDescription = album.title
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(str(R.string.album_x, album.author ?: str(R.string.various_artists)))
                    if (plays > 0L) append(" • ${com.auralis.music.domain.search.SearchQueryMatcher.formatPlayCount(plays)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackRowItem(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    playlist: List<Track>,
    onTrackClick: (Track, List<Track>) -> Unit,
    onPlayNext: ((Track) -> Unit)? = null,
    onAddToQueue: ((Track) -> Unit)? = null,
    releaseTypes: Map<String, String> = emptyMap(),
    onMenuClick: (Track) -> Unit
) {
    com.auralis.music.ui.components.SwipeableTrackContainer(
        onPlayNext = { onPlayNext?.invoke(track) },
        onAddToQueue = { onAddToQueue?.invoke(track) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable { onTrackClick(track, playlist) }
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkCard(
                sizeToConstraints = true,
                url = track.thumbnail,
                modifier = Modifier.size(56.dp),
                cornerRadius = 12.dp,
                contentDescription = track.title
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val singleLabel = str(R.string.single)
                val releaseType = track.albumId?.let { releaseTypes[it] }
                val subtitleText = remember(track.artist, track.album, track.views, track.title, singleLabel, releaseType) {
                    buildString {
                        if (track.artist.isNotBlank()) {
                            append(track.artist)
                        }
                        // "Single" where YouTube Music labels the release a single, the album's name where
                        // it labels it an album or EP. Unlabelled, an album that merely repeats the song
                        // title is left out: it could be either.
                        when {
                            releaseType == "single" -> append(" • $singleLabel")
                            track.album.isNullOrBlank() -> Unit
                            releaseType != null ||
                                !com.auralis.music.data.network.AlbumMetadataResolver.isRedundantOrSingle(track.album, track.title) ->
                                append(" • ${track.album}")
                        }
                        if (!track.views.isNullOrBlank()) {
                            append(" • ${track.views}")
                        }
                    }
                }
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isCurrent) {
                EqualizerBars(
                    isPlaying = isPlaying,
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(4.dp))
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

private val SearchCardShape = RoundedCornerShape(24.dp)

@Composable
private fun SearchSectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp)
    )
}

/** An artist offered while typing: round photo, name, and "Artist", opening their page on tap. */
@Composable
private fun SuggestedArtistRow(artist: Artist, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val art = rememberArtworkOpeningSource("search:suggestion:${artist.id}")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (!artist.thumbnail.isNullOrBlank()) {
                    art.start(artistArtworkKey(artist.id, artist.name), 20.dp) {
                        coil.compose.AsyncImage(
                            model = artist.thumbnail,
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                onClick()
            }
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .then(art.modifier)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp)
            )
            if (!artist.thumbnail.isNullOrBlank()) {
                coil.compose.AsyncImage(
                    model = artist.thumbnail,
                    contentDescription = artist.name,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.matchParentSize().clip(CircleShape)
                )
            }
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.bodyLarge,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Text(
                text = str(R.string.artist),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 6.dp).size(22.dp)
        )
    }
}

/** A section title with an optional text action on the right ("Clear all"). */
@Composable
internal fun SearchSectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f)
        )
        if (action != null) {
            Text(
                text = action,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

/** A recently played song: square art, title and artist under it. Tap plays, long-press opens its menu. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RecentlyPlayedCard(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    artSize: androidx.compose.ui.unit.Dp = 124.dp
) {
    Column(
        modifier = Modifier
            .width(artSize + 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp)
    ) {
        Box {
            com.auralis.music.ui.components.ArtworkCard(
                url = track.thumbnail,
                modifier = Modifier.size(artSize),
                cornerRadius = 14.dp,
                contentDescription = track.title,
                fallbackTrack = track
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    com.auralis.music.ui.components.EqualizerBars(
                        isPlaying = isPlaying,
                        modifier = Modifier.size(14.dp),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
        Text(
            text = track.artist,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
        )
    }
}

/** Shown when there is nothing to list yet: no searches, nothing played. */
@Composable
private fun SearchEmptyHint() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 72.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = str(R.string.search_empty_title),
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = str(R.string.search_empty_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/** The round tile that starts a suggestion or history row. */
@Composable
private fun SearchRowIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String?) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f), modifier = Modifier.size(20.dp))
    }
}

/** Real glass on liquid glass, a raised card otherwise. */
@Composable
private fun SearchCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    com.auralis.music.ui.glass.OptionalGlassCard(
        shape = SearchCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = null,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun SearchArtwork(url: String?, description: String, size: androidx.compose.ui.unit.Dp, round: Boolean, modifier: Modifier = Modifier) {
    if (url.isNullOrBlank()) {
        Box(
            modifier = modifier
                .size(size)
                .clip(if (round) CircleShape else RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(size / 2))
        }
    } else {
        ArtworkCard(
            sizeToConstraints = true,
            url = url,
            modifier = Modifier.size(size).then(modifier).then(if (round) Modifier.clip(CircleShape) else Modifier),
            cornerRadius = if (round) size / 2 else 14.dp,
            contentDescription = description
        )
    }
}

/** The smaller card under the Top result. Fills the row alone, or shares it with its pair. */
@Composable
private fun SearchMiniCard(
    label: String,
    title: String,
    subtitle: String,
    artworkUrl: String?,
    round: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    artistKey: String? = null
) {
    val art = rememberArtworkOpeningSource("search:quick:$artistKey")
    val open = if (onClick != null && artistKey != null && !artworkUrl.isNullOrBlank()) ({
        art.start(artistKey, 26.dp) {
            ArtworkCard(artworkUrl, Modifier.fillMaxSize(), cornerRadius = 0.dp, crossfade = false, sizeToConstraints = true)
        }
        onClick()
    }) else onClick
    SearchCard(modifier = modifier, onClick = open) {
        SearchArtwork(artworkUrl, title, 52.dp, round, if (artistKey != null) art.modifier else Modifier)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The large card's layout: big artwork, up to two lines of title, and what a tap will do. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.SearchHeroContent(
    artworkUrl: String?,
    round: Boolean,
    title: String,
    titleColor: Color,
    subtitle: String,
    playable: Boolean,
    artworkModifier: Modifier = Modifier
) {
    SearchArtwork(artworkUrl, title, 88.dp, round, artworkModifier)
    Spacer(modifier = Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = title,
            fontSize = 20.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            color = titleColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
    Spacer(modifier = Modifier.width(10.dp))
    if (playable) {
        Box(
            modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.PlayArrow, str(R.string.play), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(26.dp))
        }
    } else {
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
    }
}

/** The large card used for the Top result and for the "Also matching" runner-up. */
@Composable
private fun SearchHeroCard(
    result: SearchTopResult,
    albumPlays: Long,
    currentTrackId: String?,
    onTrackClick: (Track, List<Track>) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onPlaylistClick: (PlaylistResult) -> Unit
) {
    when (val tr = result) {
        is SearchTopResult.SongResult -> {
            val track = tr.track
            val subDetail = buildString {
                append(str(R.string.song_x, track.artist))
                if (!track.views.isNullOrBlank()) {
                    append(" • ${track.views}")
                }
            }
            SearchCard(modifier = Modifier.fillMaxWidth(), onClick = { onTrackClick(track, listOf(track)) }) {
                SearchHeroContent(
                    artworkUrl = track.thumbnail,
                    round = false,
                    title = track.title,
                    titleColor = if (track.id == currentTrackId) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    subtitle = subDetail,
                    playable = true
                )
            }
        }
        is SearchTopResult.ArtistResult -> {
            val artist = tr.artist
            val art = rememberArtworkOpeningSource("search:result:${artist.id}")
            SearchCard(modifier = Modifier.fillMaxWidth(), onClick = {
                if (!artist.thumbnail.isNullOrBlank()) {
                    art.start(artistArtworkKey(artist.id, artist.name), 44.dp) {
                        ArtworkCard(artist.thumbnail, Modifier.fillMaxSize(), cornerRadius = 0.dp, crossfade = false, sizeToConstraints = true)
                    }
                }
                onArtistClick(artist)
            }) {
                SearchHeroContent(
                    artworkUrl = artist.thumbnail,
                    round = true,
                    title = artist.name,
                    titleColor = MaterialTheme.colorScheme.onBackground,
                    subtitle = str(R.string.artist),
                    playable = false,
                    artworkModifier = art.modifier
                )
            }
        }
        is SearchTopResult.AlbumResult -> {
            val album = tr.album
            val subDetail = buildString {
                append(str(R.string.album_x, album.author ?: str(R.string.various_artists)))
                if (albumPlays > 0L) append(" • ${com.auralis.music.domain.search.SearchQueryMatcher.formatPlayCount(albumPlays)}")
            }
            SearchCard(modifier = Modifier.fillMaxWidth(), onClick = { onPlaylistClick(album) }) {
                SearchHeroContent(
                    artworkUrl = album.thumbnail,
                    round = false,
                    title = album.title,
                    titleColor = MaterialTheme.colorScheme.onBackground,
                    subtitle = subDetail,
                    playable = false
                )
            }
        }
        else -> Unit
    }
}

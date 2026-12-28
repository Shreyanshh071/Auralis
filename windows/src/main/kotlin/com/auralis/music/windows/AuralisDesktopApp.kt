package com.auralis.music.windows

import com.auralis.music.windows.player.PlayerPull
import com.auralis.music.windows.player.PlayerFrameLimitNanos
import com.auralis.music.windows.player.PlayerOpenSpec
import com.auralis.music.windows.player.PlayerReopenSpec
import com.auralis.music.windows.player.PlayerCloseSpec
import com.auralis.music.windows.player.playerExpansion
import com.auralis.music.windows.player.playerPullGesture

import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import com.auralis.music.ui.components.handCursorRoot
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import javax.imageio.ImageIO
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import com.auralis.music.windows.profile.historyUploads
import kotlinx.coroutines.flow.first

enum class DesktopDestination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Explore),
    SEARCH("Search", Icons.Outlined.Search),
    LIBRARY("Library", Icons.Outlined.GridView),
    HISTORY("History", Icons.Outlined.History),
    STATS("Stats", Icons.Outlined.BarChart),
    WRAPPED("Wrapped", Icons.Outlined.AutoAwesome),
    PROFILE("Profile", Icons.Outlined.AccountCircle),
    SETTINGS("Settings", Icons.Outlined.Settings),
    // Opened from the title bar, not listed in the sidebar.
    IMPORT("Import playlists", Icons.Outlined.PlaylistAdd),
    DISCORD("Discord", Icons.Outlined.Forum),
}

/**
 * Returns `true` when keyboard shortcuts without command modifiers should yield to text entry.
 * Tracked dialog/settings inputs and window IME focus still count when the player sheet is open.
 */
internal fun isShortcutTypingActive(
    searchTyping: Boolean,
    playerOpen: Boolean,
    trackedInputActive: Boolean,
    windowTextInputActive: Boolean,
): Boolean = (searchTyping && !playerOpen) || trackedInputActive || windowTextInputActive

@Composable
fun AuralisDesktopApp(
    searchRepository: com.auralis.music.domain.repository.SearchRepository,
    library: com.auralis.music.domain.repository.LibraryRepository,
    history: com.auralis.music.domain.repository.HistoryRepository,
    homePlatform: com.auralis.music.ui.viewmodel.HomePlatform,
    libraryFlags: com.auralis.music.util.KeyValueStore,
    stores: com.auralis.music.desktop.settings.DesktopDataStores,
    playback: com.auralis.music.desktop.playback.DesktopPlaybackController?,
    lyrics: com.auralis.music.desktop.lyrics.DesktopLyricsController?,
    /** Main points the window's key handler here. */
    onShortcutHandler: (((androidx.compose.ui.input.key.KeyEvent) -> Boolean)?) -> Unit = {},
    /** Live check for whether an editable text field holds input-method focus in the window. */
    isTextInputActive: () -> Boolean = { false },
    selfTest: SelfTest? = null,
    onSelfTestDone: (Boolean) -> Unit = {},
    perfProbe: com.auralis.music.windows.dev.PerfProbe? = null,
    windowReadyForProbe: Boolean = true,
    onPerfProbeDone: () -> Unit = {},
    /** Discord status through the desktop Discord app; null when unavailable. */
    discordControl: com.auralis.music.ui.settings.DiscordControl? = null,
    listeningStats: com.auralis.music.desktop.library.DesktopListeningStats,
    together: com.auralis.music.windows.together.DesktopTogether,
    account: com.auralis.music.windows.profile.DesktopAccount,
    titleBar: @Composable (TitleBarActions) -> Unit = {},
    playerFullscreen: Boolean = false,
    onPlayerFullscreen: (Boolean) -> Unit = {},
    onCloseWindow: () -> Unit = {},
    onMinimizeWindow: () -> Unit = {},
    openSettingsTrigger: Int = 0,
    onOpenImmersive: () -> Unit = {},
    onToggleLockScreenPreview: () -> Unit = {},
    /** Bumped when immersive mode steps back to the player. */
    playerRequests: Int = 0,
    /** An album or artist a link in immersive mode asked to open; cleared through [onImmersiveBrowseHandled]. */
    immersiveBrowse: com.auralis.music.windows.immersive.ImmersiveBrowse? = null,
    onImmersiveBrowseHandled: () -> Unit = {},
) {
    val musicLibrary = remember(library) { com.auralis.music.desktop.library.MusicLibraryRepository(library) }
    val musicSearch = remember(searchRepository) { com.auralis.music.desktop.library.MusicSearchRepository(searchRepository) }
    val musicHistory = remember(history) { com.auralis.music.desktop.library.MusicHistoryRepository(history) }
    val musicHome = remember(homePlatform) { com.auralis.music.desktop.home.MusicHomePlatform(homePlatform) }
    var showPlayer by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(playerRequests) {
        if (playerRequests > 0 && playback?.queue?.value?.current != null) showPlayer = true
    }
    androidx.compose.runtime.LaunchedEffect(playback) {
        val pb = playback ?: return@LaunchedEffect
        var last = pb.session.value
        pb.session.collect { session ->
            if (session != last && com.auralis.music.windows.settings.DesktopPreferences.store.bool("openPlayer")) showPlayer = true
            last = session
        }
    }
    var playerPanel by remember { mutableStateOf(com.auralis.music.windows.player.PlayerPanel.LYRICS) }
    var searchFocusRequests by remember { mutableStateOf(0) }
    var typing by remember { mutableStateOf(false) }
    val activeTextInputs = remember { mutableSetOf<Any>() }
    val typingFocusTracker: (Any, Boolean) -> Unit = remember {
        { token, focused ->
            if (focused) activeTextInputs.add(token) else activeTextInputs.remove(token)
        }
    }
    var destination by remember { mutableStateOf(DesktopDestination.HOME) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val artistLookup = remember {
        val portraits = com.auralis.music.windows.home.DesktopArtistPortraits(
            java.io.File(com.auralis.music.util.desktopAppDataDir(), "cache/verified-artist-portraits"))
        com.auralis.music.windows.home.FamiliarArtistLookup(
            com.auralis.music.util.PropertiesFileKeyValueStore(java.io.File(com.auralis.music.util.desktopAppDataDir(), "cache/artist-portraits.properties")),
            portraits::musicArtists, portraits::localPhoto)
    }
    val searchState = remember {
        val radio = com.auralis.music.data.network.InnerTubeClient()
        com.auralis.music.windows.search.DesktopSearchState(musicSearch, scope,
            relatedSongs = { seed ->
                val songs = com.auralis.music.data.network.UserSearchRequest.run { radio.searchRecommendations(seed.id) }
                com.auralis.music.data.network.YouTubeShortsFilter.filterCached(songs)
                    .filterNot { com.auralis.music.desktop.library.DesktopBlockedArtists.blocksTrack(it) }
            },
            lookupPortrait = { name, publish -> artistLookup.resolve(name, publish) },
            mayRecordHistory = { !stores.privacy.settingsFlow.first().pauseSearchHistory })
    }
    val artistLookups = remember { androidx.compose.runtime.mutableStateMapOf<String, com.auralis.music.domain.model.Artist?>() }
    val browse = remember {
        com.auralis.music.desktop.browse.DesktopBrowseState(musicSearch, scope, knownArtist = { name ->
            artistLookups[name] ?: artistLookups.entries.firstOrNull { it.key.equals(name, true) }?.value
        })
    }
    androidx.compose.runtime.LaunchedEffect(immersiveBrowse) {
        when (val target = immersiveBrowse ?: return@LaunchedEffect) {
            is com.auralis.music.windows.immersive.ImmersiveBrowse.OpenArtist -> { showPlayer = false; browse.openArtist(target.artist) }
            is com.auralis.music.windows.immersive.ImmersiveBrowse.OpenAlbum -> { showPlayer = false; browse.openAlbum(target.album) }
        }
        onImmersiveBrowseHandled()
    }
    val languageChanges by com.auralis.music.data.network.ContentSettingsSource.languageChanges.collectAsState()
    androidx.compose.runtime.LaunchedEffect(languageChanges) {
        if (languageChanges > 0) {
            browse.clearCache()
            searchState.clearCache()
        }
    }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val successSnackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val showSuccess: (String) -> Unit = remember(scope, successSnackbar) {
        { message -> scope.launch {
            successSnackbar.currentSnackbarData?.dismiss()
            successSnackbar.showSnackbar(SuccessSnackbar(message))
        } }
    }
    androidx.compose.runtime.LaunchedEffect(playback) {
        playback?.queueAdditions?.collect { track ->
            showSuccess(com.auralis.music.ui.i18n.str(com.auralis.music.ui.i18n.Strings.added_to_queue_x, track.title))
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.auralis.music.desktop.library.DesktopDownloads.instance.completedTracks.collect { track ->
            showSuccess(com.auralis.music.ui.i18n.desktopText("Downloaded %1\$s", track.title))
        }
    }
    val accountState by account.state.collectAsState()
    val feedbackStore = remember {
        com.auralis.music.util.PropertiesFileKeyValueStore(
            java.io.File(com.auralis.music.util.desktopAppDataDir(), "song-feedback.properties"))
    }
    val ratings = remember(library, accountState.profile?.uid) {
        com.auralis.music.ui.components.SongRatings(feedbackStore, accountState.profile?.uid) { track, liked ->
            // The account library watcher below syncs additions and removals with Android and desktop.
            // Use the app scope so dismissing a menu cannot cancel the write.
            scope.launch {
                library.setFavorite(track, liked)
                if (liked) {
                    successSnackbar.currentSnackbarData?.dismiss()
                    successSnackbar.showSnackbar(SuccessSnackbar(
                        com.auralis.music.ui.i18n.desktopText("Liked %1\$s", track.title),
                        Color(0xFFFF80A0)))
                }
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(ratings) {
        library.getFavoriteTracks().map { tracks -> tracks.mapTo(HashSet()) { it.id } }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)
            .collect { ratings.observeFavorites(it) }
    }
    val youtubeSignedIn by com.auralis.music.data.network.YouTubeSession.signedIn.collectAsState()
    val youtubeLabel by com.auralis.music.data.network.YouTubeSession.accountLabel.collectAsState()
    val youtubeLibrary = remember { com.auralis.music.windows.profile.DesktopYouTubeLibrary(scope) }
    var syncPlaylistId by remember { mutableStateOf<String?>(null) }
    var createdSyncPlaylistId by remember { mutableStateOf<String?>(null) }
    val playlistSync = remember(library, youtubeLibrary) {
        val syncStore = com.auralis.music.data.playlistsync.PlaylistSyncStore(
            com.auralis.music.util.PropertiesFileKeyValueStore(java.io.File(com.auralis.music.util.desktopAppDataDir(), "playlist-sync.properties"), synchronous = true))
        com.auralis.music.data.playlistsync.PlaylistSyncEngine(library, syncStore, mapOf(
            com.auralis.music.data.playlistsync.SyncService.YOUTUBE to youtubeLibrary.playlistSyncRemote(),
            com.auralis.music.data.playlistsync.SyncService.SPOTIFY to com.auralis.music.data.playlistsync.SpotifyPlaylistSync()))
    }
    androidx.compose.runtime.LaunchedEffect(playlistSync) {
        if (com.auralis.music.windows.dev.PerfFlags.off("deferstartup")) kotlinx.coroutines.delay(90_000L)
        playlistSync.start(scope)
    }
    val youtubeState by youtubeLibrary.state.collectAsState()
    val youtubeSessionRevision by com.auralis.music.data.network.YouTubeSession.revision.collectAsState()
    androidx.compose.runtime.LaunchedEffect(youtubeSessionRevision) { youtubeLibrary.refresh() }
    var openYouTubeSignIn by remember { mutableStateOf(false) }
    var showSignIn by remember { mutableStateOf(false) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var playlistCreationRequest by remember { mutableStateOf(com.auralis.music.ui.library.PlaylistCreationRequest()) }
    val importSyncChoice = remember { com.auralis.music.ui.library.ImportSyncChoice() }
    var showTogether by remember { mutableStateOf(false) }
    var showDiscord by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(openSettingsTrigger) { if (openSettingsTrigger > 0) showSettings = true }
    var showYouTubeAccounts by remember { mutableStateOf(false) }
    // Bumped by the title bar's refresh. Home, Library, Search and browse pages reload their data in
    // place; any other page is rebuilt (remountTick), re-running all its loads.
    var refreshTick by remember { mutableStateOf(0) }
    var remountTick by remember { mutableStateOf(0) }
    var homeRefreshing by remember { mutableStateOf(false) }
    /** Each main page's saved state (its scroll position, for one) while another page is shown. */
    val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val visualsGate = remember { TransientVisualsGate() }
    var youtubePageAccount by remember { mutableStateOf<String?>(null) }
    var youtubePageId by remember { mutableStateOf<String?>(null) }
    // Albums & singles that follow what the listener plays (see TasteReleases).
    // Background lookups queue behind one paced gate (a launch burst got the network blocked).
    val backgroundSearch = remember(musicSearch) { com.auralis.music.windows.home.PacedSearchRepository(musicSearch) }
    // Artists followed from a song's credits (and some imports) are saved without a photo, so the
    // Library showed a blank avatar for them: fill each one in once from its artist page.
    androidx.compose.runtime.LaunchedEffect(library, backgroundSearch) {
        val tried = mutableSetOf<String>()
        library.getSavedArtists().collect { saved ->
            saved.filter { it.thumbnail.isNullOrBlank() && it.id.startsWith("UC") && tried.add(it.id) }.forEach { artist ->
                val photo = runCatching {
                    backgroundSearch.getArtistPage(com.auralis.music.domain.model.Artist(artist.id, artist.name))?.artist?.thumbnail
                }.getOrNull()
                if (!photo.isNullOrBlank()) {
                    // Re-read so an artist removed meanwhile isn't added back.
                    library.getSavedArtists().first().firstOrNull { it.id == artist.id && it.thumbnail.isNullOrBlank() }
                        ?.let { library.saveArtist(it.copy(thumbnail = photo)) }
                }
            }
        }
    }
    val tasteReleases = remember { com.auralis.music.windows.home.TasteReleases(listeningStats, backgroundSearch) }
    androidx.compose.runtime.LaunchedEffect(tasteReleases) {
        if (com.auralis.music.windows.dev.PerfFlags.off("deferstartup")) kotlinx.coroutines.delay(90_000L)
        tasteReleases.collect()
    }
    val tasteShelf by tasteReleases.shelf.collectAsState()
    // Quick picks: most played in the last 30 days (all time when that's too few), by plays then time.
    val allListens by com.auralis.music.windows.library.musicListens(listeningStats)
    val blockedArtists by com.auralis.music.desktop.library.DesktopBlockedArtists.artists.collectAsState()
    val homeHistory by com.auralis.music.windows.home.rememberHomeListeningSummary(allListens, blockedArtists)
    val topArtistCandidates = homeHistory.artists
    androidx.compose.runtime.LaunchedEffect(topArtistCandidates.map { it.name }) {
        if (com.auralis.music.windows.dev.PerfFlags.off("deferstartup")) kotlinx.coroutines.delay(90_000L)
        topArtistCandidates.forEach { stat ->
            val name = stat.name
            artistLookup.cached(name)?.let { artistLookups[name] = it }
            launch {
                while (true) {
                    artistLookup.resolve(name) { artistLookups[name] = it }
                    val found = artistLookups[name]
                    if (!found?.id.isNullOrBlank() && !found?.thumbnail.isNullOrBlank()) break
                    kotlinx.coroutines.delay(60_000L)
                }
            }
        }
    }
    val familiarArtists = remember(topArtistCandidates, artistLookups.toMap(), blockedArtists) {
        topArtistCandidates.map { stat ->
            val found = artistLookups[stat.name]
            com.auralis.music.windows.home.FamiliarArtist(
                name = found?.name ?: stat.name,
                plays = stat.totalPlays,
                id = found?.id.orEmpty(),
                photo = found?.thumbnail,
                subscribers = found?.subscribers,
                recentPlays = stat.recentPlays,
                weekPlays = stat.weekPlays,
                totalPlays = stat.totalPlays,
                patternScore = stat.patternScore,
                lastPlayedAt = stat.lastPlayedAt,
                listenedMs = stat.listenedMs
            )
        }.filterNot { com.auralis.music.desktop.library.DesktopBlockedArtists.blocksArtist(it.id.ifBlank { null }, it.name, blockedArtists) }
    }
    val homeAccountPresentation = remember { com.auralis.music.windows.home.HomeAccountPresentation() }
    val homeViewModel = remember {
        com.auralis.music.ui.viewmodel.HomeViewModel(
            historyRepository = musicHistory,
            searchRepository = backgroundSearch,
            platform = musicHome,
            libraryRepository = musicLibrary
        )
    }
    // A second pill under the main one, for a short "why" (a song kept in Auralis only).
    val noteSnackbar = remember { androidx.compose.material3.SnackbarHostState() }
    androidx.compose.runtime.LaunchedEffect(playlistSync) {
        playlistSync.auralisOnlyAdded.collect { notice ->
            val service = notice.service.label
            val text = if (notice.songs.size == 1) "“${notice.songs.single()}” is saved in Auralis only — it isn't on $service"
                else "${notice.songs.size} songs are saved in Auralis only — they aren't on $service"
            launch { noteSnackbar.currentSnackbarData?.dismiss(); noteSnackbar.showSnackbar(text) }
        }
    }
    val showUnavailable: (String) -> Unit = remember(scope, snackbar) {
        { message -> scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(message) } }
    }
    fun openYouTubePlaylist(playlist: com.auralis.music.domain.model.PlaylistResult) {
        showPlayer = false
        youtubePageAccount = youtubeState.activeId
        youtubePageId = playlist.id
        val expectedAccount = youtubeState.activeId
        var page = com.auralis.music.desktop.browse.BrowsePage.Album(playlist)
        browse.stack += page
        fun update(tracks: List<com.auralis.music.domain.model.Track>) {
            if (youtubeLibrary.state.value.activeId != expectedAccount) return
            val index = browse.stack.indexOfFirst { it === page }
            if (index >= 0) {
                page = page.copy(tracks = tracks, isLoading = false)
                browse.stack[index] = page
            }
        }
        scope.launch {
            try {
                val tracks = youtubeLibrary.tracks(playlist) { partial -> scope.launch { update(partial) } }
                update(tracks)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { update(page.tracks); showUnavailable("Couldn't finish loading this YouTube playlist. Try opening it again.") }
        }
    }
    androidx.compose.runtime.LaunchedEffect(youtubeState.activeId) {
        if (youtubePageAccount != null && youtubePageAccount != youtubeState.activeId &&
            (browse.top as? com.auralis.music.desktop.browse.BrowsePage.Album)?.album?.id == youtubePageId) browse.clear()
    }
    androidx.compose.runtime.LaunchedEffect(together) {
        together.state.map { it.message }.distinctUntilChanged().collect { message -> message?.let { showUnavailable(it) } }
    }
    val platformActions = remember { com.auralis.music.ui.components.DesktopPlatformActions(showUnavailable, showSuccess) }
    var youtubeFallback by remember(playback) {
        mutableStateOf<com.auralis.music.desktop.playback.DesktopPlaybackController.YouTubeFallback?>(null)
    }
    androidx.compose.runtime.LaunchedEffect(playback) {
        playback?.errors?.collect { error ->
            val fallback = error.youtubeFallback
            if (fallback == null) {
                showUnavailable(error.message)
            } else {
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        message = error.message,
                        actionLabel = "Play here",
                        duration = androidx.compose.material3.SnackbarDuration.Long
                    )
                    if (result == androidx.compose.material3.SnackbarResult.ActionPerformed &&
                        playback.queue.value.current?.id == fallback.trackId) {
                        youtubeFallback = fallback
                    }
                }
            }
        }
    }
    val libraryViewModel = remember {
        com.auralis.music.ui.viewmodel.LibraryViewModel(
            libraryRepository = musicLibrary,
            historyRepository = musicHistory,
            statsRepository = com.auralis.music.desktop.library.DesktopStatsRepository(listeningStats),
            platform = com.auralis.music.desktop.library.DesktopLibraryPlatform(libraryFlags, showUnavailable, showSuccess)
        )
    }
    val navigation = remember { DesktopNavigation() }
    val reducedMotion = com.auralis.music.ui.theme.LocalReducedMotion.current
    val sharedLibraryState = libraryViewModel.uiState.collectAsState()
    val backgroundLibrary by sharedLibraryState
    androidx.compose.runtime.LaunchedEffect(
        allListens, familiarArtists, blockedArtists, backgroundLibrary.favorites, backgroundLibrary.playlists,
        backgroundLibrary.downloadedTracks, backgroundLibrary.savedArtists
    ) {
        val snapshot = backgroundLibrary
        val listens = allListens
        val blocked = blockedArtists
        val tracks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            (snapshot.favorites.asSequence() + snapshot.downloadedTracks.asSequence() +
                listens.asSequence().map { it.track } + snapshot.playlists.asSequence().flatMap { it.tracks })
                .distinctBy { it.id }
                .filterNot { com.auralis.music.desktop.library.DesktopBlockedArtists.blocksTrack(it, blocked) }
                .toList()
        }
        val artists = snapshot.savedArtists.map {
            com.auralis.music.domain.model.Artist(it.id, it.name, it.thumbnail, it.subscribers)
        } + familiarArtists.map {
            com.auralis.music.domain.model.Artist(it.id, it.name, it.photo, it.subscribers)
        }
        searchState.updateLibrary(tracks, artists.filterNot {
            com.auralis.music.desktop.library.DesktopBlockedArtists.blocksArtist(it.id.ifBlank { null }, it.name, blocked)
        })
    }
    val browsePages = browse.stack.toList()
    androidx.compose.runtime.LaunchedEffect(destination, browsePages, searchState.submittedQuery,
        backgroundLibrary.selectedPlaylist?.id, backgroundLibrary.selectedSmartCollection) {
        // A shortcut can change the destination before collectAsState sees the selection.
        val selection = libraryViewModel.uiState.value.takeIf { destination == DesktopDestination.LIBRARY }
        navigation.record(DesktopRoute(destination, browsePages,
            searchState.submittedQuery.takeIf { destination == DesktopDestination.SEARCH },
            selection?.selectedPlaylist?.id, selection?.selectedSmartCollection))
    }
    fun restoreRoute(route: DesktopRoute?) {
        if (route == null) return
        showPlayer = false
        destination = route.destination
        if (route.destination == DesktopDestination.LIBRARY) {
            val current = libraryViewModel.uiState.value
            if (route.playlistId != current.selectedPlaylist?.id || route.collection != current.selectedSmartCollection) {
                when {
                    route.collection != null -> libraryViewModel.openSmartCollection(route.collection)
                    route.playlistId != null -> libraryViewModel.selectPlaylist(route.playlistId)
                    else -> libraryViewModel.closeSmartCollection()
                }
            }
        }
        if (route.destination == DesktopDestination.SEARCH && route.searchQuery != null &&
            (!searchState.hasSubmitted || searchState.query != route.searchQuery)) {
            searchState.search(route.searchQuery, recordHistory = false)
        }
        browse.stack.clear()
        val last = route.pages.lastOrNull()
        when {
            last is com.auralis.music.desktop.browse.BrowsePage.Album && last.isLoading -> {
                browse.stack.addAll(route.pages.dropLast(1))
                browse.openAlbum(last.album)
            }
            last is com.auralis.music.desktop.browse.BrowsePage.Artist && last.isLoading -> {
                browse.stack.addAll(route.pages.dropLast(1))
                browse.openArtist(last.page.artist, last.navigationKey)
            }
            else -> browse.stack.addAll(route.pages)
        }
    }
    fun previousPage() {
        val previous = navigation.back()
        if (previous != null) restoreRoute(previous)
        else {
            browse.clear()
            destination = DesktopDestination.HOME
        }
    }
    // Register before page handlers: nested pages and dialogs get the first chance to go back.
    com.auralis.music.ui.components.PlatformBackHandler(
        enabled = navigation.canGoBack || destination != DesktopDestination.HOME,
        onBack = ::previousPage
    )
    // Signing in with the phone's Auralis account brings its playlists, likes and stats here;
    // the title bar's refresh pulls again.
    androidx.compose.runtime.LaunchedEffect(accountState.profile?.uid, refreshTick) {
        if (accountState.profile?.uid.isNullOrBlank()) return@LaunchedEffect
        if (com.auralis.music.windows.dev.PerfFlags.off("deferstartup") && refreshTick == 0) kotlinx.coroutines.delay(90_000L)
        account.syncCloudLibrary(library, listeningStats, history)
        libraryViewModel.refresh()
        // On the account's own scope: this effect restarts often, and a cancelled run synced nothing.
        if (account.listensOnCloud()) account.syncListensCloudInBackground(listeningStats, history)
        else runCatching { account.pushListens(listeningStats) }
            .onFailure { com.auralis.music.util.Log.w("AccountSync", "Listening upload failed: ${it.message}") }
    }

    // Signing out removes what the account brought here (its playlists and liked songs); what
    // was imported on this PC stays. The previous account is remembered to know whose to remove.
    var syncedUid by remember { mutableStateOf(accountState.profile?.uid) }
    // Whether this account's listening history uses the account sync service (offers the all-devices clear).
    var listensCloudActive by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(accountState.profile?.uid) {
        val uid = accountState.profile?.uid?.takeIf { it.isNotBlank() }
        val previous = syncedUid
        syncedUid = uid
        if (uid == null && previous != null) {
            history.setHistoryAccount(null)
            val removed = runCatching { account.removeAccountItems(previous, library) }.getOrDefault(0)
            libraryViewModel.refresh()
            if (removed > 0) showUnavailable("Signed out: removed $removed playlists that came from your account")
        }
    }
    // While signed in, keep the account current: library edits a few seconds after they happen,
    // recent history after five seconds, measured time at checkpoints. Remote library edits arrive
    // by notification once the account is on the Cloudflare library; on Firestore they are checked
    // every 15 minutes, because every check there is a billed read for every running desktop.
    androidx.compose.runtime.LaunchedEffect(accountState.profile?.uid) {
        if (accountState.profile?.uid.isNullOrBlank()) return@LaunchedEffect
        if (com.auralis.music.windows.dev.PerfFlags.off("deferstartup")) kotlinx.coroutines.delay(90_000L)
        account.onLibraryChanged = { update ->
            if (account.syncCloudLibrary(library, listeningStats, history, update)) libraryViewModel.refresh()
        }
        launch {
            kotlinx.coroutines.flow.combine(library.getPlaylists(), library.getFavoriteTracks(),
                library.getSavedAlbums(), library.getSavedArtists()) { a, b, c, d ->
                    com.auralis.music.data.sync.SyncBaseline.snapshot(a, b, c, d)
                }.flowOn(kotlinx.coroutines.Dispatchers.Default)
                .distinctUntilChanged().conflate()
                .collect { snapshot ->
                    // Applying remote edits emits this flow too; finish the merge and baseline
                    // before handling its next value instead of cancelling our own sync.
                    kotlinx.coroutines.delay(5_000)
                    runCatching { account.syncCloudLibrary(library, listeningStats, history, observed = snapshot) }
                        .onFailure { com.auralis.music.util.Log.w("AccountSync", "Library upload failed: ${it.message}") }
                }
        }
        // Start receiving even if discovery temporarily fails; the account owns the subscription.
        account.watchListens(listeningStats, history)
        val listensOnCloud = account.listensOnCloud()
        listensCloudActive = listensOnCloud
        launch {
            if (listensOnCloud) {
                historyUploads(
                    history.getHistory().map { entries -> entries.map { it.track.id to it.playedAt } },
                    listeningStats.listens.map { plays ->
                        plays.sumOf { if (it.id.startsWith("cloud_")) 0L else it.timeMs }
                    }
                ).flowOn(kotlinx.coroutines.Dispatchers.Default).conflate().collect {
                    account.syncListensCloudInBackground(listeningStats, history, localOnly = true).join()
                }
            } else {
                @OptIn(kotlinx.coroutines.FlowPreview::class)
                kotlinx.coroutines.flow.combine(listeningStats.listens, history.getHistory()) { listens, recents -> listens to recents }
                    .sample(20_000L).collect {
                        runCatching { account.pushListens(listeningStats) }
                            .onFailure { com.auralis.music.util.Log.w("AccountSync", "Listening upload failed: ${it.message}") }
                    }
            }
        }
        val libraryChecks = com.auralis.music.windows.profile.LibraryCheckSchedule()
        while (true) {
            kotlinx.coroutines.delay(60_000)
            if (libraryChecks.due(System.currentTimeMillis(), account.libraryNotifies)) {
                libraryChecks.done(System.currentTimeMillis(), account.syncCloudLibrary(library, listeningStats, history))
            }
            // The interim 15-minute listening check is kept apart in patches/interim-polling-reduction.patch.
            if (!listensOnCloud) runCatching { account.pullNewListens(listeningStats, history) }
                .onFailure { com.auralis.music.util.Log.w("AccountSync", "Listening check failed: ${it.message}") }
        }
    }
    // The song options sheet, for song rows that hand their menu to the window (search, playlists).
    var menuTrack by remember { mutableStateOf<com.auralis.music.domain.model.Track?>(null) }
    val queue = playback?.queue?.collectAsState()?.value
    val playbackSession = playback?.session?.collectAsState()?.value
    val stageChoice = remember(playback, playbackSession, queue?.current?.id) {
        com.auralis.music.windows.player.StagePlaybackChoice()
    }
    val fullPlayerVisible = showPlayer && destination != DesktopDestination.WRAPPED && playback != null && lyrics != null
    val appearance by stores.appearance.settingsFlow.collectAsState(stores.appearance.getInitialSettings())
    val playerPull = remember { PlayerPull() }
    val libraryViewport = remember { com.auralis.music.windows.player.LibraryViewport() }
    val playerProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    var lyricsOrigin by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Null keeps both surfaces mounted through reversals and the final rendered frame.
    var settledPlayerOpen by remember { mutableStateOf<Boolean?>(false) }
    val movingPlayer = fullPlayerVisible != settledPlayerOpen
    val drawPlayer = fullPlayerVisible || movingPlayer
    val playerCoversHome = fullPlayerVisible && !movingPlayer
    val pullingPlayer = playerPull.displaced
    // Keep the background ready before the first moving frame of a close.
    val libraryExposed by remember {
        androidx.compose.runtime.derivedStateOf { playerProgress.value < .999f || playerPull.displaced }
    }
    androidx.compose.runtime.LaunchedEffect(fullPlayerVisible, reducedMotion) {
        val end = if (fullPlayerVisible) 1f else 0f
        val spanName = if (fullPlayerVisible) "player_open" else "player_close"
        val needSpan = !reducedMotion && playerProgress.value != end
        if (needSpan) com.auralis.music.windows.dev.PerformanceProfiler.beginSpan(spanName)
        try {
            if (fullPlayerVisible) {
                onPlayerFullscreen(true)
                if (!reducedMotion) androidx.compose.runtime.withFrameNanos { }
                // animateTo takes its first timestamp on the next display frame.
            }
            if (fullPlayerVisible && playerPull.displaced) playerPull.restore(scope, reducedMotion)
            if (reducedMotion || playerProgress.value == end) {
                playerProgress.snapTo(end)
            } else {
                settledPlayerOpen = null
                val spec = when {
                    !fullPlayerVisible -> PlayerCloseSpec
                    playerProgress.value > 0f -> PlayerReopenSpec
                    else -> PlayerOpenSpec
                }
                runDesktopTransition(appearance.highRefreshRate, limitFrameGaps = true, maxFrameNanos = PlayerFrameLimitNanos) {
                    playerProgress.animateTo(end, spec)
                }
                // Give the collapsed frame a draw pass before the native window changes size.
                if (!fullPlayerVisible) androidx.compose.runtime.withFrameNanos { }
            }
            if (!fullPlayerVisible) {
                playerPull.move(0f)
                lyricsOrigin = null
                onPlayerFullscreen(false)
                if (!reducedMotion && movingPlayer) androidx.compose.runtime.withFrameNanos { }
            }
            settledPlayerOpen = fullPlayerVisible
        } finally {
            if (needSpan) com.auralis.music.windows.dev.PerformanceProfiler.endSpan(spanName)
        }
    }
    var retainedStageChoice by remember { mutableStateOf<com.auralis.music.windows.player.StagePlaybackChoice?>(null) }
    // Measure the first song's player once while Home is idle. The unplaced
    // layout has no input, and playerVisible keeps the video decoder asleep.
    var preparedFirstPlayer by remember { mutableStateOf(false) }
    val hasPlayerTrack = queue?.current != null && lyrics != null
    androidx.compose.runtime.LaunchedEffect(hasPlayerTrack, fullPlayerVisible, stageChoice, reducedMotion) {
        if (fullPlayerVisible) preparedFirstPlayer = true
        if (!hasPlayerTrack || preparedFirstPlayer || reducedMotion) return@LaunchedEffect
        kotlinx.coroutines.delay(650)
        androidx.compose.runtime.snapshotFlow { !visualsGate.paused.value }.first { it }
        preparedFirstPlayer = true
        retainedStageChoice = stageChoice
    }
    androidx.compose.runtime.LaunchedEffect(fullPlayerVisible, stageChoice, retainedStageChoice) {
        if (fullPlayerVisible) {
            retainedStageChoice = stageChoice
        } else if (retainedStageChoice === stageChoice) {
            // Keep quick toggles seamless, then dispose the hidden VLC session and full-size frames.
            kotlinx.coroutines.delay(12_000L)
            retainedStageChoice = null
        } else {
            retainedStageChoice = null
        }
    }
    val playerState = playback?.state?.collectAsState()?.value
    androidx.compose.runtime.LaunchedEffect(queue?.current?.id, playerState, youtubeFallback) {
        val fallback = youtubeFallback ?: return@LaunchedEffect
        if (queue?.current?.id != fallback.trackId || playerState == com.auralis.music.desktop.playback.VlcAudioPlayer.State.PLAYING) {
            youtubeFallback = null
        }
    }
    val canShowPlayer = playback != null && lyrics != null && queue?.current != null

    val currentToggleLockScreenPreview = androidx.compose.runtime.rememberUpdatedState(onToggleLockScreenPreview)
    val actions = remember(playback) {
        object : ShortcutActions {
            override fun togglePlayPause() { playback?.togglePlayPause() }
            override fun next() { playback?.next() }
            override fun previous() { playback?.previous() }
            override fun seekBy(deltaMs: Long) { playback?.seekBy(deltaMs) }
            override fun volumeBy(delta: Float) { playback?.volumeBy(delta) }
            override fun toggleMute() { playback?.toggleMute() }
            override fun focusSearch() {
                showPlayer = false
                searchFocusRequests++
            }
            override fun togglePlayer() { showPlayer = !showPlayer && playback?.queue?.value?.current != null }
            override fun showLyrics() = openPanel(com.auralis.music.windows.player.PlayerPanel.LYRICS)
            override fun showQueue() = openPanel(com.auralis.music.windows.player.PlayerPanel.QUEUE)
            override fun openSettings() { showSettings = true }
            override fun closeWindow() { onCloseWindow() }
            override fun minimizeWindow() { onMinimizeWindow() }
            private fun openPanel(panel: com.auralis.music.windows.player.PlayerPanel) {
                if (playback?.queue?.value?.current == null) return
                playerPanel = panel
                showPlayer = true
            }
            override fun closePlayer(): Boolean {
                return handleEscapeBack(showPlayer) { showPlayer = false }
            }
            override fun openImmersive() = onOpenImmersive()
            override fun toggleLockScreenPreview() = currentToggleLockScreenPreview.value()
        }
    }
    if (selfTest != null) {
        androidx.compose.runtime.LaunchedEffect(selfTest) {
            val passed = selfTest.run(searchState, playback, lyrics, openPlayer = { showPlayer = true })
            onSelfTestDone(passed)
        }
    }
    // The player covers the search field, so it must not keep the keyboard.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    androidx.compose.runtime.LaunchedEffect(showPlayer) { if (showPlayer) focusManager.clearFocus() }
    val currentTyping = androidx.compose.runtime.rememberUpdatedState(typing)
    val currentShowPlayer = androidx.compose.runtime.rememberUpdatedState(showPlayer)
    val currentIsTextInputActive = androidx.compose.runtime.rememberUpdatedState(isTextInputActive)
    androidx.compose.runtime.DisposableEffect(actions) {
        onShortcutHandler { event ->
            val typingNow = isShortcutTypingActive(
                searchTyping = currentTyping.value,
                playerOpen = currentShowPlayer.value,
                trackedInputActive = activeTextInputs.isNotEmpty(),
                windowTextInputActive = currentIsTextInputActive.value(),
            )
            handleShortcut(event, typingNow, actions)
        }
        onDispose { onShortcutHandler(null) }
    }

    com.auralis.music.windows.player.PrepareQueuedAnimatedMedia(playback, lyrics,
        warmDynamic = appearance.playerBackgroundStyle.equals("Dynamic", ignoreCase = true))
    // One-time move to Spicy Lyrics' player (asked for on 2026-10-11): the Dynamic background and
    // left-aligned lyrics. Later choices in Appearance are kept.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (libraryFlags.getString("spicy_player_defaults", "0") != "1") {
            val current = stores.appearance.settingsFlow.first()
            stores.appearance.updateSettings(current.copy(playerBackgroundStyle = "Dynamic", lyricsTextPosition = "Left"))
            libraryFlags.putStrings(mapOf("spicy_player_defaults" to "1"))
        }

    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        destination = when (stores.appearance.settingsFlow.first().defaultOpenTab) {
            "Search" -> DesktopDestination.SEARCH
            "Library" -> DesktopDestination.LIBRARY
            else -> DesktopDestination.HOME
        }
    }
    val settingsPlatform = remember(playback) {
        com.auralis.music.windows.settings.DesktopSettingsPlatform(playback, history, searchRepository, discord = discordControl)
    }
    val playlistCover = when (val page = browse.top) {
        is com.auralis.music.desktop.browse.BrowsePage.Album -> page.album.thumbnail
            ?: page.tracks.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
        null -> if (destination == DesktopDestination.LIBRARY) backgroundLibrary.selectedPlaylist?.let { playlist ->
            playlist.coverUrl?.takeIf { it.isNotBlank() }
                ?: playlist.tracks.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
        } else null
        else -> null
    }
    // Artwork backgrounds are always active, independent of the selected theme mode.
    val lastSession = remember { com.auralis.music.windows.player.DesktopPlaybackSessionStore.currentSession() }
    val currentTrackArtwork = queue?.current?.thumbnail?.takeIf { it.isNotBlank() }
        ?: queue?.current?.id?.takeIf { it.length in 8..15 && !it.startsWith("local:") }?.let { "https://i.ytimg.com/vi/$it/hq720.jpg" }
    val backgroundArtwork = currentTrackArtwork
        ?: playlistCover
        ?: lastSession?.artworkUrl
    val artworkPalette = com.auralis.music.windows.settings.rememberArtworkPalette(backgroundArtwork ?: currentTrackArtwork)
    // Prepare the dynamic player's texture while browsing, before the player is opened.
    com.auralis.music.windows.player.rememberAuraCover(backgroundArtwork)
    val initialSidebars = remember { SidebarLayoutPreferences.load() }
    var leftSidebarWidth by remember { mutableStateOf(initialSidebars.left) }
    var rightSidebarWidth by remember { mutableStateOf(initialSidebars.right) }
    var leftCollapsed by remember { mutableStateOf(initialSidebars.leftCollapsed) }
    val probeLeftSettledRef = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    val probeLeftTargetRef = remember { java.util.concurrent.atomic.AtomicBoolean(initialSidebars.leftCollapsed) }
    val latestWindowReady = androidx.compose.runtime.rememberUpdatedState(windowReadyForProbe)
    val latestSettledOpen = androidx.compose.runtime.rememberUpdatedState(settledPlayerOpen)
    if (perfProbe != null) {
        androidx.compose.runtime.LaunchedEffect(perfProbe) {
            perfProbe.run(object : com.auralis.music.windows.dev.PerfProbe.Driver {
                override fun isWindowVisibleAndReady(): Boolean = latestWindowReady.value
                override fun setPlayerOpen(open: Boolean) { showPlayer = open }
                override fun isPlayerSettled(open: Boolean): Boolean =
                    latestSettledOpen.value == open && showPlayer == open
                override fun isLeftSidebarCollapsed(): Boolean = leftCollapsed
                override fun setLeftSidebarCollapsed(collapsed: Boolean) {
                    probeLeftTargetRef.set(collapsed)
                    probeLeftSettledRef.set(false)
                    leftCollapsed = collapsed
                }
                override fun isLeftSidebarSettled(): Boolean = probeLeftSettledRef.get()
                override fun isPlaying(): Boolean =
                    playback?.state?.value == com.auralis.music.desktop.playback.VlcAudioPlayer.State.PLAYING
                override fun startPlaybackIfPossible() {
                    val pb = playback ?: return
                    if (pb.state.value != com.auralis.music.desktop.playback.VlcAudioPlayer.State.PLAYING &&
                        pb.queue.value.current != null
                    ) {
                        pb.togglePlayPause()
                    }
                }
            })
            onPerfProbeDone()
        }
    }
    val navigationScroll = androidx.compose.foundation.rememberScrollState()
    // The right panel shows Now playing, or lyrics / the queue from the player bar's buttons.
    var sidePanel by remember { mutableStateOf(com.auralis.music.windows.player.SidePanel.NOW_PLAYING) }
    /** The Up Next card's size while it shows (zero when there is none); the left panel wraps it. */
    var upNextSize by remember { mutableStateOf(androidx.compose.ui.unit.DpSize.Zero) }
    androidx.compose.runtime.LaunchedEffect(leftSidebarWidth, rightSidebarWidth, leftCollapsed) {
        kotlinx.coroutines.delay(400)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            SidebarLayoutPreferences.save(SidebarLayout(leftSidebarWidth, rightSidebarWidth, leftCollapsed))
        }
    }
    val nativeDensity = androidx.compose.ui.platform.LocalDensity.current
    val desktopPreferenceRevision by com.auralis.music.windows.settings.DesktopPreferences.store.changes.collectAsState()
    val densityScale = (when (appearance.displayDensity) { "Compact (85%)" -> 0.85f; "Large (115%)" -> 1.15f; else -> 1f }) *
        com.auralis.music.windows.settings.DesktopPreferences.store.number("zoom",1.0).toFloat().coerceIn(.75f,1.5f)
    com.auralis.music.ui.theme.AuralisDesktopTheme(appearanceSettings = appearance, artworkPalette = artworkPalette, platformActions = platformActions) {
        youtubeFallback?.let { fallback ->
            com.auralis.music.windows.player.YouTubeFallbackDialog(
                fallback = fallback,
                onClose = { youtubeFallback = null },
                onOpenInBrowser = {
                    if (platformActions.openUrl(fallback.watchUrl)) youtubeFallback = null
                    else showUnavailable("Couldn't open YouTube in your browser.")
                },
            )
        }
    com.auralis.music.windows.settings.DesktopThemeOverrides {
    val homeViewRefreshing by remember(homeViewModel) { homeViewModel.uiState.map { it.isRefreshing }.distinctUntilChanged() }.collectAsState(false)
    val shortcutPinIds by remember(homeViewModel) { homeViewModel.uiState.map { it.pinnedSpeedDialIds }.distinctUntilChanged() }.collectAsState(emptySet())
    val popupGlass = rememberPopupGlassSource()
    // The device-wide shuffle switch every Shuffle button reads (the remote session's when this
    // computer controls another device). Read only in derivedStateOf: no root recomposition.
    val shuffleEnabledState = (playback?.shuffleEnabled ?: kotlinx.coroutines.flow.MutableStateFlow(false)).collectAsState()
    val connectRemoteState = (playback?.connectRemote ?: kotlinx.coroutines.flow.MutableStateFlow(null)).collectAsState()
    val shuffleControl = remember(playback, shuffleEnabledState, connectRemoteState) {
        com.auralis.music.ui.player.ShuffleControl(
            state = androidx.compose.runtime.derivedStateOf { connectRemoteState.value?.shuffle ?: shuffleEnabledState.value },
            toggle = { playback?.toggleShuffle() },
            turnOn = { playback?.setShuffle(true) }
        )
    }
    var lyricsProviderAnchor by remember { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
    val menuInvocation = remember { com.auralis.music.windows.library.MenuInvocationAnchor() }
    val cardExpansion = remember { CardExpansion() }
    val desktopDensity = androidx.compose.ui.unit.Density(nativeDensity.density * densityScale, nativeDensity.fontScale)
    Box(Modifier.fillMaxSize()) {
    com.auralis.music.windows.home.ProvideHomePlaceholderPainter {
    com.auralis.music.windows.player.ArtworkAppBackground(backgroundArtwork, artworkPalette,
        modifier = Modifier.recordPopupGlass(popupGlass).then(com.auralis.music.windows.library.menuInvocationRecorder(menuInvocation))) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalPopupGlassSource provides popupGlass,
        LocalOverlayVisualsGate provides visualsGate,
        com.auralis.music.ui.player.LocalShuffleControl provides shuffleControl,
        com.auralis.music.ui.components.LocalTypingFocusTracker provides typingFocusTracker,
        com.auralis.music.ui.lyrics.LocalLyricsProviderPicker provides
            if (lyrics != null) ({ lyricsProviderAnchor = com.auralis.music.windows.library.pointerInWindow() }) else null,
        com.auralis.music.ui.components.LocalDesktopListScroll provides { list ->
            com.auralis.music.windows.player.desktopListScroll(list)
        },
        com.auralis.music.ui.library.LocalPlaylistCreation provides { request -> playlistCreationRequest = request; showCreatePlaylist = true },
        com.auralis.music.ui.library.LocalImportSyncChoice provides importSyncChoice,
        com.auralis.music.windows.player.LocalPlayerPlaylists provides musicLibrary,
        com.auralis.music.windows.library.LocalDesktopLibraryData provides remember(musicLibrary, sharedLibraryState) {
            com.auralis.music.windows.library.DesktopLibraryData(musicLibrary, sharedLibraryState)
        },
        com.auralis.music.ui.library.LocalPlaylistSync provides { playlist -> syncPlaylistId = playlist.id },
        com.auralis.music.ui.components.LocalGlassDialogHost provides { dismiss, content -> GlassDialog(dismiss, content) },
        com.auralis.music.windows.library.LocalMenuInvocationAnchor provides menuInvocation,
        LocalCardExpansion provides cardExpansion,
        com.auralis.music.ui.library.LocalDesktopPlaylistCoverModifier provides { id -> cardExpansion.heroModifier(id) },
        com.auralis.music.ui.components.LocalActionSuccess provides showSuccess,
        com.auralis.music.ui.components.LocalSongRatings provides ratings,
        androidx.compose.ui.platform.LocalDensity provides desktopDensity,
        com.auralis.music.data.datastore.LocalSettingsStores provides stores,
        com.auralis.music.ui.settings.LocalSettingsPlatform provides settingsPlatform,
        com.auralis.music.ui.theme.LocalAppearanceSettingsStore provides stores.appearance,
        // Spotify sign-in reads the session from the user's own browser (no embedded browser here).
        com.auralis.music.ui.library.LocalPlaylistShortcutActions provides remember(shortcutPinIds) {
            com.auralis.music.ui.library.PlaylistShortcutActions(
                isPinned = { homeViewModel.isAlbumPinned(com.auralis.music.windows.library.playlistShortcutTarget(it).id) },
                toggle = { homeViewModel.togglePinAlbum(com.auralis.music.windows.library.playlistShortcutTarget(it)) })
        },
        com.auralis.music.ui.screens.LocalWebSignIn provides remember {
            com.auralis.music.ui.screens.WebSignIn(spotifySignIn = { signedIn, dismiss ->
                com.auralis.music.windows.profile.DesktopSpotifySignIn(signedIn, dismiss)
            })
        },
        com.auralis.music.ui.components.LocalTrackLinks provides com.auralis.music.ui.components.TrackLinks(
            openArtist = { name -> showPlayer = false; browse.openArtist(com.auralis.music.domain.model.Artist(id = "", name = name)) },
            openAlbum = { track -> showPlayer = false; browse.openTrackAlbum(track) { showUnavailable("Couldn't find that album") } }
        ),
        // Song, album and playlist options: the phone's sheets, as a glass menu at the right-click or ⋮.
        com.auralis.music.ui.components.LocalOptionsSheetHost provides { dismiss, content ->
            var closing by remember { mutableStateOf(false) }
            com.auralis.music.windows.library.OptionsMenuPopup(
                onDismiss = { closing = true }, visible = !closing,
                onExitComplete = dismiss, content = content
            )
        }
    ) {
        val syncPlaylists by remember(library) { library.getPlaylists() }.collectAsState(emptyList())
        androidx.compose.runtime.SideEffect {
            importSyncChoice.changed = { libraryViewModel.syncOnImport = it }
            libraryViewModel.onPlaylistImported = { id ->
                try { playlistSync.enable(id) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: com.auralis.music.data.playlistsync.PlaylistNotInAccountException) { showUnavailable("Imported. ${e.message}") }
                catch (e: Exception) { showUnavailable("Imported. Sync could not start: ${e.message}") }
            }
        }
        AnimatedNullableSlot(syncPlaylists.firstOrNull { it.id == syncPlaylistId }) { playlist, targetVisible, onExitComplete ->
            CompositionLocalProvider(
                com.auralis.music.ui.components.LocalGlassDialogHost provides { dismiss, content ->
                    GlassDialog(dismiss, visible = targetVisible, onExitComplete = onExitComplete, content = content)
                }
            ) {
                com.auralis.music.ui.library.PlaylistSyncDialog(playlist, playlistSync) { syncPlaylistId = null }
            }
        }
        AnimatedNullableSlot(lyricsProviderAnchor.takeIf { lyrics != null }) { anchor, targetVisible, onExitComplete ->
            lyrics?.let {
                com.auralis.music.windows.player.LyricsProviderPicker(
                    controller = it,
                    anchor = anchor,
                    visible = targetVisible,
                    onExitComplete = onExitComplete
                ) { lyricsProviderAnchor = null }
            } ?: androidx.compose.runtime.LaunchedEffect(Unit) { onExitComplete() }
        }
        AnimatedModalSlot(visible = showImport) { targetVisible, onExitComplete ->
            GlassDialog({ showImport = false }, visible = targetVisible, onExitComplete = onExitComplete) {
                val libraryState by libraryViewModel.uiState.collectAsState()
                com.auralis.music.ui.screens.ImportPlaylistsScreen(
                    onDismiss = { showImport = false },
                    onNavigateToYouTubeAccount = { openYouTubeSignIn = true; showSignIn = true },
                    onImportYouTubeLibraryPlaylists = libraryViewModel::importYouTubeLibraryPlaylists,
                    isImportingYouTube = libraryState.isImporting,
                    youtubeImportMessage = libraryState.importMessage,
                    onClearYouTubeImportMessage = libraryViewModel::clearYouTubeImportMessage,
                    onImportYouTubePlaylist = libraryViewModel::importYouTubePlaylist,
                    onImportSpotifyPlaylist = { libraryViewModel.importSpotifyPlaylist(it) },
                    onImportSpotifyLibraryPlaylists = libraryViewModel::importSpotifyLibraryPlaylists,
                    isImportingSpotify = libraryState.isImportingSpotify,
                    spotifyImportMessage = libraryState.spotifyImportMessage,
                    onClearSpotifyImportMessage = libraryViewModel::clearSpotifyImportMessage,
                    compact = true)
            }
        }
        AnimatedModalSlot(visible = showDiscord) { targetVisible, onExitComplete ->
            com.auralis.music.windows.discord.DiscordSettingsPopup(
                controller = discordControl as? com.auralis.music.windows.discord.WindowsDiscordPresence,
                visible = targetVisible,
                onExitComplete = onExitComplete
            ) { showDiscord = false }
        }
        AnimatedModalSlot(visible = showSettings) { targetVisible, onExitComplete ->
            com.auralis.music.windows.settings.DesktopSettingsDialog(
                stores = stores,
                history = musicHistory,
                search = musicSearch,
                hasActiveTrack = queue?.current != null,
                discordControl = discordControl,
                visible = targetVisible,
                onExitComplete = onExitComplete,
                onDismiss = { showSettings = false }
            )
        }
        AnimatedModalSlot(visible = showTogether) { targetVisible, onExitComplete ->
            com.auralis.music.windows.together.ListenTogetherDialog(
                controller = together,
                defaultName = (if (youtubeSignedIn) youtubeState.identity?.name?.takeIf { it.isNotBlank() } else null)
                    ?: accountState.profile?.displayName?.takeIf { it.isNotBlank() },
                visible = targetVisible,
                onExitComplete = onExitComplete
            ) { showTogether = false }
        }
        AnimatedModalSlot(visible = showCreatePlaylist) { targetVisible, onExitComplete ->
            CompositionLocalProvider(
                com.auralis.music.ui.components.LocalGlassDialogHost provides { dismiss, content ->
                    GlassDialog(dismiss, visible = targetVisible, onExitComplete = onExitComplete, content = content)
                }
            ) {
                com.auralis.music.ui.library.PlaylistCreationDialog(library, playlistSync, playlistCreationRequest,
                    onDismiss = { showCreatePlaylist = false; playlistCreationRequest = com.auralis.music.ui.library.PlaylistCreationRequest() },
                    onCreated = { created ->
                        if (playlistCreationRequest.tracks.isEmpty() && playlistCreationRequest.onCreated == null) {
                            browse.clear(); showPlayer = false
                            libraryViewModel.selectPlaylist(created.id, created)
                            destination = DesktopDestination.LIBRARY
                        }
                        showCreatePlaylist = false; playlistCreationRequest = com.auralis.music.ui.library.PlaylistCreationRequest()
                        showUnavailable("Playlist created")
                    })
            }
        }
        AnimatedModalSlot(visible = showSignIn) { targetVisible, onExitComplete ->
            com.auralis.music.windows.profile.DesktopSignInDialog(
                startWithYouTube = openYouTubeSignIn,
                account = account,
                visible = targetVisible,
                onExitComplete = onExitComplete,
                onConnected = { youtubeLibrary.refresh(force = true) },
                onDisconnected = { youtubeLibrary.signOut() }
            ) { showSignIn = false; openYouTubeSignIn = false }
        }
        com.auralis.music.windows.update.DesktopUpdatePrompt()
        val modalOverlayActive = showImport || showDiscord || showSettings || showTogether ||
            showCreatePlaylist || showSignIn || lyricsProviderAnchor != null || syncPlaylistId != null ||
            menuTrack != null || showYouTubeAccounts || youtubeFallback != null
        // Blur the actual page beneath sign-in, rather than letting crisp rows show through
        // its translucent surface. No screenshot/readback is needed to open the dialog.
        // The hand cursor over anything clickable (each control reports its hover; see HandCursor).
        Surface(modifier = Modifier.fillMaxSize().handCursorRoot().then(
            if (showSignIn && !com.auralis.music.windows.dev.PerfFlags.off("blur")) Modifier.blur(18.dp) else Modifier
        ), color = MaterialTheme.colorScheme.background) {
            val windowVisualsActive = com.auralis.music.ui.player.LocalPlaybackVisualsActive.current
            val windowCovered by com.auralis.music.windows.media.WindowOcclusion.covered
            androidx.compose.runtime.SideEffect {
                visualsGate.setBusy(movingPlayer || pullingPlayer || modalOverlayActive)
            }
            val appSnowDark = MaterialTheme.colorScheme.background.luminance() < 0.5f ||
                drawPlayer || destination == DesktopDestination.WRAPPED
            CompositionLocalProvider(com.auralis.music.ui.player.LocalTransientVisualsPaused provides visualsGate.paused) {
            Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                com.auralis.music.ui.player.LocalPlaybackVisualsActive provides (windowVisualsActive && !drawPlayer)
            ) {
            Column(Modifier.fillMaxSize().then(libraryViewport.holdSize(drawPlayer)).graphicsLayer {
                // Leave the entire library at native resolution during ordinary opens
                // and closes. Only the pull gesture needs to recess the background.
                val depth = if (playerPull.displaced) {
                    playerProgress.value.coerceIn(0f, 1f) * (playerPull.fraction / .8f)
                } else 0f
                scaleX = 1f - .08f * depth
                scaleY = scaleX
                clip = depth > 0f
                shape = RoundedCornerShape(22.dp * depth)
            }.transitionGpuCache(
                active = (movingPlayer || pullingPlayer) && (libraryExposed || (movingPlayer && !fullPlayerVisible)),
                invalidationKey = listOf(destination, browse.top, modalOverlayActive, leftCollapsed, sidePanel, showSignIn)
            ).drawWithContent {
                if (libraryExposed || (movingPlayer && !fullPlayerVisible)) drawContent()
            }) {
                Box(com.auralis.music.windows.dev.perfSkip("titlebar")) {
                titleBar(TitleBarActions(
                    canGoBack = showPlayer || navigation.canGoBack,
                    canGoForward = navigation.canGoForward,
                    back = { if (showPlayer) showPlayer = false else restoreRoute(navigation.back()) },
                    forward = { restoreRoute(navigation.forward()) },
                    refresh = {
                        refreshTick++
                        when (val page = browse.top) {
                            is com.auralis.music.desktop.browse.BrowsePage.Artist -> browse.retryArtist()
                            is com.auralis.music.desktop.browse.BrowsePage.Album -> {
                                browse.pop()
                                if (youtubeState.playlists.any { it.id == page.album.id }) openYouTubePlaylist(page.album)
                                else browse.openAlbum(page.album)
                            }
                            null -> when (destination) {
                                DesktopDestination.SEARCH -> if (searchState.query.isNotBlank()) searchState.search(searchState.query)
                                DesktopDestination.LIBRARY -> {
                                    scope.launch { libraryViewModel.refresh() }
                                    if (youtubeSignedIn) youtubeLibrary.refresh(force = true)
                                }
                                DesktopDestination.HOME -> homeViewModel.refresh()
                                else -> remountTick++
                            }
                        }
                    },
                    accountLabel = if (youtubeSignedIn) youtubeState.identity?.name ?: "YouTube Music" else accountState.profile?.displayName?.takeIf { it.isNotBlank() } ?: "Sign in",
                    accountAvatar = (if (youtubeSignedIn) youtubeState.identity?.avatar?.takeIf { it.isNotBlank() } else null)
                        ?: accountState.profile?.avatarUrl?.takeIf { it.isNotBlank() },
                    accountMenu = {
                        com.auralis.music.windows.profile.YouTubeAccountMenu(expanded = showYouTubeAccounts, state = youtubeState,
                            onSelect = { youtubeLibrary.switchAccount(it); showYouTubeAccounts = false },
                            onRemove = youtubeLibrary::removeAccount,
                            onAdd = { showYouTubeAccounts = false; openYouTubeSignIn = true; showSignIn = true },
                            onSettings = { showYouTubeAccounts = false; showSettings = true },
                            onRefresh = { youtubeLibrary.refresh(force = true) }, onDismiss = { showYouTubeAccounts = false })
                    },
                    openAccount = { if (youtubeSignedIn) showYouTubeAccounts = true else showSignIn = true },
                    openTogether = { showTogether = true },
                    openSettings = { showSettings = true },
                    search = {
                        com.auralis.music.windows.search.FindMusicDropdown(
                            bar = true,
                            focusRequests = searchFocusRequests,
                            state = searchState,
                            currentTrackId = queue?.current?.id,
                            isPlaying = playerState == com.auralis.music.desktop.playback.VlcAudioPlayer.State.PLAYING,
                            onPlay = { track, _ -> playback?.playSingle(track) ?: showUnavailable("Playback needs VLC (64-bit)") },
                            onSearch = { query -> searchState.search(query); showPlayer = false; browse.clear(); destination = DesktopDestination.SEARCH },
                            onPlayNext = { playback?.playNext(it) },
                            onAddToQueue = { playback?.addToQueue(it) },
                            onMenuClick = { menuTrack = it },
                            onTypingChange = { typing = it },
                            onOpenArtist = { showPlayer = false; browse.openArtist(it) },
                            liquidify = true,
                            artwork = queue?.current?.thumbnail
                        )
                    },
                    openImport = { showImport = true },
                    openDiscord = { showDiscord = true },
                    openStats = { showPlayer = false; browse.clear(); destination = DesktopDestination.STATS },
                    home = { showPlayer = false; browse.clear(); destination = DesktopDestination.HOME },
                    canRefresh = true,
                    refreshPulse = refreshTick,
                    refreshing = browse.top == null && destination == DesktopDestination.HOME && (homeRefreshing || homeViewRefreshing)
                ))
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().then(if (showYouTubeAccounts && !com.auralis.music.windows.dev.PerfFlags.off("blur")) Modifier.blur(18.dp) else Modifier)) {
                  val showNowPlaying = queue?.current != null && playback != null && lyrics != null
                  val leftTarget = if (leftCollapsed) 64f else sidebarWidth(leftSidebarWidth, 180f, 320f)
                  val rightLimit = nowPlayingWidthLimit(maxWidth.value, maxHeight.value, leftTarget)
                  val rightMinimum = 280.dp
                  val rightWidth = sidebarWidth(rightSidebarWidth, rightMinimum.value, rightLimit).dp
                  val rightTarget = if (showNowPlaying) rightWidth else 0.dp
                  val leftLimit = (maxWidth.value - rightTarget.value - 360f - 12f).coerceIn(180f, 320f)
                  val windowSize = maxWidth to maxHeight
                  val leftWidth = (if (leftCollapsed) 64f else sidebarWidth(leftSidebarWidth, 180f, leftLimit)).dp
                  val leftDisplay = animatedSidebarWidth(leftWidth, windowSize, reducedMotion, spanPrefix = "left_sidebar")
                  // Queue admission can finish after Home's first layout. Restoring the
                  // previous session should not animate the whole viewport from zero.
                  val rightDisplay = nowPlayingSidebarWidth(rightTarget, windowSize, reducedMotion, playbackSession)
                  val latestLeftWidth = androidx.compose.runtime.rememberUpdatedState(leftWidth)
                  androidx.compose.runtime.LaunchedEffect(leftDisplay) {
                      androidx.compose.runtime.snapshotFlow {
                          !leftDisplay.moving &&
                              leftDisplay.settledAt(latestLeftWidth.value) &&
                              leftCollapsed == probeLeftTargetRef.get()
                      }.collect { settled -> probeLeftSettledRef.set(settled) }
                  }
                  androidx.compose.runtime.LaunchedEffect(leftDisplay, rightDisplay) {
                      try {
                          androidx.compose.runtime.snapshotFlow { leftDisplay.moving || rightDisplay.moving }
                              .collect(visualsGate::setSidebarMoving)
                      } finally {
                          visualsGate.setSidebarMoving(false)
                      }
                  }
                  val panelShape = RoundedCornerShape(12.dp)
                  // Your Library (left panel): Liked Songs, then the playlists you imported or synced from the
                  // phone (the local library). The YouTube account's own playlists stay out until imported.
                  Row(Modifier.fillMaxSize().padding(8.dp)) {
                    val notchW = remember { androidx.compose.animation.core.Animatable(0.dp, androidx.compose.ui.unit.Dp.VectorConverter) }
                    val notchH = remember { androidx.compose.animation.core.Animatable(0.dp, androidx.compose.ui.unit.Dp.VectorConverter) }
                    androidx.compose.runtime.LaunchedEffect(upNextSize) {
                        val shown = upNextSize.width > 0.dp && upNextSize.height > 0.dp
                        val w = if (shown) upNextSize.width + 8.dp else 0.dp
                        val h = if (shown) upNextSize.height + 8.dp else 0.dp
                        if (notchW.value > 0.dp && shown) { notchW.snapTo(w); notchH.snapTo(h) }
                        else kotlinx.coroutines.coroutineScope {
                            launch { notchW.animateTo(w, androidx.compose.animation.core.tween(220)) }
                            launch { notchH.animateTo(h, androidx.compose.animation.core.tween(220)) }
                        }
                    }
                    Box(Modifier.panelWidth(leftDisplay).fillMaxHeight().graphicsLayer {
                        shape = if (notchW.value <= 0.5.dp || notchH.value <= 0.5.dp) panelShape
                            else SidebarNotchShape(12.dp, notchW.value, notchH.value)
                        clip = true
                    }.then(com.auralis.music.windows.dev.timedLayout("left")).then(com.auralis.music.windows.dev.perfSkip("left"))) {
                        SidebarCollapseContent(leftCollapsed, sidebarWidth(leftSidebarWidth, 180f, leftLimit).dp, leftDisplay) { compact ->
                        NavigationSidebar(
                            selected = if (browse.top != null) null else when (destination) {
                                DesktopDestination.HOME -> SidebarPage.HOME
                                DesktopDestination.HISTORY -> SidebarPage.HISTORY
                                DesktopDestination.LIBRARY -> if (backgroundLibrary.selectedSmartCollection == com.auralis.music.ui.viewmodel.SmartCollectionType.DOWNLOADED) SidebarPage.DOWNLOADS else SidebarPage.LIBRARY
                                else -> null
                            }, collapsed = compact, onToggle = { leftCollapsed = !leftCollapsed },
                            shortcutScrollState = navigationScroll,
                            onSelect = { page ->
                                if (page != SidebarPage.NEW_PLAYLIST) { showPlayer = false; browse.clear() }
                                when (page) {
                                    SidebarPage.NEW_PLAYLIST -> showCreatePlaylist = true
                                    SidebarPage.HOME -> destination = DesktopDestination.HOME
                                    SidebarPage.HISTORY -> destination = DesktopDestination.HISTORY
                                    SidebarPage.LIBRARY -> {
                                        libraryViewModel.closeSmartCollection(); libraryViewModel.selectPlaylist(null)
                                        destination = DesktopDestination.LIBRARY
                                    }
                                    SidebarPage.DOWNLOADS -> {
                                        libraryViewModel.openSmartCollection(com.auralis.music.ui.viewmodel.SmartCollectionType.DOWNLOADED)
                                        destination = DesktopDestination.LIBRARY
                                    }
                                }
                            }, shortcuts = {
                                val playlistLinks by playlistSync.store.links.collectAsState()
                                com.auralis.music.windows.home.SidebarShortcuts(homeViewModel, musicLibrary, playback, browse, compact,
                                    playlistLinks = playlistLinks,
                                    onOpenPlaylist = { playlist ->
                                        showPlayer = false
                                        browse.clear()
                                        libraryViewModel.selectPlaylist(playlist.id, playlist)
                                        destination = DesktopDestination.LIBRARY
                                    },
                                    onBrowse = { showPlayer = false },
                                    searchRepository = musicSearch, showMessage = showUnavailable)
                            }, contentBottomInset = if (upNextSize.height > 0.dp) upNextSize.height + 8.dp else 0.dp)
                        }
                    }
                    SidebarResizeHandle(
                        onDrag = { leftDisplay.dragBy(it.dp, 64.dp, leftLimit.dp) },
                        onDragging = { dragging ->
                            if (dragging) leftDisplay.startDrag(64.dp)
                            else {
                                val target = leftDisplay.finishDrag(180.dp, 64.dp)
                                leftCollapsed = target == 64.dp
                                if (!leftCollapsed) leftSidebarWidth = target.value
                            }
                        })
                    Box(Modifier.weight(1f).fillMaxHeight().clip(panelShape).background(MaterialTheme.colorScheme.surface).then(com.auralis.music.windows.dev.timedLayout("page")).then(com.auralis.music.windows.dev.perfSkip("page"))) {
                        val homeSnapshot = HomePageProps(
                            youtubePlaylists = youtubeState.playlists,
                            auralisSignedIn = accountState.profile != null,
                            refreshRequests = refreshTick,
                            listeningRecents = homeHistory.recents,
                            tasteShelf = tasteShelf,
                            quickPicks = homeHistory.quickPicks,
                            listenedTimeBySong = homeHistory.timeBySong,
                            familiarArtists = familiarArtists,
                            greetingName = accountState.profile?.displayName?.takeIf { it.isNotBlank() }
                                ?: youtubeState.identity?.name?.takeIf { youtubeSignedIn && it.isNotBlank() },
                            greetingPalette = artworkPalette
                        )
                        val mainPageProps = remember { MainPageProps(homeSnapshot) }
                        androidx.compose.runtime.SideEffect {
                            mainPageProps.home = homeSnapshot
                            mainPageProps.currentTrack = queue?.current
                            mainPageProps.isPlaying = playerState == com.auralis.music.desktop.playback.VlcAudioPlayer.State.PLAYING
                            mainPageProps.searchFocusRequests = searchFocusRequests
                            mainPageProps.listensCloudEnabled = listensCloudActive && accountState.profile != null
                        }
                        mainPageProps.onOpenYouTubePlaylist = ::openYouTubePlaylist
                        mainPageProps.onPreviousPage = ::previousPage
                        mainPageProps.onClearAllDevices = { account.clearListensCloud() }
                        val renderMainPage = remember(
                            pageStates, browse, playback, libraryViewModel, homeViewModel, musicLibrary,
                            musicHistory, musicSearch, backgroundSearch, listeningStats, playlistSync,
                            account, stores, searchState, scope, showUnavailable, homeAccountPresentation,
                            mainPageProps
                        ) {
                            @Composable { page: Any ->
                                // Each page keeps its saved state (scroll included) while another is shown,
                                // so Back returns exactly where the page was left.
                                pageStates.SaveableStateProvider(if (page == BrowseRoute) "browse" else (page as DesktopDestination).name) {
                                    if (page == BrowseRoute) {
                                        com.auralis.music.windows.browse.BrowsePages(
                                            browse, playback, showUnavailable, libraryViewModel, musicLibrary,
                                            onBack = { mainPageProps.onPreviousPage() }
                                        )
                                    } else when (page as DesktopDestination) {
                                        DesktopDestination.HOME -> {
                                            val home = mainPageProps.home
                                            com.auralis.music.windows.home.DesktopHome(
                                                viewModel = homeViewModel,
                                                library = musicLibrary,
                                                searchRepository = musicSearch,
                                                playback = playback,
                                                browse = browse,
                                                playlistLinks = playlistSync.store.links.collectAsState().value,
                                                onOpenPlaylist = { id ->
                                                    libraryViewModel.selectPlaylist(id)
                                                    destination = DesktopDestination.LIBRARY
                                                },
                                                onNavigateToSearch = { showPlayer = false; searchFocusRequests++ },
                                                showMessage = showUnavailable,
                                                youtubePlaylists = home.youtubePlaylists,
                                                onYouTubePlaylist = { mainPageProps.onOpenYouTubePlaylist(it) },
                                                onConnectYouTube = { showYouTubeAccounts = true },
                                                auralisSignedIn = home.auralisSignedIn,
                                                refreshRequests = home.refreshRequests,
                                                onRefreshingChange = { homeRefreshing = it },
                                                listeningRecents = home.listeningRecents,
                                                accountPresentation = homeAccountPresentation,
                                                tasteShelf = home.tasteShelf,
                                                quickPicks = home.quickPicks,
                                                listenedTimeBySong = home.listenedTimeBySong,
                                                familiarArtists = home.familiarArtists,
                                                // The greeting's name: the Auralis account's, else the YouTube account's.
                                                // The name takes the playing song's colours, as the background does.
                                                greetingName = home.greetingName,
                                                greetingPalette = home.greetingPalette,
                                                // Search lives in the title bar now; Home shows no search button.
                                                findMusic = {},
                                            )
                                        }
                                        DesktopDestination.SEARCH -> com.auralis.music.windows.search.SearchScreen(
                                            state = searchState,
                                            currentTrackId = mainPageProps.currentTrack?.id,
                                            isPlaying = mainPageProps.isPlaying,
                                            onPlay = if (playback != null) { track, _ -> playback.playSingle(track) } else null,
                                            onUnavailable = showUnavailable,
                                            onOpenArtist = browse::openArtist,
                                            onOpenAlbum = { browse.openAlbum(it) },
                                            onPlayNext = { track ->
                                                val alreadyNext = playback?.isNext(track) == true
                                                if (!alreadyNext) playback?.playNext(track)
                                                showUnavailable(com.auralis.music.ui.i18n.str(
                                                    if (alreadyNext) com.auralis.music.ui.i18n.Strings.already_playing_next_x
                                                    else com.auralis.music.ui.i18n.Strings.playing_next_x,
                                                    track.title))
                                            },
                                            onAddToQueue = { track ->
                                                playback?.addToQueue(track)
                                            },
                                            onMenuClick = { menuTrack = it },
                                            focusRequests = mainPageProps.searchFocusRequests,
                                            onTypingChange = { typing = it }
                                        )
                                        DesktopDestination.HISTORY -> {
                                            val entries by remember(musicHistory) { musicHistory.getHistory() }.collectAsState(emptyList())
                                            com.auralis.music.windows.history.HistorySheet(
                                                history = entries, currentTrack = mainPageProps.currentTrack,
                                                isPlaying = mainPageProps.isPlaying,
                                                onTrackClick = { track, _ -> playback?.playSingle(track) },
                                                onRemoveFromHistory = { id -> scope.launch { history.removeFromHistory(id) } },
                                                onClearHistory = { scope.launch { history.clearHistory() } },
                                                onDismiss = { mainPageProps.onPreviousPage() },
                                                onPlayNext = { playback?.playNext(it) }, onAddToQueue = { playback?.addToQueue(it) },
                                                onTrackMenu = { menuTrack = it }
                                            )
                                        }
                                        DesktopDestination.WRAPPED -> Box(Modifier.fillMaxSize())
                                        DesktopDestination.STATS -> com.auralis.music.windows.history.ListeningStatsPage(
                                            listeningStats, playback, false,
                                            onBack = { mainPageProps.onPreviousPage() },
                                            onOpenWrapped = { destination = DesktopDestination.WRAPPED },
                                            search = backgroundSearch,
                                            onOpenArtist = browse::openArtist,
                                            onTrackMenu = { menuTrack = it },
                                            onClearAllDevices = if (mainPageProps.listensCloudEnabled) ({ mainPageProps.onClearAllDevices() }) else null
                                        )
                                        DesktopDestination.PROFILE -> com.auralis.music.windows.profile.DesktopProfile(
                                            account = account,
                                            stores = stores,
                                            libraryViewModel = libraryViewModel,
                                            history = musicHistory,
                                            search = musicSearch,
                                            hasActiveTrack = mainPageProps.currentTrack != null,
                                            onDismiss = { mainPageProps.onPreviousPage() }
                                        )
                                        DesktopDestination.SETTINGS -> androidx.compose.runtime.LaunchedEffect(Unit) {
                                            mainPageProps.onPreviousPage()
                                            showSettings = true
                                        }
                                        DesktopDestination.IMPORT -> androidx.compose.runtime.LaunchedEffect(Unit) {
                                            destination = DesktopDestination.HOME
                                            showImport = true
                                        }
                                        DesktopDestination.DISCORD -> androidx.compose.runtime.LaunchedEffect(Unit) {
                                            mainPageProps.onPreviousPage(); showDiscord = true
                                        }
                                        DesktopDestination.LIBRARY -> com.auralis.music.windows.library.DesktopLibrary(
                                            onPlaylistBack = { mainPageProps.onPreviousPage() },
                                            viewModel = libraryViewModel,
                                            homeViewModel = homeViewModel,
                                            library = musicLibrary,
                                            playback = playback,
                                            browse = browse,
                                            onOpenProfile = { destination = DesktopDestination.PROFILE },
                                            onOpenHistory = { destination = DesktopDestination.HISTORY },
                                            onOpenListenTogether = { showTogether = true },
                                            showMessage = showUnavailable
                                        )
                                    }
                                }
                            }
                        }
                        DesktopPageSurface(Modifier.fillMaxSize().pageViewport(leftDisplay, rightDisplay.takeIf { showNowPlaying })) {
                        androidx.compose.runtime.key(remountTick) {
                        PageHost(
                            target = if (browse.top != null) BrowseRoute else destination,
                            cardExpansion = cardExpansion,
                            animateInitial = true,
                            motion = { _, to -> when {
                                navigation.goingBack -> PageMotion.Back
                                to == BrowseRoute -> PageMotion.Forward
                                else -> PageMotion.Switch
                            } },
                            reduced = reducedMotion,
                            modifier = Modifier.fillMaxSize(),
                            // Keep top-level pages warm so tab switching never recreates heavy trees from zero.
                            keepAlive = {
                                it == DesktopDestination.HOME ||
                                    it == DesktopDestination.LIBRARY ||
                                    it == DesktopDestination.SEARCH ||
                                    it == DesktopDestination.STATS ||
                                    it == DesktopDestination.HISTORY ||
                                    it == DesktopDestination.PROFILE
                            },
                            onChange = { com.auralis.music.windows.dev.StartupSampler.windowEventIfRequested(
                                com.auralis.music.util.desktopAppDataDir(), "page") },
                            onTransitioning = visualsGate::setPageTransitioning,
                            content = renderMainPage
                        )
                        }
                        AnimatedNullableSlot(menuTrack) { track, targetVisible, onExitComplete ->
                            CompositionLocalProvider(
                                com.auralis.music.ui.components.LocalOptionsSheetHost provides { dismiss, content ->
                                    com.auralis.music.windows.library.OptionsMenuPopup(
                                        onDismiss = dismiss,
                                        visible = targetVisible,
                                        onExitComplete = onExitComplete,
                                        content = content
                                    )
                                }
                            ) {
                                com.auralis.music.windows.library.DesktopTrackMenu(
                                    track = track,
                                    library = musicLibrary,
                                    playback = playback,
                                    browse = browse,
                                    homeViewModel = homeViewModel,
                                    showMessage = showUnavailable,
                                    onDismiss = { menuTrack = null }
                                )
                            }
                        }
                        }
                    }
                    if (showNowPlaying && playback != null && lyrics != null) {
                      if (rightLimit > rightMinimum.value) {
                          SidebarResizeHandle(
                              onDrag = { rightDisplay.dragBy((-it).dp, rightMinimum, rightLimit.dp) },
                              onDragging = { dragging ->
                                  if (dragging) rightDisplay.startDrag(rightMinimum)
                                  else rightSidebarWidth = rightDisplay.finishDrag(rightMinimum, rightMinimum).value
                              })
                      }
                      else Spacer(Modifier.width(8.dp))
                      Box(Modifier.panelWidth(rightDisplay).fillMaxHeight().clip(panelShape).then(com.auralis.music.windows.dev.timedLayout("right")).then(com.auralis.music.windows.dev.perfSkip("right"))) {
                        val panelModifier = Modifier.width(rightWidth).fillMaxHeight()
                        val closePanel = { sidePanel = com.auralis.music.windows.player.SidePanel.NOW_PLAYING }
                        PageHost(
                            target = sidePanel,
                            motion = { _, _ -> PageMotion.Switch },
                            reduced = reducedMotion,
                            modifier = panelModifier
                        ) { panel ->
                        when (panel) {
                            com.auralis.music.windows.player.SidePanel.LYRICS ->
                                com.auralis.music.windows.player.SidePanelSheet("Lyrics", closePanel, panelModifier) {
                                    com.auralis.music.windows.player.SideLyricsPanel(playback, lyrics)
                                }
                            com.auralis.music.windows.player.SidePanel.QUEUE ->
                                com.auralis.music.windows.player.SidePanelSheet("Queue", closePanel, panelModifier) {
                                    com.auralis.music.windows.player.QueueView(playback, Modifier.fillMaxSize())
                                }
                            com.auralis.music.windows.player.SidePanel.NOW_PLAYING ->
                                com.auralis.music.windows.player.NowPlayingSidebar(playback, lyrics,
                                    onExpand = { playerPanel = com.auralis.music.windows.player.PlayerPanel.LYRICS; showPlayer = true },
                                    onExpandFromLyrics = { bounds ->
                                        lyricsOrigin = bounds
                                        playerPanel = com.auralis.music.windows.player.PlayerPanel.LYRICS
                                        showPlayer = true
                                    },
                                    modifier = panelModifier, palette = artworkPalette,
                                    library = musicLibrary,
                                    onOpenQueue = { sidePanel = com.auralis.music.windows.player.SidePanel.QUEUE },
                                    onOpenArtist = { showPlayer = false; browse.openArtist(it) }, mainPlayerOpen = drawPlayer,
                                    onOpenAlbum = { showPlayer = false; browse.openAlbum(it) })
                        }
                        }
                      }
                    }
                  }
                  // Clip the card to the moving panel without remeasuring its artwork and title.
                  com.auralis.music.windows.player.UpNextPeek(
                      controller = playback,
                      width = leftWidth,
                      collapsed = leftCollapsed,
                      onSize = { upNextSize = it },
                      modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp)
                          .panelWidth(leftDisplay).clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true))
                }
                Box(com.auralis.music.windows.dev.perfSkip("bar").onSizeChanged { libraryViewport.barHeight = it.height }) {
                com.auralis.music.windows.player.NowPlayingBar(
                    playback,
                    onOpenPlayer = { if (canShowPlayer) showPlayer = true },
                    // Toggle the right panel, as Spotify's lyrics and queue buttons do.
                    onOpenQueue = { if (canShowPlayer) sidePanel = if (sidePanel == com.auralis.music.windows.player.SidePanel.QUEUE)
                        com.auralis.music.windows.player.SidePanel.NOW_PLAYING else com.auralis.music.windows.player.SidePanel.QUEUE },
                    onOpenLyrics = { if (canShowPlayer) sidePanel = if (sidePanel == com.auralis.music.windows.player.SidePanel.LYRICS)
                        com.auralis.music.windows.player.SidePanel.NOW_PLAYING else com.auralis.music.windows.player.SidePanel.LYRICS },
                    onOpenArtist = { showPlayer = false; browse.openArtist(it) },
                    onOpenAlbum = { showPlayer = false; browse.openAlbum(it) }
                )
                }
            }
            }
            AnimatedModalSlot(visible = destination == DesktopDestination.WRAPPED) { targetVisible, onExitComplete ->
                val wrappedMotion = rememberOverlayMotion(
                    visible = targetVisible,
                    enterDurationMs = 240,
                    exitDurationMs = 170,
                    waitForFirstDraw = true,
                    onExitComplete = onExitComplete
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .padding(top = TITLE_BAR_HEIGHT)
                        .notifyFirstOverlayDraw(wrappedMotion)
                        .modalCardMotion(wrappedMotion, minScale = .97f, translationDp = 18.dp)
                ) {
                    com.auralis.music.windows.wrapped.DesktopWrappedPage(
                        listeningStats, musicLibrary, backgroundSearch,
                        onClose = ::previousPage
                    )
                }
            }
            if (playback != null && lyrics != null && (drawPlayer || retainedStageChoice === stageChoice)) {
                // An unplaced player cannot receive input or draw, but its stage decoder remains composed.
                Box(Modifier.padding(top = if (playerFullscreen || movingPlayer || !drawPlayer) 0.dp else TITLE_BAR_HEIGHT)
                    .layout { measurable, constraints ->
                        val player = measurable.measure(constraints)
                        layout(player.width, player.height) { if (drawPlayer) player.place(0, 0) }
                    }
                    .playerPullGesture(playerPull, playerCoversHome, reducedMotion, scope) { showPlayer = false }
                    .playerExpansion(playerPull, libraryViewport, lyricsOrigin) { playerProgress.value }) {
                    com.auralis.music.windows.player.PlayerScreen(
                        playback,
                        lyrics,
                        panel = playerPanel,
                        onPanelChange = { playerPanel = it },
                        onClose = { showPlayer = false },
                        palette = artworkPalette,
                        onImmersive = onOpenImmersive,
                        stageChoice = stageChoice,
                        playerVisible = playerCoversHome,
                        transitionActive = movingPlayer || pullingPlayer,
                        entranceProgress = { playerProgress.value },
                        drawControls = drawPlayer,
                        queueSongMenu = { track, remove, dismiss ->
                            com.auralis.music.windows.library.DesktopTrackMenu(
                                track = track,
                                library = musicLibrary,
                                playback = playback,
                                browse = browse,
                                homeViewModel = homeViewModel,
                                showMessage = showUnavailable,
                                onDismiss = dismiss,
                                onRemoveFromQueue = remove,
                                onBrowse = { showPlayer = false },
                                actionScope = scope
                            )
                        },
                        onOpenArtist = { showPlayer = false; browse.openArtist(it) },
                        onOpenAlbum = { showPlayer = false; browse.openAlbum(it) }
                    )
                }
            }
        }
                com.auralis.music.windows.player.WinterAppSnowOverlay(
                    isDark = appSnowDark,
                    active = windowVisualsActive && !windowCovered,
                    reducedMotion = reducedMotion,
                    flakeCount = 185,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
    }
    }
    // Record the app below these pills so their sampled layer never contains the pills themselves.
    androidx.compose.runtime.CompositionLocalProvider(
        LocalPopupGlassSource provides popupGlass,
        androidx.compose.ui.platform.LocalDensity provides desktopDensity
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DesktopNotificationPillHost(snackbar)
            DesktopNotificationPillHost(noteSnackbar)
            DesktopNotificationPillHost(successSnackbar)
        }
    }
    }
}

}

}

/** The dock's tabs: the pages the sidebar used to list (Listen Together and Stats are in the title bar). */
internal val DockTabs = listOf(DesktopDestination.HOME, DesktopDestination.LIBRARY,
    DesktopDestination.WRAPPED, DesktopDestination.SETTINGS)

@Composable
private fun NotBuiltYet(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        Text("Not built yet. $detail", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The page key while an album, playlist or artist page is open (they animate among themselves). */
private object BrowseRoute

/** How a page change moves: opening a page, going back, or switching between main pages. */
internal enum class PageMotion { Forward, Back, Switch }

/**
 * Coordinates transient visual pauses (page switches, modal overlays, player transitions)
 * without triggering CompositionLocal invalidations across the whole window.
 */
@androidx.compose.runtime.Stable
internal class TransientVisualsGate {
    val paused = mutableStateOf(false)
    private var movingOverlays = 0
    private var pageTransitioning = false
    private var busy = false
    private var sidebarMoving = false

    fun setSidebarMoving(active: Boolean) {
        sidebarMoving = active
        sync()
    }

    fun setPageTransitioning(active: Boolean) {
        if (pageTransitioning != active) {
            pageTransitioning = active
            sync()
        }
    }

    fun setBusy(active: Boolean) {
        if (busy != active) {
            busy = active
            sync()
        }
    }

    // Closing one menu may start another. Release each pause on cancellation too.
    suspend fun duringOverlayMotion(animate: suspend () -> Unit) {
        movingOverlays++
        sync()
        try {
            animate()
        } finally {
            movingOverlays--
            sync()
        }
    }

    private fun sync() {
        val next = pageTransitioning || busy || sidebarMoving || movingOverlays > 0
        if (paused.value != next) paused.value = next
    }
}

private data class HomePageProps(
    val youtubePlaylists: List<com.auralis.music.domain.model.PlaylistResult>,
    val auralisSignedIn: Boolean,
    val refreshRequests: Int,
    val listeningRecents: List<com.auralis.music.domain.model.Track>,
    val tasteShelf: com.auralis.music.windows.home.DesktopHomeShelf?,
    val quickPicks: List<com.auralis.music.domain.model.Track>,
    val listenedTimeBySong: Map<String, Long>,
    val familiarArtists: List<com.auralis.music.windows.home.FamiliarArtist>,
    val greetingName: String?,
    val greetingPalette: com.auralis.music.ui.theme.ArtworkPalette
)

@androidx.compose.runtime.Stable
private class MainPageProps(initialHome: HomePageProps) {
    var home by mutableStateOf(initialHome)
    var currentTrack by mutableStateOf<com.auralis.music.domain.model.Track?>(null)
    var isPlaying by mutableStateOf(false)
    var searchFocusRequests by mutableStateOf(0)
    var listensCloudEnabled by mutableStateOf(false)
    var onOpenYouTubePlaylist: (com.auralis.music.domain.model.PlaylistResult) -> Unit = {}
    var onPreviousPage: () -> Unit = {}
    var onClearAllDevices: suspend () -> Unit = {}
}

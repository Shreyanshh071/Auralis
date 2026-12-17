package com.auralis.music.windows.home

import com.auralis.music.windows.library.playlistShortcutTarget

import androidx.compose.runtime.*
import com.auralis.music.desktop.browse.DesktopBrowseState
import com.auralis.music.desktop.playback.DesktopPlaybackController
import com.auralis.music.desktop.playback.VlcAudioPlayer
import com.auralis.music.domain.model.*
import com.auralis.music.domain.repository.LibraryRepository
import com.auralis.music.domain.repository.SearchRepository
import com.auralis.music.data.network.LocalizedContent
import com.auralis.music.ui.components.AlbumOptionsMenu
import com.auralis.music.ui.components.LocalPlatformActions
import com.auralis.music.ui.i18n.Strings
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.viewmodel.HomeViewModel
import com.auralis.music.windows.library.DesktopTrackMenu
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/** Desktop presentation over the existing recommendation engine; Android's Home stays unchanged. */
@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
internal fun DesktopHome(
    viewModel: HomeViewModel,
    library: LibraryRepository,
    searchRepository: SearchRepository,
    playback: DesktopPlaybackController?,
    browse: DesktopBrowseState,
    onOpenPlaylist: (String) -> Unit,
    playlistLinks: List<com.auralis.music.data.playlistsync.PlaylistSyncLink> = emptyList(),
    onNavigateToSearch: () -> Unit,
    showMessage: (String) -> Unit,
    findMusic: (@Composable () -> Unit)? = null,
    youtubePlaylists: List<PlaylistResult> = emptyList(),
    onYouTubePlaylist: (PlaylistResult) -> Unit = {},
    onConnectYouTube: () -> Unit = {},
    auralisSignedIn: Boolean = false,
    listeningRecents: List<Track> = emptyList(),
    accountPresentation: HomeAccountPresentation? = null,
    /** Albums & singles from the listener's own taste; YouTube's new releases until there is one. */
    tasteShelf: DesktopHomeShelf? = null,
    /** The listener's most-played songs (Quick picks). */
    quickPicks: List<Track> = emptyList(),
    listenedTimeBySong: Map<String, Long> = emptyMap(),
    /** The listener's most-played artists (Familiar Artists). */
    familiarArtists: List<FamiliarArtist> = emptyList(),
    /** The listener's name for the greeting above Recents; null greets without one. */
    greetingName: String? = null,
    greetingPalette: com.auralis.music.ui.theme.ArtworkPalette = com.auralis.music.ui.theme.DefaultArtworkPalette,
    /** Bumped by the title bar's Refresh: reloads the YouTube Home feed and Home's own sections. */
    refreshRequests: Int = 0,
    /** Whether a refresh asked for here is still loading (the title bar's Refresh spins meanwhile). */
    onRefreshingChange: (Boolean) -> Unit = {}
) {
    val savedArtists by remember(library) { library.getSavedArtists() }.collectAsState(emptyList())
    val savedArtistIds = remember(savedArtists) { savedArtists.map { it.id }.toSet() }
    val blocked by com.auralis.music.desktop.library.DesktopBlockedArtists.artists.collectAsState()
    val subscriptions = remember { ArtistSubscriptions() }
    val favorites by com.auralis.music.windows.library.desktopFavorites(library)
    val favoriteIds = remember(favorites) { favorites.map { it.id }.toSet() }
    val rawState by produceState(com.auralis.music.ui.viewmodel.HomeUiState(speedDialPages = emptyList()), viewModel) {
        viewModel.uiState.collect { state -> value = com.auralis.music.desktop.home.musicHomeState(state) }
    }
    val queue = playback?.queue?.collectAsState()?.value
    val playbackSession = playback?.session?.collectAsState()?.value ?: 0L
    val remotePlayback = playback?.connectRemote?.collectAsState()?.value
    // A restored queue is available at launch before any local playback session starts.
    val clockArtwork = (remotePlayback?.track ?: queue?.current?.takeIf { playbackSession > 0L })
        ?.thumbnail?.takeIf { it.isNotBlank() }
    val playing = playback?.state?.collectAsState()?.value == VlcAudioPlayer.State.PLAYING
    val menuTrack = remember { mutableStateOf<Track?>(null) }
    val menuPlaylist = remember { mutableStateOf<Playlist?>(null) }
    val menuAlbum = remember { mutableStateOf<PlaylistResult?>(null) }
    val playlists by com.auralis.music.windows.library.desktopPlaylists(library)
    val state = remember(rawState, playlists, playlistLinks) {
        rawState.copy(
            pinnedItems = rawState.pinnedItems.filter { isShortcutAvailable(it, playlists, playlistLinks) },
            speedDialPages = rawState.speedDialPages.map { page ->
                page.filter { isShortcutAvailable(it, playlists, playlistLinks) }
            }
        )
    }
    val savedAlbums by remember(library) { library.getSavedAlbums() }.collectAsState(emptyList())
    var collageUrls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(playlists) {
        playlists.filter { it.coverUrl.isNullOrBlank() }.forEach { playlist ->
            com.auralis.music.windows.library.playlistCollage(playlist.tracks)?.let { image -> collageUrls = collageUrls + (playlist.id to image) }
        }
    }
    val scope = rememberCoroutineScope()
    val youtubeSignedIn by com.auralis.music.data.network.YouTubeSession.signedIn.collectAsState()
    val personal = auralisSignedIn || youtubeSignedIn
    val newcomer = !personal
    val youtubeAccount by com.auralis.music.data.network.YouTubeSession.accountLabel.collectAsState()
    val remote = remember { DesktopRemoteHome(scope) }
    val remoteState by remote.state.collectAsState()
    val youtubeSessionRevision by com.auralis.music.data.network.YouTubeSession.revision.collectAsState()
    val languageChanges by com.auralis.music.data.network.ContentSettingsSource.languageChanges.collectAsState()
    LaunchedEffect(youtubeSessionRevision) {
        if (com.auralis.music.windows.dev.PerfFlags.off("deferstartup")) kotlinx.coroutines.delay(90_000L)
        remote.refresh()
    }
    LaunchedEffect(languageChanges) { if (languageChanges > 0) remote.refresh() }
    // The title bar's Refresh used to rebuild the whole page; the YouTube feed (this page's own
    // DesktopRemoteHome) is what a signed-in Home shows, so it is reloaded here, in place.
    LaunchedEffect(refreshRequests) { if (refreshRequests > 0) remote.refresh() }
    LaunchedEffect(remoteState.loading) { onRefreshingChange(remoteState.loading) }
    LaunchedEffect(youtubeSignedIn, youtubeAccount, familiarArtists.map { it.id }) { subscriptions.load(familiarArtists.map { it.id }) }
    val platform = LocalPlatformActions.current
    val success = com.auralis.music.ui.components.LocalActionSuccess.current
    val ratings = com.auralis.music.ui.components.LocalSongRatings.current
    val preferences = remember { com.auralis.music.util.PropertiesFileKeyValueStore(
        java.io.File(com.auralis.music.util.desktopAppDataDir(), "desktop-home.properties")) }
    var recentsGrid by remember { mutableStateOf(preferences.getString("recentsGrid", "false") == "true") }
    val paging = remember { DesktopHomePaging { token ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            LocalizedContent.run { com.auralis.music.data.network.InnerTubeClient().getHome(continuation = token).second }
        }
    } }
    val pageState by paging.state.collectAsState()
    LaunchedEffect(state.dynamicSections, state.selectedChip, state.isLoading) {
        paging.reset(if (state.isLoading) emptyList() else state.dynamicSections)
    }
    val play: (Track, List<Track>) -> Unit = { track, tracks ->
        if (playback != null) playback.playFrom(track, tracks, automatic = false) else showMessage("Playback needs VLC")
    }
    fun withAlbumTracks(album: PlaylistResult, action: suspend (List<Track>) -> Unit) {
        scope.launch {
            val tracks = runCatching {
                when {
                    album.id.startsWith("local:") -> playlists.firstOrNull { it.id == album.id.removePrefix("local:") }?.tracks.orEmpty()
                    youtubeSignedIn && album.id.startsWith("VL") -> remote.playlistTracks(album)
                    else -> LocalizedContent.run { searchRepository.getAlbumTracks(album) }
                }
            }.getOrDefault(emptyList())
            if (tracks.isNotEmpty()) action(tracks) else showMessage("Couldn't load this album. Please try again.")
        }
    }
    val cleanTasteShelf = remember(tasteShelf, blocked, personal) {
        tasteShelf?.takeIf { personal }?.let { shelf ->
            if (blocked.isEmpty()) shelf else shelf.copy(
                tracks = shelf.tracks.filterNot { com.auralis.music.desktop.library.DesktopBlockedArtists.blocksTrack(it, blocked) },
                albums = shelf.albums.filterNot { it.id.startsWith("UC") && com.auralis.music.desktop.library.DesktopBlockedArtists.blocksArtist(it.id, it.title, blocked) }
            )
        }
    }
    val presentation = accountPresentation ?: remember { HomeAccountPresentation() }
    val localContent = remember(state, pageState.sections, cleanTasteShelf) {
        desktopHomeContent(state, pageState.sections, cleanTasteShelf)
    }
    val recentTrackInputs = remember(state.recentTracks) { state.recentTracks.map { it.track } }
    val accountFeed = remember(
        presentation,
        auralisSignedIn,
        youtubeSignedIn,
        listeningRecents,
        recentTrackInputs,
        remoteState.recents,
        remoteState.shelves,
        cleanTasteShelf,
        localContent
    ) {
        presentation.present(auralisSignedIn, youtubeSignedIn,
            listeningRecents + recentTrackInputs + if (youtubeSignedIn) remoteState.recents else emptyList(),
            listOfNotNull(cleanTasteShelf) + (if (youtubeSignedIn) remoteState.shelves else emptyList()) + localContent.shelves +
                listOfNotNull(localContent.picks.takeIf { it.isNotEmpty() }?.let {
                    DesktopHomeShelf("account-quick-picks", "Quick picks", tracks = it)
                }))
    }
    var computedLibraryShelf by remember { mutableStateOf<List<PlaylistResult>>(emptyList()) }
    LaunchedEffect(playlists, savedAlbums, listenedTimeBySong) {
        computedLibraryShelf = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            playlists.filterNot { com.auralis.music.ui.library.isAlbumPlaylist(it, savedAlbums) }
                .map { playlist ->
                    val time = playlist.tracks.asSequence()
                        .map { com.auralis.music.desktop.library.DesktopListeningStats.songKey(it) }
                        .distinct()
                        .sumOf { listenedTimeBySong[it] ?: 0L }
                    playlist to time
                }
                .sortedByDescending { (_, time) -> time }
                .map { (playlist, _) -> playlistShortcutTarget(playlist) }
        }
    }
    DesktopHomeScreen(
        state = state,
        moreSections = pageState.sections,
        currentTrackId = queue?.current?.id,
        clockArtwork = clockArtwork,
        isPlaying = playing,
        onPlay = { track, _ -> if (playback != null) playback.playSingle(track) else showMessage("Playback needs VLC") },
        onShortcut = { item ->
            val local = resolveShortcutPlaylist(item, playlists, playlistLinks)
            if (local != null) onOpenPlaylist(local.id) else when (item.type) {
                SpeedDialType.TRACK -> item.track?.let { track ->
                    playback?.playSingle(track)
                }
                SpeedDialType.ALBUM -> {
                    val album = item.album ?: PlaylistResult(item.id.removePrefix("album-"), item.name, item.image, item.artistQuery)
                    if (album.id.startsWith("local:")) onOpenPlaylist(album.id.removePrefix("local:")) else browse.openAlbum(album)
                }
                SpeedDialType.PLAYLIST -> Unit
                SpeedDialType.ARTIST -> browse.openArtist(Artist(id = item.id.takeIf { it.startsWith("UC") }.orEmpty(),
                    name = item.artistQuery ?: item.name, thumbnail = item.image))
                else -> Unit
            }
        },
        onAlbum = { album -> when {
            album.id.startsWith("local:") -> onOpenPlaylist(album.id.removePrefix("local:"))
            album.id.startsWith("UC") -> browse.openArtist(Artist(album.id, album.title, album.thumbnail))
            youtubePlaylists.any { it.id == album.id } -> onYouTubePlaylist(album)
            // Any YouTube playlist on Home (Listen again, mixes): open it through the signed-in
            // account, which can read private ones; it is shown, not added to the Library.
            youtubeSignedIn && (album.id.startsWith("VL") || album.id.startsWith("PL") || album.id.startsWith("RD")) ->
                onYouTubePlaylist(if (album.id.startsWith("VL")) album else album.copy(id = "VL" + album.id))
            else -> browse.openAlbum(historyAlbumIdentity(album))
        } },
        onMenu = { menuTrack.value = it },
        onAddToQueue = playback?.let { player ->
            { track ->
                player.addToQueue(track)
            }
        },
        onSearch = onNavigateToSearch,
        onSurprise = { viewModel.getRandomSurpriseTrack()?.let { playback?.playSingle(it) } },
        onChip = viewModel::toggleChip,
        onAlbumMenu = { album ->
            val local = playlists.firstOrNull { "local:${it.id}" == album.id }
            if (local != null) menuPlaylist.value = local else menuAlbum.value = album
        },
        playlistCovers = remember(playlists) {
            buildMap { playlists.forEach { put("local:${it.id}", it); put(it.id, it) } }
        },
        onShortcutMenu = { item ->
            when (item.type) {
                SpeedDialType.TRACK -> menuTrack.value = item.track
                SpeedDialType.PLAYLIST -> menuPlaylist.value = resolveShortcutPlaylist(item, playlists, playlistLinks)
                SpeedDialType.ALBUM -> {
                    val album = item.album ?: PlaylistResult(item.id.removePrefix("album-"), item.name, item.image)
                    val local = resolveShortcutPlaylist(item, playlists, playlistLinks)
                    if (local != null) menuPlaylist.value = local else menuAlbum.value = album
                }
                else -> Unit
            }
        },
        onUnpinShortcut = { viewModel.unpinFromSpeedDial(it.id) },
        shortcutCandidates = remember(playlists, collageUrls, savedArtists, familiarArtists) {
            playlists.map { p ->
                val thumb = p.coverUrl?.takeIf { it.isNotBlank() } ?: collageUrls[p.id] ?: p.tracks.firstOrNull { !it.thumbnail.isNullOrBlank() }?.thumbnail
                val album = PlaylistResult("local:${p.id}", p.title, thumb,
                    "Playlist · ${p.tracks.size} songs")
                SpeedDialItem(id = "album-${album.id}", name = p.title, type = SpeedDialType.ALBUM, image = album.thumbnail, album = album)
            } + savedArtists.map { a -> SpeedDialItem(id = a.id, name = a.name, type = SpeedDialType.ARTIST,
                image = a.thumbnail, artistQuery = a.query ?: a.name) } + familiarArtists.map { a -> SpeedDialItem(id = a.id.ifBlank { "yt:${a.name}" }, name = a.name,
                type = SpeedDialType.ARTIST, image = a.photo, artistQuery = a.name) }
        },
        onPinShortcut = { item ->
            when (item.type) {
                SpeedDialType.ALBUM -> item.album?.let { viewModel.togglePinAlbum(it) }
                SpeedDialType.ARTIST -> viewModel.togglePinArtist(Artist(item.id, item.name, item.image))
                else -> Unit
            }
        },
        findMusic = findMusic,
        onRefresh = { remote.refresh(); if (!youtubeSignedIn) viewModel.refresh() },
        youtubeConnected = youtubeSignedIn,
        newcomer = newcomer,
        onConnectYouTube = onConnectYouTube,
        quickPicks = if (personal) quickPicks.filterNot { com.auralis.music.desktop.library.DesktopBlockedArtists.blocksTrack(it, blocked) } else emptyList(),
        familiarArtists = if (personal) familiarArtists else emptyList(),
        greetingName = greetingName,
        greetingPalette = greetingPalette,
        onOpenFamiliarArtist = { a -> browse.openArtist(Artist(id = a.id, name = a.name, thumbnail = a.photo)) },
        familiarActions = FamiliarArtistActions(
            subscribed = { subscriptions.subscribed(it.id) },
            subscribeBusy = { subscriptions.busy(it.id) },
            toggleSubscribe = { a -> scope.launch { subscriptions.toggle(a.id, a.name, success).takeIf { it.isNotBlank() }?.let(showMessage) } },
            startRadio = { a -> scope.launch {
                showMessage("Starting ${a.name} radio")
                val tracks = artistRadioTracks(searchRepository, Artist(id = a.id, name = a.name, thumbnail = a.photo))
                if (tracks.isEmpty()) showMessage("Couldn't start ${a.name} radio. Try again.") else play(tracks.first(), tracks)
            } },
            isShortcut = { it.id.isNotBlank() && it.id in state.pinnedSpeedDialIds },
            toggleShortcut = { a ->
                if (a.id.isBlank()) showMessage("Couldn't find ${a.name} on YouTube Music")
                else showMessage(if (viewModel.togglePinArtist(Artist(id = a.id, name = a.name, thumbnail = a.photo)))
                    "Added ${a.name} to shortcuts" else "Removed ${a.name} from shortcuts")
            },
            share = { a ->
                if (a.id.isBlank()) showMessage("Couldn't find ${a.name} on YouTube Music")
                else platform.shareText(a.name, "https://music.youtube.com/channel/${a.id}", "Share artist")
            },
            inLibrary = { it.id.isNotBlank() && it.id in savedArtistIds },
            toggleLibrary = { a -> scope.launch {
                when {
                    a.id.isBlank() -> showMessage("Couldn't find ${a.name} on YouTube Music")
                    a.id in savedArtistIds -> { library.removeArtist(a.id); showMessage("Removed ${a.name} from your library") }
                    else -> { library.saveArtist(com.auralis.music.domain.model.SavedArtist(a.id, a.name, a.photo, a.subscribers)); showMessage("Saved ${a.name} to your library") }
                }
            } },
            block = { a ->
                com.auralis.music.desktop.library.DesktopBlockedArtists.block(a.id.ifBlank { null }, a.name)
                showMessage("Blocked ${a.name}. Unblock in Settings > Player & audio.")
            }
        ),
        favoriteIds = favoriteIds,
        onToggleFavorite = { track ->
            if (ratings != null) ratings.like(track, track.id !in favoriteIds)
            else scope.launch { library.toggleFavorite(track) }
        },
        tasteShelf = cleanTasteShelf,
        serviceShelves = remember(personal, accountFeed, familiarArtists, quickPicks, remoteState.shelves, remoteState.signedIn, blocked) {
            val waitingForHistory = personal && accountFeed.recents.isEmpty() && familiarArtists.isEmpty() && quickPicks.isEmpty()
            val publicShelves = remoteState.shelves.takeUnless { remoteState.signedIn }.orEmpty()
            val base = if (waitingForHistory) guestHomeShelves(accountFeed.shelves, publicShelves, emptyList())
                else if (personal) accountFeed.shelves else guestHomeShelves(emptyList(),
                remoteState.shelves.takeUnless { remoteState.signedIn }.orEmpty(), emptyList())
            if (blocked.isEmpty()) base else base.map { shelf ->
                shelf.copy(tracks = shelf.tracks.filterNot {
                    com.auralis.music.desktop.library.DesktopBlockedArtists.blocksTrack(it, blocked) },
                    albums = shelf.albums.filterNot { it.id.startsWith("UC") &&
                        com.auralis.music.desktop.library.DesktopBlockedArtists.blocksArtist(it.id, it.title, blocked) })
            }
        },
        serviceRecents = accountFeed.recents,
        serviceLoading = if (youtubeSignedIn || newcomer) remoteState.loading else state.isLoading,
        serviceError = if (youtubeSignedIn || newcomer) remoteState.error else null,
        libraryShelf = computedLibraryShelf,
        loadingMore = if (youtubeSignedIn || newcomer) remoteState.loadingMore else pageState.loading,
        canLoadMore = if (youtubeSignedIn || newcomer) remoteState.token != null else pageState.canLoadMore,
        loadMoreFailed = if (youtubeSignedIn || newcomer) remoteState.error != null else pageState.failed,
        onLoadMore = { scope.launch { if (youtubeSignedIn || newcomer) remote.loadMore() else paging.loadMore() } },
        recentsGrid = recentsGrid,
        onToggleRecents = {
            recentsGrid = !recentsGrid
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                preferences.putStrings(mapOf("recentsGrid" to recentsGrid.toString()))
            }
        }
    )
    HomeOptions(menuTrack) { track ->
        DesktopTrackMenu(track, library, playback, browse, viewModel, showMessage, { menuTrack.value = null })
    }
    HomeOptions(menuPlaylist) { playlist ->
        com.auralis.music.ui.library.PlaylistOptionsBottomSheet(playlist = playlist,
            onDismiss = { menuPlaylist.value = null },
            onEditPlaylist = { id, title, desc, cover -> scope.launch { library.updatePlaylist(id, title, desc, cover) } },
            onAddToQueue = { tracks -> tracks.forEach { playback?.addToQueue(it) } },
            onDeletePlaylist = { scope.launch { library.deletePlaylist(playlist.id) }; menuPlaylist.value = null })
    }
    HomeOptions(menuAlbum) { album ->
        AlbumOptionsMenu(
            album = album,
            isSingleOrEp = album.releaseType in listOf("single", "ep"),
            isFavorite = savedAlbums.any { it.id == album.id },
            userPlaylists = playlists,
            isPinned = viewModel.isAlbumPinned(album.id),
            onToggleFavorite = { scope.launch {
                if (savedAlbums.any { it.id == album.id }) library.removeAlbum(album.id)
                else library.saveAlbum(SavedAlbum(album.id, album.title, album.author.orEmpty(), album.thumbnail))
            } },
            onShuffle = { withAlbumTracks(album) { tracks -> if (tracks.isNotEmpty()) { playback?.setShuffle(true); play(tracks.random(), tracks) } } },
            onShare = { platform.shareText(album.title, "https://music.youtube.com/playlist?list=${album.id.removePrefix("VL")}", "Share album") },
            onPlayNext = { withAlbumTracks(album) { tracks -> tracks.asReversed().forEach { playback?.playNext(it) } } },
            onAddToQueue = { withAlbumTracks(album) { tracks -> tracks.forEach { playback?.addToQueue(it) } } },
            onAddToPlaylist = { playlist -> withAlbumTracks(album) { tracks -> tracks.forEach { library.addTrackToPlaylist(playlist.id, it) } } },
            onCreatePlaylistAndAdd = { title -> withAlbumTracks(album) { tracks ->
                val id = library.createPlaylist(title).id
                tracks.forEach { library.addTrackToPlaylist(id, it) }
            } },
            onPinToSpeedDial = { viewModel.togglePinAlbum(album) },
            onDownload = { withAlbumTracks(album) { tracks -> platform.downloadPlaylist(album.id.removePrefix("local:"), album.title, tracks, album.thumbnail) } },
            onViewArtist = { album.author?.let { browse.openArtist(Artist(id = "", name = it)) } },
            onDismiss = { menuAlbum.value = null }
        )
    }
}

// Read the selection here so opening a menu does not recompose the Home feed.
@Composable
private fun <T : Any> HomeOptions(selection: State<T?>, content: @Composable (T) -> Unit) {
    selection.value?.let { content(it) }
}

package com.auralis.music.windows.browse

import androidx.compose.foundation.lazy.rememberLazyListState
import com.auralis.music.windows.search.DesktopArtwork
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auralis.music.desktop.browse.BrowsePage
import com.auralis.music.desktop.browse.DesktopBrowseState
import com.auralis.music.desktop.playback.DesktopPlaybackController
import com.auralis.music.desktop.playback.VlcAudioPlayer
import com.auralis.music.ui.screens.AlbumScreen
import com.auralis.music.ui.screens.ArtistScreen
import kotlinx.coroutines.launch

/** Phone pages are built for a column; on a wide window they sit in a centred column this wide. */
val PageMaxWidth = 960.dp

/**
 * The phone's Album and Artist pages on desktop, on top of the main pages. Library actions that
 * need the desktop library (save, favourite, playlists) arrive with the Library page.
 */
@Composable
fun BrowsePages(
    browse: DesktopBrowseState,
    playback: DesktopPlaybackController?,
    onUnavailable: (String) -> Unit,
    libraryViewModel: com.auralis.music.ui.viewmodel.LibraryViewModel,
    library: com.auralis.music.domain.repository.LibraryRepository,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    // Keep the outgoing route drawable after the final pop clears the live stack.
    var lastPage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(browse.top) }
    var lastDepth by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(browse.stack.size) }
    val top = browse.top ?: lastPage ?: return
    val depthNow = browse.stack.size.takeIf { it > 0 } ?: lastDepth
    androidx.compose.runtime.SideEffect {
        lastPage = top
        lastDepth = depthNow
    }
    val back: () -> Unit = onBack ?: { browse.pop(); Unit }
    val libraryState by libraryViewModel.uiState.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val queue = playback?.queue?.collectAsState()?.value
    val state = playback?.state?.collectAsState()?.value
    val currentTrackId = queue?.current?.id
    val isPlaying = state == VlcAudioPlayer.State.PLAYING
    val play: (com.auralis.music.domain.model.Track, List<com.auralis.music.domain.model.Track>) -> Unit = { track, list ->
        if (playback != null) playback.playFrom(track, list, automatic = false) else onUnavailable("Playback needs VLC")
    }
    // A song's radio: the song, then the radio engine's picks, without blocked artists.
    val startRadio: (com.auralis.music.domain.model.Track) -> Unit = { track ->
        playback?.playSingle(track)
    }
    val reducedMotion = com.auralis.music.ui.theme.LocalReducedMotion.current
    val pageStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    // A page left by Back is gone: opening it again later starts from the top.
    var deepest by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(depthNow) }
    androidx.compose.runtime.LaunchedEffect(depthNow) {
        for (gone in depthNow + 1..deepest) pageStates.removeState(gone)
        deepest = depthNow
    }
    com.auralis.music.windows.PageHost(
        target = depthNow to top,
        // Opening slides the page in from the right; Back reverses it.
        motion = { from, to ->
            if (to.first >= from.first) com.auralis.music.windows.PageMotion.Forward
            else com.auralis.music.windows.PageMotion.Back
        },
        reduced = reducedMotion,
        modifier = modifier.fillMaxSize(),
        keyOf = { it.first },
        onChange = { com.auralis.music.windows.dev.StartupSampler.windowEventIfRequested(
            com.auralis.music.util.desktopAppDataDir(), "browse") }
    ) { (depth, page) ->
        // A page under the top keeps its scroll, so Back lands exactly where it was left.
        pageStates.SaveableStateProvider(depth) {
            val listState = rememberLazyListState()
            val title = when (page) {
                is BrowsePage.Album -> page.album.title
                is BrowsePage.Artist -> page.page.artist.name
            }
            val image = when (page) {
                is BrowsePage.Album -> page.album.thumbnail
                is BrowsePage.Artist -> page.page.artist.thumbnail ?: page.page.bannerUrl
            }
            FloatingBrowseNavigation(
                onBack = back,
                title = title,
                listState = listState,
                heroIndex = if (page is BrowsePage.Album) 1 else 0,
                artwork = { DesktopArtwork(image, Modifier.fillMaxSize(), 11.dp, null) }
            ) {
                when (page) {
                    is BrowsePage.Album -> AlbumScreen(
                        album = page.album,
                        tracks = page.tracks,
                        isLoading = page.isLoading,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        userPlaylists = libraryState.playlists,
                        favoriteTracks = libraryState.favorites,
                        savedAlbums = libraryState.savedAlbums,
                        onToggleSaveAlbum = libraryViewModel::toggleSaveAlbum,
                        onAddToPlaylist = libraryViewModel::addTrackToPlaylist,
                        onPlayNextAlbum = { page.tracks.asReversed().forEach { playback?.playNext(it) } },
                        onAddToQueueAlbum = { page.tracks.forEach { playback?.addToQueue(it) } },
                        onShuffleAlbum = { if (page.tracks.isNotEmpty()) { playback?.setShuffle(true); play(page.tracks.random(), page.tracks) } },
                        onTrackClick = play,
                        onFavoriteToggle = { track -> scope.launch { library.toggleFavorite(track) } },
                        onPlayNext = { playback?.playNext(it) },
                        onAddToQueue = { playback?.addToQueue(it) },
                        onStartRadio = startRadio,
                        onOpenArtist = browse::openArtist,
                        onBack = back,
                        showBackButton = false,
                        listState = listState,
                        loadFailed = page.loadFailed,
                        onRetry = browse::retryAlbum
                    )
                    is BrowsePage.Artist -> ArtistScreen(
                        artistPage = page.page,
                        isLoading = page.isLoading,
                        loadFailed = page.loadFailed,
                        onRetry = browse::retryArtist,
                        artistMotion = {
                            val visible by androidx.compose.runtime.remember(listState) {
                                androidx.compose.runtime.derivedStateOf { listState.firstVisibleItemIndex == 0 }
                            }
                            if (visible && !reducedMotion &&
                                !com.auralis.music.windows.LocalPageTransition.current.value &&
                                com.auralis.music.ui.components.LocalInactiveDesktopPage.current?.value != true) {
                                com.auralis.music.windows.player.rememberArtistMotion(page.page.artist.name)
                            } else null
                        },
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        userPlaylists = libraryState.playlists,
                        favoriteTracks = libraryState.favorites,
                        savedAlbums = libraryState.savedAlbums,
                        savedArtists = libraryState.savedArtists,
                        onToggleSaveAlbum = libraryViewModel::toggleSaveAlbum,
                        onToggleSubscribe = libraryViewModel::toggleSaveArtist,
                        onAddToPlaylist = libraryViewModel::addTrackToPlaylist,
                        onTrackClick = play,
                        onFavoriteToggle = { track -> scope.launch { library.toggleFavorite(track) } },
                        onPlayNext = { playback?.playNext(it) },
                        onAddToQueue = { playback?.addToQueue(it) },
                        onStartRadio = startRadio,
                        onOpenArtist = browse::openArtist,
                        onAlbumClick = { browse.openAlbum(it, fromArtist = page.page) },
                        onBack = back,
                        modifier = Modifier.fillMaxSize(),
                        showBackButton = false,
                        listState = listState
                    )
                }
            }
        }
    }
}

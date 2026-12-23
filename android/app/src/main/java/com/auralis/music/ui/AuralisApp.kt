package com.auralis.music.ui

import com.auralis.music.domain.model.inlineLyricsFor
import kotlinx.coroutines.flow.first

import com.auralis.music.R
import com.auralis.music.ui.i18n.str
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.kyant.backdrop.backdrops.layerBackdrop
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import com.auralis.music.ui.glass.underStatusBar
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import androidx.media3.common.util.UnstableApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import com.auralis.music.ui.glass.liquidGlass
import com.auralis.music.ui.components.EqualizerBars
import com.auralis.music.ui.components.MiniPlayer
import com.auralis.music.ui.components.getHighResArtworkUrl
import com.auralis.music.ui.profile.ProfileSheet
import com.auralis.music.ui.components.BottomChrome
import com.auralis.music.ui.components.LocalBottomChrome
import com.auralis.music.ui.player.MiniPlayerHeight
import com.auralis.music.ui.player.PlayerBackground
import com.auralis.music.ui.player.PlayerBackgroundStyle
import com.auralis.music.ui.player.PlayerSystemBars
import com.auralis.music.ui.player.playerNavigationBarInsets
import com.auralis.music.ui.player.playerStatusBarInsets
import com.auralis.music.ui.screens.*
import com.auralis.music.ui.theme.AuralisDuration
import com.auralis.music.ui.theme.DetailPageDurationMillis
import com.auralis.music.ui.theme.DetailArtworkMotion
import com.auralis.music.ui.theme.DetailArtworkDurationMillis
import com.auralis.music.ui.theme.DetailArtworkOverlay
import com.auralis.music.ui.theme.LocalDetailArtworkMotion
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.dynamicSurface
import com.auralis.music.ui.theme.AuralisEasing
import com.auralis.music.ui.theme.AuralisSpring
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.theme.PlayerMotion
import com.auralis.music.ui.theme.auralisFadeEnter
import com.auralis.music.ui.theme.auralisFadeExit
import com.auralis.music.ui.theme.auralisDetailBackwardExit
import com.auralis.music.ui.theme.auralisDetailForwardEnter
import com.auralis.music.ui.theme.auralisHeaderPageEnter
import com.auralis.music.ui.theme.auralisHeaderPageExit
import com.auralis.music.ui.theme.auralisPushEnter
import com.auralis.music.ui.theme.auralisPushExit
import com.auralis.music.ui.theme.auralisSheetEnter
import com.auralis.music.ui.theme.auralisSheetExit
import com.auralis.music.ui.theme.motionTween
import com.auralis.music.ui.viewmodel.*
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.launch



/** How much the selected destination icon grows. Deliberately small — this reads as weight, not bounce. */
private const val SelectedNavIconScale = 1.08f

/**
 * Bottom-bar icon with a subtle spring on selection, so the tap has a visible
 * consequence at the point of contact rather than only further up the screen.
 * The M3 pill indicator and all colours are untouched.
 */
@Composable
private fun AnimatedNavIcon(destination: AppDestination, selected: Boolean) {
    val reducedMotion = LocalReducedMotion.current
    val scale by animateFloatAsState(
        targetValue = if (selected && !reducedMotion) SelectedNavIconScale else 1f,
        animationSpec = AuralisSpring.NavIcon,
        label = "navIconScale"
    )
    Icon(
        imageVector = destination.icon,
        contentDescription = destination.label,
        modifier = if (reducedMotion) {
            Modifier
        } else {
            Modifier.graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class, ExperimentalSharedTransitionApi::class)
@Composable
fun AuralisApp(
    viewModelProvider: AppViewModelProvider,
    googleAccountSyncManager: com.auralis.music.domain.auth.GoogleAccountSyncManager? = null,
    appearanceSettings: com.auralis.music.domain.model.AppearanceSettings = com.auralis.music.domain.model.AppearanceSettings(),
    initialNavDestination: String? = null,
    modifier: Modifier = Modifier
) {
    // Only HomeViewModel is created eagerly on cold launch to display Home immediately
    val homeViewModel = remember { viewModelProvider.getHomeViewModel() }
    val homeUiState by homeViewModel.uiState.collectAsState()

    val initialDestination = remember(appearanceSettings.defaultOpenTab) {
        when (appearanceSettings.defaultOpenTab) {
            "Explore" -> AppDestination.EXPLORE
            "Library" -> AppDestination.LIBRARY
            else -> AppDestination.HOME
        }
    }
    // Saveable (as are the open player and header pages below): when Android reclaims the app in
    // the background, coming back must land where the user left, not on a fresh start.
    var currentDestination by rememberSaveable { mutableStateOf(initialDestination) }
    var detailOriginDestination by remember { mutableStateOf<AppDestination?>(null) }
    val detailArtworkMotion = remember { DetailArtworkMotion() }
    val visitedDestinations = remember { androidx.compose.runtime.mutableStateListOf(initialDestination) }
    LaunchedEffect(currentDestination) {
        if (!visitedDestinations.contains(currentDestination)) {
            visitedDestinations.add(currentDestination)
        }
    }

    // ── On-Demand ViewModels ──
    // PlayerViewModel: only initialized early if there is already an active track playing in background
    var playerViewModelState by remember {
        mutableStateOf<PlayerViewModel?>(
            if (viewModelProvider.audioPlayer.currentTrack.value != null ||
                viewModelProvider.audioPlayer.isPlaying.value ||
                viewModelProvider.audioPlayer.isBuffering.value
            ) {
                viewModelProvider.getPlayerViewModel()
            } else {
                null
            }
        )
    }
    fun obtainPlayerViewModel(): PlayerViewModel {
        val existing = playerViewModelState
        if (existing != null) return existing
        val vm = viewModelProvider.getPlayerViewModel()
        playerViewModelState = vm
        return vm
    }
    LaunchedEffect(viewModelProvider.audioPlayer) {
        viewModelProvider.audioPlayer.currentTrack.collect { track ->
            if (track != null && playerViewModelState == null) {
                playerViewModelState = viewModelProvider.getPlayerViewModel()
            }
        }
    }
    // A silent controller has no local track to trigger the lazy player above.
    // Create its presentation model when the account's remote session arrives too.
    LaunchedEffect(viewModelProvider) {
        com.auralis.music.data.connect.AuralisConnect.remote.collect { remote ->
            if (remote != null && playerViewModelState == null) {
                playerViewModelState = viewModelProvider.getPlayerViewModel()
            }
        }
    }
    // Ground-truth track from the playback singleton — used as a fallback presence check
    // when the ViewModel mirror transiently becomes null during lifecycle gaps or rapid transitions.
    val audioPlayerTrack by viewModelProvider.audioPlayer.currentTrack.collectAsState()
    val audioPlayerIsPlaying by viewModelProvider.audioPlayer.isPlaying.collectAsState()
    // The app shell reads only the fields it uses, so lyrics, buffering, duration or favourite
    // changes don't recompose the whole app: traced on a 144 Hz phone, each such change rebuilt the
    // app root (and the Home screen behind the player) in 80-90ms, several times per song change.
    // The full player, mini player and ambient screen read the complete state in their own scope.
    val playerUiStateHolder = playerViewModelState?.uiState?.collectAsState() ?: EmptyPlayerUiState
    val playerUiState by remember(playerUiStateHolder) {
        androidx.compose.runtime.derivedStateOf { playerUiStateHolder.value.appShellFields() }
    }
    val playerSettings = playerViewModelState?.playerSettings?.collectAsState()?.value ?: com.auralis.music.domain.model.PlayerSettings()
    val inlineLyricsDesign = com.auralis.music.domain.model.PlayerDesign.fromDisplayName(appearanceSettings.playerDesign)
    val inlineLyricsShown = appearanceSettings.inlineLyricsFor(inlineLyricsDesign)
    LaunchedEffect(playerViewModelState, inlineLyricsDesign, inlineLyricsShown) {
        playerViewModelState?.applyInlineLyrics(inlineLyricsDesign, inlineLyricsShown)
    }

    // SearchViewModel: only initialized when Explore tab is active or search/artist/album/recognition is used
    var searchViewModelState by remember {
        mutableStateOf<SearchViewModel?>(
            if (initialDestination == AppDestination.EXPLORE) viewModelProvider.getSearchViewModel() else null
        )
    }
    fun obtainSearchViewModel(): SearchViewModel {
        val existing = searchViewModelState
        if (existing != null) return existing
        val vm = viewModelProvider.getSearchViewModel()
        searchViewModelState = vm
        return vm
    }
    com.auralis.music.ui.ArtistPreload.request = { name -> obtainSearchViewModel().preloadArtist(name) }
    val searchUiState = searchViewModelState?.uiState?.collectAsState()?.value ?: com.auralis.music.ui.viewmodel.SearchUiState()
    val recognitionState = searchViewModelState?.recognitionState?.collectAsState()?.value ?: com.auralis.music.domain.recognition.RecognitionState()
    val recognitionHistory = searchViewModelState?.recognitionHistory?.collectAsState()?.value ?: emptyList()

    // LibraryViewModel: only initialized when Library tab is active or playlist actions are used
    var libraryViewModelState by remember {
        mutableStateOf<LibraryViewModel?>(
            if (initialDestination == AppDestination.LIBRARY) viewModelProvider.getLibraryViewModel() else null
        )
    }
    fun obtainLibraryViewModel(): LibraryViewModel {
        val existing = libraryViewModelState
        if (existing != null) return existing
        val vm = viewModelProvider.getLibraryViewModel()
        libraryViewModelState = vm
        return vm
    }
    val libraryUiState = libraryViewModelState?.uiState?.collectAsState()?.value ?: com.auralis.music.ui.viewmodel.LibraryUiState()
    // No network: Library lists only downloads, and the pages that need YouTube Music show the offline state.
    val isOnline by com.auralis.music.data.network.ConnectivityMonitor.isOnline.collectAsState()
    val shownLibraryUiState = remember(libraryUiState, isOnline) {
        if (isOnline) libraryUiState else com.auralis.music.ui.viewmodel.OfflineLibrary.filter(libraryUiState)
    }

    // ListenTogetherViewModel: only initialized when Listen Together feature is opened
    var listenTogetherViewModelState by remember {
        mutableStateOf<ListenTogetherViewModel?>(viewModelProvider.existingListenTogetherViewModel())
    }
    fun obtainListenTogetherViewModel(): ListenTogetherViewModel {
        val existing = listenTogetherViewModelState
        if (existing != null) return existing
        val vm = viewModelProvider.getListenTogetherViewModel()
        listenTogetherViewModelState = vm
        return vm
    }
    val listenTogetherUiState = listenTogetherViewModelState?.uiState?.collectAsState()?.value ?: com.auralis.music.ui.viewmodel.ListenTogetherUiState()

    // Auth-related state: does not block first frame
    val isFirebaseUserActive = try {
        val fbUser = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
        fbUser != null && !fbUser.isAnonymous
    } catch (_: Exception) { false }
    val isGoogleUserConnected = googleAccountSyncManager?.userProfile?.value?.isGoogleConnected == true &&
            googleAccountSyncManager.userProfile.value.uid.isNotBlank()
    val isInitialLoggedIn = isFirebaseUserActive || isGoogleUserConnected

    var authViewModelState by remember {
        mutableStateOf<AuthViewModel?>(
            if (!isInitialLoggedIn) viewModelProvider.getAuthViewModel() else null
        )
    }
    fun obtainAuthViewModel(): AuthViewModel {
        val existing = authViewModelState
        if (existing != null) return existing
        val vm = viewModelProvider.getAuthViewModel()
        authViewModelState = vm
        return vm
    }
    val authUiState = authViewModelState?.uiState?.collectAsState()?.value ?: com.auralis.music.ui.viewmodel.AuthUiState()

    // StatsViewModel: only initialized when Stats screen is opened
    var statsViewModelState by remember {
        mutableStateOf<StatsViewModel?>(null)
    }
    fun obtainStatsViewModel(): StatsViewModel {
        val existing = statsViewModelState
        if (existing != null) return existing
        val vm = viewModelProvider.getStatsViewModel()
        statsViewModelState = vm
        return vm
    }

    LaunchedEffect(currentDestination) {
        when (currentDestination) {
            AppDestination.EXPLORE -> obtainSearchViewModel()
            AppDestination.LIBRARY -> obtainLibraryViewModel()
            else -> Unit
        }
    }

    var showUpdaterFromNav by remember { mutableStateOf(initialNavDestination == "updater") }
    var startUpdateFromOffer by remember { mutableStateOf(false) }
    LaunchedEffect(initialNavDestination) {
        if (initialNavDestination == "updater") {
            showUpdaterFromNav = true
        }
    }
    val coroutineScope = rememberCoroutineScope()
    var artistRadioJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var hasAppliedDefaultTab by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(appearanceSettings.defaultOpenTab) {
        val target = when (appearanceSettings.defaultOpenTab) {
            "Explore" -> AppDestination.EXPLORE
            "Library" -> AppDestination.LIBRARY
            else -> AppDestination.HOME
        }
        if (!hasAppliedDefaultTab) {
            currentDestination = target
            hasAppliedDefaultTab = true
        }
    }

    var isNowPlayingOpen by rememberSaveable { mutableStateOf(false) }
    // A restored open player starts open, not sliding up from the mini player.
    val playerSheetProgress = remember { Animatable(if (isNowPlayingOpen) 1f else 0f) }
    // The Spotify Canvas starts only once the sheet is fully open, and stays until it is fully down.
    // Measured on the release build: creating its video player and animating its blur inside the
    // slide made nearly every opening frame miss its deadline (RenderThread 20-70 ms a frame).
    var playerCanvasArmed by remember { mutableStateOf(isNowPlayingOpen) }
    LaunchedEffect(playerSheetProgress) {
        snapshotFlow { playerSheetProgress.value }.collect { p ->
            if (p >= 0.999f) playerCanvasArmed = true else if (p <= 0f) playerCanvasArmed = false
        }
    }
    val classicPlayerSlide = inlineLyricsDesign == com.auralis.music.domain.model.PlayerDesign.OLD
    val immersivePlayerMorph = com.auralis.music.domain.model.PlayerDesign.fromDisplayName(appearanceSettings.playerDesign) ==
        com.auralis.music.domain.model.PlayerDesign.IMMERSIVE
    // The window flag, not View.keepScreenOn: some phones (seen on a Moto) ignored the view
    // setting. "Playing" comes from the audio player itself, which the screen's copy can lag.
    val keepAwakeActivity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val keepPlayerAwake = playerSettings.keepScreenOn && isNowPlayingOpen && (playerUiState.isPlaying || audioPlayerIsPlaying)
    DisposableEffect(keepAwakeActivity, keepPlayerAwake) {
        val window = keepAwakeActivity?.window
        if (keepPlayerAwake) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    val isPlayerSheetActive by remember {
        derivedStateOf { playerSheetProgress.value > 0f || isNowPlayingOpen }
    }
    val isMiniPlayerVisible by remember {
        derivedStateOf { playerSheetProgress.value < 1f || !isNowPlayingOpen }
    }
    val isFullyCollapsed by remember {
        derivedStateOf { playerSheetProgress.value == 0f }
    }
    val playerBackdropDismissEnabled by remember {
        derivedStateOf { playerSheetProgress.value > 0.10f }
    }
    val dismissOffsetY = remember { Animatable(0f) }
    var isStatsOpen by rememberSaveable { mutableStateOf(false) }
    var isWrappedOpen by rememberSaveable { mutableStateOf(false) }
    var sheetAnimationJob by remember { mutableStateOf<Job?>(null) }
    var dismissAnimationJob by remember { mutableStateOf<Job?>(null) }

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val reducedMotion = LocalReducedMotion.current

    val interfaceMotion = com.auralis.music.ui.theme.LocalInterfaceMotion.current

    val expandPlayer: () -> Unit = {
        val velocity = playerSheetProgress.velocity
        isNowPlayingOpen = true
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        sheetAnimationJob?.cancel()
        dismissAnimationJob?.cancel()
        sheetAnimationJob = coroutineScope.launch {
            if (playerSheetProgress.value == 0f && !reducedMotion) {
                withFrameNanos { }
                if (appearanceSettings.hideStatusBarOnFullscreen || appearanceSettings.hideNavigationBarInPlayer) {
                    // Give the insets request a frame before the sheet starts moving.
                    withFrameNanos { }
                }
            }
            com.auralis.music.ui.player.PlayerTransitionMotion.settleSheet(
                settleSpec = interfaceMotion.sheet,
                progress = playerSheetProgress,
                target = 1f,
                reducedMotion = reducedMotion,
                initialVelocity = velocity
            ) { isNowPlayingOpen = it }
        }
    }

    val collapsePlayer: () -> Unit = {
        val velocity = playerSheetProgress.velocity
        sheetAnimationJob?.cancel()
        dismissAnimationJob?.cancel()
        sheetAnimationJob = coroutineScope.launch {
            com.auralis.music.ui.player.PlayerTransitionMotion.settleSheet(
                settleSpec = interfaceMotion.sheet,
                progress = playerSheetProgress,
                target = 0f,
                reducedMotion = reducedMotion,
                initialVelocity = velocity
            ) { isNowPlayingOpen = it }
        }
    }

    // After the app is reclaimed in the background the player can be restored open before the
    // saved queue has reloaded, so give the track a moment to arrive before closing for lack of one.
    var hasSeenTrack by remember { mutableStateOf(false) }
    LaunchedEffect(playerUiState.currentTrack) {
        if (playerUiState.currentTrack != null) {
            hasSeenTrack = true
        } else {
            if (!hasSeenTrack && isNowPlayingOpen) kotlinx.coroutines.delay(4_000L)
            sheetAnimationJob?.cancel()
            dismissAnimationJob?.cancel()
            playerSheetProgress.snapTo(0f)
            dismissOffsetY.snapTo(0f)
            isNowPlayingOpen = false
        }
    }

    LaunchedEffect(isNowPlayingOpen) {
        if (isNowPlayingOpen) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    LaunchedEffect(currentDestination) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    var isListenTogetherOpen by rememberSaveable { mutableStateOf(false) }
    var showListenTogetherPopup by rememberSaveable { mutableStateOf(false) }
    var isProfileOpen by rememberSaveable { mutableStateOf(false) }
    var isHistoryOpen by rememberSaveable { mutableStateOf(false) }
    var showMiniPlayerTrackOptions by remember { mutableStateOf(false) }
    // The credited artists of a multi-artist credit someone tapped, for the "Choose artist" picker.
    var artistChoices by remember { mutableStateOf<List<com.auralis.music.domain.model.Artist>>(emptyList()) }
    // Normalized credit -> the channel named exactly that (null = a real multi-artist credit).
    val wholeCreditArtists = remember { mutableMapOf<String, com.auralis.music.domain.model.Artist?>() }
    var isAmbientOpen by rememberSaveable { mutableStateOf(false) }
    var isExternalCreatePlaylistOpen by remember { mutableStateOf(false) }
    var isHomeMenuOpen by remember { mutableStateOf(false) }

    fun navigateToDestination(dest: AppDestination) {
        if (currentDestination == dest) {
            // Re-tapping current tab: pop any nested detail to root
            if (dest == AppDestination.EXPLORE) {
                if (searchUiState.detailStack.isNotEmpty() || searchUiState.selectedArtistPage != null || searchUiState.selectedAlbum != null) {
                    searchViewModelState?.clearSearch()
                }
            } else if (dest == AppDestination.LIBRARY) {
                if (libraryUiState.selectedPlaylist != null || libraryUiState.selectedSmartCollection != null) {
                    libraryViewModelState?.selectPlaylist(null)
                    libraryViewModelState?.closeSmartCollection()
                }
            }
        } else {
            currentDestination = dest
        }
        isHomeMenuOpen = false
        isHistoryOpen = false
        isProfileOpen = false
        isListenTogetherOpen = false
        showListenTogetherPopup = false
        isStatsOpen = false
        isWrappedOpen = false
        searchViewModelState?.closeRecognitionModal()
    }

    fun openArtistDetail(input: com.auralis.music.domain.model.Artist) {
        // A name YouTube linked on a song opens that channel directly, never a name search's guess.
        val artist = com.auralis.music.data.network.ArtistChannels.resolve(input)
        // A song credit like "benny blanco & Juice WRLD" is several artists: let the user pick one
        // instead of opening whichever channel a search for the whole credit finds.
        if (!artist.id.startsWith("UC")) {
            val credits = com.auralis.music.domain.recommendations.SimilarSeedPlanner.splitArtistCredit(artist.name)
            if (credits.size > 1) {
                // "She & Him" and "Tyler, The Creator" are one artist, not a collab: when a channel
                // carries the whole credit, open it directly. Only real collabs get the chooser.
                val key = com.auralis.music.domain.search.SearchQueryMatcher.normalize(artist.name)
                coroutineScope.launch {
                    val whole = if (wholeCreditArtists.containsKey(key)) wholeCreditArtists[key] else try {
                        kotlinx.coroutines.withTimeoutOrNull(3_000L) {
                            viewModelProvider.searchRepository.searchArtists(artist.name)
                        }?.let { results ->
                            // Only remember completed searches; a timeout may just be a slow network.
                            results.firstOrNull {
                                it.id.startsWith("UC") &&
                                    com.auralis.music.domain.search.SearchQueryMatcher.normalize(it.name) == key
                            }.also { wholeCreditArtists[key] = it }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
                    if (whole != null) openArtistDetail(whole)
                    else artistChoices = credits.map { com.auralis.music.domain.model.Artist(id = "", name = it) }
                }
                return
            }
        }
        val alreadyInDetail = currentDestination == AppDestination.EXPLORE && searchUiState.detailStack.isNotEmpty()
        if (detailOriginDestination == null && currentDestination != AppDestination.EXPLORE) {
            detailOriginDestination = currentDestination
        }
        obtainSearchViewModel().openArtist(artist, resetStack = !alreadyInDetail)
        navigateToDestination(AppDestination.EXPLORE)
    }

    fun openAlbumDetail(album: com.auralis.music.domain.model.PlaylistResult) {
        val alreadyInDetail = currentDestination == AppDestination.EXPLORE && searchUiState.detailStack.isNotEmpty()
        if (detailOriginDestination == null && currentDestination != AppDestination.EXPLORE) {
            detailOriginDestination = currentDestination
        }
        obtainSearchViewModel().openAlbum(album, resetStack = !alreadyInDetail)
        navigateToDestination(AppDestination.EXPLORE)
    }

    val handleCloseDetail: () -> Unit = {
        val current = searchViewModelState?.uiState?.value
        if (!reducedMotion) detailArtworkMotion.close(current?.detailStack?.lastOrNull()?.key)
        searchViewModelState?.popDetail()
        val remaining = searchViewModelState?.uiState?.value?.detailStack?.size ?: 0
        if (remaining <= 0 && detailOriginDestination != null) {
            val origin = detailOriginDestination
            detailOriginDestination = null
            if (origin != null && origin != AppDestination.EXPLORE) {
                currentDestination = origin
            }
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    var syncPlaylistId by remember { mutableStateOf<String?>(null) }
    val playlistSync = remember(viewModelProvider.libraryRepository) {
        com.auralis.music.data.playlistsync.AndroidPlaylistSync.create(context, viewModelProvider.libraryRepository)
    }
    LaunchedEffect(playlistSync) { playlistSync.start(coroutineScope) }
    LaunchedEffect(playlistSync) {
        // Shown under "Added to playlist": the song is saved here, but the service doesn't have it.
        playlistSync.auralisOnlyAdded.collect { notice ->
            val service = notice.service.label
            com.auralis.music.ui.components.AppPillManager.showNote(
                if (notice.songs.size == 1) "\u201C${notice.songs.single()}\u201D is saved in Auralis only \u2014 it isn't on $service"
                else "${notice.songs.size} songs are saved in Auralis only \u2014 they aren't on $service"
            )
        }
    }
    var playlistCreationRequest by remember { mutableStateOf<com.auralis.music.ui.library.PlaylistCreationRequest?>(null) }
    val importSyncChoice = remember { com.auralis.music.ui.library.ImportSyncChoice() }
    SideEffect {
        importSyncChoice.changed = { libraryViewModelState?.syncOnImport = it }
        libraryViewModelState?.let { vm ->
            vm.syncOnImport = importSyncChoice.enabled
            vm.onPlaylistImported = { id ->
                try { playlistSync.enable(id) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: com.auralis.music.data.playlistsync.PlaylistNotInAccountException) {
                    com.auralis.music.ui.components.AppPillManager.showPill("Imported. ${e.message}", durationMs = 5500L)
                }
                catch (e: Exception) { com.auralis.music.ui.components.AppPillManager.showPill("Imported. Sync could not start: ${e.message}") }
            }
        }
    }

    // ── Dedicated Background Audio Engine Host ──
    val needsWebView by (playerViewModelState?.getAudioPlayer()?.needsWebView?.collectAsState()
        ?: remember { mutableStateOf(false) })
    val webViewGeneration by (playerViewModelState?.getAudioPlayer()?.youTubeEngine?.rendererGeneration?.collectAsState()
        ?: remember { mutableStateOf(0) })
    if (needsWebView) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(-1f)
        ) {
            // A lost renderer means a new WebView, which only a new factory run can attach.
            androidx.compose.runtime.key(webViewGeneration) {
                AndroidView(
                    factory = { ctx ->
                        playerViewModelState?.getAudioPlayer()?.getOrCreateWebView(ctx) ?: android.view.View(ctx)
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    // Resolve Activity context for Credential Manager and OAuth popups
    fun android.content.Context.findActivity(): android.app.Activity? {
        var cur = this
        while (cur is android.content.ContextWrapper) {
            if (cur is android.app.Activity) return cur
            cur = cur.baseContext
        }
        return null
    }

    if (isPlayerSheetActive) {
        PlayerSystemBars(
            window = context.findActivity()?.window,
            hideStatusBar = appearanceSettings.hideStatusBarOnFullscreen,
            hideNavigationBar = appearanceSettings.hideNavigationBarInPlayer
        )
    }

    val isUserLoggedIn = isFirebaseUserActive || (authUiState.profile.isGoogleConnected && authUiState.profile.uid.isNotBlank())
    val onboarding by com.auralis.music.data.datastore.OnboardingStore.state.collectAsState()
    val isAppUnlocked = isUserLoggedIn
    val onboardingUid = if (isUserLoggedIn) authUiState.profile.uid.ifBlank {
        try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty() } catch (_: Exception) { "" }
    } else ""
    LaunchedEffect(onboardingUid) {
        if (onboarding.accountId != onboardingUid) com.auralis.music.data.datastore.OnboardingStore.bindAccount(onboardingUid)
    }
    var onboardingHasData by remember(onboardingUid) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(onboardingUid, onboarding.accountId, isAppUnlocked, authUiState.isSyncing, onboarding.pickerDone, onboarding.isNewAccount) {
        if (!isAppUnlocked || onboarding.pickerDone || (isUserLoggedIn && authUiState.isSyncing) || onboarding.accountId != onboardingUid) {
            onboardingHasData = null
            if (isAppUnlocked && onboarding.pickerDone && !authUiState.isSyncing && onboarding.accountId == onboardingUid) {
                homeViewModel.loadHomeData()
            }
        } else {
            // Never borrow the previous listener's local history for a newly created account.
            onboardingHasData = !onboarding.isNewAccount && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                viewModelProvider.historyRepository.getHistory().first().isNotEmpty() ||
                    viewModelProvider.historyRepository.getTopPlayedTracks().first().isNotEmpty() ||
                    com.auralis.music.data.local.AuralisDatabase.getInstance(context)
                        .playbackEventDao().getEventCount() > 0
            }
            if (onboardingHasData == true &&
                com.auralis.music.data.datastore.OnboardingStore.state.value.accountId == onboardingUid) {
                com.auralis.music.data.datastore.OnboardingStore.skipPicker()
            } else if (onboardingHasData == false) {
                com.auralis.music.data.datastore.OnboardingStore.requireNewcomerTour(onboardingUid)
            }
        }
    }
    LaunchedEffect(onboarding.starterVersion, onboardingUid) {
        if (onboarding.starterVersion > 0 && isAppUnlocked && onboarding.accountId == onboardingUid) homeViewModel.applyOnboardingPicks()
    }
    val onboardingStep = com.auralis.music.domain.onboarding.OnboardingFlow.step(
        onboarding.tourSeen, isAppUnlocked, onboarding.pickerDone && onboarding.accountId == onboardingUid, onboardingHasData)
    // Keeps the welcome screen mounted through its own exit animation instead of cutting to the
    // app the instant sign-in succeeds, so unlocking reads as one smooth motion. The delay here
    // matches the AnimatedVisibility exit's own duration below.
    val wantsWelcome = !isAppUnlocked && onboardingStep != com.auralis.music.domain.onboarding.OnboardingFlow.Step.TOUR
    var showWelcomeScreen by remember { mutableStateOf(wantsWelcome) }
    LaunchedEffect(isAppUnlocked, wantsWelcome) {
        if (isAppUnlocked) {
            if (showWelcomeScreen) {
                kotlinx.coroutines.delay(420L)
                showWelcomeScreen = false
            }
        } else {
            showWelcomeScreen = wantsWelcome
        }
    }

    if (showWelcomeScreen || wantsWelcome || onboardingStep == com.auralis.music.domain.onboarding.OnboardingFlow.Step.TOUR) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.dynamicBackground)) {
            if (onboardingStep == com.auralis.music.domain.onboarding.OnboardingFlow.Step.TOUR) {
                // Keep the incoming tour mounted while sign-in fades away, so its logo
                // and background animation continue without restarting at the handoff.
                androidx.compose.runtime.key(onboardingUid) {
                    com.auralis.music.ui.onboarding.AppTour(homeUiState = homeUiState) {
                        com.auralis.music.data.datastore.OnboardingStore.markTourSeen()
                    }
                }
            }
            if (showWelcomeScreen || wantsWelcome) {
                val authVM = obtainAuthViewModel()
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isAppUnlocked,
                    modifier = Modifier.fillMaxSize(),
                    enter = androidx.compose.animation.fadeIn(tween(220)),
                    exit = androidx.compose.animation.fadeOut(
                        animationSpec = tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                    ) + androidx.compose.animation.scaleOut(
                        targetScale = 1.08f,
                        animationSpec = tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                    )
                ) {
                    com.auralis.music.ui.onboarding.WelcomeScreen(
                        authUiState = authUiState,
                        onContinueWithGoogle = {
                            val act = context.findActivity()
                            if (act != null) {
                                authVM.signInWithGoogle(act)
                            } else {
                                android.widget.Toast.makeText(context, str(R.string.activity_not_found_for_google_sign_in), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSignUpWithEmail = { email, password, name ->
                            authVM.signUpWithEmail(email, password, name) {}
                        },
                        onSignInWithEmail = { email, password ->
                            authVM.signInWithEmail(email, password) {}
                        },
                        onSendPasswordReset = { email ->
                            authVM.sendPasswordResetEmail(email)
                        },
                        onDismissPasswordResetMessage = {
                            authVM.clearPasswordResetMessage()
                        }
                    )
                }
            }
        }
        return
    }

    if (onboardingStep == com.auralis.music.domain.onboarding.OnboardingFlow.Step.SETTLING) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.dynamicBackground), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    if (onboardingStep == com.auralis.music.domain.onboarding.OnboardingFlow.Step.PICK_ARTISTS) {
        com.auralis.music.ui.onboarding.ArtistPicker(viewModelProvider.searchRepository) {}
        return
    }

    val isGuestInRoom = listenTogetherUiState.activeRoom != null && !listenTogetherUiState.isHost
    // The host's room rules: a guest's play/pause/skip/seek go to the host, songs go to the room.
    val guestCanControl = isGuestInRoom && listenTogetherUiState.activeRoom?.settings?.guestsCanControlPlayback == true
    val guestCanPlaySongs = isGuestInRoom && listenTogetherUiState.activeRoom?.settings?.guestsCanPlaySongs == true
    // Swiping changes the song on the spot, so it's for rooms where guests may do that without asking.
    val guestCanSwipe = guestCanPlaySongs && listenTogetherUiState.activeRoom?.settings?.approvalApplies == false
    val guestCanAddSongs = isGuestInRoom && listenTogetherUiState.activeRoom?.settings?.guestsMayAddSongs == true
    // Tap handlers read the room's rules at the moment of the tap, not the values from when the
    // screen was last drawn: a permission the host just gave or took applies to the very next tap.
    fun liveRoomUi() = listenTogetherViewModelState?.uiState?.value
    // Queue confirmations. Outside a room: the usual toast. In a room the listener's song goes to the host
    // (or is refused) and the Listen Together view model says so with a glass pill, so no solid toast;
    // the host gets the same glass pill style.
    fun queueNotice(message: String) {
        if (com.auralis.music.data.sync.ListenTogetherManager.activeRoomCode != null) {
            listenTogetherViewModelState?.takeIf { it.uiState.value.isHost }?.showRoomNotice(message)
            return
        }
        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
    }
    fun guestNow(): Boolean = liveRoomUi()?.let { it.activeRoom != null && !it.isHost } == true
    fun guestMay(rule: (com.auralis.music.data.sync.RoomSettings) -> Boolean): Boolean =
        guestNow() && liveRoomUi()?.activeRoom?.settings?.let(rule) == true
    fun guestControlBlocked(): Boolean = guestNow() && !guestMay { it.guestsCanControlPlayback }
    /** Next/previous change the song: that follows "Guests can play songs" (or approval), not playback control. */
    fun guestSkipBlocked(): Boolean = guestNow() && !guestMay { it.guestsMayPlaySongs }
    fun notifyGuestSkipBlocked() = com.auralis.music.ui.components.AppPillManager.showPill(str(R.string.only_the_host_can_change_what_s_playing))

    /** True (and tells the user) while next/previous is locked after a song change in the room. */
    fun skipLocked(): Boolean {
        val waitMs = listenTogetherViewModelState?.trackChangeLockRemainingMs() ?: 0L
        if (waitMs <= 0L) return false
        val seconds = ((waitMs + 999L) / 1000L).coerceAtLeast(1L)
        com.auralis.music.ui.components.AppPillManager.showPill(str(R.string.song_just_changed_u2014_you_can_skip_aga, seconds))
        return true
    }

    fun notifyGuestControlBlocked() {
        com.auralis.music.ui.components.AppPillManager.showPill(str(R.string.only_the_host_can_change_what_s_playing))
    }

    /**
     * Every "play this song" tap: a host (or someone not in a room) plays it; a guest the host
     * lets control playback sends it to the host, who plays it for everyone; other guests are told
     * the host is in control.
     */
    fun playOrRequest(track: com.auralis.music.domain.model.Track?, play: () -> Unit) {
        when {
            !guestNow() -> play()
            !guestMay { it.guestsMayPlaySongs } -> notifyGuestControlBlocked()
            track == null -> Unit
            skipLocked() -> Unit
            else -> obtainListenTogetherViewModel().requestPlayTrack(track)
        }
    }


    androidx.activity.compose.BackHandler(
        // The home ••• menu handles its own back press (see the overlay), so opening it never
        // makes this root scope re-read state and recompose the whole app.
        enabled = (currentDestination == AppDestination.EXPLORE && (searchUiState.detailStack.isNotEmpty() || searchUiState.selectedArtistPage != null || searchUiState.selectedAlbum != null)) ||
                isPlayerSheetActive ||
                isHistoryOpen ||
                isStatsOpen ||
                isProfileOpen ||
                isListenTogetherOpen ||
                currentDestination != AppDestination.HOME
    ) {
        if (isPlayerSheetActive) collapsePlayer()
        else if (isStatsOpen) isStatsOpen = false
        else if (isHistoryOpen) isHistoryOpen = false
        else if (isProfileOpen) isProfileOpen = false
        else if (isListenTogetherOpen) isListenTogetherOpen = false
        else if (currentDestination == AppDestination.EXPLORE && (searchUiState.detailStack.isNotEmpty() || searchUiState.selectedArtistPage != null || searchUiState.selectedAlbum != null)) {
            handleCloseDetail()
        }
        else if (currentDestination != AppDestination.HOME) {
            val target = detailOriginDestination ?: AppDestination.HOME
            detailOriginDestination = null
            currentDestination = target
        }
    }

    // Sync guest mode with audio player. Straight to the player: the player's screen state may not
    // exist yet (fresh start, nothing played), and then a guest wasn't in guest mode at all.
    LaunchedEffect(listenTogetherUiState.activeRoom, listenTogetherUiState.isHost, playerViewModelState) {
        val isGuest = listenTogetherUiState.activeRoom != null && !listenTogetherUiState.isHost
        (playerViewModelState?.getAudioPlayer() ?: viewModelProvider.audioPlayer).setGuestListenTogether(isGuest)
    }
    // Room sync is wired up through the player's screen state, which used to appear only once a
    // song was playing. A guest joining with nothing played never got it, so the host's songs
    // never started on that phone. Being in a room is reason enough to set it up.
    LaunchedEffect(listenTogetherUiState.activeRoom != null) {
        if (listenTogetherUiState.activeRoom != null) obtainPlayerViewModel()
    }

    // Wire Listen Together Sync Callbacks
    val currentLT = listenTogetherViewModelState
    val currentPV = playerViewModelState
    if (currentLT != null && currentPV != null) {
        LaunchedEffect(currentLT, currentPV) {
            currentLT.bindGuestSync(currentPV.getAudioPlayer() ?: com.auralis.music.data.service.AuralisAudioPlayer.getInstance(context))
            currentLT.onHostPlayTrack = { track ->
                val curQueue = currentPV.uiState.value.queue
                val newQueue = if (curQueue.none { it.id == track.id }) curQueue + track else curQueue
                val index = newQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                currentPV.playTrack(track, newQueue, index)
            }
            currentLT.onHostReopenSession = { track, queue, index, positionMs ->
                currentPV.playTrack(track, queue.ifEmpty { listOf(track) }, index.coerceAtLeast(0), initialPositionMs = positionMs, preserveQueueSource = true)
            }
            // Room notices are glass pills from the Listen Together view model; no second toast here.
            currentLT.onHostAddToQueue = { track -> currentPV.addToQueue(listOf(track)) }
        }

        // Host broadcasting runs off the player state inside the ViewModel, so it keeps working
        // when the song changes from the notification, lock screen or by ending, or the app is off screen.
        LaunchedEffect(currentLT) {
            val player = currentPV.getAudioPlayer() ?: com.auralis.music.data.service.AuralisAudioPlayer.getInstance(context)
            currentLT.bindHostPlayer(player)
            currentLT.bindGuestControls(player)
            currentLT.bindConnectionMonitor(player)
            currentLT.bindGuestReadiness(player)
            currentLT.onHostGuestCommand = { command ->
                when (command.type) {
                    com.auralis.music.data.sync.GuestCommand.TOGGLE -> currentPV.togglePlayPause()
                    // Already in the asked-for state (e.g. both pressed pause at once): nothing to do.
                    com.auralis.music.data.sync.GuestCommand.PLAY -> if (!player.intendsToPlay()) currentPV.togglePlayPause()
                    com.auralis.music.data.sync.GuestCommand.PAUSE -> if (player.intendsToPlay()) currentPV.togglePlayPause()
                    com.auralis.music.data.sync.GuestCommand.NEXT -> currentPV.next()
                    com.auralis.music.data.sync.GuestCommand.PREVIOUS -> currentPV.previous()
                    com.auralis.music.data.sync.GuestCommand.SEEK -> currentPV.seekTo(command.positionMs)
                    com.auralis.music.data.sync.GuestCommand.PLAY_TRACK -> command.track?.let { currentLT.onHostPlayTrack?.invoke(it) }
                }
            }
        }
    }

    // Real room taken by the floating dock + mini player, for scrolling pages (see BottomChrome).
    // The mini player's share glides in/out with it instead of pages guessing a fixed gap.
    val hasMiniPlayer = (playerUiState.currentTrack ?: audioPlayerTrack) != null
    val miniPlayerShown = animateFloatAsState(
        targetValue = if (hasMiniPlayer) 1f else 0f,
        animationSpec = interfaceMotion.progress,
        label = "miniPlayerInset"
    )
    val dockInset = rememberUpdatedState(if (appearanceSettings.slimBottomNavigationBar) 56.dp else 68.dp)
    val miniHeight = rememberUpdatedState(com.auralis.music.ui.player.miniPlayerHeightFor(appearanceSettings.miniPlayerDesign))
    val subScreenMiniGap = rememberUpdatedState(
        if (appearanceSettings.miniPlayerDesign == "Classic mini player") 0.dp else 10.dp
    )
    // Set further down once the collapse animation exists; read lazily by the chrome below.
    val chromeCollapse = remember { arrayOfNulls<State<Float>>(1) }
    val mainBottomChrome = remember {
        // While the mini player is tucked into the minimized dock the page doesn't keep room for
        // it, so content runs down to the dock row; the room comes back as it rises again.
        BottomChrome {
            val tucked = (chromeCollapse[0]?.value ?: 0f).coerceIn(0f, 1f)
            dockInset.value + miniHeight.value * miniPlayerShown.value * (1f - tucked)
        }
    }
    // Profile / Settings / History / Stats / Listen Together hide the dock.
    val overlayBottomChrome = remember {
        BottomChrome { (miniHeight.value + subScreenMiniGap.value) * miniPlayerShown.value }
    }

    // ── Liquid glass theme ──
    // The pages are recorded into glassBackdrop (over the app background, so the glass never
    // samples transparency); the dock and mini player render it as glass. Scrolling a page down
    // minimizes the dock and tucks the mini player into the dock row.
    // Glass and Frost both work on light and dark themes; Frost swaps the lens for a flat veil.
    val glassEnabled = appearanceSettings.liquidGlass
    val frostEnabled = glassEnabled && appearanceSettings.frostGlass
    val lightGlassEnabled = glassEnabled && appearanceSettings.lightGlass
    val frostedLiquidEnabled = glassEnabled && appearanceSettings.frostedLiquidGlass
    val glassStyleFrame = rememberUpdatedState(Triple(glassEnabled, frostEnabled, lightGlassEnabled))
    // "Liquid glass" as the mini-player background style: glass on the mini player only.
    val miniPlayerSurface = com.auralis.music.ui.player.MiniPlayerBackgrounds.surface(appearanceSettings)
    val miniPlayerGlass = miniPlayerSurface == com.auralis.music.ui.player.MiniPlayerBackgrounds.Surface.LIQUID_GLASS
    // The pages are recorded for glass whenever anything is drawing it.
    val supportsGlassCapture = com.auralis.music.ui.glass.isLiquidGlassSupported()
    val recordGlassBackdrop = supportsGlassCapture && (glassEnabled || miniPlayerGlass)
    val transitionProgress = remember { Animatable(1f) }
    // Tab alpha and translation change on a graphics layer without necessarily redrawing its
    // parent. Drive both backdrop recordings from the same animation so they contain the pixels
    // currently visible behind the dock and header on every transition frame.
    val tabBackdropFrame = remember {
        androidx.compose.runtime.derivedStateOf { Triple(currentDestination, transitionProgress.value, glassStyleFrame.value) }
    }
    val glassPageBackground = MaterialTheme.dynamicBackground
    val glassBackdropDraw: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit =
        remember(glassPageBackground) {
            {
                drawRect(glassPageBackground)
                drawContent()
            }
        }
    val dockMinimize = remember { com.auralis.music.ui.glass.DockMinimizeState() }
    val glassBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop(onDraw = glassBackdropDraw)
    // Overlays drawn over the pages (Stats, Profile/Settings, History, Listen Together) get their
    // own recordings, layered on top: otherwise the glass kept showing the page underneath them.
    // A closed overlay's recording detaches and draws nothing.
    val profileGlassBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val historyGlassBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val togetherGlassBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
    val combinedGlassBackdrop = com.kyant.backdrop.backdrops.rememberCombinedBackdrop(
        glassBackdrop, profileGlassBackdrop, historyGlassBackdrop, togetherGlassBackdrop
    )
    val glassIsDark = MaterialTheme.dynamicSurface.luminance() < 0.5f
    // Designs with a compact form share the dock's scroll and layout animation.
    val collapseOnScroll = appearanceSettings.miniPlayerDesign in listOf(
        com.auralis.music.domain.model.MiniPlayerDesign.NEW.displayName,
        com.auralis.music.domain.model.MiniPlayerDesign.MATERIAL3.displayName,
        com.auralis.music.domain.model.MiniPlayerDesign.EXPANDED.displayName
    )
    val dockHiddenByOverlay = isProfileOpen || isHistoryOpen || isListenTogetherOpen || isStatsOpen
    val dockMinimized = collapseOnScroll && dockMinimize.isMinimized && hasMiniPlayer &&
        !isNowPlayingOpen && !dockHiddenByOverlay
    val dockCollapse = animateFloatAsState(
        targetValue = if (dockMinimized) 1f else 0f,
        // One monotonic spring drives the host bounds and all mini-player content.
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 1f,
            stiffness = if (appearanceSettings.miniPlayerDesign ==
                com.auralis.music.domain.model.MiniPlayerDesign.EXPANDED.displayName
            ) 260f else 400f
        ),
        label = "dockCollapse"
    )
    val anyGlassContext = remember(combinedGlassBackdrop, glassIsDark, lightGlassEnabled, frostedLiquidEnabled) {
        com.auralis.music.ui.glass.LiquidGlassContext(
            combinedGlassBackdrop, glassIsDark, dockCollapse,
            light = lightGlassEnabled, frostedLiquid = frostedLiquidEnabled
        )
    }
    // The app style: real glass, or the same recordings drawn as Frost.
    val appGlassContext = remember(anyGlassContext, frostEnabled, frostedLiquidEnabled) {
        if (frostEnabled) com.auralis.music.ui.glass.LiquidGlassContext(
            combinedGlassBackdrop, glassIsDark, dockCollapse,
            frost = true, light = lightGlassEnabled, frostedLiquid = false
        ) else anyGlassContext
    }
    val glassContext = if (glassEnabled) appGlassContext else null
    // The selected mini-player background applies in both expanded and tucked forms; its own
    // "Liquid glass" style stays real glass even when the app style is Frost.
    val miniGlassContext = if (miniPlayerGlass) anyGlassContext else null
    chromeCollapse[0] = dockCollapse
    LaunchedEffect(currentDestination, collapseOnScroll) { dockMinimize.expand() }
    LaunchedEffect(isPlayerSheetActive) { if (isPlayerSheetActive) dockMinimize.expand() }
    // These screens hide the dock, so the mini player must release its reserved side gaps
    // and expand with the same spring that drives its width, controls, and vertical position.
    LaunchedEffect(dockHiddenByOverlay) { if (dockHiddenByOverlay) dockMinimize.expand() }

    fun preparePresentationTrack(track: com.auralis.music.domain.model.Track) {
        if (track.id != (playerUiState.currentTrack ?: audioPlayerTrack)?.id) {
            playOrRequest(track) {
                val index = playerUiState.queue.indexOfFirst { it.id == track.id }
                obtainPlayerViewModel().playTrack(track,
                    if (index >= 0) playerUiState.queue else listOf(track), index.coerceAtLeast(0),
                    preserveQueueSource = index >= 0)
            }
        }
    }
    val songPresentationActions = com.auralis.music.ui.components.SongPresentationActions(
        openAmbient = { track -> preparePresentationTrack(track); obtainPlayerViewModel(); isAmbientOpen = true },
        openLyrics = { track -> preparePresentationTrack(track); obtainPlayerViewModel().showLyrics(); expandPlayer() },
        isLyricsShown = { track -> playerUiState.showInlineLyrics && playerUiState.currentTrack?.id == track.id },
        hideLyrics = { obtainPlayerViewModel().hideLyrics() },
        isNowPlaying = { track -> (playerUiState.currentTrack ?: audioPlayerTrack)?.id == track.id },
        openListenTogether = { track ->
            if ((playerUiState.currentTrack ?: audioPlayerTrack)?.id == track.id) {
                obtainListenTogetherViewModel()
                showListenTogetherPopup = true
            }
        }
    )

    // The device-wide shuffle switch every Shuffle button reads (a remote Connect session's
    // shuffle when this phone is controlling another device).
    // Read only inside derivedStateOf, so a queue change doesn't recompose the app root.
    val localQueueState = viewModelProvider.audioPlayer.queueState.collectAsState()
    val connectRemote = com.auralis.music.data.connect.AuralisConnect.remote.collectAsState()
    val shuffleOnState = remember(localQueueState, connectRemote) {
        androidx.compose.runtime.derivedStateOf { connectRemote.value?.shuffle ?: localQueueState.value.isShuffled }
    }
    val shuffleControl = remember(viewModelProvider, shuffleOnState) {
        com.auralis.music.ui.player.ShuffleControl(
            state = shuffleOnState,
            toggle = {
                if (guestControlBlocked()) notifyGuestControlBlocked()
                else viewModelProvider.audioPlayer.toggleShuffle()
            },
            turnOn = { if (!guestControlBlocked()) viewModelProvider.audioPlayer.setShuffle(true) }
        )
    }

    // One SharedTransitionLayout for the whole app: the mini-player lives in the
    // Scaffold's bottom bar and Now Playing is a sibling overlay, so the only way the
    // two can hand the artwork over is through a shared parent that outlives both.
    // Behaves like a Box (children are stacked), so the existing layering is intact.
    SharedTransitionLayout(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.dynamicBackground)
    ) {
    CompositionLocalProvider(
        LocalDetailArtworkMotion provides detailArtworkMotion,
        com.auralis.music.ui.player.LocalShuffleControl provides shuffleControl,
        com.auralis.music.ui.player.LocalPlayerModalVisualState provides remember {
            com.auralis.music.ui.player.PlayerModalVisualState()
        },
        LocalBottomChrome provides mainBottomChrome,
          com.auralis.music.ui.library.LocalPlaylistCreation provides { playlistCreationRequest = it },
          com.auralis.music.ui.library.LocalImportSyncChoice provides importSyncChoice,
        com.auralis.music.ui.library.LocalPlaylistSync provides { playlist -> syncPlaylistId = playlist.id },
        com.auralis.music.ui.library.LocalPlaylistSyncCreate provides { title -> coroutineScope.launch {
            val created = viewModelProvider.libraryRepository.createPlaylist(title)
            syncPlaylistId = created.id
        } },
        com.auralis.music.ui.components.LocalSongPresentationActions provides songPresentationActions,
        com.auralis.music.ui.glass.LocalLiquidGlass provides glassContext,
        com.auralis.music.ui.glass.LocalMiniPlayerGlass provides miniGlassContext,
        com.auralis.music.ui.player.LocalFrostedMiniPlayer provides
            (miniPlayerSurface == com.auralis.music.ui.player.MiniPlayerBackgrounds.Surface.FROSTED),
        com.auralis.music.ui.glass.LocalDockCollapse provides dockCollapse
    ) {
          playlistCreationRequest?.let { request ->
              com.auralis.music.ui.library.PlaylistCreationDialog(viewModelProvider.libraryRepository, playlistSync, request,
                  onCreated = { playlistCreationRequest = null }, onDismiss = { playlistCreationRequest = null })
          }
        syncPlaylistId?.let { id ->
            key(id) {
                val selected by remember(viewModelProvider, id) {
                    viewModelProvider.libraryRepository.getPlaylist(id)
                }.collectAsState(initial = null)
                selected?.let { playlist ->
                    com.auralis.music.ui.library.PlaylistSyncDialog(playlist, playlistSync) { syncPlaylistId = null }
                }
            }
        }
        val playerSharedScope = this
        val hazeState = remember { dev.chrisbanes.haze.HazeState() }
        // Whatever's directly under an overlay pill: the content pages normally, or the open
        // player's artwork once it's on screen (else a pill blurs the page hidden behind the
        // player and shows its colours instead of what's actually visible).
        val playerBackdropHazeState = remember { HazeState() }
        // Blur source only for the overlay pills: every layer that can be on screen behind them,
        // in drawing order (page 0, open sheet 2, player backdrop 3, player 4), so a pill blurs
        // exactly what's under it, including the open player's buttons. Separate from hazeState
        // and playerBackdropHazeState so their own effects keep blurring what they did.
        val appPill by com.auralis.music.ui.components.AppPillManager.pillState.collectAsState()
        val appNote by com.auralis.music.ui.components.AppPillManager.noteState.collectAsState()
        val pillVisibility = remember { androidx.compose.animation.core.MutableTransitionState(false) }
        val noteVisibility = remember { androidx.compose.animation.core.MutableTransitionState(false) }
        pillVisibility.targetState = appPill != null
        noteVisibility.targetState = appNote != null
        // Glass pills sample the existing glass layer. Solid pills need Haze through the last exit frame.
        val capturePills = listenTogetherUiState.pillNotification != null ||
            (glassContext == null && (appPill != null || appNote != null ||
                pillVisibility.currentState || noteVisibility.currentState || !pillVisibility.isIdle || !noteVisibility.isIdle))
        val pillHazeState = remember { HazeState() }
        fun Modifier.pillSource(zIndex: Float): Modifier =
            if (capturePills) hazeSource(pillHazeState, zIndex = zIndex) else this

        Scaffold(
            modifier = Modifier.fillMaxSize().drawWithContent {
                // The opaque Classic sheet only exposes the rounded corners at rest.
                // Resume full drawing on the first pixel of a drag.
                if (classicPlayerSlide && playerSheetProgress.value >= 1f && isNowPlayingOpen) {
                    clipRect(bottom = 28.dp.toPx()) { this@drawWithContent.drawContent() }
                } else drawContent()
            },
            containerColor = MaterialTheme.dynamicBackground,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                val isSubScreenOpen = isProfileOpen || isHistoryOpen || isListenTogetherOpen || isStatsOpen
                if (!isSubScreenOpen) {
                    // Floating Bottom Navigation Dock
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(playerNavigationBarInsets)
                            .graphicsLayer {
                                val dockProgress = playerSheetProgress.value
                                val dockAlpha = if (reducedMotion) {
                                    if (isNowPlayingOpen || dockProgress > 0f) 0f else 1f
                                } else {
                                    (1f - dockProgress * 2f).coerceIn(0f, 1f)
                                }
                                alpha = dockAlpha
                                if (!reducedMotion) {
                                    translationY = 64.dp.toPx() * dockProgress
                                }
                            }
                    ) {
                        com.auralis.music.ui.components.AuralisFloatingDock(
                            currentDestination = currentDestination,
                            hazeState = hazeState,
                            artworkUrl = playerUiState.currentTrack?.thumbnail,
                            isPlaylistDetailOpen = libraryUiState.selectedPlaylist != null || libraryUiState.selectedSmartCollection != null,
                            onDestinationClick = { destination ->
                                isHomeMenuOpen = false
                                detailOriginDestination = null
                                navigateToDestination(destination)
                            },
                            onToggleHomeMenu = {
                                isHomeMenuOpen = !isHomeMenuOpen
                            },
                            onCreatePlaylist = {
                                isExternalCreatePlaylistOpen = true
                            },
                            onExpandRequest = { dockMinimize.expand() }
                        )
                    }
                }
            }
        ) { _ ->
            com.auralis.music.ui.glass.StatusBarGlowBand(
                Modifier.fillMaxWidth().windowInsetsTopHeight(playerStatusBarInsets)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(playerStatusBarInsets)
                    .then(
                        if (collapseOnScroll) Modifier.nestedScroll(dockMinimize.connection) else Modifier
                    )
                    .then(
                        if (recordGlassBackdrop) Modifier.layerBackdrop(glassBackdrop, tabBackdropFrame) else Modifier
                    )
                    .hazeSource(state = hazeState)
                    .pillSource(0f)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Active Listen Together Banner (if connected to a room)
                    if (listenTogetherUiState.activeRoom != null) {
                        val room = listenTogetherUiState.activeRoom!!
                        // Glass, like the room's pills: a translucent tint of the page, a soft sheen and a
                        // lit edge. It sits inside the pills' blur source, so it can't blur itself.
                        val bannerShape = RoundedCornerShape(24.dp)
                        val bannerSurface = MaterialTheme.dynamicSurface
                        val bannerDark = bannerSurface.luminance() < 0.5f
                        val bannerInk = if (bannerDark) Color.White else MaterialTheme.colorScheme.onSurface
                        val bannerAccent = MaterialTheme.colorScheme.primary
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp)
                                .clip(bannerShape)
                                .background(bannerSurface.copy(alpha = if (bannerDark) 0.34f else 0.52f))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = if (bannerDark) 0.10f else 0.22f), Color.Transparent)
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    brush = Brush.verticalGradient(
                                        listOf(
                                            Color.White.copy(alpha = if (bannerDark) 0.30f else 0.55f),
                                            bannerAccent.copy(alpha = 0.18f),
                                            Color.White.copy(alpha = 0.06f)
                                        )
                                    ),
                                    shape = bannerShape
                                )
                                .clickable {
                                    obtainListenTogetherViewModel()
                                    isListenTogetherOpen = true
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(bannerAccent.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Groups, contentDescription = null, tint = bannerAccent, modifier = Modifier.size(17.dp))
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = str(R.string.room_x_x_connected, room.code, listenTogetherUiState.members.size),
                                        color = bannerInk,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            listenTogetherUiState.isHost -> str(R.string.streaming_to_room)
                                            room.settings.guestsCanControlPlayback || room.settings.guestsMayPlaySongs ->
                                                str(R.string.synced_with_host)
                                            else -> str(R.string.synced_with_host_controls_locked)
                                        },
                                        color = bannerInk.copy(alpha = 0.62f),
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                EqualizerBars(
                                    isPlaying = playerUiState.isPlaying,
                                    modifier = Modifier.size(16.dp),
                                    color = bannerAccent
                                )
                            }
                        }
                    }

                    // Main Navigation Screen Container: Instant response with hardware-accelerated slide+fade transitions
                    BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        val reducedMotion = LocalReducedMotion.current
                        val slideOffsetPx = constraints.maxWidth.toFloat() / 8f
                        val homeHeaderState = remember { com.auralis.music.ui.components.LiquidGlassHeaderPageState() }
                        val libraryHeaderState = remember { com.auralis.music.ui.components.LiquidGlassHeaderPageState() }
                        // Record the composited tabs, excluding the glass header itself. This
                        // includes both pages during their crossfade and becomes the new page as
                        // soon as it is visible, so the logo never samples an inactive tab.
                        val tabHeaderBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop(
                            onDraw = glassBackdropDraw
                        )
                        val tabHeaderGlass = remember(tabHeaderBackdrop, glassIsDark, frostEnabled, lightGlassEnabled, frostedLiquidEnabled) {
                            com.auralis.music.ui.glass.LiquidGlassContext(
                                tabHeaderBackdrop, glassIsDark, dockCollapse,
                                frost = frostEnabled, light = lightGlassEnabled, frostedLiquid = frostedLiquidEnabled
                            )
                        }

                        var previousDestination by remember { mutableStateOf(currentDestination) }
                        var activeDestination by remember { mutableStateOf(currentDestination) }
                        var transitionDirection by remember { mutableIntStateOf(1) } // +1 forward (from right), -1 backward (from left)
                        var openingDetailTab by remember { mutableStateOf(false) }
                        var artworkTabTransition by remember { mutableStateOf(false) }
                        LaunchedEffect(currentDestination) {
                            if (currentDestination != activeDestination) {
                                transitionProgress.snapTo(if (reducedMotion) 1f else 0f)
                                openingDetailTab = currentDestination == AppDestination.EXPLORE && detailOriginDestination != null
                                artworkTabTransition = detailArtworkMotion.opening != null
                                val prevIdx = AppDestinations.indexOfFirst { it == activeDestination }
                                val newIdx = AppDestinations.indexOfFirst { it == currentDestination }
                                transitionDirection = if (newIdx >= prevIdx) 1 else -1
                                previousDestination = activeDestination
                                activeDestination = currentDestination
                                if (!reducedMotion) {
                                    transitionProgress.animateTo(
                                        targetValue = 1f,
                                        animationSpec = when {
                                            artworkTabTransition -> tween(interfaceMotion.duration(DetailArtworkDurationMillis), easing = FastOutSlowInEasing)
                                            openingDetailTab -> tween(interfaceMotion.duration(DetailPageDurationMillis), easing = FastOutSlowInEasing)
                                            else -> interfaceMotion.progress
                                        }
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier.fillMaxSize().then(
                                if (glassEnabled && supportsGlassCapture) Modifier.layerBackdrop(tabHeaderBackdrop, tabBackdropFrame)
                                else Modifier
                            )
                        ) {
                        AppDestinations.forEach { destination ->
                            if (visitedDestinations.contains(destination)) {
                                val isCurrentlyActive = destination == activeDestination
                                val wasPrevious = destination == previousDestination
                                val pageOnScreen = remember(isCurrentlyActive, wasPrevious, reducedMotion) {
                                    derivedStateOf {
                                        isCurrentlyActive || (!reducedMotion && wasPrevious && transitionProgress.value < 1f)
                                    }
                                }

                                // Keep scroll and query state without drawing or hit-testing tabs
                                // that are no longer part of the transition.
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        // Include the status bar in the clipped transition layer.
                                        // Pages can then draw artwork above their safe content slot.
                                        .underStatusBar()
                                        .zIndex(if (isCurrentlyActive) 10f else 0f)
                                        .layout { measurable, constraints ->
                                            val page = measurable.measure(constraints)
                                            layout(page.width, page.height) {
                                                // Keep placement consistent with Compose lookahead.
                                                page.placeRelative(0, if (pageOnScreen.value) 0 else page.height)
                                            }
                                        }
                                        .drawWithContent { if (pageOnScreen.value) drawContent() }
                                        .graphicsLayer {
                                            // Rasterize the visible page once for the header, dock and
                                            // mini player. Each lens samples the same live frame.
                                            if (recordGlassBackdrop) {
                                                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                                            }
                                            // Read the clock in the layer phase, not composition:
                                            // shelves and lists stay out of every animation frame.
                                            val progress = transitionProgress.value
                                            val visible = isCurrentlyActive || wasPrevious
                                            alpha = when {
                                                reducedMotion -> if (isCurrentlyActive) 1f else 0f
                                                artworkTabTransition && wasPrevious -> 1f
                                                artworkTabTransition && isCurrentlyActive -> progress
                                                visible && openingDetailTab -> 1f
                                                isCurrentlyActive -> progress
                                                wasPrevious -> 1f - progress
                                                else -> 0f
                                            }
                                            translationX = when {
                                                reducedMotion || !visible -> 0f
                                                artworkTabTransition -> 0f
                                                openingDetailTab -> if (isCurrentlyActive) (1f - progress) * size.width else 0f
                                                isCurrentlyActive -> (1f - progress) * transitionDirection * slideOffsetPx
                                                else -> -progress * transitionDirection * slideOffsetPx
                                            }
                                            clip = true
                                        }
                                        // The outer content already consumes this inset; restore
                                        // its slot explicitly inside the taller transition layer.
                                        .padding(top = playerStatusBarInsets.asPaddingValues().calculateTopPadding())
                                        .then(
                                            if (!isCurrentlyActive) {
                                                Modifier.pointerInput(destination) {
                                                    awaitPointerEventScope {
                                                        while (true) {
                                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                                            event.changes.forEach { it.consume() }
                                                        }
                                                    }
                                                }
                                            } else Modifier
                                        )
                                ) {
                                    androidx.compose.runtime.CompositionLocalProvider(
                                        com.auralis.music.ui.theme.LocalPreviewMotionActive provides (pageOnScreen.value && !dockHiddenByOverlay && !isNowPlayingOpen)
                                    ) {
                                    when (destination) {
                                        AppDestination.HOME -> {
                                            HomeScreen(
                                                uiState = homeUiState,
                                                floatingHeaderState = homeHeaderState,
                                                currentTrack = playerUiState.currentTrack,
                                                currentTrackId = playerUiState.currentTrack?.id,
                                                isPlaying = playerUiState.isPlaying,
                                                userPlaylists = libraryUiState.playlists,
                                                favoriteTracks = libraryUiState.favorites,
                                                onTrackClick = { track, queue ->
                                                    android.util.Log.d("AuralisPlayback", "[AuralisApp onTrackClick] track='${track.title}' id='${track.id}' queueSize=${queue.size}")
                                                    playOrRequest(track) { obtainPlayerViewModel().playTrack(track, queue, queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)) }
                                                },
                                                onFavoriteToggle = { track -> obtainPlayerViewModel().toggleFavorite(track) },
                                                onAddToPlaylist = { plId, track -> obtainLibraryViewModel().addTrackToPlaylist(plId, track) },
                                                onCreatePlaylistAndAdd = { title, track ->
                                                    obtainLibraryViewModel().createPlaylistAndAddTrack(title, track)
                                                },
                                                onPlayNext = { track ->
                                                    if (obtainPlayerViewModel().playNext(track))
                                                        queueNotice(str(R.string.playing_next_x, track.title))
                                                },
                                                onAddToQueue = { track ->
                                                    obtainPlayerViewModel().addToQueue(listOf(track))
                                                    queueNotice(str(R.string.added_to_queue_x, track.title))
                                                },
                                                onStartRadio = { track ->
                                                    playOrRequest(track) { obtainPlayerViewModel().playTrack(track, listOf(track), 0) }
                                                },
                                                onOpenListenTogether = {
                                                    obtainListenTogetherViewModel()
                                                    isListenTogetherOpen = true
                                                },
                                                onNavigateToExplore = { navigateToDestination(AppDestination.EXPLORE) },
                                                onOpenDownloads = {
                                                    navigateToDestination(AppDestination.LIBRARY)
                                                    obtainLibraryViewModel().openSmartCollection(com.auralis.music.ui.viewmodel.SmartCollectionType.DOWNLOADED)
                                                },
                                                onMoodSelect = { mood -> homeViewModel.selectMoodFilter(mood) },
                                                onChipToggle = { chip -> homeViewModel.toggleChip(chip) },
                                                onSurpriseMe = {
                                                    if (guestNow()) {
                                                        notifyGuestControlBlocked()
                                                    } else {
                                                        val surpriseTrack = homeViewModel.getRandomSurpriseTrack()
                                                        if (surpriseTrack != null) {
                                                            obtainPlayerViewModel().playTrack(surpriseTrack, listOf(surpriseTrack), 0)
                                                        }
                                                    }
                                                },
                                                onOpenProfile = {
                                                    obtainAuthViewModel()
                                                    obtainLibraryViewModel()
                                                    isProfileOpen = true
                                                },
                                                onOpenHistory = { isHistoryOpen = true },
                                                onOpenStats = {
                                                    obtainStatsViewModel()
                                                    isStatsOpen = true
                                                },
                                                onRefresh = { homeViewModel.refresh() },
                                                onScrollStateChanged = homeViewModel::onHomeScrollChanged,
                                                // Wrapped lives above Stats (it renders only while Stats is open).
                                                onOpenWrapped = {
                                                    obtainStatsViewModel().loadWrapped()
                                                    isStatsOpen = true
                                                    isWrappedOpen = true
                                                },
                                                onArtistClick = { artist ->
                                                    openArtistDetail(artist)
                                                },
                                                onAlbumClick = { album ->
                                                    openAlbumDetail(album)
                                                },
                                                onPlaylistClick = { playlistId ->
                                                    obtainLibraryViewModel().selectPlaylist(playlistId)
                                                    navigateToDestination(AppDestination.LIBRARY)
                                                },
                                                onEditPlaylist = { id, title, desc, coverUrl ->
                                                    obtainLibraryViewModel().editPlaylist(id, title, desc, coverUrl)
                                                },
                                                onDeletePlaylist = { id -> obtainLibraryViewModel().deletePlaylist(id) },
                                                onAddPlaylistToQueue = { tracks ->
                                                    when {
                                                        guestMay { it.guestsMayAddSongs } -> tracks.forEach { obtainListenTogetherViewModel().recommendSong(it) }
                                                        guestNow() -> notifyGuestControlBlocked()
                                                        else -> obtainPlayerViewModel().addToQueue(tracks)
                                                    }
                                                },
                                                onUnpinSpeedDial = { homeViewModel.unpinFromSpeedDial(it) },
                                                savedAlbums = libraryUiState.savedAlbums,
                                                isAlbumPinned = { albumId -> homeViewModel.isAlbumPinned(albumId) },
                                                onPinAlbumToSpeedDial = { album ->
                                                    val isNowPinned = homeViewModel.togglePinAlbum(album)
                                                    val msg = if (isNowPinned) str(R.string.pinned_x_to_speed_dial, album.title) else str(R.string.unpinned_x_from_speed_dial, album.title)
                                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                                },
                                                onToggleSaveAlbum = { album ->
                                                    obtainLibraryViewModel().toggleSaveAlbum(album) {
                                                        obtainSearchViewModel().getAlbumTracks(com.auralis.music.domain.model.PlaylistResult(id = album.id, title = album.title, author = album.artist, thumbnail = album.thumbnail))
                                                    }
                                                },
                                                onShuffleAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = obtainSearchViewModel().getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            shuffleControl.shufflePlay(tracks) { first, list -> obtainPlayerViewModel().playTrack(first, list, list.indexOf(first)) }
                                                            android.widget.Toast.makeText(context, str(R.string.shuffling_x, album.title), android.widget.Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                onPlayNextAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = obtainSearchViewModel().getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            obtainPlayerViewModel().playNext(tracks)
                                                            queueNotice(str(R.string.playing_next_x, album.title))
                                                        }
                                                    }
                                                },
                                                onAddToQueueAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = obtainSearchViewModel().getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            obtainPlayerViewModel().addToQueue(tracks)
                                                            queueNotice(str(R.string.added_x_songs_to_queue, tracks.size))
                                                        }
                                                    }
                                                },
                                                onAddAlbumToPlaylist = { plId, album ->
                                                    coroutineScope.launch {
                                                        val tracks = obtainSearchViewModel().getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            obtainLibraryViewModel().addTracksToPlaylist(plId, tracks)
                                                        }
                                                    }
                                                },
                                                onCreatePlaylistAndAddAlbum = { title, album ->
                                                    val albumTitle = title.ifBlank { album.title }
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        str(R.string.adding_x_to_library, albumTitle),
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                    coroutineScope.launch {
                                                        val tracks = obtainSearchViewModel().getAlbumTracks(album)
                                                        obtainLibraryViewModel().createPlaylistAndAddTracks(
                                                            title = albumTitle,
                                                            tracks = tracks,
                                                            description = "Album by ${album.author ?: "Various Artists"}",
                                                            coverUrl = album.thumbnail
                                                        )
                                                    }
                                                },
                                                onDownloadAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = obtainSearchViewModel().getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            com.auralis.music.data.download.PlaylistDownloadCoordinator.enqueue(
                                                                context,
                                                                album.id,
                                                                album.title,
                                                                tracks,
                                                                onStarted = {
                                                                    android.widget.Toast.makeText(context, str(R.string.downloading_x_x_songs, album.title, tracks.size), android.widget.Toast.LENGTH_SHORT).show()
                                                                }
                                                            )
                                                        }
                                                    }
                                                },
                                                isInListenTogetherRoom = guestCanAddSongs,
                                                onRecommendToRoom = { trk ->
                                                    obtainListenTogetherViewModel().recommendSong(trk)
                                                    android.widget.Toast.makeText(context, str(R.string.recommended_x_to_room, trk.title), android.widget.Toast.LENGTH_SHORT).show()
                                                },
                                                isTrackPinned = { homeViewModel.isTrackPinned(it) },
                                                onPinTrackToSpeedDial = { homeViewModel.togglePinTrack(it) }
                                            )
                                        }

                                        AppDestination.EXPLORE -> if (!isOnline) {
                                            Box(
                                                modifier = Modifier.fillMaxSize().background(MaterialTheme.dynamicBackground),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                com.auralis.music.ui.components.OfflineState(onOpenDownloads = {
                                                    navigateToDestination(AppDestination.LIBRARY)
                                                    obtainLibraryViewModel().openSmartCollection(com.auralis.music.ui.viewmodel.SmartCollectionType.DOWNLOADED)
                                                })
                                            }
                                        } else {
                                            val searchVM = obtainSearchViewModel()
                                            val libVM = obtainLibraryViewModel()
                                            com.auralis.music.ui.explore.ExploreScreen(
                                                uiState = searchUiState,
                                                animateDetailNavigation = isCurrentlyActive && currentDestination == destination &&
                                                    (!openingDetailTab || transitionProgress.targetValue == 1f && !transitionProgress.isRunning),
                                                exploreChips = homeUiState.homeChips,
                                                quickPicks = homeUiState.quickPicks,
                                                topArtists = homeUiState.tasteProfile.topArtists,
                                                // Home's shelves follow Home's chip; "All" here only shows its unfiltered ones.
                                                homeSections = if (homeUiState.selectedChip == null) homeUiState.dynamicSections else emptyList(),
                                                loadChipSections = homeViewModel::sectionsForChip,
                                                onRefresh = { searchVM.refresh() },
                                                recognitionState = recognitionState,
                                                currentTrackId = playerUiState.currentTrack?.id,
                                                isPlaying = playerUiState.isPlaying,
                                                userPlaylists = libraryUiState.playlists,
                                                favoriteTracks = libraryUiState.favorites,
                                                savedArtists = libraryUiState.savedArtists,
                                                savedAlbums = libraryUiState.savedAlbums,
                                                pinnedSpeedDialIds = homeUiState.pinnedSpeedDialIds,
                                                onToggleSubscribe = { libVM.toggleSaveArtist(it) },
                                                onToggleSaveAlbum = { album ->
                                                    libVM.toggleSaveAlbum(album) {
                                                        searchVM.getAlbumTracks(com.auralis.music.domain.model.PlaylistResult(id = album.id, title = album.title, author = album.artist, thumbnail = album.thumbnail))
                                                    }
                                                },
                                                onPlayNextAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = searchVM.getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            obtainPlayerViewModel().playNext(tracks)
                                                            queueNotice(str(R.string.playing_next_x, album.title))
                                                        }
                                                    }
                                                },
                                                onAddToQueueAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = searchVM.getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            obtainPlayerViewModel().addToQueue(tracks)
                                                            queueNotice(str(R.string.added_x_songs_to_queue, tracks.size))
                                                        }
                                                    }
                                                },
                                                onShuffleAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = searchVM.getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            shuffleControl.shufflePlay(tracks) { first, list -> obtainPlayerViewModel().playTrack(first, list, list.indexOf(first)) }
                                                            android.widget.Toast.makeText(context, str(R.string.shuffling_x, album.title), android.widget.Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                },
                                                onDownloadAlbum = { album ->
                                                    coroutineScope.launch {
                                                        val tracks = searchVM.getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            com.auralis.music.data.download.PlaylistDownloadCoordinator.enqueue(
                                                                context,
                                                                album.id,
                                                                album.title,
                                                                tracks,
                                                                onStarted = {
                                                                    android.widget.Toast.makeText(context, str(R.string.downloading_x_x_songs, album.title, tracks.size), android.widget.Toast.LENGTH_SHORT).show()
                                                                }
                                                            )
                                                        }
                                                    }
                                                },
                                                isAlbumPinned = { albumId -> homeViewModel.isAlbumPinned(albumId) },
                                                onPinAlbumToSpeedDial = { album ->
                                                    val isNowPinned = homeViewModel.togglePinAlbum(album)
                                                    val msg = if (isNowPinned) str(R.string.pinned_x_to_speed_dial, album.title) else str(R.string.unpinned_x_from_speed_dial, album.title)
                                                    android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                                },
                                                onAddAlbumToPlaylist = { plId, album ->
                                                    coroutineScope.launch {
                                                        val tracks = searchVM.getAlbumTracks(album)
                                                        if (tracks.isNotEmpty()) {
                                                            libVM.addTracksToPlaylist(plId, tracks)
                                                        }
                                                    }
                                                },
                                                onCreatePlaylistAndAddAlbum = { title, album ->
                                                    val albumTitle = title.ifBlank { album.title }
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        str(R.string.adding_x_to_library, albumTitle),
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                    coroutineScope.launch {
                                                        val tracks = searchVM.getAlbumTracks(album)
                                                        libVM.createPlaylistAndAddTracks(
                                                            title = albumTitle,
                                                            tracks = tracks,
                                                            description = "Album • ${album.author ?: "Unknown Artist"}",
                                                            coverUrl = album.thumbnail,
                                                            onCreated = {
                                                                android.widget.Toast.makeText(
                                                                    context,
                                                                    str(R.string.added_album_playlist_x_to_library_x_song, albumTitle, tracks.size),
                                                                    android.widget.Toast.LENGTH_SHORT
                                                                ).show()
                                                            }
                                                        )
                                                    }
                                                },
                                                onQueryChange = { searchVM.onQueryChange(it) },
                                                onSearch = { searchVM.performSearch(it) },
                                                onClearSearch = { searchVM.clearSearch() },
                                                onTrackClick = { track, list ->
                                                    playOrRequest(track) {
                                                    obtainPlayerViewModel().playTrack(
                                                        track = track,
                                                        newQueue = if (list.isNotEmpty()) list else listOf(track),
                                                        startIndex = if (list.isNotEmpty()) list.indexOfFirst { it.id == track.id }.coerceAtLeast(0) else 0
                                                    )
                                                }
                                                },
                                                onFavoriteToggle = { track -> obtainPlayerViewModel().toggleFavorite(track) },
                                                onAddToPlaylist = { plId, track -> libVM.addTrackToPlaylist(plId, track) },
                                                onCreatePlaylistAndAdd = { title, track ->
                                                    libVM.createPlaylistAndAddTrack(title, track)
                                                },
                                                onPlayNext = { track ->
                                                    if (obtainPlayerViewModel().playNext(track))
                                                        queueNotice(str(R.string.playing_next_x, track.title))
                                                },
                                                onAddToQueue = { track ->
                                                    obtainPlayerViewModel().addToQueue(listOf(track))
                                                    queueNotice(str(R.string.added_to_queue_x, track.title))
                                                },
                                                onStartRadio = { track ->
                                                    playOrRequest(track) { obtainPlayerViewModel().playTrack(track, listOf(track), 0) }
                                                },
                                                onStartArtistRadio = { affinity ->
                                                    if (guestNow()) {
                                                        queueNotice(str(R.string.artist_radio_host_only))
                                                    } else {
                                                        artistRadioJob?.cancel()
                                                        val player = obtainPlayerViewModel()
                                                        val previousTrackId = player.uiState.value.currentTrack?.id
                                                        artistRadioJob = coroutineScope.launch {
                                                            val songs = searchVM.artistRadioTracks(
                                                                affinity.artistName, affinity.sampleTrack,
                                                                homeUiState.recentTracks.map { it.track }
                                                            )
                                                            if (player.uiState.value.currentTrack?.id != previousTrackId || guestNow()) return@launch
                                                            if (songs.isEmpty()) {
                                                                queueNotice(str(R.string.no_songs_found_for_this_artist))
                                                            } else {
                                                                player.playTrack(songs.first(), songs, sourcePlaylistTitle = affinity.artistName,
                                                                    isUserQueue = true, allowAutoplay = false)
                                                            }
                                                        }
                                                    }
                                                },
                                                onRemoveRecentQuery = { searchVM.removeRecentQuery(it) },
                                                onClearRecentQueries = { searchVM.clearSearchHistory() },
                                                recentlyPlayed = remember(homeUiState.recentTracks) { homeUiState.recentTracks.map { it.track } },
                                                onOpenRecognition = { searchVM.openRecognitionModal(it) },
                                                onCloseRecognition = { searchVM.closeRecognitionModal() },
                                                onModeSelect = { searchVM.setRecognitionMode(it) },
                                                onStartListening = { searchVM.startListening() },
                                                onStopListening = { searchVM.stopListening() },
                                                onOpenArtist = { searchVM.openArtist(it) },
                                                onCloseArtist = handleCloseDetail,
                                                onOpenAlbum = { searchVM.openAlbum(it) },
                                                onCloseAlbum = handleCloseDetail,
                                                onAlbumClick = { album ->
                                                    searchVM.openAlbum(album)
                                                },
                                                onBack = {
                                                    val target = detailOriginDestination ?: AppDestination.HOME
                                                    detailOriginDestination = null
                                                    currentDestination = target
                                                },
                                                isInListenTogetherRoom = guestCanAddSongs,
                                                onRecommendToRoom = { trk ->
                                                    obtainListenTogetherViewModel().recommendSong(trk)
                                                    android.widget.Toast.makeText(context, str(R.string.recommended_x_to_room, trk.title), android.widget.Toast.LENGTH_SHORT).show()
                                                },
                                                isTrackPinned = { homeViewModel.isTrackPinned(it) },
                                                onPinTrackToSpeedDial = { homeViewModel.togglePinTrack(it) }
                                            )
                                        }

                                        AppDestination.LIBRARY -> {
                                            val libVM = obtainLibraryViewModel()
                                            LibraryScreen(
                                                uiState = shownLibraryUiState,
                                                animateDetailNavigation = isCurrentlyActive && currentDestination == destination &&
                                                    (!openingDetailTab || transitionProgress.targetValue == 1f && !transitionProgress.isRunning),
                                                isOffline = !isOnline,
                                                floatingHeaderState = libraryHeaderState,
                                                onRefresh = { libVM.refresh() },
                                                currentTrackId = playerUiState.currentTrack?.id,
                                                isPlaying = playerUiState.isPlaying,
                                                userName = authUiState.profile.displayName.ifBlank { "You" },
                                                userAvatarUrl = authUiState.profile.avatarUrl,
                                                onFilterSelect = { libVM.setFilter(it) },
                                                onCreatePlaylist = { libVM.createPlaylist(it) },
                                                onDeletePlaylist = { libVM.deletePlaylist(it) },
                                                onPlaylistSelect = { libVM.selectPlaylist(it?.id, it) },
                                                onTrackClick = { track, queue, _ ->
                                                    playOrRequest(track) {
                                                    obtainPlayerViewModel().playTrack(
                                                        track = track,
                                                        newQueue = queue,
                                                        startIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0),
                                                        sourcePlaylistTitle = libraryUiState.selectedPlaylist?.title,
                                                        sourcePlaylistId = libraryUiState.selectedPlaylist?.id
                                                    )
                                                }
                                                },
                                                onFavoriteToggle = { track -> obtainPlayerViewModel().toggleFavorite(track) },
                                                onAddToPlaylist = { plId, track -> libVM.addTrackToPlaylist(plId, track) },
                                                onRemoveFromPlaylist = { plId, trackId ->
                                                    libVM.removeTrackFromPlaylist(plId, trackId)
                                                },
                                                onImportYouTubePlaylist = { libVM.importYouTubePlaylist(it) },
                                                onImportSpotifyPlaylist = { libVM.importSpotifyPlaylist(it) },
                                                onExportBackup = suspend { libVM.exportLibraryJson() },
                                                onImportBackup = { libVM.importLibraryJson(it) },
                                                onSmartCollectionClick = { libVM.openSmartCollection(it) },
                                                onCloseSmartCollection = { libVM.closeSmartCollection() },
                                                onDeletePlaylistJob = { jobId -> libVM.removePlaylistDownloads(context, jobId) },
                                                onRetryPlaylistJob = { jobId -> libVM.retryPlaylistDownload(context, jobId) },
                                                onSortChange = { libVM.setSortOrder(it) },
                                                onToggleGridView = { libVM.toggleGridView() },
                                                onOpenHistory = { isHistoryOpen = true },
                                                onOpenListenTogether = {
                                                    obtainListenTogetherViewModel()
                                                    isListenTogetherOpen = true
                                                },
                                                onOpenProfile = {
                                                    obtainAuthViewModel()
                                                    obtainLibraryViewModel()
                                                    isProfileOpen = true
                                                },
                                                onSyncPlaylist = { pl -> libVM.syncPlaylist(pl) },
                                                onEditPlaylist = { id, title, desc, coverUrl -> libVM.editPlaylist(id, title, desc, coverUrl) },
                                                onAddToQueue = { tracks ->
                                                    when {
                                                        guestMay { it.guestsMayAddSongs } -> tracks.forEach { obtainListenTogetherViewModel().recommendSong(it) }
                                                        guestNow() -> notifyGuestControlBlocked()
                                                        else -> obtainPlayerViewModel().addToQueue(tracks)
                                                    }
                                                },
                                                onPlayNext = { track ->
                                                    if (obtainPlayerViewModel().playNext(track))
                                                        queueNotice(str(R.string.playing_next_x, track.title))
                                                },
                                                onAddToQueueTrack = { track ->
                                                    obtainPlayerViewModel().addToQueue(listOf(track))
                                                    queueNotice(str(R.string.added_to_queue_x, track.title))
                                                },
                                                onStartRadio = { track ->
                                                    playOrRequest(track) { obtainPlayerViewModel().playTrack(track, listOf(track), 0) }
                                                },
                                                onOpenArtist = { artist ->
                                                    openArtistDetail(artist)
                                                },
                                                onOpenAlbum = { album ->
                                                    openAlbumDetail(album)
                                                },
                                                isInListenTogetherRoom = guestCanAddSongs,
                                                onRecommendToRoom = { trk ->
                                                    obtainListenTogetherViewModel().recommendSong(trk)
                                                    android.widget.Toast.makeText(context, str(R.string.recommended_x_to_room, trk.title), android.widget.Toast.LENGTH_SHORT).show()
                                                },
                                                onReorderPlaylistTracks = { plId, from, to ->
                                                    libVM.reorderPlaylistTracks(plId, from, to)
                                                },
                                                onSetPlaylistOrder = { plId, tracks ->
                                                    libVM.setPlaylistTrackOrder(plId, tracks)
                                                },
                                                isExternalCreateDialogOpen = isExternalCreatePlaylistOpen,
                                                onCloseExternalCreateDialog = { isExternalCreatePlaylistOpen = false },
                                                isTrackPinned = { homeViewModel.isTrackPinned(it) },
                                                onPinTrackToSpeedDial = { homeViewModel.togglePinTrack(it) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                        }
                        // Keep one glass surface stationary while its page content transitions.
                        val headerPage = when (currentDestination) {
                            AppDestination.HOME -> homeHeaderState.takeUnless { frostEnabled }
                            AppDestination.LIBRARY -> libraryHeaderState
                            else -> null
                        }
                        val libraryHeaderVisible = libraryUiState.selectedPlaylist == null &&
                            libraryUiState.selectedSmartCollection != com.auralis.music.ui.viewmodel.SmartCollectionType.DOWNLOADED
                        // It fades in once the page it replaces has left, not on top of that page.
                        if (glassEnabled && headerPage != null) DeferredVisibility(
                            visible = { currentDestination != AppDestination.LIBRARY || libraryHeaderVisible },
                            enter = fadeIn(tween(160, delayMillis = 170)),
                            exit = fadeOut(tween(90)),
                            modifier = Modifier.align(Alignment.TopCenter).zIndex(20f)
                        ) {
                            com.auralis.music.ui.components.LiquidGlassPageHeader(
                                glass = tabHeaderGlass,
                                onLogoClick = { headerPage.scrollToTop() },
                                onOpenProfile = {
                                    obtainAuthViewModel()
                                    obtainLibraryViewModel()
                                    isProfileOpen = true
                                },
                                onOpenHistory = { isHistoryOpen = true },
                                onOpenListenTogether = {
                                    obtainListenTogetherViewModel()
                                    isListenTogetherOpen = true
                                },
                                onOpenStats = if (currentDestination == AppDestination.HOME) ({
                                    obtainStatsViewModel()
                                    isStatsOpen = true
                                }) else null,
                                // Shut while a page opened from it covers the tab, so it can't show through that page's fade.
                                collapsed = isProfileOpen || isHistoryOpen || isListenTogetherOpen || isStatsOpen
                            )
                        }
                        DetailArtworkOverlay(Modifier.matchParentSize().zIndex(21f))
                    }
                }
            }
        }

        @Composable
        fun ListenTogetherContent(isPopup: Boolean = false, onDismiss: () -> Unit) {
                val ltVM = obtainListenTogetherViewModel()
                ListenTogetherSheet(
                    uiState = listenTogetherUiState,
                    currentTrack = playerUiState.currentTrack ?: audioPlayerTrack,
                    isPlaying = playerUiState.isPlaying,
                    queue = playerUiState.queue,
                    playbackPositionMs = playerUiState.playbackPositionMs,
                    onNameChange = { ltVM.setDisplayName(it) },
                    onCreateRoom = { trk, q, playing, pos ->
                        val startIndex = com.auralis.music.data.sync.ListenTogetherSyncMath.resolveQueueIndex(q, playerUiState.currentIndex, trk?.id.orEmpty())
                        ltVM.createRoom(trk, q, startIndex, playing, pos)
                    },
                    onJoinRoom = { code ->
                        ltVM.joinRoom(code)
                    },
                    onLeaveRoom = {
                        ltVM.leaveRoom()
                    },
                    onSearchRecommendations = { query ->
                        ltVM.searchRecommendations(query)
                    },
                    onClearRecommendationSearch = {
                        ltVM.clearRecommendationSearch()
                    },
                    onRecommendSong = { trk, note ->
                        ltVM.recommendSong(trk, note)
                    },
                    onUpvoteRecommendation = { recId ->
                        ltVM.upvoteRecommendation(recId)
                    },
                    onDismissRecommendation = { recId ->
                        ltVM.dismissRecommendation(recId)
                    },
                    onPlayRecommendationNow = { rec ->
                        ltVM.playRecommendationNow(rec)
                    },
                    onAddRecommendationToQueue = { rec ->
                        ltVM.addRecommendationToQueue(rec)
                    },
                    onDeclineRecommendation = { rec -> ltVM.declineRecommendation(rec) },
                    onHostSettingsChange = { ltVM.updateHostSettings(it) },
                    onDismiss = onDismiss,
                    isPopup = isPopup
                )
        }

        // The page entry points retain the full screen; song menus open the same controls in a dialog.
        AnimatedVisibility(
            visible = isListenTogetherOpen,
            enter = auralisHeaderPageEnter(),
            exit = auralisHeaderPageExit(),
            modifier = Modifier.fillMaxSize().hazeSource(state = hazeState, zIndex = 1f).pillSource(1f).then(if (recordGlassBackdrop) Modifier.layerBackdrop(togetherGlassBackdrop, glassStyleFrame) else Modifier)
        ) {
            CompositionLocalProvider(LocalBottomChrome provides overlayBottomChrome) {
                ListenTogetherContent { isListenTogetherOpen = false }
            }
        }

        if (showListenTogetherPopup) {
            val popupHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp * 0.82f
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { showListenTogetherPopup = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier.padding(horizontal = 20.dp).widthIn(max = 560.dp).fillMaxWidth().height(popupHeight),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.dynamicBackground
                ) {
                    ListenTogetherContent(isPopup = true) { showListenTogetherPopup = false }
                }
            }
        }

        // A guest's song waiting for the host: Allow / Decline, wherever the host is in the app
        val songRequest = listenTogetherUiState.songRequests.firstOrNull()
        if (listenTogetherUiState.isHost && songRequest != null) {
            val ltVM = obtainListenTogetherViewModel()
            com.auralis.music.ui.components.AuralisAlertDialog(
                onDismissRequest = { },
                title = {
                    Text(
                        when {
                            songRequest.skip > 0 -> str(R.string.skip_to_the_next_song)
                            songRequest.skip < 0 -> str(R.string.go_back_a_song)
                            songRequest.playNow -> str(R.string.play_this_song_now)
                            else -> str(R.string.add_this_song_to_the_queue)
                        }
                    )
                },
                text = {
                    Column {
                        Text(
                            when {
                                songRequest.skip != 0 -> "${songRequest.memberName} wants to skip to:"
                                songRequest.playNow -> "${songRequest.memberName} wants to play this for everyone:"
                                else -> "${songRequest.memberName} wants to add this to the queue:"
                            }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            com.auralis.music.ui.components.ArtworkCard(
                                url = songRequest.track.thumbnail,
                                modifier = Modifier.size(48.dp),
                                cornerRadius = 8.dp,
                                contentDescription = songRequest.track.title
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(songRequest.track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(songRequest.track.artist, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                        if (listenTogetherUiState.songRequests.size > 1) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(str(R.string.x_more_waiting, listenTogetherUiState.songRequests.size - 1))
                        }
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { ltVM.allowSongRequest(songRequest) }) { Text(str(R.string.allow)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { ltVM.declineSongRequest(songRequest) }) { Text(str(R.string.decline)) }
                }
            )
        }

        // Slow connection in a Listen Together room: offer lower streaming quality
        if (listenTogetherUiState.showSlowConnectionPrompt) {
            val ltVM = obtainListenTogetherViewModel()
            val quality = playerViewModelState?.playerSettings?.collectAsState()?.value?.audioQuality
            if (quality == com.auralis.music.domain.model.AudioQuality.LOW) {
                LaunchedEffect(Unit) {
                    android.widget.Toast.makeText(
                        context,
                        str(R.string.your_internet_is_slow_right_now_so_songs),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    ltVM.dismissSlowConnectionPrompt()
                }
            } else {
                com.auralis.music.ui.components.AuralisAlertDialog(
                    onDismissRequest = { ltVM.dismissSlowConnectionPrompt() },
                    title = { Text(str(R.string.your_internet_is_slow_right_now)) },
                    text = {
                        Text(
                            str(R.string.music_keeps_pausing_to_load_so_you_may_f) +
                                str(R.string.data_saver_quality_needs_much_less_data) +
                                str(R.string.it_starts_with_the_next_song_and_you_can)
                        )
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            obtainPlayerViewModel().updateAudioQuality(com.auralis.music.domain.model.AudioQuality.LOW)
                            ltVM.dismissSlowConnectionPrompt()
                            android.widget.Toast.makeText(context, str(R.string.switched_to_data_saver_quality), android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text(str(R.string.use_data_saver)) }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { ltVM.dismissSlowConnectionPrompt() }) { Text(str(R.string.not_now)) }
                    }
                )
            }
        }

        // Profile & YouTube Music Account Sync Modal Sheet
        AnimatedVisibility(
            visible = isProfileOpen,
            enter = auralisHeaderPageEnter(),
            exit = auralisHeaderPageExit(),
            modifier = Modifier.fillMaxSize().hazeSource(state = hazeState, zIndex = 1f).pillSource(1f).then(if (recordGlassBackdrop) Modifier.layerBackdrop(profileGlassBackdrop, glassStyleFrame) else Modifier)
        ) {
            // The Lyrics settings preview plays the current song's own lyrics, in sync.
            val previewPosition = obtainPlayerViewModel().playbackPositionMs.collectAsState()
            val nowPlayingLyrics = remember(playerUiStateHolder, playerUiState.currentTrack, playerUiState.isPlaying, previewPosition) {
                com.auralis.music.ui.lyrics.NowPlayingLyricsPreview(
                    lyricsSource = { playerUiStateHolder.value.lyrics },
                    title = playerUiState.currentTrack?.title,
                    artist = playerUiState.currentTrack?.artist,
                    isPlaying = playerUiState.isPlaying,
                    position = previewPosition,
                    clockSource = obtainPlayerViewModel().playbackClockSource
                )
            }
            CompositionLocalProvider(
                LocalBottomChrome provides overlayBottomChrome,
                com.auralis.music.ui.lyrics.LocalNowPlayingLyrics provides nowPlayingLyrics
            ) {
                val authVM = obtainAuthViewModel()
                val libVM = obtainLibraryViewModel()
                ProfileSheet(
                    authUiState = authUiState,
                    playlistsCount = libraryUiState.playlists.size,
                    savedTracksCount = libraryUiState.favorites.size,
                    playerSettings = playerSettings,
                    onThemeModeChange = { obtainPlayerViewModel().updateThemeMode(it) },
                    onAudioQualityChange = { obtainPlayerViewModel().updateAudioQuality(it) },
                    onToggleGaplessPlayback = { obtainPlayerViewModel().toggleGaplessPlayback(it) },
                    onToggleSkipSilence = { obtainPlayerViewModel().toggleSkipSilence(it) },
                    onClearCache = {
                        com.auralis.music.data.network.AudioStreamResolver.clearCache()
                        com.auralis.music.ui.theme.ArtworkPaletteCache.clear()
                    },
                    onImportYouTubePlaylist = { libVM.importYouTubePlaylist(it) },
                    onImportYouTubeLibraryPlaylists = { libVM.importYouTubeLibraryPlaylists(it) },
                    onClearYouTubeImportMessage = { libVM.clearYouTubeImportMessage() },
                    isImportingYouTube = libraryUiState.isImporting,
                    youtubeImportMessage = libraryUiState.importMessage,
                    onOpenPlaylistSelector = { authVM.openPlaylistSelectDialog() },
                    onSyncLikedMusic = { authVM.syncLikedMusic() },
                    onDisconnect = {
                        authVM.disconnectAccount()
                        isProfileOpen = false
                    },
                    onDeleteAccount = { password ->
                        val act = context.findActivity()
                        if (act != null) {
                            authVM.deleteAccount(act, password) { isProfileOpen = false }
                        }
                    },
                    deleteAccountNeedsPassword = remember(authUiState.profile.uid) { authVM.deleteAccountNeedsPassword() },
                    onClearDeleteAccountError = { authVM.clearDeleteAccountError() },
                    onClosePlaylistSelector = { authVM.closePlaylistSelectDialog() },
                    onTogglePlaylistSelection = { authVM.togglePlaylistSelection(it) },
                    onSelectAllPlaylists = { authVM.selectAllPlaylists() },
                    onDeselectAllPlaylists = { authVM.deselectAllPlaylists() },
                    onImportSelectedPlaylists = { authVM.importSelectedPlaylists() },
                    onImportSpotifyPlaylist = { libVM.importSpotifyPlaylist(it) },
                    onImportExternalPlaylist = { libVM.importExternalPlaylist(it) },
                    onImportMusicAccountPlaylists = { libVM.importMusicAccountPlaylists(it) },
                    onImportPlaylistFile = { name, text -> libVM.importPlaylistFile(name, text) },
                    isImportingExternal = libraryUiState.isImportingExternal,
                    externalImportMessage = libraryUiState.externalImportMessage,
                    onClearExternalImportMessage = { libVM.clearExternalImportMessage() },
                    onImportSpotifyLibraryPlaylists = { libVM.importSpotifyLibraryPlaylists(it) },
                    importedPlaylistIds = remember(libraryUiState.playlists) { libraryUiState.playlists.mapTo(HashSet()) { it.id } },
                    onClearSpotifyImportMessage = { libVM.clearSpotifyImportMessage() },
                    isImportingSpotify = libraryUiState.isImportingSpotify,
                    spotifyImportMessage = libraryUiState.spotifyImportMessage,
                    onDismiss = {
                        libVM.clearSpotifyImportMessage()
                        libVM.clearYouTubeImportMessage()
                        isProfileOpen = false
                    },
                    historyRepository = viewModelProvider.historyRepository,
                    searchRepository = viewModelProvider.searchRepository,
                    hasActiveTrack = (playerUiState.currentTrack ?: audioPlayerTrack) != null
                )
            }
        }

        // Listening History Modal Sheet
        AnimatedVisibility(
            visible = isHistoryOpen,
            enter = auralisHeaderPageEnter(),
            exit = auralisHeaderPageExit(),
            modifier = Modifier.fillMaxSize().hazeSource(state = hazeState, zIndex = 1f).pillSource(1f).then(if (recordGlassBackdrop) Modifier.layerBackdrop(historyGlassBackdrop, glassStyleFrame) else Modifier)
        ) {
            CompositionLocalProvider(LocalBottomChrome provides overlayBottomChrome) {
                val listeningHistory by remember(viewModelProvider) {
                    viewModelProvider.historyRepository.getHistory()
                }.collectAsState(initial = emptyList())
                com.auralis.music.ui.history.HistorySheet(
                    history = listeningHistory,
                    currentTrack = playerUiState.currentTrack ?: audioPlayerTrack,
                    isPlaying = playerUiState.isPlaying || audioPlayerIsPlaying,
                    onTrackClick = { track, queue ->
                        playOrRequest(track) { obtainPlayerViewModel().playTrack(track, queue, queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)) }
                    },
                    onRemoveFromHistory = { homeViewModel.removeFromHistory(it) },
                    onClearHistory = { homeViewModel.clearHistory() },
                    onPlayNext = { track ->
                        if (obtainPlayerViewModel().playNext(track))
                            queueNotice(str(R.string.playing_next_x, track.title))
                    },
                    onAddToQueue = { track ->
                        obtainPlayerViewModel().addToQueue(listOf(track))
                        queueNotice(str(R.string.added_to_queue_x, track.title))
                    },
                    onDismiss = { isHistoryOpen = false }
                )
            }
        }

        // Listening Stats Modal Sheet
        AnimatedVisibility(
            visible = isStatsOpen,
            enter = auralisHeaderPageEnter(),
            exit = auralisHeaderPageExit(),
            modifier = Modifier.fillMaxSize().hazeSource(state = hazeState, zIndex = 1f).pillSource(1f)
        ) {
            CompositionLocalProvider(LocalBottomChrome provides overlayBottomChrome) {
                val statsVM = obtainStatsViewModel()
                val libVM = obtainLibraryViewModel()
                com.auralis.music.ui.screens.StatsScreen(
                    viewModel = statsVM,
                    onDismiss = {
                        isStatsOpen = false
                        isWrappedOpen = false
                    },
                    onPlayTrack = { track, queue ->
                        playOrRequest(track) { obtainPlayerViewModel().playTrack(track, queue, queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)) }
                    },
                    onArtistClick = { artist ->
                        openArtistDetail(artist)
                        isStatsOpen = false
                    },
                    userPlaylists = libraryUiState.playlists,
                    favoriteTracks = libraryUiState.favorites,
                    onFavoriteToggle = { track -> obtainPlayerViewModel().toggleFavorite(track) },
                    onAddToPlaylist = { plId, track -> libVM.addTrackToPlaylist(plId, track) },
                    onCreatePlaylistAndAdd = { title, track ->
                        libVM.createPlaylistAndAddTrack(title, track)
                    },
                    onPlayNext = { track ->
                        if (obtainPlayerViewModel().playNext(track))
                            queueNotice(str(R.string.playing_next_x, track.title))
                    },
                    onAddToQueue = { track ->
                        obtainPlayerViewModel().addToQueue(listOf(track))
                        queueNotice(str(R.string.added_to_queue_x, track.title))
                    },
                    hasActiveMiniPlayer = (playerUiState.currentTrack ?: audioPlayerTrack) != null,
                    isTrackPinned = { homeViewModel.isTrackPinned(it) },
                    onPinTrackToSpeedDial = { homeViewModel.togglePinTrack(it) },
                    onOpenWrapped = {
                        statsVM.loadWrapped()
                        isWrappedOpen = true
                    }
                )
            }
        }

        // ── Unified BottomSheet Container (MiniPlayer <-> Full Player) ──
        val effectiveTrack = playerUiState.currentTrack ?: audioPlayerTrack
        val activePV = playerViewModelState ?: if (effectiveTrack != null) obtainPlayerViewModel() else null
        if (effectiveTrack != null && activePV != null) {
            val isSubScreenOpen = isProfileOpen || isHistoryOpen || isListenTogetherOpen || isStatsOpen
            val playerSheetShape = remember { RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) }
            // Drop the recorded player layers once the collapse finishes, even while music continues.
            val capturePlayerGlass = glassEnabled && supportsGlassCapture && isPlayerSheetActive
            val playerBackgroundGlass = if (capturePlayerGlass) com.kyant.backdrop.backdrops.rememberLayerBackdrop() else null
            val playerContentGlass = if (capturePlayerGlass) com.kyant.backdrop.backdrops.rememberLayerBackdrop() else null
            val playerOverlayGlass = if (playerBackgroundGlass != null && playerContentGlass != null) {
                val backdrop = com.kyant.backdrop.backdrops.rememberCombinedBackdrop(
                    combinedGlassBackdrop, playerBackgroundGlass, playerContentGlass
                )
                remember(backdrop, glassIsDark, frostEnabled, lightGlassEnabled, frostedLiquidEnabled) {
                    com.auralis.music.ui.glass.LiquidGlassContext(
                        backdrop, glassIsDark, dockCollapse,
                        frost = frostEnabled, light = lightGlassEnabled, frostedLiquid = frostedLiquidEnabled
                    )
                }
            } else glassContext

            // Atmospheric background layer behind sheet (static fullscreen blurred artwork / gradient)
            val currentTrack = effectiveTrack
            val downloadedArtworkIds by com.auralis.music.data.download.AuralisDownloadManager.downloadedTrackIds.collectAsState()
            val downloadedCoverChoices by com.auralis.music.data.download.AuralisDownloadManager.downloadedCoverChoices.collectAsState()
            val playerArtwork = remember(currentTrack.id, currentTrack.thumbnail, downloadedArtworkIds, downloadedCoverChoices[currentTrack.id]) {
                com.auralis.music.data.download.AuralisDownloadManager.artworkForPlayback(currentTrack.id, currentTrack.thumbnail)
            }
            LaunchedEffect(currentTrack.id, downloadedCoverChoices[currentTrack.id]) {
                if (downloadedCoverChoices[currentTrack.id] == false) com.auralis.music.ui.theme.ArtworkPaletteCache.resetToDefault()
            }
            val resolvedPlayerBgStyle = remember(appearanceSettings.playerBackgroundStyle) {
                val style = PlayerBackgroundStyle.fromKey(appearanceSettings.playerBackgroundStyle)
                if (style == PlayerBackgroundStyle.APPLE_MUSIC) PlayerBackgroundStyle.GRADIENT else style
            }
            val sharedPalette by com.auralis.music.ui.theme.ArtworkPaletteCache.currentPalette.collectAsState()

            if (isPlayerSheetActive && !classicPlayerSlide) {
                Box(
                    modifier = Modifier
                        // Before graphicsLayer so the pills blur it at its current fade.
                        .pillSource(3f)
                        .fillMaxSize()
                        .then(playerBackgroundGlass?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                        .graphicsLayer {
                            shape = playerSheetShape
                            clip = true
                            // The fade applies to each draw instead of rendering the whole background into
                            // an extra full-screen buffer every frame of the slide (the GPU was the bottleneck).
                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                            val p = playerSheetProgress.value.coerceIn(0f, 1f)
                            alpha = if (reducedMotion) {
                                if (isNowPlayingOpen || p > 0f) 1f else 0f
                            } else if (immersivePlayerMorph) {
                                // The immersive player paints its own backdrop and fades it with the slide.
                                0f
                            } else {
                                (1.4f * kotlin.math.sqrt((p.coerceAtLeast(0.1f) - 0.1f))).coerceIn(0f, 1f)
                            }
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = playerBackdropDismissEnabled,
                            onClick = { collapsePlayer() }
                        )
                ) {
                    // The immersive player paints its own backdrop, so the background style is not drawn for it.
                    if (currentTrack != null && !immersivePlayerMorph) {
                        PlayerBackground(
                            style = resolvedPlayerBgStyle,
                            artworkUrl = playerArtwork,
                            extractedColors = sharedPalette,
                            // Blur source for the Classic player's frosted lyrics controls.
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(state = playerBackdropHazeState, zIndex = 0f),
                            isMiniPlayer = false,
                            isPlaying = playerUiState.isPlaying,
                            canvasTrack = currentTrack.takeIf { playerCanvasArmed },
                            spotifyTrackId = playerUiState.lyrics?.spotifyTrackId
                        )
                    }
                }
            }

            // Single translating container hosting Full Player and MiniPlayer
            BoxWithConstraints(modifier = Modifier.pillSource(4f).fillMaxSize()) {
                val fullHeightPx = constraints.maxHeight.toFloat()
                val density = LocalDensity.current
                val isClassicMini = appearanceSettings.miniPlayerDesign == "Classic mini player"
                val targetBottomPadding = if (isSubScreenOpen) {
                    if (isClassicMini) 0.dp else 10.dp
                } else {
                    if (appearanceSettings.slimBottomNavigationBar) 56.dp else 68.dp
                }
                val bottomInset = with(density) { playerNavigationBarInsets.getBottom(density).toDp() }
                val miniPlayerHeight = com.auralis.music.ui.player.miniPlayerHeightFor(appearanceSettings.miniPlayerDesign)
                val collapsedBoundDp = miniPlayerHeight + targetBottomPadding + bottomInset
                val collapsedBoundPx = with(density) { collapsedBoundDp.toPx() }
                val travelDistance = com.auralis.music.ui.player.PlayerTransitionMotion.sheetTravelDistance(
                    fullHeightPx, collapsedBoundPx, classicPlayerSlide
                )

                val sensitivityRatio = (appearanceSettings.miniPlayerSwipeSensitivity / 100f).coerceIn(0.10f, 1.0f)
                val dismissThresholdPx = with(density) { (38.dp * (1.25f - sensitivityRatio * 0.50f)).toPx() }
                val dismissVelocityThreshold = 450f * (1.25f - sensitivityRatio * 0.50f)

                // 1. Full Player Sheet (Only active and taking touches when expanding/open)
                if (isPlayerSheetActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val p = playerSheetProgress.value.coerceIn(0f, 1f)
                                translationY = if (reducedMotion) {
                                    if (isNowPlayingOpen) 0f else travelDistance
                                } else {
                                    (1f - p) * travelDistance
                                }
                                // Keep the same rounded edge at rest and during either drag direction.
                                shape = playerSheetShape
                                clip = true
                            }
                            .pointerInput(travelDistance) {
                                if (travelDistance <= 0f) return@pointerInput
                                val velocityTracker = VelocityTracker()
                                var currentProgress = 0f

                                detectVerticalDragGestures(
                                    onDragStart = {
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        sheetAnimationJob?.cancel()
                                        dismissAnimationJob?.cancel()
                                        velocityTracker.resetTracking()
                                        currentProgress = playerSheetProgress.value
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        velocityTracker.addPointerInputChange(change)

                                        val deltaProgress = -dragAmount / travelDistance
                                        currentProgress = (currentProgress + deltaProgress).coerceIn(0f, 1f)
                                        sheetAnimationJob?.cancel()
                                        sheetAnimationJob = coroutineScope.launch {
                                            playerSheetProgress.snapTo(currentProgress)
                                        }
                                    },
                                    onDragCancel = {
                                        velocityTracker.resetTracking()
                                        val target = if (currentProgress < 0.5f) 0f else 1f
                                        sheetAnimationJob = coroutineScope.launch {
                                            com.auralis.music.ui.player.PlayerTransitionMotion.settleSheet(
                                                settleSpec = interfaceMotion.sheet,
                                                progress = playerSheetProgress,
                                                target = target,
                                                reducedMotion = reducedMotion
                                            ) { isNowPlayingOpen = it }
                                        }
                                    },
                                    onDragEnd = {
                                        val rawVelocityY = velocityTracker.calculateVelocity().y
                                        val velocity = -rawVelocityY
                                        velocityTracker.resetTracking()

                                        val target = when {
                                            velocity < -300f -> 0f
                                            velocity > 300f -> 1f
                                            currentProgress < 0.5f -> 0f
                                            else -> 1f
                                        }
                                        sheetAnimationJob = coroutineScope.launch {
                                            com.auralis.music.ui.player.PlayerTransitionMotion.settleSheet(
                                                settleSpec = interfaceMotion.sheet,
                                                progress = playerSheetProgress,
                                                target = target,
                                                reducedMotion = reducedMotion,
                                                initialVelocity = velocity / travelDistance
                                            ) { isNowPlayingOpen = it }
                                        }
                                    }
                                )
                            }
                    ) {
                        if (classicPlayerSlide) {
                            PlayerBackground(
                                style = resolvedPlayerBgStyle,
                                artworkUrl = playerArtwork,
                                extractedColors = sharedPalette,
                                modifier = Modifier.fillMaxSize()
                                    .background(MaterialTheme.dynamicBackground)
                                    .then(playerBackgroundGlass?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                                    .hazeSource(state = playerBackdropHazeState, zIndex = 0f)
                                    .graphicsLayer {
                                        // The controls sample the same background that is on screen.
                                        // Cache the paused loop and its blur together until either changes.
                                        if (com.auralis.music.ui.player.CanvasBackdrop.panelOpen) {
                                            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                                        }
                                    },
                                isMiniPlayer = false,
                                isPlaying = playerUiState.isPlaying,
                                canvasTrack = currentTrack.takeIf { playerCanvasArmed },
                                spotifyTrackId = playerUiState.lyrics?.spotifyTrackId
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(playerContentGlass?.let { Modifier.layerBackdrop(it) } ?: Modifier)
                                .graphicsLayer {
                                    val p = playerSheetProgress.value.coerceIn(0f, 1f)
                                    alpha = if (reducedMotion) {
                                        if (isNowPlayingOpen) 1f else 0f
                                    } else if (classicPlayerSlide || immersivePlayerMorph) {
                                        // Classic travels as one solid surface; immersive fades its own layers: the cover stays solid
                                        // while it grows out of the mini player.
                                        1f
                                    } else {
                                        ((p - 0.15f) * 4f).coerceIn(0f, 1f)
                                    }
                                }
                        ) {
                            val currentPV = obtainPlayerViewModel()
                            val currentLibVM = obtainLibraryViewModel()
                            val modalPositionState = currentPV.playbackPositionMs.collectAsState()
                            CompositionLocalProvider(
                                com.auralis.music.ui.glass.LocalLiquidGlass provides playerOverlayGlass,
                                com.auralis.music.ui.player.LocalClassicLyricsHazeState provides playerBackdropHazeState,
                                com.auralis.music.ui.player.LocalPlayerSheetProgress provides { if (reducedMotion) 1f else playerSheetProgress.value }
                            ) {
                                val selectQueueTrack: (Int, Boolean) -> Unit = { index, keepQueueOrder ->
                                    if (guestNow()) {
                                        when (index - playerUiState.currentIndex) {
                                            1 -> if (guestSkipBlocked()) notifyGuestSkipBlocked() else if (!skipLocked()) currentPV.next()
                                            -1 -> if (guestSkipBlocked()) notifyGuestSkipBlocked() else if (!skipLocked()) currentPV.previous()
                                            else -> playOrRequest(playerUiState.queue.getOrNull(index)) {}
                                        }
                                    } else {
                                        val q = playerUiState.queue
                                        val t = q.getOrNull(index) ?: if (index == 0) playerUiState.currentTrack else null
                                        val activeTrack = currentPV.getAudioPlayer()?.currentTrack?.value ?: playerUiState.currentTrack
                                        if (t != null && (index != playerUiState.currentIndex || t.id != activeTrack?.id)) {
                                            currentPV.playTrack(
                                                t,
                                                if (q.isNotEmpty()) q else listOf(t),
                                                index,
                                                preserveQueueSource = true,
                                                keepQueueOrder = keepQueueOrder
                                            )
                                        }
                                    }
                                }
                                WithPlayerUiState(playerUiStateHolder) { fullPlayerUiState ->
                                    NowPlayingSheet(
                                        followHostOnly = isGuestInRoom && !guestCanSwipe,
                                        uiState = fullPlayerUiState,
                                        playbackPositionState = modalPositionState,
                                        lyricsClockSource = currentPV.playbackClockSource,
                                        userPlaylists = libraryUiState.playlists,
                                        renderBackground = false,
                                        canvasBackdropEnabled = playerCanvasArmed,
                                        onPlayPauseClick = {
                                            if (guestControlBlocked()) notifyGuestControlBlocked()
                                            else currentPV.togglePlayPause()
                                        },
                                        onSeekTo = { posMs ->
                                            if (guestControlBlocked()) {
                                                notifyGuestControlBlocked()
                                            } else {
                                                // Host seeks reach the room through the player's userSeekEvents.
                                                currentPV.seekTo(posMs)
                                            }
                                        },
                                        onNextClick = {
                                            if (guestSkipBlocked()) notifyGuestSkipBlocked()
                                            else if (!skipLocked()) currentPV.next()
                                        },
                                        onPreviousClick = {
                                            if (guestSkipBlocked()) notifyGuestSkipBlocked()
                                            else if (!skipLocked()) currentPV.previous()
                                        },
                                        onToggleShuffle = {
                                            if (isGuestInRoom) notifyGuestControlBlocked()
                                            else currentPV.toggleShuffle()
                                        },
                                        onToggleRepeat = {
                                            if (isGuestInRoom) notifyGuestControlBlocked()
                                            else currentPV.toggleRepeat()
                                        },
                                        onToggleFavorite = { currentPV.toggleFavorite() },
                                        onToggleLyricsView = { currentPV.toggleLyricsView() },
                                        onLyricsOffsetChange = { currentPV.setLyricsOffset(it) },
                                        onSearchLyricsManually = { title, artist -> currentPV.searchLyricsManually(title, artist) },
                                        onSleepTimerSelect = { currentPV.setSleepTimer(it) },
                                        onSelectQueueTrack = { selectQueueTrack(it, false) },
                                        onSwipeToQueueTrack = { selectQueueTrack(it, true) },
                                        onRemoveQueueItem = { index ->
                                            if (guestNow()) {
                                                obtainListenTogetherViewModel().requestQueueEdit(index)
                                            } else {
                                                currentPV.removeQueueItem(index)
                                                if (listenTogetherUiState.isHost && listenTogetherUiState.activeRoom != null) {
                                                    val updated = currentPV.uiState.value
                                                    updated.currentTrack?.let { trk ->
                                                        obtainListenTogetherViewModel().broadcastHostPlayback(
                                                            currentTrack = trk,
                                                            isPlaying = updated.isPlaying,
                                                            playbackPositionMs = currentPV.playbackPositionMs.value,
                                                            queue = updated.queue,
                                                            queueIndex = updated.currentIndex
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        onReorderQueue = { fromIndex, toIndex ->
                                            if (guestNow()) {
                                                obtainListenTogetherViewModel().requestQueueEdit(fromIndex, toIndex)
                                            } else {
                                                currentPV.moveQueueItem(fromIndex, toIndex)
                                                if (listenTogetherUiState.isHost && listenTogetherUiState.activeRoom != null) {
                                                    val reordered = currentPV.uiState.value
                                                    reordered.currentTrack?.let { trk ->
                                                        obtainListenTogetherViewModel().broadcastHostPlayback(
                                                            currentTrack = trk,
                                                            isPlaying = reordered.isPlaying,
                                                            playbackPositionMs = currentPV.playbackPositionMs.value,
                                                            queue = reordered.queue,
                                                            queueIndex = reordered.currentIndex
                                                        )
                                                    }
                                                }
                                            }
                                        },
                                        onAddToPlaylist = { plId, track -> currentLibVM.addTrackToPlaylist(plId, track) },
                                        onCreatePlaylistAndAdd = { title, track -> currentLibVM.createPlaylistAndAddTrack(title, track) },
                                        onPlayNextTrack = { track ->
                                            when {
                                                guestMay { it.guestsMayAddSongs } -> obtainListenTogetherViewModel().recommendSong(track)
                                                guestNow() -> notifyGuestControlBlocked()
                                                else -> currentPV.playNext(track)
                                            }
                                        },
                                        onAddToQueueTrack = { track ->
                                            when {
                                                guestMay { it.guestsMayAddSongs } -> obtainListenTogetherViewModel().recommendSong(track)
                                                guestNow() -> notifyGuestControlBlocked()
                                                else -> currentPV.addToQueue(listOf(track))
                                            }
                                        },
                                        onToggleFavoriteTrack = { track -> currentPV.toggleFavorite(track) },
                                        isFavoriteTrack = { trackId -> libraryUiState.favorites.any { it.id == trackId } },
                                        onStartRadioTrack = { track ->
                                            playOrRequest(track) { currentPV.playTrack(track, listOf(track), 0) }
                                        },
                                        onAlbumClick = { album ->
                                            collapsePlayer()
                                            openAlbumDetail(album)
                                        },
                                        onArtistClick = { artist ->
                                            collapsePlayer()
                                            openArtistDetail(artist)
                                        },
                                        onDismiss = { collapsePlayer() },
                                        sharedTransitionScope = null,
                                        animatedVisibilityScope = null,
                                        currentQuality = currentPV.playerSettings.collectAsState().value.audioQuality,
                                        onAudioQualityChange = { currentPV.updateAudioQuality(it) },
                                        isTrackPinned = { homeViewModel.isTrackPinned(it) },
                                        onPinTrackToSpeedDial = { homeViewModel.togglePinTrack(it) },
                                        onOpenListenTogether = {
                                            collapsePlayer()
                                            isListenTogetherOpen = true
                                        },
                                        lyricsProviders = remember(currentPV) { currentPV.selectableLyricsProviders() },
                                        lyricsProviderPicks = currentPV.lyricsProviderPicks.collectAsState().value,
                                        onPickLyricsProvider = { currentPV.pickLyricsProvider(it) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Mini Player (Anchored strictly to bottom, touches only hit within its MiniPlayerHeight)
                // Kept composed while the full player is open, parked below the screen so it takes no
                // touches and draws nothing. Removing it at the end of every open and rebuilding it at
                // the start of every close cost one 60-90 ms UI frame each way (release build trace).
                run {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(bottom = targetBottomPadding + bottomInset)
                            .layout { measurable, constraints ->
                                val compactHeight = if (appearanceSettings.miniPlayerDesign ==
                                    com.auralis.music.domain.model.MiniPlayerDesign.EXPANDED.displayName
                                ) 62.dp else miniPlayerHeight
                                val height = androidx.compose.ui.unit.lerp(
                                    miniPlayerHeight, compactHeight, dockCollapse.value.coerceIn(0f, 1f)
                                ).roundToPx()
                                val child = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                                layout(child.width, height) { child.placeRelative(0, 0) }
                            }
                            // Sizes and places everything below (drawing, taps, drags, swipe-to-
                            // dismiss), so the touch area is exactly the visible mini player:
                            // the Material3 pill is narrower than the screen and is centred, and
                            // while the glass dock is minimized the player narrows to the gap
                            // between the dock circle and its round button. Taps beside it reach
                            // the page underneath.
                            .then(run {
                                val isMaterial3 = appearanceSettings.miniPlayerDesign ==
                                    com.auralis.music.domain.model.MiniPlayerDesign.MATERIAL3.displayName
                                // Gap between the minimized dock circle and its round button
                                // (dock side padding 14 + circle + 8 gap, less the pill's own 10).
                                val dockSize = if (appearanceSettings.slimBottomNavigationBar) 46.dp else 56.dp
                                val sideInset = 14.dp + dockSize + 8.dp - if (isMaterial3) 0.dp else 10.dp
                                val hasDockButton = currentDestination == AppDestination.HOME ||
                                    (currentDestination == AppDestination.LIBRARY &&
                                        libraryUiState.selectedPlaylist == null && libraryUiState.selectedSmartCollection == null)
                                // No round button: run to the dock's own 14dp margin (the New pill
                                // carries 10dp of padding of its own, Material3 none).
                                val endInset = if (hasDockButton) sideInset else if (isMaterial3) 14.dp else 4.dp
                                Modifier.layout { measurable, constraints ->
                                    val c = dockCollapse.value.coerceIn(0f, 1f)
                                    val start = (sideInset.toPx() * c).toInt()
                                    val end = (endInset.toPx() * c).toInt()
                                    val available = (constraints.maxWidth - start - end).coerceAtLeast(0)
                                    // Material3 is ~300dp and centred normally; as it tucks in it
                                    // widens to fill the gap snugly, so its edges sit 8dp from the
                                    // dock circle and the round button (or the dock's 14dp margin).
                                    val width = if (isMaterial3) {
                                        val cap = com.auralis.music.ui.player.Material3MiniPlayerMaxWidth.roundToPx()
                                        if (available <= cap) available
                                        else (cap + (available - cap) * c.coerceIn(0f, 1f)).toInt()
                                    } else available
                                    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                                    layout(constraints.maxWidth, placeable.height) {
                                        placeable.placeRelative(start + (available - width) / 2,
                                            if (isMiniPlayerVisible) 0 else fullHeightPx.toInt() * 2)
                                    }
                                }
                            })
                            // While parked, draw nothing: its endless animations (progress ring, live
                            // background) otherwise had their layers rendered every frame behind the open
                            // player even off screen (release trace: dozens of layers and textures a frame).
                            .drawWithContent { if (isMiniPlayerVisible) drawContent() }
                            .graphicsLayer {
                                val p = playerSheetProgress.value.coerceIn(0f, 1f)
                                val dismissY = dismissOffsetY.value
                                val progressFrac = (dismissY / (dismissThresholdPx * 1.6f)).coerceIn(0f, 1f)
                                // Minimized: centre the pill on the dock row instead of above it.
                                val dockRowCenter = if (appearanceSettings.slimBottomNavigationBar) 3.dp + 23.dp else 6.dp + 28.dp
                                val compactHeight = if (appearanceSettings.miniPlayerDesign ==
                                    com.auralis.music.domain.model.MiniPlayerDesign.EXPANDED.displayName
                                ) 62.dp else miniPlayerHeight
                                val visibleHeight = androidx.compose.ui.unit.lerp(
                                    miniPlayerHeight, compactHeight, dockCollapse.value.coerceIn(0f, 1f)
                                )
                                val tuckY = (targetBottomPadding + visibleHeight / 2 - dockRowCenter).toPx() * dockCollapse.value
                                translationY = dismissY + tuckY - (p * with(density) { 36.dp.toPx() })
                                alpha = if (reducedMotion) {
                                    if (isNowPlayingOpen) 0f else (1f - progressFrac)
                                } else if (classicPlayerSlide) {
                                    com.auralis.music.ui.player.PlayerTransitionMotion.classicMiniPlayerAlpha(
                                        p, fullHeightPx, collapsedBoundPx, miniPlayerHeight.toPx()
                                    ) * (1f - progressFrac)
                                } else {
                                    ((1f - p * 3.5f) * (1f - progressFrac)).coerceIn(0f, 1f)
                                }
                                scaleX = 1f - (progressFrac * 0.12f)
                                scaleY = 1f - (progressFrac * 0.12f)
                            }
                            .pointerInput(travelDistance) {
                                if (travelDistance <= 0f) return@pointerInput
                                val velocityTracker = VelocityTracker()
                                var currentProgress = 0f
                                var isDraggingUp = false
                                // Drag-down-to-close state, tracked locally: reading the Animatable
                                // lagged a frame behind the snaps and dropped movement.
                                var dismissY = 0f
                                var isDismissDrag = false

                                // Always leave the mini player either closed or back in place.
                                fun settleDismiss(rawVelocityY: Float) {
                                    if (!isDismissDrag && dismissOffsetY.value <= 0f) return
                                    isDismissDrag = false
                                    val wantsDismiss = dismissY > dismissThresholdPx || rawVelocityY > dismissVelocityThreshold
                                    // Let the drag animate normally, then explain why dismissal is
                                    // blocked and spring back. Read live state at release so a PC
                                    // disconnecting during the gesture unlocks it immediately.
                                    val remoteActive = com.auralis.music.data.connect.AuralisConnect.remote.value?.output?.active == true
                                    if (wantsDismiss && remoteActive) {
                                        com.auralis.music.ui.components.AppPillManager.showPill(
                                            str(R.string.connect_close_mini_player_blocked),
                                            durationMs = 4000L
                                        )
                                    }
                                    if (wantsDismiss && !remoteActive) {
                                        dismissAnimationJob = coroutineScope.launch {
                                            val offscreenTarget = (collapsedBoundPx * 1.5f).coerceAtLeast(with(density) { 180.dp.toPx() })
                                            dismissOffsetY.animateTo(
                                                targetValue = offscreenTarget,
                                                animationSpec = tween(durationMillis = 200, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                                            )
                                            // A listener closing the player pauses the song for the whole room
                                            // (when the room lets them pause); anyone pressing play brings it back
                                            // on this phone too.
                                            if (guestNow() && !guestControlBlocked()) {
                                                activePV.getAudioPlayer()?.playFromControls(false)
                                            }
                                            // The host closing it pauses the room (see onHostClosingPlayer).
                                            listenTogetherViewModelState?.onHostClosingPlayer()
                                            activePV.closePlayer()
                                            dismissOffsetY.snapTo(0f)
                                        }
                                    } else {
                                        dismissAnimationJob = coroutineScope.launch {
                                            dismissOffsetY.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioLowBouncy,
                                                    stiffness = Spring.StiffnessMediumLow
                                                )
                                            )
                                        }
                                    }
                                    dismissY = 0f
                                }

                                try {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            sheetAnimationJob?.cancel()
                                            dismissAnimationJob?.cancel()
                                            velocityTracker.resetTracking()
                                            currentProgress = playerSheetProgress.value
                                            isDraggingUp = false
                                            dismissY = dismissOffsetY.value
                                            isDismissDrag = dismissY > 0f
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            velocityTracker.addPointerInputChange(change)

                                            val isSheetCollapsed = currentProgress <= 0.02f && playerSheetProgress.value <= 0.05f && !isNowPlayingOpen

                                            if (isDismissDrag && dismissY <= 0f && dragAmount < 0f) {
                                                isDismissDrag = false
                                            }

                                            if (isDismissDrag || (dragAmount > 0f && isSheetCollapsed)) {
                                                isDismissDrag = true
                                                isDraggingUp = false
                                                if (playerSheetProgress.value > 0f) {
                                                    sheetAnimationJob?.cancel()
                                                    currentProgress = 0f
                                                    sheetAnimationJob = coroutineScope.launch {
                                                        playerSheetProgress.snapTo(0f)
                                                    }
                                                }
                                                dismissY = (dismissY + dragAmount).coerceAtLeast(0f)
                                                val target = dismissY
                                                dismissAnimationJob?.cancel()
                                                dismissAnimationJob = coroutineScope.launch {
                                                    dismissOffsetY.snapTo(target)
                                                }
                                            } else if (dragAmount < 0f || playerSheetProgress.value > 0f) {
                                                isDraggingUp = true
                                                val deltaProgress = -dragAmount / travelDistance
                                                currentProgress = (currentProgress + deltaProgress).coerceIn(0f, 1f)
                                                sheetAnimationJob?.cancel()
                                                sheetAnimationJob = coroutineScope.launch {
                                                    playerSheetProgress.snapTo(currentProgress)
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            velocityTracker.resetTracking()
                                            if (isDraggingUp) {
                                                val target = if (currentProgress < 0.5f) 0f else 1f
                                                sheetAnimationJob = coroutineScope.launch {
                                                    com.auralis.music.ui.player.PlayerTransitionMotion.settleSheet(
                                                        settleSpec = interfaceMotion.sheet,
                                                        progress = playerSheetProgress,
                                                        target = target,
                                                        reducedMotion = reducedMotion
                                                    ) { isNowPlayingOpen = it }
                                                }
                                            }
                                            settleDismiss(0f)
                                        },
                                        onDragEnd = {
                                            val rawVelocityY = velocityTracker.calculateVelocity().y
                                            val velocity = -rawVelocityY
                                            velocityTracker.resetTracking()

                                            if (isDraggingUp) {
                                                val target = when {
                                                    velocity < -300f -> 0f
                                                    velocity > 300f -> 1f
                                                    currentProgress < 0.5f -> 0f
                                                    else -> 1f
                                                }
                                                sheetAnimationJob = coroutineScope.launch {
                                                    com.auralis.music.ui.player.PlayerTransitionMotion.settleSheet(
                                                        settleSpec = interfaceMotion.sheet,
                                                        progress = playerSheetProgress,
                                                        target = target,
                                                        reducedMotion = reducedMotion,
                                                        initialVelocity = velocity / travelDistance
                                                    ) { isNowPlayingOpen = it }
                                                }
                                            }
                                            settleDismiss(rawVelocityY)
                                        }
                                    )
                                } finally {
                                    // Gesture torn down mid-drag (pointerInput restarted) without
                                    // end/cancel callbacks: never leave the mini player half-closed.
                                    if (isDismissDrag || dismissOffsetY.value > 0f) settleDismiss(0f)
                                }
                            },
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        WithPlayerUiState(playerUiStateHolder) { fullPlayerUiState ->
                            androidx.compose.runtime.CompositionLocalProvider(com.auralis.music.ui.player.LocalMiniPlayerOnScreen provides isMiniPlayerVisible) {
                            MiniPlayerHost(
                                playerViewModel = activePV,
                                playerUiState = fullPlayerUiState,
                                audioPlayerFallbackTrack = audioPlayerTrack,
                                audioPlayerIsPlaying = audioPlayerIsPlaying,
                                isGuestInRoom = isGuestInRoom,
                                guestCanSwipe = guestCanSwipe,
                                guestControlBlocked = { guestControlBlocked() },
                                guestSkipBlocked = { guestSkipBlocked() },
                                isFullyCollapsed = isFullyCollapsed,
                                appearanceSettings = appearanceSettings,
                                hazeState = hazeState,
                                onOpenNowPlaying = { expandPlayer() },
                                onOpenArtist = {
                                    val track = playerUiState.currentTrack ?: audioPlayerTrack
                                    if (track != null) {
                                        // The song's own artist links carry each channel: use them.
                                        val linked = track.artists
                                            .filterNot { com.auralis.music.domain.stats.ArtistCredits.isLabel(it.name) }
                                            .map { com.auralis.music.domain.model.Artist(id = it.channelId.orEmpty(), name = it.name) }
                                        when {
                                            linked.size == 1 -> openArtistDetail(linked.single())
                                            linked.size > 1 -> artistChoices = linked
                                            else -> openArtistDetail(com.auralis.music.domain.model.Artist(id = "", name = track.artist))
                                        }
                                    }
                                },
                                onAddToPlaylist = {
                                    showMiniPlayerTrackOptions = true
                                },
                                notifyGuestControlBlocked = { notifyGuestControlBlocked() },
                                skipLocked = { skipLocked() },
                                requestGuestPlay = { track -> playOrRequest(track) {} }
                            )
                            }
                        }
                    }
                }
            }
        }

        // MiniPlayer Direct Add to Playlist Bottom Sheet
        if (showMiniPlayerTrackOptions && (playerUiState.currentTrack ?: audioPlayerTrack) != null) {
            val curTrack = (playerUiState.currentTrack ?: audioPlayerTrack)!!
            val libVM = obtainLibraryViewModel()
            com.auralis.music.ui.components.PlaylistPickerBottomSheet(
                track = curTrack,
                userPlaylists = libraryUiState.playlists,
                onAddToPlaylist = { playlist ->
                    libVM.addTrackToPlaylist(playlist.id, curTrack)
                    showMiniPlayerTrackOptions = false
                },
                onCreatePlaylistAndAdd = { title ->
                    libVM.createPlaylistAndAddTrack(title, curTrack)
                    showMiniPlayerTrackOptions = false
                },
                onDismiss = { showMiniPlayerTrackOptions = false }
            )
        }

        if (artistChoices.isNotEmpty()) {
            com.auralis.music.ui.components.ArtistPickerSheet(
                artists = artistChoices,
                onPick = { choice ->
                    artistChoices = emptyList()
                    openArtistDetail(choice)
                },
                onDismiss = { artistChoices = emptyList() }
            )
        }

        // Fullscreen Voice & Music Recognition Modal (Root Overlay)
        if (searchUiState.isRecognitionOpen) {
            val searchVM = obtainSearchViewModel()
            com.auralis.music.ui.search.VoiceAndMusicRecognitionModal(
                state = recognitionState,
                historyItems = recognitionHistory,
                onModeSelect = { searchVM.setRecognitionMode(it) },
                onStartListening = { searchVM.startListening() },
                onStopListening = { searchVM.stopListening() },
                onPlayIdentifiedTrack = { track ->
                    obtainPlayerViewModel().playTrack(track, listOf(track), 0)
                    searchVM.closeRecognitionModal()
                },
                onSearchQuery = { query ->
                    searchVM.performSearch(query)
                    navigateToDestination(AppDestination.EXPLORE)
                    searchVM.closeRecognitionModal()
                },
                onClearHistory = { searchVM.clearRecognitionHistory() },
                onRemoveHistoryItem = { searchVM.removeRecognitionHistoryItem(it) },
                onDismiss = { searchVM.closeRecognitionModal() }
            )
        }

        // Floating Home More Options Popup Overlay with full-screen dark dimmed scrim backdrop (overlaps everything)
        // The open state is read inside DeferredVisibility, not here: reading it in this root
        // scope recomposed the entire app on every tap of •••, which is what delayed the menu.
        DeferredVisibility(
            visible = { isHomeMenuOpen && !isNowPlayingOpen && currentDestination == AppDestination.HOME },
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(160)),
            // Above the toast pill (1200): a passing pill mustn't cover the menu's rows.
            modifier = Modifier.zIndex(1300f)
        ) {
            androidx.activity.compose.BackHandler { isHomeMenuOpen = false }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { isHomeMenuOpen = false }
                    )
                    .navigationBarsPadding()
                    .padding(
                        end = 16.dp,
                        bottom = if (appearanceSettings.slimBottomNavigationBar) 58.dp else 70.dp
                    ),
                contentAlignment = Alignment.BottomEnd
            ) {
                val menuShape = RoundedCornerShape(24.dp)
                val homeMenuGlass = com.auralis.music.ui.glass.LocalLiquidGlass.current
                val artwork = playerUiState.currentTrack?.thumbnail

                Box(
                    modifier = Modifier
                        // Pops from the ••• button on its own spring rather than riding the
                        // scrim's fade, so it shows the moment the button is tapped.
                        .animateEnterExit(
                            enter = scaleIn(
                                spring(dampingRatio = 0.78f, stiffness = 700f),
                                initialScale = 0.86f,
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
                            ) + fadeIn(tween(90)),
                            exit = scaleOut(
                                tween(150),
                                targetScale = 0.9f,
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
                            ) + fadeOut(tween(120))
                        )
                        .width(235.dp)
                        .shadow(
                            elevation = 16.dp,
                            shape = menuShape,
                            ambientColor = Color.Black.copy(alpha = 0.40f),
                            spotColor = Color.Black.copy(alpha = 0.50f)
                        )
                        .clip(menuShape)
                        // No Haze blur here: measured on device, starting it cost 27-29ms of GPU per
                        // frame for the menu's first ~100ms, so it popped in late and choppy. Liquid
                        // glass reuses the page backdrop the dock already draws; otherwise a solid fill.
                        .then(
                            if (homeMenuGlass != null) Modifier.liquidGlass(homeMenuGlass, menuShape)
                            else Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.97f))
                        )
                        .border(
                            width = 1.dp,
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.28f),
                                    Color.White.copy(alpha = 0.10f),
                                    Color.White.copy(alpha = 0.04f)
                                )
                            ),
                            shape = menuShape
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {} // Swallow click so it doesn't dismiss when tapping inside
                        )
                ) {
                    // Menu Items Column
                    Column(
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Music Recognition
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .clickable {
                                    isHomeMenuOpen = false
                                    obtainSearchViewModel().openRecognitionModal(com.auralis.music.domain.recognition.RecognitionMode.MUSIC_IDENTIFY)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Sound wave in a viewfinder: reads as "identify this song". Same fixed
                            // dark chip as Shuffle below so both match on every theme.
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(R.drawable.ic_song_recognition),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = str(R.string.music_recognition),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Shuffle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .clickable {
                                    isHomeMenuOpen = false
                                    val surprise = homeViewModel.getRandomSurpriseTrack()
                                    if (surprise != null) {
                                        obtainPlayerViewModel().playTrack(surprise, listOf(surprise), 0)
                                    } else {
                                        obtainPlayerViewModel().toggleShuffle()
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = str(R.string.shuffle),
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        // Wrapped: full-screen year-in-review story opened from Stats; sits above the player.
        AnimatedVisibility(
            visible = isWrappedOpen && isStatsOpen,
            enter = fadeIn(tween(300)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize().zIndex(1100f)
        ) {
            val statsVM = obtainStatsViewModel()
            val wrappedState by statsVM.wrappedState.collectAsState()
            com.auralis.music.ui.screens.wrapped.WrappedScreen(
                state = wrappedState,
                onClose = { isWrappedOpen = false },
                onSavePlaylist = { title, tracks, coverUrl, onSaved ->
                    obtainLibraryViewModel().createPlaylistAndAddTracks(
                        title = title,
                        tracks = tracks,
                        coverUrl = coverUrl,
                        onCreated = { onSaved() }
                    )
                }
            )
        }

        // ── FLOATING PILL NOTIFICATION (Listen Together & System Alerts) ──
        AnimatedVisibility(
            visible = listenTogetherUiState.pillNotification != null,
            enter = slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(tween(180)),
            exit = slideOutVertically(
                targetOffsetY = { -it },
                animationSpec = tween(220, easing = FastOutLinearInEasing)
            ) + fadeOut(tween(180)),
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(1000f)
                .statusBarsPadding()
                .padding(top = 10.dp, start = 20.dp, end = 20.dp)
        ) {
            val pill = listenTogetherUiState.pillNotification
            if (pill != null) {
                val (pillIcon, pillTint) = when (pill.type) {
                    com.auralis.music.ui.viewmodel.PillType.MEMBER_JOINED -> Icons.Default.Person to Color(0xFFD4E157)
                    com.auralis.music.ui.viewmodel.PillType.MEMBER_LEFT -> Icons.Default.Close to Color(0xFFFF8A80)
                    com.auralis.music.ui.viewmodel.PillType.HOST_DISCONNECTED -> Icons.Default.Close to Color(0xFFFF5252)
                    com.auralis.music.ui.viewmodel.PillType.INFO -> Icons.Default.Info to Color.White
                }

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val topPillShape = RoundedCornerShape(32.dp)
                    val surfaceColor = MaterialTheme.dynamicSurface
                    val isDark = surfaceColor.luminance() < 0.5f
                    Box(
                        modifier = Modifier
                            .wrapContentSize()
                            .shadow(
                                elevation = 10.dp,
                                shape = topPillShape,
                                ambientColor = Color.Black.copy(alpha = if (isDark) 0.35f else 0.12f),
                                spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.18f)
                            )
                            .clip(topPillShape)
                            // Blurs exactly what's on screen behind the pill (see pillHazeState).
                            .hazeEffect(
                                state = pillHazeState,
                                style = HazeStyle(
                                    backgroundColor = Color.Transparent,
                                    tint = HazeTint(surfaceColor.copy(alpha = if (isDark) 0.38f else 0.48f)),
                                    blurRadius = 24.dp,
                                    noiseFactor = 0.02f
                                )
                            ) {
                                // Haze turns blur off below API 32 and shows a flat scrim instead.
                                blurEnabled = true
                            }
                            .border(
                                width = 1.dp,
                                brush = Brush.verticalGradient(
                                    listOf(
                                        pillTint.copy(alpha = 0.50f),
                                        pillTint.copy(alpha = 0.20f),
                                        pillTint.copy(alpha = 0.08f)
                                    )
                                ),
                                shape = topPillShape
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { obtainListenTogetherViewModel().dismissPill() }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(pillTint.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = pillIcon,
                                    contentDescription = null,
                                    tint = pillTint,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = pill.message,
                                // Readable on the solid surface in light themes too.
                                color = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        com.auralis.music.ui.components.DownloadMetadataPromptHost()

        // ── SLEEK COMPACT IN-APP TOAST PILL ──
        // The main pill, and under it an optional note (e.g. why a song stayed in Auralis only).
        val pillBubble: @Composable (String, (@Composable (Color) -> Unit)?, () -> Unit) -> Unit = { message, icon, onTap ->
            val pillShape = RoundedCornerShape(24.dp)
            val surfaceColor = MaterialTheme.dynamicSurface
            val isDark = surfaceColor.luminance() < 0.5f
            val pillContentColor = if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
            Box(
                modifier = Modifier
                    .wrapContentSize()
                    .then(com.auralis.music.ui.glass.LocalLiquidGlass.current?.let { glass ->
                        Modifier.liquidGlass(glass, pillShape, tint = com.auralis.music.ui.glass.glassBarTint(glass.isDark))
                    } ?: Modifier
                    .shadow(
                        elevation = 10.dp,
                        shape = pillShape,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.35f else 0.12f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.45f else 0.18f)
                    )
                    .clip(pillShape)
                    // Blurs exactly what's on screen behind the pill (see pillHazeState).
                    .hazeEffect(
                        state = pillHazeState,
                        style = HazeStyle(
                            backgroundColor = Color.Transparent,
                            tint = HazeTint(surfaceColor.copy(alpha = if (isDark) 0.35f else 0.45f)),
                            blurRadius = 24.dp,
                            noiseFactor = 0.02f
                        )
                    ) {
                        blurEnabled = true
                    }
                    .border(
                        width = 0.75.dp,
                        color = if (isDark) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.12f),
                        shape = pillShape
                    )
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onTap
                    )
                    .padding(horizontal = 14.dp, vertical = 7.5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        icon(pillContentColor)
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = message,
                        modifier = Modifier.weight(1f, fill = false),
                        color = pillContentColor,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 18.sp
                    )
                }
            }
        }
        val pillEnter = slideInVertically(interfaceMotion.travel()) { it } + fadeIn(interfaceMotion.fade)
        val pillExit = slideOutVertically(interfaceMotion.control()) { it } + fadeOut(interfaceMotion.fade)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(1200f),
            contentAlignment = Alignment.BottomCenter
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(
                        bottom = if (playerUiState.currentTrack != null && !isNowPlayingOpen) 149.dp else 70.dp,
                        start = 24.dp,
                        end = 24.dp
                    )
            ) {
                AnimatedVisibility(visibleState = pillVisibility, enter = pillEnter, exit = pillExit) {
                    // Keeps the last message while it slides away.
                    var shown by remember { mutableStateOf(appPill) }
                    if (appPill != null) shown = appPill
                    shown?.let { pill ->
                        val res = pill.iconRes
                        val pillIcon: (@Composable (Color) -> Unit)? = if (res == null) null else { tint ->
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(id = res),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        pillBubble(pill.message, pillIcon) { com.auralis.music.ui.components.AppPillManager.dismiss() }
                    }
                }
                AnimatedVisibility(visibleState = noteVisibility, enter = pillEnter, exit = pillExit) {
                    var shown by remember { mutableStateOf(appNote) }
                    if (appNote != null) shown = appNote
                    shown?.let { note ->
                        pillBubble(note, { tint: Color ->
                            Icon(Icons.Default.Info, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                        }) { com.auralis.music.ui.components.AppPillManager.dismissNote() }
                    }
                }
            }
        }

        if (isAmbientOpen) {
            val vm = obtainPlayerViewModel()
            val ambientPosition = vm.playbackPositionMs.collectAsState()
            WithPlayerUiState(playerUiStateHolder) { fullPlayerUiState ->
                com.auralis.music.ui.player.AmbientModeScreen(
                    uiState = fullPlayerUiState,
                    positionState = ambientPosition,
                    clockSource = vm.playbackClockSource,
                    onDismiss = { isAmbientOpen = false },
                    onSeekTo = { if (guestControlBlocked()) notifyGuestControlBlocked() else vm.seekTo(it) },
                    onPlayPause = { if (guestControlBlocked()) notifyGuestControlBlocked() else vm.togglePlayPause() },
                    onPrevious = { if (guestSkipBlocked()) notifyGuestControlBlocked() else if (!skipLocked()) vm.previous() },
                    onNext = { if (guestSkipBlocked()) notifyGuestControlBlocked() else if (!skipLocked()) vm.next() },
                    onShuffle = { if (guestControlBlocked()) notifyGuestControlBlocked() else vm.toggleShuffle() },
                    onRepeat = { if (guestControlBlocked()) notifyGuestControlBlocked() else vm.toggleRepeat() }
                )
            }
        }

        if (showUpdaterFromNav) {
            com.auralis.music.ui.screens.UpdaterScreen(
                onDismiss = {
                    showUpdaterFromNav = false
                    startUpdateFromOffer = false
                },
                startUpdate = startUpdateFromOffer
            )
        }

        val updateOffer by com.auralis.music.data.network.UpdateChecker.updateOffer.collectAsState()
        updateOffer?.takeIf { !showUpdaterFromNav }?.let { offer ->
            val offerContext = androidx.compose.ui.platform.LocalContext.current
            com.auralis.music.ui.components.AuralisAlertDialog(
                onDismissRequest = { com.auralis.music.data.network.UpdateChecker.skipOffer(offerContext, offer) },
                title = { androidx.compose.material3.Text(str(R.string.update_offer_title)) },
                text = { androidx.compose.material3.Text(str(R.string.update_offer_message, offer.latestVersion)) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        com.auralis.music.data.network.UpdateChecker.clearOffer()
                        startUpdateFromOffer = true
                        showUpdaterFromNav = true
                    }) { androidx.compose.material3.Text(str(R.string.update_offer_update)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        com.auralis.music.data.network.UpdateChecker.skipOffer(offerContext, offer)
                    }) { androidx.compose.material3.Text(str(R.string.update_offer_later)) }
                }
            )
        }

        val appSnowDark = MaterialTheme.dynamicBackground.luminance() < 0.5f || isNowPlayingOpen || isAmbientOpen
        com.auralis.music.ui.player.WinterAppSnowOverlay(
            isDark = appSnowDark,
            flakeCount = 96,
            modifier = Modifier.fillMaxSize().zIndex(1500f).graphicsLayer { }
        )
    }
    }
}

/**
 * Isolated hosting container for [MiniPlayer] that observes the playback clock strictly within its own scope.
 * This prevents the high-frequency playback position updates from invalidating or recomposing the root [AuralisApp],
 * destination screens, or playlist rows.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MiniPlayerHost(
    playerViewModel: PlayerViewModel,
    playerUiState: PlayerUiState,
    audioPlayerFallbackTrack: Track? = null,
    audioPlayerIsPlaying: Boolean = false,
    isGuestInRoom: Boolean,
    guestCanSwipe: Boolean,
    guestControlBlocked: () -> Boolean,
    guestSkipBlocked: () -> Boolean,
    isFullyCollapsed: Boolean,
    appearanceSettings: com.auralis.music.domain.model.AppearanceSettings,
    hazeState: dev.chrisbanes.haze.HazeState? = null,
    onOpenNowPlaying: () -> Unit,
    onOpenArtist: () -> Unit,
    onAddToPlaylist: () -> Unit,
    notifyGuestControlBlocked: () -> Unit,
    skipLocked: () -> Boolean,
    requestGuestPlay: (com.auralis.music.domain.model.Track?) -> Unit
) {
    val miniPositionState: State<Long> = playerViewModel.playbackPositionMs.collectAsState()
    val currentTrack = playerUiState.currentTrack ?: audioPlayerFallbackTrack ?: return
    val miniDurationState: State<Long> = remember(playerUiState.durationMs, currentTrack.duration) {
        derivedStateOf {
            val d = playerUiState.durationMs
            if (d > 0L) d else (currentTrack.duration * 1000L)
        }
    }
    val miniProgressState = remember(miniPositionState, miniDurationState) {
        com.auralis.music.ui.player.ProgressState(
            positionState = miniPositionState,
            durationState = miniDurationState
        )
    }
    val miniProgressProvider: () -> Float = remember(miniProgressState) {
        { miniProgressState.progress }
    }

    // Auralis Connect: the device button / "Playing on …" line open the device picker.
    var showConnectPicker by remember { mutableStateOf(false) }
    val miniConnect = com.auralis.music.ui.connect.rememberMiniConnect { showConnectPicker = true }
    if (showConnectPicker) {
        com.auralis.music.ui.connect.ConnectDevicePickerSheet(
            onDismiss = { showConnectPicker = false },
            accentColor = currentTrack.dominantColor?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
        )
    }

    key(appearanceSettings.miniPlayerDesign) {
        val selectQueueTrack: (Int, Boolean) -> Unit = { index, keepQueueOrder ->
            if (isGuestInRoom) {
                // A one-song swipe is a next/previous for the room, like the buttons.
                when (index - playerUiState.currentIndex) {
                    1 -> if (guestSkipBlocked()) notifyGuestControlBlocked() else if (!skipLocked()) playerViewModel.next()
                    -1 -> if (guestSkipBlocked()) notifyGuestControlBlocked() else if (!skipLocked()) playerViewModel.previous()
                    else -> requestGuestPlay(playerUiState.queue.getOrNull(index))
                }
            } else {
                val q = playerUiState.queue
                val t = q.getOrNull(index) ?: if (index == 0) currentTrack else null
                val activeTrack = playerViewModel.getAudioPlayer()?.currentTrack?.value ?: currentTrack
                if (t != null && (index != playerUiState.currentIndex || t.id != activeTrack?.id)) {
                    playerViewModel.playTrack(
                        t,
                        if (q.isNotEmpty()) q else listOf(t),
                        index,
                        preserveQueueSource = true,
                        keepQueueOrder = keepQueueOrder
                    )
                } else if (t == null) {
                    if (index > playerUiState.currentIndex) {
                        playerViewModel.next()
                    } else if (index < playerUiState.currentIndex) {
                        playerViewModel.previous()
                    }
                }
            }
        }
        MiniPlayer(
            track = currentTrack,
            connect = miniConnect,
            isPlaying = if (playerUiState.currentTrack != null) playerUiState.isPlaying else audioPlayerIsPlaying,
            progressState = miniProgressState,
            progressProvider = miniProgressProvider,
            queue = playerUiState.queue,
            currentIndex = playerUiState.currentIndex,
            isFavorite = playerUiState.isFavorite,
            userScrollEnabled = (!isGuestInRoom || guestCanSwipe) && isFullyCollapsed,
            isFullyCollapsed = isFullyCollapsed,
            hazeState = hazeState,
            onPlayPauseClick = {
                if (guestControlBlocked()) notifyGuestControlBlocked()
                else playerViewModel.togglePlayPause()
            },
            onNextClick = {
                if (guestSkipBlocked()) com.auralis.music.ui.components.AppPillManager.showPill(str(R.string.only_the_host_can_change_what_s_playing))
                else if (!skipLocked()) {
                    android.util.Log.d("AuralisPlayback", "[MiniPlayerHost] onNextClick -> playerViewModel.next()")
                    playerViewModel.next()
                }
            },
            onPreviousClick = {
                if (guestSkipBlocked()) com.auralis.music.ui.components.AppPillManager.showPill(str(R.string.only_the_host_can_change_what_s_playing))
                else if (!skipLocked()) {
                    android.util.Log.d("AuralisPlayback", "[MiniPlayerHost] onPreviousClick -> playerViewModel.previous()")
                    playerViewModel.previous()
                }
            },
            onSelectQueueTrack = { selectQueueTrack(it, false) },
            onSwipeToQueueTrack = { selectQueueTrack(it, true) },
            onFavoriteToggle = { playerViewModel.toggleFavorite() },
            onAddToPlaylist = onAddToPlaylist,
            onArtistClick = onOpenArtist,
            onClose = null,
            onClick = {
                if (isFullyCollapsed) {
                    onOpenNowPlaying()
                }
            },
            sharedTransitionScope = null,
            animatedVisibilityScope = null
        )
    }
}

/**
 * AnimatedVisibility whose [visible] is read in its own scope, so toggling it recomposes only
 * this overlay and not the (very large) caller.
 */
@Composable
private fun DeferredVisibility(
    visible: () -> Boolean,
    enter: EnterTransition,
    exit: ExitTransition,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedVisibilityScope.() -> Unit
) {
    AnimatedVisibility(visible = visible(), modifier = modifier, enter = enter, exit = exit, content = content)
}

private val EmptyPlayerUiState: State<PlayerUiState> = mutableStateOf(PlayerUiState())

/** The fields [AuralisApp] itself reads; equal projections skip recomposing the app root. */
private fun PlayerUiState.appShellFields() = PlayerUiState(
    currentTrack = currentTrack,
    isPlaying = isPlaying,
    playbackPositionMs = playbackPositionMs,
    queue = queue,
    currentIndex = currentIndex,
    showInlineLyrics = showInlineLyrics
)

/** Reads the full player state in its own recompose scope, so only [content] rebuilds on a change. */
@Composable
private fun WithPlayerUiState(state: State<PlayerUiState>, content: @Composable (PlayerUiState) -> Unit) {
    content(state.value)
}

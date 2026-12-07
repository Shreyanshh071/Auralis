package com.auralis.music.ui.player

import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.mutableLongStateOf
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import sh.calvin.reorderable.rememberScroller
import com.auralis.music.ui.components.QueueTrackItem
import com.auralis.music.ui.components.createQueueTrackItem
import com.auralis.music.ui.components.syncLocalQueueWithSnapshot
import com.auralis.music.ui.components.getHighResArtworkUrl
import androidx.compose.ui.draw.clipToBounds
import com.auralis.music.domain.model.QueueOperations
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GTranslate
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.Job

import com.auralis.music.domain.model.Playlist
import com.auralis.music.domain.model.RepeatMode
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.PlayerDesign
import com.auralis.music.ui.components.ArtworkCard
import com.auralis.music.ui.components.AudioOutputIcon
import com.auralis.music.ui.components.AuralisPlayerSlider
import com.auralis.music.ui.components.PlaylistPickerBottomSheet
import com.auralis.music.ui.components.TrackOptionsMenu
import com.auralis.music.ui.components.auralisGlass
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.lyrics.ManualLyricsSearchModal
import com.auralis.music.ui.lyrics.SyncedLyricsView
import com.auralis.music.ui.theme.AuralisDuration
import com.auralis.music.ui.theme.AuralisEasing
import com.auralis.music.ui.theme.AuralisPrimary
import com.auralis.music.ui.theme.AuralisSurfaceElevated
import com.auralis.music.ui.theme.GlassBorderHairline
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.theme.auralisContentEnter
import com.auralis.music.ui.theme.auralisContentExit
import com.auralis.music.ui.theme.auralisIconSwapEnter
import com.auralis.music.ui.theme.auralisIconSwapExit
import com.auralis.music.ui.theme.PlayerMotion
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicPalette
import com.auralis.music.ui.theme.motionTween
import com.auralis.music.ui.viewmodel.PlayerUiState
internal const val SWIPE_SETTLE_MS = 600L

internal val LocalPlayerSliderBlend = compositionLocalOf { false }
internal val LocalPlayerSliderTint = compositionLocalOf { Color.White }

enum class NowPlayingTab {
    LYRICS,
    QUEUE,
    PLAYER
}

data class DynamicBackgroundData(
    val primaryArtworkUrl: String?,
    val secondaryArtworkUrl: String?,
    val swipeFraction: Float,
    val palette: com.auralis.music.ui.theme.ArtworkPalette
)

/**
 * Authoritative Active Track Synchronization:
 * During an incomplete/partial swipe, the currently playing track remains strictly authoritative
 * for the background, palette, title, and audio.
 * The activeTrack is ONLY committed to a new queue track when:
 * 1. A Next/Previous button is tapped (pendingTargetIndex is set), or
 * 2. A manual carousel swipe genuinely settles on a new page (pendingTargetIndex is set on settle).
 * If the user releases an incomplete swipe and the pager snaps back, the background remains unchanged.
 */
fun deriveActiveTrack(
    currentTab: NowPlayingTab,
    pendingTargetIndex: Int?,
    currentTrackIndex: Int,
    queue: List<Track>,
    playingTrack: Track
): Track {
    if (currentTab == NowPlayingTab.PLAYER && pendingTargetIndex != null && queue.isNotEmpty()) {
        if (pendingTargetIndex in queue.indices) {
            return queue[pendingTargetIndex]
        }
    }
    return playingTrack
}

/**
 * Continuous segment-based palette interpolation for horizontal pager motion.
 * As the pager moves across page boundaries (e.g. A -> B -> C -> D), this follows the
 * actual visible segment without resetting or restarting animations.
 */
fun calculateSegmentPalette(
    currentPage: Int,
    offsetFraction: Float,
    pageCount: Int,
    getPaletteForPage: (Int) -> com.auralis.music.ui.theme.ArtworkPalette,
    fallbackPalette: com.auralis.music.ui.theme.ArtworkPalette
): com.auralis.music.ui.theme.ArtworkPalette {
    if (pageCount <= 0) return fallbackPalette
    val clampedCurrent = currentPage.coerceIn(0, pageCount - 1)
    val curPalette = getPaletteForPage(clampedCurrent)
    val effectiveCur = if (curPalette.isPlaceholder) fallbackPalette else curPalette
    val absOffset = kotlin.math.abs(offsetFraction)
    if (absOffset <= 0.005f) return effectiveCur

    val direction = if (offsetFraction > 0f) 1 else if (offsetFraction < 0f) -1 else 0
    val neighborPage = (clampedCurrent + direction).coerceIn(0, pageCount - 1)
    if (neighborPage == clampedCurrent) return effectiveCur

    val neighborPalette = getPaletteForPage(neighborPage)
    if (neighborPalette.isPlaceholder) return effectiveCur

    return lerpArtworkPalette(effectiveCur, neighborPalette, absOffset.coerceIn(0f, 1f))
}

/**
 * Isolated background composable for NowPlayingModal.
 * Reads pager offset fraction exclusively within this composable scope to ensure
 * smooth 60/120fps continuous color interpolation WITHOUT causing the rest of the
 * player (controls, title, seekbar, carousel) to recompose on every frame.
 */
@Composable
private fun NowPlayingDynamicBackground(
    style: PlayerBackgroundStyle,
    activeTrack: Track,
    committedPalette: com.auralis.music.ui.theme.ArtworkPalette,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    PlayerBackground(
        style = style,
        artworkUrl = com.auralis.music.data.download.AuralisDownloadManager.artworkForPlayback(activeTrack.id, activeTrack.thumbnail),
        extractedColors = committedPalette,
        modifier = modifier,
        isMiniPlayer = false,
        isPlaying = isPlaying,
        canvasTrack = activeTrack
    )
}

/**
 * Boosts HSV color saturation and balances lightness to ensure rich, vibrant aurora blooms
 * that never appear muddy, dull, or washed out.
 */
private fun boostColorVibrancy(color: Color, minSaturation: Float = 0.65f, targetLightness: Float = 0.55f): Color {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(color.toArgb(), hsv)
    if (hsv[1] < minSaturation) {
        hsv[1] = (hsv[1] * 1.8f).coerceIn(minSaturation, 1.0f)
    }
    if (hsv[2] < 0.35f) hsv[2] = targetLightness
    if (hsv[2] > 0.90f) hsv[2] = 0.85f
    return Color(AndroidColor.HSVToColor(hsv))
}

typealias QueueTrackItem = com.auralis.music.ui.components.QueueTrackItem

/**
 * Pixel-Perfect Fullscreen Now Playing Modal & Sheet with dynamic fluid aurora background,
 * segmented multi-mode switcher (Lyrics | Queue | Player), sub-header badges, and zero control collision.
 *
 * [sharedTransitionScope] / [animatedVisibilityScope] are optional. When supplied, the
 * artwork and the title/artist block are matched against the mini-player's so the sheet
 * reads as the pill expanding rather than a new screen appearing. Both null is valid.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NowPlayingModal(
    uiState: PlayerUiState,
    playbackPositionState: State<Long>,
    lyricsClockSource: com.auralis.music.data.service.PlaybackClockSource? = null,
    playbackSpeed: Float = 1.0f,
    userPlaylists: List<Playlist> = emptyList(),
    onPlayPauseClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNextClick: () -> Unit,
    onPreviousClick: () -> Unit,
    /**
     * Listen Together guest: the song carousel only follows the room. Next/previous are plain
     * next/previous (the host carries them out) and swiping can't pick a song, which otherwise
     * moved the carousel to a song the room never played.
     */
    followHostOnly: Boolean = false,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onSleepTimerSelect: (Int) -> Unit,
    onSelectQueueTrack: (Int) -> Unit,
    onSwipeToQueueTrack: (Int) -> Unit = onSelectQueueTrack,
    onReorderQueue: ((Int, Int) -> Unit)? = null,
    onRemoveQueueItem: ((Int) -> Unit)? = null,
    onLyricsOffsetChange: (Long) -> Unit = {},
    onSearchLyricsManually: ((String, String) -> Unit)? = null,
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    onCreatePlaylistAndAdd: (String, Track) -> Unit = { _, _ -> },
    onPlayNext: () -> Unit = {},
    onAddToQueue: () -> Unit = {},
    onPlayNextTrack: (Track) -> Unit = {},
    onAddToQueueTrack: (Track) -> Unit = {},
    onToggleFavoriteTrack: (Track) -> Unit = {},
    isFavoriteTrack: (String) -> Boolean = { false },
    onStartRadioTrack: (Track) -> Unit = {},
    onAlbumClick: ((com.auralis.music.domain.model.PlaylistResult) -> Unit)? = null,
    onArtistClick: ((com.auralis.music.domain.model.Artist) -> Unit)? = null,
    onDismiss: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    renderBackground: Boolean = true,
    canvasBackdropEnabled: Boolean = false,
    currentQuality: AudioQuality = AudioQuality.AUTO,
    onAudioQualityChange: (AudioQuality) -> Unit = {},
    isTrackPinned: ((String) -> Boolean)? = null,
    onPinTrackToSpeedDial: ((Track) -> Unit)? = null,
    onOpenListenTogether: () -> Unit = {},
    lyricsProviders: List<com.auralis.music.domain.model.LyricsProvider> = emptyList(),
    lyricsProviderPicks: com.auralis.music.ui.viewmodel.LyricsProviderPicks = com.auralis.music.ui.viewmodel.LyricsProviderPicks(),
    onPickLyricsProvider: (com.auralis.music.domain.model.LyricsProvider) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var lastValidTrack by remember { mutableStateOf(uiState.currentTrack) }
    LaunchedEffect(uiState.currentTrack) {
        if (uiState.currentTrack != null) {
            lastValidTrack = uiState.currentTrack
        }
    }
    val downloadCoverChoices by com.auralis.music.data.download.AuralisDownloadManager.downloadedCoverChoices.collectAsState()
    val track = (uiState.currentTrack ?: lastValidTrack ?: return).let {
        com.auralis.music.data.download.DownloadArtworkPolicy.display(it, downloadCoverChoices[it.id])
    }
    val demoControls = LocalPlayerDemoControls.current
    val dynamicPalette = MaterialTheme.dynamicPalette
    val context = androidx.compose.ui.platform.LocalContext.current

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    // Intercept Android Back Gesture & Hardware Back Button to dismiss the Fullscreen Player
    androidx.activity.compose.BackHandler(enabled = true) {
        onDismiss()
    }

    val coroutineScope = rememberCoroutineScope()
    val queue = remember(uiState.queue, downloadCoverChoices) {
        uiState.queue.map { com.auralis.music.data.download.DownloadArtworkPolicy.display(it, downloadCoverChoices[it.id]) }
    }
    val currentTrackIndex = remember(uiState.currentIndex, queue, track.id) {
        if (uiState.currentIndex in queue.indices && queue[uiState.currentIndex].id == track.id) {
            return@remember uiState.currentIndex
        }
        val found = queue.indexOfFirst { it.id == track.id }
        if (found >= 0) return@remember found
        if (uiState.currentIndex in queue.indices) uiState.currentIndex else 0
    }
    val pageCount = if (queue.isNotEmpty()) queue.size else 1
    val pagerState = rememberPagerState(
        initialPage = currentTrackIndex.coerceIn(0, pageCount - 1)
    ) { pageCount }
    // Shuffle on/off reorders the queue: the playing song keeps playing at a new index. Snap the
    // pager before this frame is measured, otherwise the old page draws the song that took its place.
    val lastPlayingSlot = remember { arrayOf<Any?>(track.id, currentTrackIndex) }
    androidx.compose.runtime.SideEffect {
        val samePlayingSong = lastPlayingSlot[0] == track.id
        val movedFrom = lastPlayingSlot[1] as Int
        if (samePlayingSong && movedFrom != currentTrackIndex && pagerState.currentPage == movedFrom &&
            !pagerState.isScrollInProgress && currentTrackIndex in 0 until pageCount) {
            pagerState.requestScrollToPage(currentTrackIndex)
        }
        lastPlayingSlot[0] = track.id
        lastPlayingSlot[1] = currentTrackIndex
    }

    var currentTab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(NowPlayingTab.PLAYER) }
    // Lyrics and Queue (in every design) put the Canvas behind them blurred.
    androidx.compose.runtime.DisposableEffect(currentTab) {
        CanvasBackdrop.panelOpen = currentTab != NowPlayingTab.PLAYER
        onDispose { CanvasBackdrop.panelOpen = false }
    }
    CanvasFollowsPager(pagerState, queue)

    val downloadLyricsChoices by com.auralis.music.data.download.AuralisDownloadManager.downloadedLyricsChoices.collectAsState()
    val downloadedIdsForLyrics by com.auralis.music.data.download.AuralisDownloadManager.downloadedTrackIds.collectAsState()
    val hasDisplayedLyrics = uiState.lyrics?.let { it.lines.isNotEmpty() || !it.plainLyrics.isNullOrBlank() } == true
    val cachedDownloadLyricsNotice = str(R.string.download_cached_lyrics_notice)
    var cachedLyricsNoticeShown by remember(track.id) { mutableStateOf(false) }
    LaunchedEffect(currentTab, track.id, hasDisplayedLyrics, downloadLyricsChoices[track.id], track.id in downloadedIdsForLyrics) {
        if (currentTab != NowPlayingTab.LYRICS) {
            cachedLyricsNoticeShown = false
        } else if (!cachedLyricsNoticeShown && hasDisplayedLyrics &&
            track.id in downloadedIdsForLyrics && downloadLyricsChoices[track.id] == false) {
            cachedLyricsNoticeShown = true
            com.auralis.music.ui.components.AppPillManager.showPill(cachedDownloadLyricsNotice, durationMs = 4_000L)
        }
    }

    // Every player design has an inline lyric preview, including Immersive. The menu
    // toggles that preview; the lyrics tab remains a separate full-screen action.
    var handledLyricsRequest by remember { mutableIntStateOf(uiState.lyricsViewRequestId) }
    LaunchedEffect(uiState.showLyricsView, uiState.lyricsViewRequestId) {
        val newRequest = uiState.lyricsViewRequestId != handledLyricsRequest
        handledLyricsRequest = uiState.lyricsViewRequestId
        if (uiState.showLyricsView) {
            currentTab = NowPlayingTab.LYRICS
        } else if (uiState.showInlineLyrics) {
            currentTab = NowPlayingTab.PLAYER
        } else if (newRequest && currentTab == NowPlayingTab.LYRICS) {
            // "Hide Lyrics" from the menu.
            currentTab = NowPlayingTab.PLAYER
        }
    }

    var pendingTargetIndex by remember { mutableStateOf<Int?>(null) }
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var skipPagerAnimation by remember { mutableStateOf(false) }
    var userSwipedPager by remember { mutableStateOf(false) }

    // Active track authoritative synchronization:
    // During an incomplete/partial swipe or button-driven pager animation,
    // the currently playing track remains strictly authoritative for background, palette, title, and audio.
    // The activeTrack is ONLY committed to a new queue track when:
    // A carousel page genuinely settles on a new page (pendingTargetIndex is set on settle).
    val activeTrack = remember(currentTab, pendingTargetIndex, currentTrackIndex, queue, track) {
        deriveActiveTrack(currentTab, pendingTargetIndex, currentTrackIndex, queue, track)
    }
    // What the name and artist show: the card under the finger, while the song itself waits.
    val shownTrack by remember(activeTrack, queue) {
        androidx.compose.runtime.derivedStateOf {
            if (userSwipedPager && currentTab == NowPlayingTab.PLAYER) queue.getOrNull(pagerState.currentPage) ?: activeTrack
            else activeTrack
        }
    }

    // A tap during a button slide continues from where that slide is heading, not from the page
    // still under it, so two quick taps move two songs instead of re-aiming at the same one.
    fun buttonSkipOrigin(): Int =
        if (pagerState.isScrollInProgress) pagerState.targetPage else pagerState.currentPage

    val handleNext: () -> Unit = {
        if (!followHostOnly && currentTab == NowPlayingTab.PLAYER && queue.isNotEmpty() && pageCount > 1) {
            val fromIndex = buttonSkipOrigin()
            val targetIndex = (fromIndex + 1).coerceAtMost(pageCount - 1)
            if (targetIndex != fromIndex) {
                userSwipedPager = true
                coroutineScope.launch {
                    try {
                        pagerState.animateScrollToPage(
                            page = targetIndex,
                            animationSpec = androidx.compose.animation.core.tween(
                                durationMillis = 500,
                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                            )
                        )
                    } catch (_: Exception) {}
                }
            } else {
                onNextClick()
            }
        } else {
            onNextClick()
        }
    }

    val handlePrevious: () -> Unit = {
        if (!followHostOnly && currentTab == NowPlayingTab.PLAYER && queue.isNotEmpty() && pageCount > 1) {
            val fromIndex = buttonSkipOrigin()
            val targetIndex = (fromIndex - 1).coerceAtLeast(0)
            if (targetIndex != fromIndex) {
                userSwipedPager = true
                coroutineScope.launch {
                    try {
                        pagerState.animateScrollToPage(
                            page = targetIndex,
                            animationSpec = androidx.compose.animation.core.tween(
                                durationMillis = 500,
                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                            )
                        )
                    } catch (_: Exception) {}
                }
            } else {
                onPreviousClick()
            }
        } else {
            onPreviousClick()
        }
    }

    // 1. Programmatically sync pager when the active track changes externally (Next/Prev buttons, song end, playlist tap, etc.)
    // Also re-checked whenever a swipe ends or a pending song resolves: the playing song is the
    // truth, so the card under it can never stay on another song once things are at rest.
    LaunchedEffect(currentTrackIndex, track.id, currentTab, userSwipedPager, pendingTargetIndex, pagerState.isScrollInProgress) {
        if (userSwipedPager && currentTab == NowPlayingTab.PLAYER) return@LaunchedEffect
        val target = pendingTargetIndex
        if (target != null) {
            if (currentTrackIndex == target) {
                // Authoritative playback caught up to our optimistic target!
                // If the pager has already settled on the target and is not scrolling, clear pendingTargetIndex.
                // Otherwise, do NOT interrupt or cancel the smooth animation; snapshotFlow will clear it on settle.
                if (!pagerState.isScrollInProgress && pagerState.settledPage == target) {
                    pendingTargetIndex = null
                }
                return@LaunchedEffect
            } else {
                // Playback is still catching up to a newer rapid tap/swipe target.
                // Do NOT force-scroll backwards or clear the optimistic target!
                return@LaunchedEffect
            }
        }

        // If the pager is already at or animating towards currentTrackIndex, do not interrupt it!
        if (pagerState.currentPage == currentTrackIndex || (currentTab == NowPlayingTab.PLAYER && pagerState.targetPage == currentTrackIndex)) {
            return@LaunchedEffect
        }

        // If the user is actively swiping / scrolling on the Player tab, do not forcibly interrupt
        if (currentTab == NowPlayingTab.PLAYER && pagerState.isScrollInProgress) {
            return@LaunchedEffect
        }

        if (currentTrackIndex in 0 until pageCount && pagerState.currentPage != currentTrackIndex) {
            isProgrammaticScroll = true
            try {
                if (currentTab == NowPlayingTab.PLAYER && !skipPagerAnimation) {
                    val distance = kotlin.math.abs(pagerState.currentPage - currentTrackIndex)
                    if (distance == 1 && !pagerState.isScrollInProgress) {
                        pagerState.animateScrollToPage(
                            page = currentTrackIndex,
                            animationSpec = androidx.compose.animation.core.tween(
                                durationMillis = 500,
                                easing = androidx.compose.animation.core.FastOutSlowInEasing
                            )
                        )
                    } else {
                        pagerState.scrollToPage(currentTrackIndex)
                    }
                } else {
                    // Pager is uncomposed on Lyrics or Queue tabs, or skipping animation from queue tap: snap directly without layout frames
                    pagerState.scrollToPage(currentTrackIndex)
                }
            } catch (_: Exception) {
                // Safe ignore if animation gets cancelled or interrupted
            } finally {
                skipPagerAnimation = false
                isProgrammaticScroll = false
            }
        }
    }

    // Tab return sync: When switching back to Player tab, guarantee pager is positioned on current track
    LaunchedEffect(currentTab) {
        if (currentTab == NowPlayingTab.PLAYER && pagerState.currentPage != currentTrackIndex) {
            try {
                pagerState.scrollToPage(currentTrackIndex.coerceIn(0, pageCount - 1))
            } catch (_: Exception) {}
        }
    }

    // Safety timeout: Ensure pendingTargetIndex is never locked indefinitely if track loading fails
    LaunchedEffect(pendingTargetIndex) {
        if (pendingTargetIndex != null) {
            // Long enough for a slow stream: giving up early drops the cards back to the old song.
            kotlinx.coroutines.delay(8000)
            pendingTargetIndex = null
        }
    }

    val currentTrackIndexState = rememberUpdatedState(currentTrackIndex)
    val currentQueueState = rememberUpdatedState(queue)
    val currentOnSwipeToQueueTrackState = rememberUpdatedState(onSwipeToQueueTrack)

    LaunchedEffect(pagerState) {
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is androidx.compose.foundation.interaction.DragInteraction.Start -> {
                    userSwipedPager = true
                }
            }
        }
    }

    // 2. Reliably trigger track change when user physically swipes the carousel to a new page
    LaunchedEffect(pagerState, currentTab) {
        snapshotFlow { Pair(pagerState.isScrollInProgress, pagerState.settledPage) }
            .distinctUntilChanged()
            .collectLatest { (isScrolling, settledPage) ->
                val curIndex = currentTrackIndexState.value
                if (currentTab == NowPlayingTab.PLAYER && !isScrolling) {
                    if (userSwipedPager) {
                        // Swiping through several songs only plays the one they stop on: a new
                        // swipe cancels this wait, so the song, colours and background change once.
                        // Everything is read after it: when a scroll ends the settled page can still
                        // be the old one for a moment, and deciding on that dropped the swipe.
                        kotlinx.coroutines.delay(SWIPE_SETTLE_MS)
                        val page = pagerState.currentPage
                        val queueNow = currentQueueState.value
                        val playing = currentTrackIndexState.value
                        when {
                            page == pendingTargetIndex -> Unit
                            queueNow.isNotEmpty() && page in queueNow.indices && page != playing -> {
                                pendingTargetIndex = page
                                com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(context, queueNow[page])
                                currentOnSwipeToQueueTrackState.value(page)
                            }
                            page == playing -> pendingTargetIndex = null
                        }
                        userSwipedPager = false
                    } else {
                        userSwipedPager = false
                        if (settledPage == curIndex) {
                            pendingTargetIndex = null
                        }
                    }
                }
            }
    }

    // Proactively pre-cache adjacent artwork and blur thumbnails in Coil memory cache
    // The page is read in a flow: as a key it recomposed the whole player on every card passed.
    LaunchedEffect(pagerState, queue) {
        snapshotFlow { pagerState.currentPage }.collectLatest { page ->
        if (queue.isNotEmpty()) {
            val nextTrack = queue.getOrNull(page + 1)
            val prevTrack = queue.getOrNull(page - 1)
            withContext(Dispatchers.IO) {
                val imageLoader = context.imageLoader
                listOfNotNull(nextTrack, prevTrack).forEach { t ->
                    val fullUrl = getHighResArtworkUrl(t.thumbnail)
                    val reqFull = ImageRequest.Builder(context)
                        .data(fullUrl)
                        // PERF FIX #2: Reduced from 1200x1200 to 600x600
                        // 600px is ample for the carousel card display surface.
                        // Palette extraction uses its own 128x128 requests.
                        .size(600, 600)
                        .allowHardware(true)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                    imageLoader.enqueue(reqFull)

                    t.thumbnail?.let { thumb ->
                        val reqBlur = ImageRequest.Builder(context)
                            .data(thumb)
                            .size(256, 256)
                            .allowHardware(false)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .build()
                        imageLoader.enqueue(reqBlur)
                    }
                }
            }
        }
        }
    }

    var showSleepDialog by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showAudioOutputSheet by remember { mutableStateOf(false) }
    // Auralis Connect: signed in, the output button picks the device; this phone's own sound
    // output (Bluetooth, speaker, quality) stays one tap further in that sheet.
    var showConnectSheet by remember { mutableStateOf(false) }
    // The output button is only for this phone's audio route; Connect lives in the mini player and the ⋮ menu.
    fun openOutputPicker() { showAudioOutputSheet = true }
    var showTrackOptions by remember { mutableStateOf(false) }
    // Lyrics source picker for the new and old player designs (immersive has its own).
    var showLyricsProviders by remember { mutableStateOf(false) }
    var pendingProviderPick by remember { mutableStateOf<com.auralis.music.domain.model.LyricsProvider?>(null) }
    val shownLyricsProvider = uiState.lyrics?.provider
    // The sheet closes once the source the user picked is the one on screen.
    LaunchedEffect(shownLyricsProvider) {
        if (pendingProviderPick != null && pendingProviderPick == shownLyricsProvider) {
            pendingProviderPick = null
            showLyricsProviders = false
        }
    }
    var queueOptionsTrack by remember { mutableStateOf<Track?>(null) }
    // The tapped row's queue position: the same song can sit in the queue twice.
    var queueOptionsIndex by remember { mutableIntStateOf(-1) }
    var showOffsetControls by remember { mutableStateOf(false) }
    var showTranslation by remember { mutableStateOf(true) }
    var showManualLyricsSearch by remember { mutableStateOf(false) }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }

    // The player's own clock, sampled once per displayed frame and interpolated
    // between readings. Runs only while lyrics are visible and audio is actually
    // advancing; otherwise it mirrors the coarse 100 ms ticker.
    val lyricsClock = com.auralis.music.ui.lyrics.rememberLyricsClock(
        source = lyricsClockSource,
        enabled = (currentTab == NowPlayingTab.LYRICS ||
            (currentTab == NowPlayingTab.PLAYER && uiState.showInlineLyrics)) && uiState.isPlaying,
        fallbackPositionMs = playbackPositionState
    )

    // Positions stay behind State rather than being unwrapped here. Unwrapping
    // at this level would tie every clock tick to a recomposition of the entire
    // modal; each leaf reads the value it needs instead.
    val seekBarPositionState = remember(playbackPositionState) {
        derivedStateOf {
            if (isScrubbing) scrubPositionMs.toLong() else playbackPositionState.value
        }
    }
    val lyricsPositionState = remember(lyricsClock) {
        derivedStateOf {
            if (isScrubbing) scrubPositionMs.toLong() else lyricsClock.value
        }
    }
    val totalDurationMs = if (uiState.durationMs > 0) uiState.durationMs else (track.duration * 1000L)
    // The host (AuralisApp) draws the real player backdrop when renderBackground = false, so it
    // provides a shared state whose source is that backdrop; fall back to our own otherwise.
    val fallbackClassicLyricsHazeState = remember { HazeState() }
    val classicLyricsHazeState = LocalClassicLyricsHazeState.current ?: fallbackClassicLyricsHazeState

    val appearance = com.auralis.music.ui.theme.LocalAppearanceSettings.current
    val isCuratedPalette = remember(appearance.colorPalette) {
        com.auralis.music.ui.theme.CuratedPalettes.any { it.id == appearance.colorPalette }
    }
    val isDynamicAccent = !isCuratedPalette && (
        appearance.colorPalette == "Dynamic" ||
        appearance.colorPalette == "Dynamic (Material You)" ||
        appearance.dynamicTheme
    )

    // Shared Dynamic Artwork Palette via ArtworkPaletteCache derived from active carousel track
    val sharedPalette by com.auralis.music.ui.theme.ArtworkPaletteCache.currentPalette.collectAsState()
    var lastValidPalette by remember { mutableStateOf(com.auralis.music.ui.theme.ArtworkPaletteCache.currentPalette.value) }

    var activeTrackPalette by remember(activeTrack.id) {
        mutableStateOf(
            com.auralis.music.ui.theme.ArtworkPaletteCache.getOrCreatePalette(context, activeTrack)
        )
    }

    LaunchedEffect(activeTrack.id, activeTrack.thumbnail, isDynamicAccent) {
        if (isDynamicAccent) {
            val palette = com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(
                context = context,
                key = activeTrack.id,
                artworkUrl = activeTrack.thumbnail
            )
            if (!palette.isDefault) {
                activeTrackPalette = palette
            }
        }
    }

    // The real player's backdrop (drawn by AuralisApp) always follows the artwork, whatever the accent
    // palette. Previews that draw their own backdrop (the tour) do the same, or they showed a flat
    // accent-coloured background the player no longer has.
    var artworkBackgroundPalette by remember(activeTrack.id) {
        mutableStateOf(com.auralis.music.ui.theme.ArtworkPaletteCache.getOrCreatePalette(context, activeTrack))
    }
    LaunchedEffect(activeTrack.id, activeTrack.thumbnail, renderBackground) {
        if (!renderBackground) return@LaunchedEffect
        val palette = com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(
            context = context, key = activeTrack.id, artworkUrl = activeTrack.thumbnail)
        if (!palette.isDefault) artworkBackgroundPalette = palette
    }

    val extractedColors = remember(isDynamicAccent, activeTrackPalette, sharedPalette, appearance.colorPalette) {
        if (!isDynamicAccent) {
            // Static Accent Palette: artwork has ZERO effect on the background/theme
            val cur = com.auralis.music.ui.theme.CuratedPalettes.firstOrNull { it.id == appearance.colorPalette }
            if (cur != null) {
                com.auralis.music.ui.theme.ArtworkPalette(
                    primary = cur.primaryDark,
                    secondary = cur.secondaryDark,
                    tertiary = cur.tertiaryDark,
                    seedColor = cur.primaryDark,
                    isMonochrome = cur.id.contains("monochrome", ignoreCase = true),
                    glowColors = listOf(cur.primaryDark, cur.secondaryDark, cur.tertiaryDark)
                )
            } else {
                com.auralis.music.ui.theme.ArtworkPaletteCache.defaultPalette
            }
        } else {
            val candidate = activeTrackPalette.takeIf { !it.isDefault }
                ?: (if (com.auralis.music.ui.theme.ArtworkPaletteCache.isCurrentTrack(activeTrack.id) && !sharedPalette.isDefault) sharedPalette else null)
                ?: lastValidPalette.takeIf { !it.isDefault }
                ?: com.auralis.music.ui.theme.ArtworkPaletteCache.defaultPalette
            if (!candidate.isDefault) {
                lastValidPalette = candidate
            }
            candidate
        }
    }

    // Authoritative background state: strictly anchored to the committed activeTrack.
    // Partial/cancelled swipes move only the album card; the background remains stable
    // on the playing song and transitions exactly once upon a committed track change.
    val dynamicBgData = remember(
        activeTrack,
        extractedColors
    ) {
        DynamicBackgroundData(
            primaryArtworkUrl = activeTrack.thumbnail,
            secondaryArtworkUrl = null,
            swipeFraction = 0f,
            palette = extractedColors
        )
    }

    // Proactively pre-extract artwork palettes in parallel for current + upcoming queue tracks
    // so swiping or fast-skipping immediately hits memory cache with zero delay or color interruption.
    LaunchedEffect(currentTrackIndex, pagerState, currentTab, queue, isDynamicAccent) {
        snapshotFlow { if (currentTab == NowPlayingTab.PLAYER) pagerState.currentPage else currentTrackIndex }.collectLatest { cur ->
        val isImmersive = PlayerDesign.fromDisplayName(appearance.playerDesign) == PlayerDesign.IMMERSIVE
        if (queue.isNotEmpty() && isDynamicAccent && !isImmersive) {
            val immediateTargets = listOfNotNull(
                queue.getOrNull(cur + 1),
                queue.getOrNull(cur - 1)
            ).distinctBy { it.id }

            // Extract immediate adjacent neighbors in parallel without delay
            immediateTargets.forEach { trk ->
                val cached = com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(trk.id)
                if (cached == null || cached.isPlaceholder) {
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(
                            context = context,
                            key = trk.id,
                            artworkUrl = trk.thumbnail
                        )
                    }
                }
            }

            // Delay remaining distant neighbor track extractions until after the background transition settles
            // to keep CPU and IO completely free during the transition animation
            kotlinx.coroutines.delay(350)
            val distantTargets = listOf(2, 3, -2).mapNotNull { offset -> queue.getOrNull(cur + offset) }.distinctBy { it.id }
            kotlinx.coroutines.coroutineScope {
                distantTargets.forEach { targetTrack ->
                    launch(Dispatchers.IO) {
                        val cached = com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(targetTrack.id)
                        if (cached == null || cached.isPlaceholder) {
                            com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(
                                context = context,
                                key = targetTrack.id,
                                artworkUrl = targetTrack.thumbnail
                            )
                        }
                    }
                }
            }
        }
        }
    }

    // Smooth continuous color interpolation executed on song/palette change, completely static while playing
    val colorSpec = tween<Color>(durationMillis = 320, easing = FastOutSlowInEasing)
    val animatedPrimaryColor by androidx.compose.animation.animateColorAsState(extractedColors.primary, colorSpec, label = "animPrimary")

    // Hoisted: transitionSpec is not a composable scope, so reduced-motion-aware
    // specs have to be built out here and captured.
    val favoriteEnter = auralisIconSwapEnter()
    val favoriteExit = auralisIconSwapExit()

    // Fast fade for secondary controls (buttons, scrubber, header) on collapse so
    // only the artwork and title/artist remain visible while contracting into the Mini Player.
    val controlsAlpha by animatedVisibilityScope?.transition?.animateFloat(
        transitionSpec = {
            if (targetState == EnterExitState.Visible) {
                tween(durationMillis = 200, easing = AuralisEasing.Decelerate)
            } else {
                tween(durationMillis = PlayerMotion.ControlsExitDuration, easing = AuralisEasing.Standard)
            }
        },
        label = "nowPlayingControlsAlpha"
    ) { state ->
        if (state == EnterExitState.Visible) 1f else 0f
    } ?: remember { mutableFloatStateOf(1f) }

    val playerBgStyle = remember(appearance.playerBackgroundStyle) {
        val style = PlayerBackgroundStyle.fromKey(appearance.playerBackgroundStyle)
        if (style == PlayerBackgroundStyle.APPLE_MUSIC) PlayerBackgroundStyle.GRADIENT else style
    }
    val playerDesign = PlayerDesign.fromDisplayName(appearance.playerDesign)
    val backdropPalette = if (renderBackground) {
        artworkBackgroundPalette.takeIf { !it.isDefault } ?: extractedColors
    } else {
        sharedPalette
    }
    val blendClassicSliders = playerBgStyle != PlayerBackgroundStyle.FOLLOW_THEME ||
        CanvasBackdrop.isShowing(activeTrack.id)
    val classicSliderTint = when {
        blendClassicSliders -> SliderBackdropInk
        MaterialTheme.dynamicBackground.luminance() > 0.45f -> Color.Black
        else -> Color.White
    }

    // Vibrant gradient palette derived from artwork colors
    val fullGradStops = remember(extractedColors) {
        PlayerGradientPalette.create(
            primary = extractedColors.primary,
            secondary = extractedColors.secondary,
            tertiary = extractedColors.tertiary,
            isMonochrome = extractedColors.isMonochrome
        )
    }

    val buttonTint = when (appearance.playerButtonColors) {
        "Accent Color" -> Color(0xFFEBA671)
        "Dynamic Artwork Vibrant" -> animatedPrimaryColor
        "Monochrome" -> Color(0xFFE0E0E0)
        else -> Color.White
    }

    val playPillBg = when (appearance.playerButtonColors) {
        "Accent Color" -> Color(0xFFEBA671)
        "Dynamic Artwork Vibrant" -> animatedPrimaryColor
        "Monochrome" -> Color(0xFFE0E0E0)
        else -> Color.White
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                clip = true
            }
            .then(
                if (renderBackground) {
                    Modifier.background(
                        when (playerBgStyle) {
                            PlayerBackgroundStyle.FOLLOW_THEME -> MaterialTheme.dynamicBackground
                            else -> Color(0xFF050505)
                        }
                    )
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {} // Intercept all clicks on empty player space to prevent bleed-through to underlying screens
            )
    ) {
        // ====================================================================
        // 1. DYNAMIC BACKGROUND RENDERING (Follow theme, Gradient, Blur, Glow Motion, Apple Music, Live Mesh)
        // ====================================================================
        // The immersive player paints its own backdrop from the cover; the background style is not used there.
        if (renderBackground && playerDesign != PlayerDesign.IMMERSIVE) {
            NowPlayingDynamicBackground(
                style = playerBgStyle,
                activeTrack = activeTrack,
                committedPalette = backdropPalette,
                isPlaying = uiState.isPlaying,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (playerDesign == PlayerDesign.OLD) {
                            Modifier.hazeSource(state = classicLyricsHazeState, zIndex = 0f)
                        } else Modifier
                    )
            )
        }

        // ====================================================================
        // 2. FOREGROUND CONTENT (MODERN VS CLASSIC DESIGN)
        // ====================================================================
        when (playerDesign) {
            PlayerDesign.NEW -> {
            val modernPlayerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(playerStatusBarInsets)
                    .windowInsetsPadding(playerNavigationBarInsets)
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
            // ── TOP BAR: DOWN CHEVRON + NOW PLAYING ARTIST + PULL-DOWN DRAG GESTURE ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = controlsAlpha }
                    .padding(top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp).tactileBounce(scaleDown = 0.88f)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = str(R.string.dismiss),
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(28.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = str(R.string.now_playing_2),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f),
                        letterSpacing = 2.0.sp,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = shownTrack.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.size(40.dp))
            }

            Spacer(modifier = Modifier.height(6.dp))

            // ── ULTRA-PREMIUM FROSTED GLASS SEGMENTED MODE SWITCHER (LYRICS | QUEUE | PLAYER) ──
            // One white pill glides between tabs instead of each tab fading its own background.
            // Its leading edge runs on a stiffer spring than its trailing edge, so the pill
            // stretches toward the destination and settles back with a small overshoot.
            val tabBounds = remember { androidx.compose.runtime.mutableStateMapOf<NowPlayingTab, androidx.compose.ui.geometry.Rect>() }
            val pillLeft = remember { androidx.compose.animation.core.Animatable(0f) }
            val pillRight = remember { androidx.compose.animation.core.Animatable(0f) }
            var pillPlaced by remember { mutableStateOf(false) }
            val pillReducedMotion = LocalReducedMotion.current
            val selectedTabBounds = tabBounds[currentTab]
            LaunchedEffect(currentTab, selectedTabBounds) {
                val b = selectedTabBounds ?: return@LaunchedEffect
                if (!pillPlaced || pillReducedMotion) {
                    pillLeft.snapTo(b.left)
                    pillRight.snapTo(b.right)
                    pillPlaced = true
                    return@LaunchedEffect
                }
                val movingRight = b.left > pillLeft.value
                val lead = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.72f, stiffness = 900f)
                val trail = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.78f, stiffness = 320f)
                launch { pillLeft.animateTo(b.left, if (movingRight) trail else lead) }
                launch { pillRight.animateTo(b.right, if (movingRight) lead else trail) }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = controlsAlpha }
                    .shadow(
                        elevation = 14.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.35f),
                        spotColor = Color.Black.copy(alpha = 0.35f)
                    )
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.18f),
                                Color.White.copy(alpha = 0.08f)
                            )
                        )
                    )
                    .border(
                        1.dp,
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.38f),
                                Color.White.copy(alpha = 0.10f)
                            )
                        ),
                        CircleShape
                    )
                    .padding(4.dp)
                    // Drawn in the same (padded) space the tabs are placed in; reads the
                    // animated edges at draw time only, so the glide never recomposes.
                    .drawBehind {
                        if (!pillPlaced) return@drawBehind
                        val left = pillLeft.value
                        val width = (pillRight.value - left).coerceAtLeast(0f)
                        drawRoundRect(
                            color = Color.Black.copy(alpha = 0.18f),
                            topLeft = androidx.compose.ui.geometry.Offset(left, 2.dp.toPx()),
                            size = androidx.compose.ui.geometry.Size(width, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                        )
                        drawRoundRect(
                            color = Color.White,
                            topLeft = androidx.compose.ui.geometry.Offset(left, 0f),
                            size = androidx.compose.ui.geometry.Size(width, size.height),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                        )
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Tab 1: Lyrics
                PlayerModeTab(
                    weight = 1f,
                    selected = currentTab == NowPlayingTab.LYRICS,
                    onBounds = { if (tabBounds[NowPlayingTab.LYRICS] != it) tabBounds[NowPlayingTab.LYRICS] = it },
                    onClick = { currentTab = NowPlayingTab.LYRICS }
                ) { contentColor, selected ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = str(R.string.lyrics),
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = contentColor
                        )
                    }
                }

                // Tab 2: Queue
                PlayerModeTab(
                    weight = 1.1f,
                    selected = currentTab == NowPlayingTab.QUEUE,
                    onBounds = { if (tabBounds[NowPlayingTab.QUEUE] != it) tabBounds[NowPlayingTab.QUEUE] = it },
                    onClick = { currentTab = NowPlayingTab.QUEUE }
                ) { contentColor, selected ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (
                                androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp /
                                androidx.compose.ui.platform.LocalDensity.current.fontScale < 400f
                            ) str(R.string.queue) else str(R.string.queue_x, uiState.queue.size),
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = contentColor
                        )
                    }
                }

                // Tab 3: Player
                PlayerModeTab(
                    weight = 1f,
                    selected = currentTab == NowPlayingTab.PLAYER,
                    onBounds = { if (tabBounds[NowPlayingTab.PLAYER] != it) tabBounds[NowPlayingTab.PLAYER] = it },
                    onClick = { currentTab = NowPlayingTab.PLAYER }
                ) { contentColor, selected ->
                    Text(
                        text = str(R.string.player),
                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = contentColor
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // ── TAB CONTENT (NO COLLISION) ──
            // Wrapped in a single AnimatedContent so switching mode cross-fades in
            // place instead of hard-cutting. Specs are hoisted because transitionSpec
            // is not a composable scope. SizeTransform(clip = false) stops the
            // outgoing body being clipped to the incoming one's bounds mid-swap.
            val tabBodyEnter = auralisContentEnter()
            val tabBodyExit = auralisContentExit()
            val tabReducedMotion = LocalReducedMotion.current
            // Tabs are built once and kept: switching only slides and fades bodies that already
            // exist. Rebuilding the queue (125 songs) or the lyrics on every switch, inside an
            // AnimatedContent, was what made switching lag.
            NowPlayingTabHost(
                currentTab = currentTab,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { tab ->
                when (tab) {
                // ============================================================
                // 🎤 A. FULL LYRICS VIEW (MATCHING PHOTO 2)
                // ============================================================
                NowPlayingTab.LYRICS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = controlsAlpha }
                    ) {
                        SyncedLyricsView(
                            lyrics = uiState.lyrics,
                            positionState = lyricsPositionState,
                            onSeekTo = { posMs ->
                                onSeekTo(posMs)
                                if (!uiState.isPlaying) {
                                    onPlayPauseClick()
                                }
                            },
                            isLoading = uiState.isLoadingLyrics,
                            lyricsMode = com.auralis.music.domain.model.LyricsMode.CINEMA,
                            offsetMs = uiState.lyricsOffsetMs,
                            onOffsetChange = onLyricsOffsetChange,
                            onSearchManually = { showManualLyricsSearch = true },
                            track = uiState.currentTrack,
                            lyricsClockSource = lyricsClockSource,
                            isPlaying = uiState.isPlaying,
                            isBuffering = uiState.isBuffering,
                            audioLeadingSilenceMs = uiState.audioLeadingSilenceMs
                        )
                        // Where the lyrics came from, with a way to pick another source.
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(start = 24.dp, end = 24.dp, top = 10.dp)
                        ) {
                            LyricsSourceCaption(lyrics = uiState.lyrics, onChange = { showLyricsProviders = true })
                        }
                    }
                }

                // ============================================================
                // ≡♪ B. QUEUE VIEW
                // ============================================================
                NowPlayingTab.QUEUE -> {
                    // Hoist queue snapshot and index so item lambdas don't
                    // capture the entire uiState (avoids full-list recomposition
                    // when unrelated uiState fields change during playback).
                    val queueSnapshot = uiState.queue
                    val queueCurrentIndex = uiState.currentIndex
                    val queueItemShape = remember { RoundedCornerShape(14.dp) }
                    val queueArtworkCorner = remember { 8.dp }
                    val inactiveRowBg = remember { Color.White.copy(alpha = 0.08f) }
                    val subtitleColor = remember { Color.White.copy(alpha = 0.6f) }
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

                    val localQueue = remember {
                        queueSnapshot.map { track ->
                            createQueueTrackItem(track)
                        }.toMutableStateList()
                    }

                    // Opens on Continue Playing, with History (if any) just above it.
                    val initialScrollIndex = remember {
                        val activeIdx = QueueOperations.findActiveTrackIndex(
                            queue = queueSnapshot,
                            currentTrack = uiState.currentTrack,
                            currentIndex = queueCurrentIndex
                        ).coerceAtLeast(0)
                        val played = (0 until activeIdx).count { it in uiState.listenedQueueIndices }
                        if (played > 0) played + 1 else 0
                    }

                    val queueListState = rememberLazyListState(initialFirstVisibleItemIndex = initialScrollIndex)
                    var startDragIndex by remember { mutableIntStateOf(-1) }
                    var lastDragEndTime by remember { mutableLongStateOf(0L) }
                    // Reordering starts locked, as in the old and immersive players: handles and
                    // long-press drag only while the lock beside Continue Playing is open.
                    var queueLocked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }

                    val edgeScrollSpeed = with(density) { 45.dp.toPx() }
                    val scroller = rememberScroller(
                        scrollableState = queueListState,
                        pixelPerSecond = edgeScrollSpeed
                    )
                    val reorderableLazyListState = rememberReorderableLazyListState(
                        lazyListState = queueListState,
                        scroller = scroller
                    ) { from, to ->
                        // Keys, not list positions: the section headers sit between the songs.
                        val fromIndex = localQueue.indexOfFirst { it.instanceId == from.key }
                        val toIndex = localQueue.indexOfFirst { it.instanceId == to.key }
                        if (!queueLocked && fromIndex in localQueue.indices && toIndex in localQueue.indices) {
                            localQueue.add(toIndex, localQueue.removeAt(fromIndex))
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                        }
                    }

                    LaunchedEffect(queueSnapshot) {
                        syncLocalQueueWithSnapshot(localQueue, queueSnapshot, reorderableLazyListState.isAnyItemDragging)
                    }

                    // History holds only the queue occurrences that actually played (marked by the
                    // player once a song plays). Songs jumped over stay unplayed and are skipped:
                    // they show in neither section. Same split as the Classic queue.
                    val playingTrack = uiState.currentTrack
                    val activeQueueIndex by remember(localQueue, playingTrack, queueCurrentIndex) {
                        derivedStateOf {
                            if (playingTrack == null) 0
                            else QueueOperations.findActiveTrackIndex(
                                queue = localQueue.map { it.track },
                                currentTrack = playingTrack,
                                currentIndex = queueCurrentIndex
                            ).coerceAtLeast(0)
                        }
                    }
                    val historyIndices = (0 until activeQueueIndex).filter { it in uiState.listenedQueueIndices }
                    val historyItems = historyIndices.mapNotNull { localQueue.getOrNull(it) }
                    val historyCount = historyItems.size
                    val continueHeaderIndex = if (historyCount > 0) historyCount + 1 else 0

                    // History stays tucked above until the list is pulled down. A short queue can't
                    // scroll Continue Playing to the top on its own (the list stops at its end), so
                    // its end gets just enough room to let it; same as the Classic queue.
                    var viewportHeightPx by remember(queueListState) { mutableIntStateOf(0) }
                    var continueSectionHeightPx by remember(queueListState, historyCount, localQueue.size) { mutableIntStateOf(0) }
                    LaunchedEffect(queueListState, historyCount, localQueue.size) {
                        snapshotFlow { queueListState.layoutInfo }.collect { info ->
                            if (info.totalItemsCount == 0) return@collect
                            viewportHeightPx = info.viewportSize.height
                            val header = info.visibleItemsInfo.firstOrNull { it.index == continueHeaderIndex }
                            val last = info.visibleItemsInfo.firstOrNull { it.index == info.totalItemsCount - 1 }
                            if (header != null && last != null) {
                                continueSectionHeightPx = last.offset + last.size - header.offset
                            }
                        }
                    }
                    val extraBottomPaddingPx = if (continueSectionHeightPx > 0) {
                        (viewportHeightPx - continueSectionHeightPx).coerceAtLeast(0)
                    } else 0
                    var userScrolledQueue by remember(queueListState) { mutableStateOf(false) }
                    LaunchedEffect(queueListState) {
                        snapshotFlow { queueListState.isScrollInProgress }.collect { if (it) userScrolledQueue = true }
                    }
                    // Once the room exists, land on Continue Playing (unless the user already moved).
                    LaunchedEffect(extraBottomPaddingPx) {
                        if (!userScrolledQueue && !reorderableLazyListState.isAnyItemDragging) {
                            queueListState.scrollToItem(continueHeaderIndex)
                        }
                    }

                    // When the song changes, the played one moves up into History; bring Continue
                    // Playing back to the top once the rows have finished sliding.
                    val latestContinueHeaderIndex by rememberUpdatedState(continueHeaderIndex)
                    var lastPlayingQueuePosition by remember { mutableStateOf(playingTrack?.id to queueCurrentIndex) }
                    LaunchedEffect(playingTrack?.id, queueCurrentIndex) {
                        val position = (playingTrack?.id ?: return@LaunchedEffect) to queueCurrentIndex
                        if (position == lastPlayingQueuePosition) return@LaunchedEffect
                        lastPlayingQueuePosition = position
                        if (reorderableLazyListState.isAnyItemDragging) return@LaunchedEffect
                        kotlinx.coroutines.delay(PlayerTransitionMotion.QueuePlacementMillis.toLong() + 40L)
                        val target = latestContinueHeaderIndex
                        if (queueListState.firstVisibleItemIndex != target || queueListState.firstVisibleItemScrollOffset != 0) {
                            queueListState.animateScrollToItem(target)
                        }
                    }

                    // Pre-cache palettes for visible tracks in the Queue so selecting any song hits cache instantly
                    LaunchedEffect(queueListState, localQueue.size, isDynamicAccent) {
                        if (isDynamicAccent) {
                            snapshotFlow {
                                val info = queueListState.layoutInfo
                                val start = info.visibleItemsInfo.firstOrNull()?.index ?: 0
                                val end = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                                // By key: the section headers shift list positions off the queue's.
                                info.visibleItemsInfo.mapNotNull { visible -> localQueue.firstOrNull { it.instanceId == visible.key }?.track }
                            }.distinctUntilChanged()
                                .collect { visibleTracks ->
                                    withContext(Dispatchers.IO) {
                                        visibleTracks.forEach { trk ->
                                            if (com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(trk.id) == null) {
                                                com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(
                                                    context = context,
                                                    key = trk.id,
                                                    artworkUrl = trk.thumbnail
                                                )
                                            }
                                        }
                                    }
                                }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = controlsAlpha }
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // No "Up Next" count here: the old and immersive players open straight on
                            // Continue Playing, and the tab already shows the queue size.
                            Spacer(Modifier.height(8.dp))
                            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                LazyColumn(
                                    state = queueListState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                        bottom = with(density) { extraBottomPaddingPx.toDp() }
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    // History: only songs that actually played. Songs jumped over are skipped, not history.
                                    val queueRow: @Composable androidx.compose.foundation.lazy.LazyItemScope.(QueueTrackItem, Boolean) -> Unit = { item, inHistory ->
                                        val isCurrent = localQueue.getOrNull(activeQueueIndex)?.instanceId == item.instanceId
                                        val primaryColor = MaterialTheme.colorScheme.primary

                                        ReorderableItem(
                                            state = reorderableLazyListState,
                                            key = item.instanceId,
                                            animateItemModifier = Modifier.animateItem(
                                                fadeInSpec = null,
                                                // A song that has just become History jumps to its place above
                                                // instead of sliding up through the songs below.
                                                placementSpec = if (inHistory) null else PlayerTransitionMotion.queuePlacement,
                                                fadeOutSpec = null
                                            )
                                        ) { isDragging ->
                                            var isHandleHeld by remember { mutableStateOf(false) }
                                            var isRowHeld by remember { mutableStateOf(false) }
                                            fun queuePosition(): Int {
                                                val localIndex = localQueue.indexOfFirst { it.instanceId == item.instanceId }
                                                if (localIndex < 0) return -1
                                                val occurrence = localQueue.take(localIndex).count { it.track.id == item.track.id }
                                                return queueSnapshot.indices.filter { queueSnapshot[it].id == item.track.id }.getOrNull(occurrence) ?: localIndex
                                            }
                                            val swipeEnabled = !isCurrent && queueLocked && !reorderableLazyListState.isAnyItemDragging
                                            // Swipe right: play this song next. Swipe left: take it out of the queue.
                                            com.auralis.music.ui.components.SwipeableTrackContainer(
                                                onPlayNext = if (swipeEnabled && onReorderQueue != null) {
                                                    {
                                                        val from = queuePosition()
                                                        val current = uiState.currentIndex.takeIf { queueSnapshot.getOrNull(it)?.id == uiState.currentTrack?.id }
                                                            ?: queueSnapshot.indexOfFirst { it.id == uiState.currentTrack?.id }
                                                        val to = if (from < current) current else current + 1
                                                        if (from >= 0 && current >= 0 && to in queueSnapshot.indices && from != to) onReorderQueue(from, to)
                                                        com.auralis.music.ui.components.AppPillManager.showPill(
                                                            str(if (from == to) R.string.already_playing_next_x else R.string.playing_next_x, item.track.title)
                                                        )
                                                    }
                                                } else null,
                                                // Swipe left: the song goes to the end of the queue (it is already in it).
                                                onAddToQueue = if (swipeEnabled && onReorderQueue != null) {
                                                    {
                                                        val from = queuePosition()
                                                        val to = queueSnapshot.lastIndex
                                                        if (from >= 0 && to >= 0 && from != to) onReorderQueue(from, to)
                                                        com.auralis.music.ui.components.AppPillManager.showPill(str(R.string.added_to_queue_x, item.track.title))
                                                    }
                                                } else null,
                                                onRemoveFromPlaylist = if (swipeEnabled && onRemoveQueueItem != null) {
                                                    { queuePosition().takeIf { it >= 0 }?.let { onRemoveQueueItem(it) } }
                                                } else null,
                                                removeOnSwipeLeft = true
                                            ) {
                                            // Same row as the Classic queue: no card, no drag highlight; the current
                                            // song is marked by a play/pause badge on its artwork and a bold title.
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(queueItemShape)
                                                    .pointerInput(item.instanceId) {
                                                        awaitEachGesture {
                                                            awaitFirstDown(requireUnconsumed = false)
                                                            var longPressed = false
                                                            try {
                                                                withTimeout(350L) {
                                                                    waitForUpOrCancellation()
                                                                }
                                                            } catch (_: TimeoutCancellationException) {
                                                                longPressed = true
                                                                isRowHeld = true
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                            }
                                                            if (longPressed) {
                                                                waitForUpOrCancellation()
                                                                isRowHeld = false
                                                            }
                                                        }
                                                    }
                                                    .longPressDraggableHandle(
                                                        enabled = !queueLocked,
                                                        onDragStarted = {
                                                            isRowHeld = true
                                                            startDragIndex = localQueue.indexOfFirst { it.instanceId == item.instanceId }
                                                        },
                                                        onDragStopped = {
                                                            isRowHeld = false
                                                            lastDragEndTime = System.currentTimeMillis()
                                                            val finalIdx = localQueue.indexOfFirst { it.instanceId == item.instanceId }
                                                            val startIdx = startDragIndex
                                                            if (startIdx != -1 && finalIdx != -1 && startIdx != finalIdx) {
                                                                onReorderQueue?.invoke(startIdx, finalIdx)
                                                            }
                                                            startDragIndex = -1
                                                        }
                                                    )
                                                    .clickable(
                                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                                        indication = null,
                                                        enabled = !reorderableLazyListState.isAnyItemDragging && (System.currentTimeMillis() - lastDragEndTime > 450L)
                                                    ) {
                                                        if (System.currentTimeMillis() - lastDragEndTime <= 450L) return@clickable
                                                        // This row's own occurrence: the same song can sit in the queue twice.
                                                        val actualIndex = queuePosition()
                                                        if (actualIndex >= 0) {
                                                            skipPagerAnimation = true
                                                            com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(context, item.track)
                                                            onSelectQueueTrack(actualIndex)
                                                        }
                                                    }
                                                    .padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                                    ArtworkCard(
                                                        url = item.track.thumbnail,
                                                        modifier = Modifier.fillMaxSize(),
                                                        cornerRadius = queueArtworkCorner,
                                                        contentDescription = item.track.title
                                                    )
                                                    if (isCurrent) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxSize()
                                                                .clip(RoundedCornerShape(queueArtworkCorner))
                                                                .background(Color.Black.copy(alpha = 0.30f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = if (uiState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                                contentDescription = str(R.string.currently_playing),
                                                                tint = Color.White,
                                                                modifier = Modifier.size(24.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.track.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                                        color = Color.White,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = if (item.track.duration > 0L) {
                                                            "${item.track.artist} · ${formatTime(item.track.duration * 1000L)}"
                                                        } else item.track.artist,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = subtitleColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        queueOptionsIndex = localQueue.indexOfFirst { it.instanceId == item.instanceId }
                                                        queueOptionsTrack = item.track
                                                    },
                                                    modifier = Modifier.size(40.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.MoreVert,
                                                        contentDescription = str(R.string.options_for_x, item.track.title),
                                                        tint = Color.White,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                }

                                                // Drag Handle (comfortable hit area, visual grip), only while unlocked.
                                                if (!queueLocked) Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .pointerInput(item.instanceId) {
                                                            awaitEachGesture {
                                                                awaitFirstDown(requireUnconsumed = false)
                                                                isHandleHeld = true
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                waitForUpOrCancellation()
                                                                isHandleHeld = false
                                                            }
                                                        }
                                                        .draggableHandle(
                                                            onDragStarted = {
                                                                isHandleHeld = true
                                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                                startDragIndex = localQueue.indexOfFirst { it.instanceId == item.instanceId }
                                                            },
                                                            onDragStopped = {
                                                                isHandleHeld = false
                                                                lastDragEndTime = System.currentTimeMillis()
                                                                val finalIdx = localQueue.indexOfFirst { it.instanceId == item.instanceId }
                                                                val startIdx = startDragIndex
                                                                if (startIdx != -1 && finalIdx != -1 && startIdx != finalIdx) {
                                                                    onReorderQueue?.invoke(startIdx, finalIdx)
                                                                }
                                                                startDragIndex = -1
                                                            }
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.DragHandle,
                                                        contentDescription = str(R.string.drag_to_reorder_song),
                                                        tint = Color.White.copy(alpha = 0.7f),
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                            }
                                            }
                                        }
                                    }
                                    if (historyCount > 0) {
                                        item(key = "queue_history_header", contentType = "queue_header") {
                                            ClassicQueueSectionHeader(
                                                title = str(R.string.history),
                                                modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
                                            )
                                        }
                                        items(items = historyItems, key = { it.instanceId }, contentType = { "queue_track" }) { queueRow(it, true) }
                                    }
                                    item(key = "queue_continue_header", contentType = "queue_header") {
                                        ClassicQueueSectionHeader(
                                            title = str(R.string.continue_playing),
                                            modifier = Modifier
                                                .animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
                                                .padding(top = if (historyCount > 0) 10.dp else 0.dp),
                                            action = {
                                                IconButton(
                                                    onClick = {
                                                        queueLocked = !queueLocked
                                                        Toast.makeText(
                                                            context,
                                                            if (queueLocked) str(R.string.queue_locked) else str(R.string.queue_unlocked_drag_the_handles_to_reord),
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    },
                                                    modifier = Modifier.size(36.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = if (queueLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                                                        contentDescription = if (queueLocked) str(R.string.unlock_queue_reordering) else str(R.string.lock_queue_reordering),
                                                        tint = if (queueLocked) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.75f),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        )
                                    }
                                    items(
                                        items = localQueue.subList(activeQueueIndex.coerceAtMost(localQueue.size), localQueue.size).toList(),
                                        key = { it.instanceId },
                                        contentType = { "queue_track" }
                                    ) { queueRow(it, false) }
                                }
                            }
                        }
                    }
                }

                // ============================================================
                // 🎵 C. MAIN PLAYER VIEW (ALBUM ART, SCRUBBER, CONTROLS, UTILITY)
                // ============================================================
                NowPlayingTab.PLAYER -> {
                    AdaptivePlayerBody {
                        val spacing = playerSpacingScale()
                        Spacer(modifier = Modifier.playerGap(ideal = 8.dp, minimum = 2.dp, grow = 0.5f))

                        // ── CENTER ARTWORK WITH AMBIENT HALO GLOW ──
                        // The body keeps this slot at its full width-derived square; gaps and
                        // text below give up height first.
                        BoxWithConstraints(
                            modifier = Modifier.playerArtwork(widthFraction = 0.98f),
                            contentAlignment = Alignment.Center
                        ) {
                            val artworkSide = minOf(maxWidth * 0.98f, maxHeight)
                            // Main Album Artwork Carousel (Native Jetpack Compose Horizontal Pager)
                            HorizontalPager(
                                state = pagerState,
                                key = { page -> "${queue.getOrNull(page)?.id.orEmpty()}_$page" },
                                userScrollEnabled = appearance.enableSwipeToChangeSong && !followHostOnly,
                                beyondViewportPageCount = 1,
                                flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                                    state = pagerState,
                                    snapPositionalThreshold = 0.35f
                                ),
                                modifier = Modifier
                                    .size(artworkSide)
                                    // No shadow here: it is drawn for the whole pager, so it showed
                                    // as a box behind the cards while they shrink mid-swipe.
                                    .graphicsLayer {
                                        shape = RoundedCornerShape(28.dp)
                                        clip = true
                                    }
                            ) { page ->
                                val pageTrack = if (queue.isNotEmpty() && page in queue.indices) {
                                    val qTrack = queue[page]
                                    if (qTrack.id == activeTrack.id) activeTrack else qTrack
                                } else {
                                    activeTrack
                                }
                                val pageDepthModifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val pageOffset = kotlin.math.abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                            .coerceIn(0f, 1f)
                                        val scale = 1f - (pageOffset * 0.15f)
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                    .drawWithContent {
                                        drawContent()
                                        val pageOffset = kotlin.math.abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                            .coerceIn(0f, 1f)
                                        if (pageOffset > 0.001f) {
                                            // Draw-time scrim overlay: dims the outgoing card as it recedes,
                                            // preserving the depth visual language without forcing an offscreen FBO.
                                            drawRoundRect(
                                                color = Color.Black,
                                                alpha = (pageOffset * 0.75f).coerceIn(0f, 0.75f),
                                                cornerRadius = CornerRadius(28.dp.toPx(), 28.dp.toPx())
                                            )
                                        }
                                    }

                                // Only the playing page claims the shared key — the pager
                                // keeps neighbours composed off-screen and two live layouts
                                // holding one key at once is undefined.
                                if (appearance.hidePlayerThumbnail) {
                                    Box(
                                        modifier = pageDepthModifier
                                            .background(
                                                Brush.radialGradient(
                                                    listOf(
                                                        Color(0xFFEBA671).copy(alpha = 0.35f),
                                                        Color(0xFF221E1A),
                                                        Color(0xFF141210)
                                                    )
                                                )
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = Color(0xFFEBA671),
                                            modifier = Modifier.size(68.dp)
                                        )
                                    }
                                } else {
                                    val isSharedArtworkActive = (page == (pendingTargetIndex ?: currentTrackIndex) && pageTrack.id == activeTrack.id)
                                    key(pageTrack.id) {
                                        Box(
                                            modifier = pageDepthModifier.hiddenWhileCanvasBackdrop(pageTrack.id),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ArtworkCard(
                                                url = pageTrack.thumbnail,
                                                fallbackTrack = pageTrack,
                                                modifier = playerSharedArtwork(
                                                    sharedTransitionScope = if (isSharedArtworkActive) sharedTransitionScope else null,
                                                    animatedVisibilityScope = if (isSharedArtworkActive) animatedVisibilityScope else null,
                                                    enabled = isSharedArtworkActive
                                                ).fillMaxSize(),
                                                cornerRadius = playerArtworkCorner(
                                                    animatedVisibilityScope = if (isSharedArtworkActive) animatedVisibilityScope else null,
                                                    expanded = true
                                                ),
                                                elevation = 0.dp,
                                                contentDescription = pageTrack.title,
                                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                                highRes = true,
                                                // Smooth crossfade if artwork is loading asynchronously
                                                crossfade = true
                                            )
                                            if (isSharedArtworkActive) {
                                                AnimatedCover(pageTrack, uiState.isPlaying, Modifier.fillMaxSize().clip(
                                                    RoundedCornerShape(playerArtworkCorner(
                                                        animatedVisibilityScope = animatedVisibilityScope,
                                                        expanded = true
                                                    ))
                                                ), spotifyTrackId = uiState.lyrics?.takeIf { pageTrack.id == uiState.currentTrack?.id }?.spotifyTrackId)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Cover-to-lyric and lyric-to-title match the classic player's reference
                        // spacing, scaled to the screen width; spare height goes above the cover
                        // and under the deck.
                        Spacer(modifier = Modifier.playerGap(ideal = 13.dp * spacing, minimum = 6.dp))

                        if (!uiState.showInlineLyrics) {
                            // Hidden preview keeps its room so the cover and title stay put.
                            Spacer(modifier = Modifier.playerGap(ideal = inlineLyricsSlotHeight(), minimum = 0.dp))
                            Spacer(modifier = Modifier.playerGap(ideal = 15.dp * spacing, minimum = 4.dp))
                        } else {
                            InlinePlayerLyrics(
                                lyrics = uiState.lyrics,
                                positionState = lyricsPositionState,
                                offsetMs = uiState.lyricsOffsetMs,
                                isLoading = uiState.isLoadingLyrics,
                                trackId = track.id,
                                isPlaying = uiState.isPlaying,
                                isBuffering = uiState.isBuffering,
                                onOpenFullLyrics = { currentTab = NowPlayingTab.LYRICS }
                            )
                            Spacer(modifier = Modifier.playerGap(ideal = 15.dp * spacing, minimum = 4.dp))
                        }

                        // ── TRACK INFO & ACTION BUTTONS (ADD TO PLAYLIST + LIKE HEART) ──
                        AdaptiveTrackActions {
                            Column {
                                TrackInfoTransition(
                                    track = shownTrack,
                                    queue = queue,
                                    onArtistClick = onArtistClick,
                                    onDismiss = onDismiss,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(
                                            playerSharedTrackInfo(
                                                sharedTransitionScope = sharedTransitionScope,
                                                animatedVisibilityScope = animatedVisibilityScope,
                                                enabled = true
                                            )
                                        )
                                )
                            }

                            // ── SEGMENTED CAPSULE PILL (PLAYLIST + DOWNLOAD + LIKE + MORE) ──
                            val downloadedIds by com.auralis.music.data.download.AuralisDownloadManager.downloadedTrackIds.collectAsState()
                            val isDownloaded = track.id in downloadedIds
                            val activeDownloads by com.auralis.music.data.download.AuralisDownloadManager.activeDownloads.collectAsState()
                            val isDownloading = track.id in activeDownloads

                            Row(
                                modifier = Modifier
                                    .height(38.dp)
                                    .graphicsLayer { alpha = controlsAlpha },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 1. Left Segment: Add to Playlist (Pill curved on left)
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 38.dp)
                                        .clip(RoundedCornerShape(topStart = 19.dp, bottomStart = 19.dp, topEnd = 5.dp, bottomEnd = 5.dp))
                                        .background(Color.White)
                                        .tactileBounce(scaleDown = 0.86f, onClick = { if (demoControls != null) demoControls.notice("You can save songs to playlists from the full player after the tour.") else showPlaylistPicker = true }),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                                        contentDescription = str(R.string.add_to_playlist_2),
                                        tint = Color.Black,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(3.dp))

                                // 2. Middle Segment: Download Button (Permanently visible)
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 38.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color.White)
                                        .tactileBounce(
                                            scaleDown = 0.86f,
                                            onClick = {
                                                if (demoControls != null) {
                                                    demoControls.notice("Downloads are available from the full player after the tour.")
                                                } else if (isDownloaded) {
                                                    com.auralis.music.data.download.AuralisDownloadManager.removeDownload(track.id)
                                                    Toast.makeText(context, str(R.string.download_removed), Toast.LENGTH_SHORT).show()
                                                } else {
                                                    com.auralis.music.data.download.AuralisDownloadManager.downloadTrack(track)
                                                    Toast.makeText(context, str(R.string.downloading_song), Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = if (isDownloading) 1 else if (isDownloaded) 2 else 0,
                                        transitionSpec = { favoriteEnter togetherWith favoriteExit },
                                        label = "nowPlayingDownload"
                                    ) { state ->
                                        when (state) {
                                            1 -> CircularProgressIndicator(
                                                modifier = Modifier.size(15.dp),
                                                color = Color.Black,
                                                strokeWidth = 1.8.dp
                                            )
                                            2 -> Icon(
                                                imageVector = Icons.Default.DownloadDone,
                                                contentDescription = str(R.string.downloaded),
                                                tint = Color.Black,
                                                modifier = Modifier.size(19.dp)
                                            )
                                            else -> Icon(
                                                imageVector = Icons.Default.Download,
                                                contentDescription = str(R.string.download_song),
                                                tint = Color.Black,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.width(3.dp))

                                // 3. Like Heart Button
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 38.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color.White)
                                        .tactileBounce(scaleDown = 0.86f, onClick = onToggleFavorite),
                                    contentAlignment = Alignment.Center
                                ) {
                                    AnimatedContent(
                                        targetState = uiState.isFavorite,
                                        transitionSpec = { favoriteEnter togetherWith favoriteExit },
                                        label = "nowPlayingFavorite"
                                    ) { favorited ->
                                        Icon(
                                            imageVector = if (favorited) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = if (favorited) str(R.string.favorited) else str(R.string.favorite),
                                            tint = if (favorited) Color(0xFFFF4081) else Color.Black,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(3.dp))

                                // 4. Right Segment: More Options (Pill curved on right)
                                Box(
                                    modifier = Modifier
                                        .size(width = 38.dp, height = 38.dp)
                                        .clip(RoundedCornerShape(topStart = 5.dp, bottomStart = 5.dp, topEnd = 19.dp, bottomEnd = 19.dp))
                                        .background(Color.White)
                                        .tactileBounce(scaleDown = 0.86f, onClick = { if (demoControls != null) demoControls.notice("Song options are available from the full player after the tour.") else showTrackOptions = true }),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = str(R.string.more_options),
                                        tint = Color.Black,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.playerGap(ideal = 14.dp, minimum = 6.dp))

                        // ── TIME SCRUBBER SLIDER & TIMESTAMPS (SQUIGGLY WAVEFORM) ──
                        // Wrapped so the per-tick position read happens inside a
                        // leaf composable's own restart scope. Read here, it
                        // would invalidate this entire player tab every frame.
                        PositionSlider(
                            positionState = seekBarPositionState,
                            totalDurationMs = totalDurationMs,
                            isPlaying = uiState.isPlaying,
                            sliderStyle = appearance.playerSliderStyle,
                            onValueChange = { frac ->
                                isScrubbing = true
                                scrubPositionMs = frac * totalDurationMs
                            },
                            onValueChangeFinished = {
                                isScrubbing = false
                                onSeekTo(scrubPositionMs.toLong())
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = controlsAlpha }
                        )

                        Spacer(modifier = Modifier.playerGap(ideal = 16.dp, minimum = 8.dp))

                        // ── MAIN PLAYBACK CONTROLS (PREVIOUS, WIDE THICK WHITE PLAY/PAUSE PILL, NEXT) ──
                        Row(
                            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = controlsAlpha },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Previous Button (Circular Dark Glass)
                            Box(
                                 modifier = Modifier
                                     .size(58.dp)
                                     .clip(CircleShape)
                                     .background(Color.White.copy(alpha = 0.12f))
                                     .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                                     .tactileBounce(scaleDown = 0.94f, onClick = handlePrevious),
                                 contentAlignment = Alignment.Center
                             ) {
                                 Icon(
                                     imageVector = Icons.Default.SkipPrevious,
                                     contentDescription = str(R.string.previous),
                                     tint = buttonTint,
                                     modifier = Modifier.size(30.dp)
                                 )
                             }

                             // Wide Thick Play/Pause Button Pill with Bouncy Feedback
                             Box(
                                 modifier = Modifier
                                     .height(66.dp)
                                     .weight(1f)
                                     .padding(horizontal = 14.dp)
                                     .shadow(
                                         elevation = 16.dp,
                                         shape = CircleShape,
                                         ambientColor = Color.Black.copy(alpha = 0.40f),
                                         spotColor = Color.Black.copy(alpha = 0.40f)
                                     )
                                     .clip(CircleShape)
                                     .background(playPillBg)
                                     .tactileBounce(scaleDown = 0.86f, onClick = onPlayPauseClick),
                                 contentAlignment = Alignment.Center
                             ) {
                                 AnimatedContent(
                                     targetState = uiState.isPlaying,
                                     transitionSpec = {
                                         (fadeIn(animationSpec = tween(180)) + scaleIn(initialScale = 0.80f, animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)))
                                             .togetherWith(fadeOut(animationSpec = tween(120)) + scaleOut(targetScale = 0.80f, animationSpec = tween(120)))
                                     },
                                     label = "PlayPauseButtonAnimation"
                                 ) { isPlaying ->
                                     Row(
                                         verticalAlignment = Alignment.CenterVertically,
                                         horizontalArrangement = Arrangement.Center
                                     ) {
                                         Icon(
                                             imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                             contentDescription = if (isPlaying) str(R.string.pause) else str(R.string.play),
                                             tint = if (playPillBg == Color.White) Color.Black else Color.Black,
                                             modifier = Modifier.size(28.dp)
                                         )
                                         Spacer(modifier = Modifier.width(8.dp))
                                         Text(
                                             text = if (isPlaying) str(R.string.pause) else str(R.string.play),
                                             color = Color.Black,
                                             fontWeight = FontWeight.ExtraBold,
                                             fontSize = 17.sp
                                         )
                                     }
                                 }
                             }

                             // Next Button (Circular Dark Glass)
                             Box(
                                 modifier = Modifier
                                     .size(58.dp)
                                     .clip(CircleShape)
                                     .background(Color.White.copy(alpha = 0.12f))
                                     .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                                     .tactileBounce(scaleDown = 0.94f, onClick = handleNext),
                                 contentAlignment = Alignment.Center
                             ) {
                                 Icon(
                                     imageVector = Icons.Default.SkipNext,
                                     contentDescription = str(R.string.next),
                                     tint = buttonTint,
                                     modifier = Modifier.size(30.dp)
                                 )
                             }
                        }

                        Spacer(modifier = Modifier.playerGap(ideal = 34.dp, minimum = 12.dp))

                        // ── SECONDARY CONTROLS (STANDALONE FLOATING ICONS: SLEEP, SHUFFLE, REPEAT, AUDIO OUTPUT) ──
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = controlsAlpha },
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 1. Sleep Timer (Crescent Moon)
                            PlayerUtilityIcon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = str(R.string.sleep_timer),
                                active = uiState.sleepTimerSeconds > 0 || uiState.isSleepTimerEndOfSong,
                                onClick = { showSleepDialog = true }
                            )

                            // 2. Shuffle
                            PlayerUtilityIcon(
                                imageVector = Icons.Default.Shuffle,
                                contentDescription = str(R.string.shuffle),
                                active = uiState.isShuffled,
                                onClick = { onToggleShuffle() }
                            )

                            // 3. Repeat
                            PlayerUtilityIcon(
                                imageVector = when (uiState.repeatMode) {
                                    RepeatMode.ONE -> Icons.Default.RepeatOne
                                    else -> Icons.Default.Repeat
                                },
                                contentDescription = str(R.string.repeat),
                                active = uiState.repeatMode != RepeatMode.OFF,
                                onClick = { onToggleRepeat() }
                            )

                            // 4. Audio Output & Device Switcher
                            PlayerUtilityIcon(
                                imageVector = AudioOutputIcon,
                                contentDescription = str(R.string.audio_output_quality),
                                active = false,
                                onClick = { if (demoControls != null) demoControls.notice("Demo audio stays silent. The volume slider only changes the preview.") else openOutputPicker() }
                            )
                        }

                        Spacer(modifier = Modifier.playerGap(ideal = 18.dp, minimum = 6.dp, grow = 0.5f))
                    }
                }
            }
        }
            }
            }
            modernPlayerContent()
            }
            PlayerDesign.OLD -> {
            CompositionLocalProvider(
                LocalClassicLyricsHazeState provides classicLyricsHazeState,
                LocalLyricsSourcePicker provides { showLyricsProviders = true },
                LocalPlayerSliderBlend provides blendClassicSliders,
                LocalPlayerSliderTint provides classicSliderTint,
                LocalConnectDevicesAction provides { showConnectSheet = true }
            ) {
                ClassicPlayerContainer(
                    track = shownTrack,
                    uiState = uiState,
                    currentTab = currentTab,
                    onTabChange = { currentTab = it },
                    pagerState = pagerState,
                    queue = queue,
                    currentTrackIndex = currentTrackIndex,
                    seekBarPositionState = seekBarPositionState,
                    totalDurationMs = totalDurationMs,
                    isScrubbing = isScrubbing,
                    onScrubbing = { scrubbing, posMs ->
                        isScrubbing = scrubbing
                        if (scrubbing) scrubPositionMs = posMs.toFloat()
                    },
                    onSeekTo = { posMs ->
                        isScrubbing = false
                        onSeekTo(posMs)
                    },
                    onPlayPauseClick = onPlayPauseClick,
                    onNextClick = handleNext,
                    onPreviousClick = handlePrevious,
                    onToggleShuffle = onToggleShuffle,
                    onToggleRepeat = onToggleRepeat,
                    onToggleFavorite = onToggleFavorite,
                    onDismiss = onDismiss,
                    onSelectQueueTrack = onSelectQueueTrack,
                    onReorderQueue = onReorderQueue,
                    onRemoveQueueItem = onRemoveQueueItem,
                    onShowTrackOptions = { if (demoControls != null) demoControls.notice("Song options are available from the full player after the tour.") else showTrackOptions = true },
                    onShowQueueTrackOptions = {
                        queueOptionsIndex = -1
                        queueOptionsTrack = it
                    },
                    onShowSleepDialog = { showSleepDialog = true },
                    onShowOutputPicker = { if (demoControls != null) demoControls.notice("Demo audio stays silent. The volume slider only changes the preview.") else openOutputPicker() },
                    lyricsPositionState = lyricsPositionState,
                    lyricsClockSource = lyricsClockSource,
                    onLyricsOffsetChange = onLyricsOffsetChange,
                    onSearchLyricsManually = { showManualLyricsSearch = true },
                    controlsAlpha = controlsAlpha,
                    enableSwipeToChangeSong = appearance.enableSwipeToChangeSong,
                    hidePlayerThumbnail = appearance.hidePlayerThumbnail,
                    cropAlbumArt = appearance.cropAlbumArt,
                    sliderStyle = appearance.playerSliderStyle,
                    standardLyricsBlur = appearance.standardLyricsBlur,
                    onArtistClick = onArtistClick
                )
            }
            }
            PlayerDesign.IMMERSIVE -> {
                ImmersivePlayerContainer(
                    track = activeTrack,
                    canvasBackdropEnabled = canvasBackdropEnabled,
                    titleTrack = { shownTrack },
                    onHeroSwipeStart = { userSwipedPager = true },
                    uiState = uiState,
                    currentTab = currentTab,
                    onTabChange = { currentTab = it },
                    pagerState = pagerState,
                    queue = queue,
                    currentTrackIndex = currentTrackIndex,
                    seekBarPositionState = seekBarPositionState,
                    totalDurationMs = totalDurationMs,
                    isScrubbing = isScrubbing,
                    onScrubbing = { scrubbing, posMs ->
                        isScrubbing = scrubbing
                        if (scrubbing) scrubPositionMs = posMs.toFloat()
                    },
                    onSeekTo = { posMs ->
                        isScrubbing = false
                        onSeekTo(posMs)
                    },
                    onPlayPauseClick = onPlayPauseClick,
                    onNextClick = handleNext,
                    onPreviousClick = handlePrevious,
                    onToggleShuffle = onToggleShuffle,
                    onToggleRepeat = onToggleRepeat,
                    onToggleFavorite = onToggleFavorite,
                    onDismiss = onDismiss,
                    onSelectQueueTrack = onSelectQueueTrack,
                    onReorderQueue = onReorderQueue,
                    onRemoveQueueItem = onRemoveQueueItem,
                    onShowTrackOptions = { if (demoControls != null) demoControls.notice("Song options are available from the full player after the tour.") else showTrackOptions = true },
                    onShowQueueTrackOptions = {
                        queueOptionsIndex = -1
                        queueOptionsTrack = it
                    },
                    onShowSleepDialog = { showSleepDialog = true },
                    onShowOutputPicker = { if (demoControls != null) demoControls.notice("Demo audio stays silent. The volume slider only changes the preview.") else openOutputPicker() },
                    onOpenListenTogether = onOpenListenTogether,
                    lyricsProviders = lyricsProviders,
                    lyricsProviderPicks = lyricsProviderPicks,
                    onPickLyricsProvider = onPickLyricsProvider,
                    lyricsPositionState = lyricsPositionState,
                    lyricsClockSource = lyricsClockSource,
                    onLyricsOffsetChange = onLyricsOffsetChange,
                    onSearchLyricsManually = { showManualLyricsSearch = true },
                    controlsAlpha = controlsAlpha,
                    enableSwipeToChangeSong = appearance.enableSwipeToChangeSong,
                    hidePlayerThumbnail = appearance.hidePlayerThumbnail,
                    cropAlbumArt = appearance.cropAlbumArt,
                    sliderStyle = appearance.playerSliderStyle,
                    standardLyricsBlur = appearance.standardLyricsBlur,
                    onArtistClick = onArtistClick,
                    onAddToPlaylist = { if (demoControls != null) demoControls.notice("You can save songs to playlists from the full player after the tour.") else showPlaylistPicker = true }
                )
            }
        }

        // Dedicated device picker below the volume bar, available on every player design.
        if (currentTab != NowPlayingTab.LYRICS) com.auralis.music.ui.connect.ConnectPlayerBar(
            accent = animatedPrimaryColor,
            onOpen = { showConnectSheet = true },
            modifier = Modifier.align(Alignment.BottomCenter)
                .windowInsetsPadding(playerNavigationBarInsets)
                .padding(bottom = 64.dp)
        )
    }

    // Direct Track Options Bottom Sheet
    if (showLyricsProviders) {
        val trackId = uiState.currentTrack?.id
        LyricsProviderSheet(
            providers = lyricsProviders,
            currentProvider = shownLyricsProvider?.takeIf { uiState.lyrics?.lines?.isNotEmpty() == true },
            currentSyncType = uiState.lyrics?.syncType,
            status = if (lyricsProviderPicks.trackId == trackId) lyricsProviderPicks.status else emptyMap(),
            syncTypes = if (lyricsProviderPicks.trackId == trackId) lyricsProviderPicks.syncTypes else emptyMap(),
            onPick = { provider ->
                pendingProviderPick = provider
                onPickLyricsProvider(provider)
            },
            onDismiss = {
                pendingProviderPick = null
                showLyricsProviders = false
            }
        )
    }

    if (showTrackOptions) {
        val isPinned = isTrackPinned?.invoke(track.id) == true
        // Inside the player the menu knows whether lyrics are up: the lyrics tab counts too.
        val baseActions = com.auralis.music.ui.components.LocalSongPresentationActions.current
        val playerActions = baseActions?.copy(
            isLyricsShown = { t ->
                t.id == track.id && (currentTab == NowPlayingTab.LYRICS || uiState.showInlineLyrics)
            },
            hideLyrics = { t ->
                currentTab = NowPlayingTab.PLAYER
                baseActions.hideLyrics(t)
            }
        )
        CompositionLocalProvider(com.auralis.music.ui.components.LocalSongPresentationActions provides playerActions) {
        TrackOptionsMenu(
            track = track,
            isFavorite = uiState.isFavorite,
            userPlaylists = userPlaylists,
            onToggleFavorite = onToggleFavorite,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            isPinned = isPinned,
            onPinToSpeedDial = { onPinTrackToSpeedDial?.invoke(track) },
            // These three were never wired for the player's own ⋮ sheet, so "Start radio",
            // "View artist" and "View album" silently did nothing from the player.
            onStartRadio = { onStartRadioTrack(track) },
            onGoToArtist = { artistName ->
                onArtistClick?.invoke(com.auralis.music.domain.model.Artist(
                    id = "", name = artistName
                ))
            },
            onGoToAlbum = { albumId, albumTitle, albumArtist, albumArt ->
                openAlbumFor(track, albumId, albumTitle, albumArtist, albumArt, onAlbumClick)
            },
            onAddToPlaylist = { playlist ->
                onAddToPlaylist(playlist.id, track)
            },
            onCreatePlaylistAndAdd = { title ->
                onCreatePlaylistAndAdd(title, track)
            },
            onConnectDevices = { showConnectSheet = true },
            onDismiss = { showTrackOptions = false }
        )
        }
    }

    // Queue rows use the same track-action sheet, but actions target the selected row,
    // never the currently playing song. This sheet belongs only to the classic branch.
    queueOptionsTrack?.let { selectedTrack ->
        if (demoControls != null) {
            com.auralis.music.ui.components.AuralisAlertDialog(onDismissRequest = { queueOptionsTrack = null },
                title = { androidx.compose.material3.Text("Demo queue") },
                text = { androidx.compose.material3.Text("Select songs and reorder this queue. Library actions are available after the tour.") },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { queueOptionsTrack = null }) { androidx.compose.material3.Text("OK") } }
            )
        } else TrackOptionsMenu(
            track = selectedTrack,
            isFavorite = isFavoriteTrack(selectedTrack.id),
            userPlaylists = userPlaylists,
            onToggleFavorite = { onToggleFavoriteTrack(selectedTrack) },
            onPlayNext = { onPlayNextTrack(selectedTrack) },
            onAddToQueue = { onAddToQueueTrack(selectedTrack) },
            onRemoveFromQueue = onRemoveQueueItem?.let { remove ->
                val removeIndex = queueOptionsIndex.takeIf { uiState.queue.getOrNull(it)?.id == selectedTrack.id }
                    ?: uiState.queue.indexOfFirst { it.id == selectedTrack.id }
                // The song that is playing is not "up next"; skipping it is a separate action.
                if (removeIndex < 0 || removeIndex == uiState.currentIndex) null else { { remove(removeIndex) } }
            },
            onStartRadio = { onStartRadioTrack(selectedTrack) },
            onGoToArtist = { artistName ->
                onArtistClick?.invoke(com.auralis.music.domain.model.Artist(
                    id = "", name = artistName
                ))
            },
            onGoToAlbum = { albumId, albumTitle, albumArtist, albumArt ->
                openAlbumFor(selectedTrack, albumId, albumTitle, albumArtist, albumArt, onAlbumClick)
            },
            onAddToPlaylist = { playlist -> onAddToPlaylist(playlist.id, selectedTrack) },
            onCreatePlaylistAndAdd = { title -> onCreatePlaylistAndAdd(title, selectedTrack) },
            onDismiss = { queueOptionsTrack = null },
            queueReferenceStyle = true
        )
    }

    // Direct Add to Playlist Bottom Sheet (Shows all user playlists + Create new)
    if (showPlaylistPicker) {
        PlaylistPickerBottomSheet(
            track = track,
            userPlaylists = userPlaylists,
            onAddToPlaylist = { playlist ->
                onAddToPlaylist(playlist.id, track)
                showPlaylistPicker = false
            },
            onCreatePlaylistAndAdd = { title ->
                onCreatePlaylistAndAdd(title, track)
                showPlaylistPicker = false
            },
            onDismiss = { showPlaylistPicker = false }
        )
    }

    if (showConnectSheet) {
        com.auralis.music.ui.connect.ConnectDevicePickerSheet(
            onDismiss = { showConnectSheet = false },
            accentColor = animatedPrimaryColor,
            onOpenPhoneOutput = { showConnectSheet = false; showAudioOutputSheet = true }
        )
    }

    // Direct Audio Output & Device Switcher Bottom Sheet
    if (showAudioOutputSheet) {
        AudioOutputBottomSheet(
            currentQuality = currentQuality,
            onAudioQualityChange = onAudioQualityChange,
            onDismiss = { showAudioOutputSheet = false },
            accentColor = animatedPrimaryColor
        )
    }

    // Sleep Timer Dialog
    if (showSleepDialog) {
        SleepTimerDialog(
            currentSeconds = uiState.sleepTimerSeconds,
            isEndOfSongActive = uiState.isSleepTimerEndOfSong,
            onSelectMinutes = { minutes ->
                onSleepTimerSelect(minutes)
                showSleepDialog = false
            },
            onReset = {
                onSleepTimerSelect(0)
            },
            onDismiss = { showSleepDialog = false }
        )
    }

    // Manual Lyrics Search Modal
    if (showManualLyricsSearch) {
        ManualLyricsSearchModal(
            initialTitle = track.title,
            initialArtist = track.artist,
            onDismiss = { showManualLyricsSearch = false },
            onSearch = { customTitle, customArtist ->
                onSearchLyricsManually?.invoke(customTitle, customArtist)
            }
        )
    }
}

/**
 * One segment of the Lyrics | Queue | Player switcher.
 *
 * Extracted so the selection cross-fade recomposes three small lambdas rather than
 * the whole modal body, which owns the aurora canvas and the artwork pager. The
 * design is unchanged — only the hard flip between states is now interpolated.
 */
@Composable
private fun RowScope.PlayerModeTab(
    weight: Float,
    selected: Boolean,
    onBounds: (androidx.compose.ui.geometry.Rect) -> Unit,
    onClick: () -> Unit,
    content: @Composable (contentColor: Color, selected: Boolean) -> Unit
) {
    val contentColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) Color.Black else Color.White.copy(alpha = 0.75f),
        animationSpec = motionTween(AuralisDuration.Fast, AuralisEasing.Standard),
        label = "playerModeTabContent"
    )

    // The selected background is the switcher's shared sliding pill; this tab only
    // reports where it sits so the pill knows where to go.
    Box(
        modifier = Modifier
            .weight(weight)
            .onGloballyPositioned { coords ->
                val pos = coords.positionInParent()
                onBounds(
                    androidx.compose.ui.geometry.Rect(
                        pos.x, pos.y,
                        pos.x + coords.size.width, pos.y + coords.size.height
                    )
                )
            }
            .clip(CircleShape)
            .tactileBounce(scaleDown = 0.92f, onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        content(contentColor, selected)
    }
}

/**
 * Standalone floating secondary control icon (sleep timer, shuffle, repeat, audio output).
 *
 * 48.dp touch target with 24.dp icon size, tactile bounce press interaction,
 * tint animation, and cross-fade icon transitions.
 */
@Composable
private fun PlayerUtilityIcon(
    imageVector: ImageVector,
    contentDescription: String,
    active: Boolean,
    activeTint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    val tint by androidx.compose.animation.animateColorAsState(
        targetValue = if (active) activeTint else Color.White.copy(alpha = 0.70f),
        animationSpec = motionTween(AuralisDuration.Fast, AuralisEasing.Standard),
        label = "playerUtilityTint"
    )
    val iconEnter = auralisIconSwapEnter()
    val iconExit = auralisIconSwapExit()

    Box(
        modifier = Modifier
            .size(48.dp)
            .tactileBounce(scaleDown = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = imageVector,
            transitionSpec = { iconEnter togetherWith iconExit },
            label = "playerUtilityIcon"
        ) { vector ->
            Icon(
                imageVector = vector,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Isolates the per-frame position read in its own recomposition scope.
 *
 * `AuralisPlayerSlider` needs the position as a plain `Long`, so somebody has to
 * unwrap the [State]. Doing it here means the clock invalidates only this
 * function; doing it at the call site would invalidate every control on the
 * player tab, sixty times a second.
 */
@Composable
private fun PositionSlider(
    positionState: State<Long>,
    totalDurationMs: Long,
    isPlaying: Boolean,
    sliderStyle: String,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val posMs = positionState.value
    AuralisPlayerSlider(
        value = if (totalDurationMs > 0) (posMs.toFloat() / totalDurationMs).coerceIn(0f, 1f) else 0f,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        isPlaying = isPlaying,
        currentPosMs = posMs,
        totalDurationMs = totalDurationMs,
        sliderStyle = sliderStyle,
        activeTrackColor = Color.White,
        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
        thumbColor = Color.White,
        textColor = Color.White.copy(alpha = 0.70f),
        modifier = modifier
    )
}

/**
 * Compatibility alias for NowPlayingSheet
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingSheet(
    uiState: PlayerUiState,
    playbackPositionState: State<Long>,
    lyricsClockSource: com.auralis.music.data.service.PlaybackClockSource? = null,
    playbackSpeed: Float = 1.0f,
    userPlaylists: List<Playlist> = emptyList(),
    onPlayPauseClick: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNextClick: () -> Unit,
    onPreviousClick: () -> Unit,
    /**
     * Listen Together guest: the song carousel only follows the room. Next/previous are plain
     * next/previous (the host carries them out) and swiping can't pick a song, which otherwise
     * moved the carousel to a song the room never played.
     */
    followHostOnly: Boolean = false,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleLyricsView: () -> Unit = {},
    onLyricsOffsetChange: (Long) -> Unit = {},
    onSleepTimerSelect: (Int) -> Unit,
    onSelectQueueTrack: (Int) -> Unit,
    onSwipeToQueueTrack: (Int) -> Unit = onSelectQueueTrack,
    onReorderQueue: ((Int, Int) -> Unit)? = null,
    onRemoveQueueItem: ((Int) -> Unit)? = null,
    onAddToPlaylist: (String, Track) -> Unit = { _, _ -> },
    onCreatePlaylistAndAdd: (String, Track) -> Unit = { _, _ -> },
    onPlayNext: () -> Unit = {},
    onAddToQueue: () -> Unit = {},
    onPlayNextTrack: (Track) -> Unit = {},
    onAddToQueueTrack: (Track) -> Unit = {},
    onToggleFavoriteTrack: (Track) -> Unit = {},
    isFavoriteTrack: (String) -> Boolean = { false },
    onStartRadioTrack: (Track) -> Unit = {},
    onAlbumClick: ((com.auralis.music.domain.model.PlaylistResult) -> Unit)? = null,
    onArtistClick: ((com.auralis.music.domain.model.Artist) -> Unit)? = null,
    onDismiss: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier
) {
    NowPlayingModal(
        uiState = uiState,
        followHostOnly = followHostOnly,
        playbackPositionState = playbackPositionState,
        lyricsClockSource = lyricsClockSource,
        playbackSpeed = playbackSpeed,
        userPlaylists = userPlaylists,
        onPlayPauseClick = onPlayPauseClick,
        onSeekTo = onSeekTo,
        onNextClick = onNextClick,
        onPreviousClick = onPreviousClick,
        onToggleShuffle = onToggleShuffle,
        onToggleRepeat = onToggleRepeat,
        onToggleFavorite = onToggleFavorite,
        onSetPlaybackSpeed = {},
        onSleepTimerSelect = onSleepTimerSelect,
        onSelectQueueTrack = onSelectQueueTrack,
        onSwipeToQueueTrack = onSwipeToQueueTrack,
        onReorderQueue = onReorderQueue,
        onRemoveQueueItem = onRemoveQueueItem,
        onLyricsOffsetChange = onLyricsOffsetChange,
        onAddToPlaylist = onAddToPlaylist,
        onCreatePlaylistAndAdd = onCreatePlaylistAndAdd,
        onPlayNext = onPlayNext,
        onAddToQueue = onAddToQueue,
        onPlayNextTrack = onPlayNextTrack,
        onAddToQueueTrack = onAddToQueueTrack,
        onToggleFavoriteTrack = onToggleFavoriteTrack,
        isFavoriteTrack = isFavoriteTrack,
        onStartRadioTrack = onStartRadioTrack,
        onAlbumClick = onAlbumClick,
        onArtistClick = onArtistClick,
        onDismiss = onDismiss,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        modifier = modifier
    )
}

// ============================================================================
// ⏱️ DIALOG HELPERS
// ============================================================================

@Composable
private fun SleepTimerDialog(
    currentSeconds: Long,
    isEndOfSongActive: Boolean = false,
    onSelectMinutes: (Int) -> Unit,
    onReset: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var selectedMinutes by remember {
        mutableIntStateOf(
            if (currentSeconds > 0 && !isEndOfSongActive) {
                ((currentSeconds + 59) / 60).toInt().coerceIn(5, 120)
            } else 30
        )
    }
    var isEndOfSong by remember { mutableStateOf(isEndOfSongActive) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val outlineVariantColor = MaterialTheme.colorScheme.outlineVariant

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(surfaceColor)
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. Title
                Text(
                    text = str(R.string.sleep_timer_2),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Normal,
                    color = onSurfaceColor,
                    fontSize = 22.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                // 2. Active status badge or duration readout
                if (currentSeconds > 0) {
                    val m = currentSeconds / 60
                    val s = currentSeconds % 60
                    val timerStatus = if (isEndOfSongActive) {
                        str(R.string.active_stops_at_end_of_song_x_x, m, String.format("%02d", s))
                    } else {
                        str(R.string.active_x_x_remaining, m, String.format("%02d", s))
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(primaryColor.copy(alpha = 0.15f))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = timerStatus,
                            style = MaterialTheme.typography.labelMedium,
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                val durationText = if (isEndOfSong) {
                    str(R.string.end_of_song)
                } else if (selectedMinutes >= 60) {
                    val h = selectedMinutes / 60
                    val m = selectedMinutes % 60
                    if (m == 0) "$h ${if (h == 1) "hour" else "hours"}"
                    else "$h hr $m min"
                } else {
                    "$selectedMinutes minutes"
                }

                Text(
                    text = durationText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = onSurfaceVariantColor,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(26.dp))

                // 3. Custom Dotted Slider Track
                val minMinutes = 5f
                val maxMinutes = 120f
                val fraction = ((selectedMinutes - minMinutes) / (maxMinutes - minMinutes)).coerceIn(0f, 1f)

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    val widthPx = constraints.maxWidth.toFloat()
                    val trackHeight = 16.dp
                    val trackCorner = 8.dp

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(trackHeight)
                            .clip(RoundedCornerShape(trackCorner))
                            .background(primaryColor.copy(alpha = 0.18f))
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val newFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                                    val rawMin = (minMinutes + newFraction * (maxMinutes - minMinutes)).toInt()
                                    selectedMinutes = ((rawMin + 2) / 5 * 5).coerceIn(5, 120)
                                    isEndOfSong = false
                                }
                            }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onHorizontalDrag = { change, _ ->
                                        val newFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                                        val rawMin = (minMinutes + newFraction * (maxMinutes - minMinutes)).toInt()
                                        selectedMinutes = ((rawMin + 2) / 5 * 5).coerceIn(5, 120)
                                        isEndOfSong = false
                                    }
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val activeWidth = if (isEndOfSong) 0f else w * fraction

                            // Active Track
                            if (activeWidth > 0f) {
                                drawRoundRect(
                                    color = primaryColor,
                                    size = Size(activeWidth, h),
                                    cornerRadius = CornerRadius(h / 2, h / 2)
                                )
                            }

                            // Dotted Tick Marks
                            val numDots = 24
                            for (i in 0..numDots) {
                                val dotX = (w / numDots) * i
                                val isCovered = dotX <= activeWidth && !isEndOfSong
                                drawCircle(
                                    color = if (isCovered) onPrimaryColor.copy(alpha = 0.45f) else primaryColor.copy(alpha = 0.85f),
                                    radius = 2.dp.toPx(),
                                    center = Offset(dotX, h / 2)
                                )
                            }
                        }
                    }

                    // Vertical Pill Thumb Indicator
                    if (!isEndOfSong) {
                        val thumbOffset = ((maxWidth - 6.dp) * fraction)
                        Box(
                            modifier = Modifier
                                .padding(start = thumbOffset)
                                .size(width = 6.dp, height = 34.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(primaryColor)
                                .border(0.5.dp, surfaceColor.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                // 4. "End of song" Pill Button
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isEndOfSong) primaryColor else Color.Transparent)
                        .border(
                            1.dp,
                            if (isEndOfSong) primaryColor else outlineVariantColor.copy(alpha = 0.6f),
                            CircleShape
                        )
                        .clickable { isEndOfSong = !isEndOfSong }
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = str(R.string.end_of_song),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (isEndOfSong) onPrimaryColor else onSurfaceColor.copy(alpha = 0.85f)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // 5. Stacked Action Buttons (OK, Reset, Cancel)
                val buttonCardBg = primaryColor.copy(alpha = 0.16f).compositeOver(surfaceColor)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(buttonCardBg)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // OK Button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                                .clickable {
                                    if (isEndOfSong) {
                                        onSelectMinutes(-1)
                                    } else {
                                        onSelectMinutes(selectedMinutes)
                                    }
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "OK",
                                color = primaryColor,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                        }

                        HorizontalDivider(
                            color = surfaceColor,
                            thickness = 2.dp
                        )

                        // Reset Button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clickable {
                                    selectedMinutes = 30
                                    isEndOfSong = false
                                    onReset()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = str(R.string.reset),
                                color = primaryColor,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                        }

                        HorizontalDivider(
                            color = surfaceColor,
                            thickness = 2.dp
                        )

                        // Cancel Button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .clip(RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp))
                                .clickable {
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = str(R.string.cancel),
                                color = primaryColor,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatTime(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%d:%02d", minutes, seconds)
}

// ============================================================================
// 🎵 SMOOTH TRACK INFO TRANSITION (GPU-ACCELERATED, ZERO-JITTER)
// ============================================================================

internal data class VisualTrackInfo(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnail: String = ""
)

internal class TrackInfoTransitionState(
    initialTrack: VisualTrackInfo
) {
    var currentTrack by mutableStateOf(initialTrack)
        private set
    var previousTrack by mutableStateOf<VisualTrackInfo?>(null)
        private set
    var isForward by mutableStateOf(true)
        private set
    var isAnimating by mutableStateOf(false)
        private set
    var animationTriggerCount: Int = 0
        private set

    fun updateTrack(
        newTrack: VisualTrackInfo,
        queue: List<Track>
    ): Boolean {
        if (newTrack.id == currentTrack.id) {
            updateMetadata(newTrack.title, newTrack.artist, newTrack.thumbnail)
            return false
        }

        if (newTrack.id.isBlank()) return false

        val targetIdx = queue.indexOfFirst { it.id == newTrack.id }
        val prevIdx = queue.indexOfFirst { it.id == currentTrack.id }
        isForward = when {
            prevIdx >= 0 && targetIdx >= 0 -> {
                if (prevIdx == queue.lastIndex && targetIdx == 0) true
                else if (prevIdx == 0 && targetIdx == queue.lastIndex) false
                else targetIdx >= prevIdx
            }
            else -> true
        }

        previousTrack = currentTrack
        currentTrack = newTrack
        isAnimating = true
        animationTriggerCount++
        return true
    }

    fun updateMetadata(title: String, artist: String, thumbnail: String) {
        if (title != currentTrack.title || artist != currentTrack.artist || thumbnail != currentTrack.thumbnail) {
            currentTrack = currentTrack.copy(title = title, artist = artist, thumbnail = thumbnail)
        }
    }

    fun completeAnimation() {
        previousTrack = null
        isAnimating = false
    }
}

@Composable
internal fun TrackInfoTransition(
    track: Track,
    queue: List<Track>,
    onArtistClick: ((com.auralis.music.domain.model.Artist) -> Unit)? = null,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val visualTrack = remember(track.id) {
        VisualTrackInfo(track.id, track.title, track.artist, track.thumbnail)
    }
    val state = remember { TrackInfoTransitionState(visualTrack) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(track.id) {
        val triggered = state.updateTrack(
            VisualTrackInfo(track.id, track.title, track.artist, track.thumbnail),
            queue
        )
        if (triggered) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 300,
                    easing = FastOutSlowInEasing
                )
            )
            state.completeAnimation()
        }
    }

    LaunchedEffect(track.title, track.artist, track.thumbnail) {
        state.updateMetadata(track.title, track.artist, track.thumbnail)
    }

    val isAnimating = state.isAnimating && state.previousTrack != null
    val isForward = state.isForward
    val slideDistancePx = with(androidx.compose.ui.platform.LocalDensity.current) { 60.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds(),
        contentAlignment = Alignment.CenterStart
    ) {
        val prev = state.previousTrack
        if (isAnimating && prev != null) {
            TrackTextContent(
                title = prev.title,
                artist = prev.artist,
                onArtistClick = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val p = progress.value
                        translationX = if (isForward) -slideDistancePx * p else slideDistancePx * p
                        alpha = (1f - (p * 1.5f)).coerceIn(0f, 1f)
                    }
            )
        }

        val curr = state.currentTrack
        TrackTextContent(
            title = curr.title,
            artist = curr.artist,
            onArtistClick = onArtistClick?.let {
                {
                    it(com.auralis.music.domain.model.Artist(id = "", name = curr.artist, thumbnail = curr.thumbnail))
                    onDismiss()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    if (isAnimating) {
                        val p = progress.value
                        translationX = if (isForward) slideDistancePx * (1f - p) else -slideDistancePx * (1f - p)
                        alpha = ((p - 0.15f) / 0.85f).coerceIn(0f, 1f)
                    } else {
                        translationX = 0f
                        alpha = 1f
                    }
                }
        )
    }
}

@Composable
private fun TrackTextContent(
    title: String,
    artist: String,
    onArtistClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val fit = LocalPlayerFit.current
    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 20.sp * fit.titleScale,
            modifier = Modifier.basicMarquee()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = artist,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.65f),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontSize = 14.sp * fit.artistScale,
            modifier = Modifier.clickable(enabled = onArtistClick != null) {
                onArtistClick?.invoke()
            }
        )
    }
}

/**
 * Opens the album page from a track's options sheet. Without a resolved album ID the old code
 * did nothing; like Home, fall back to the resolver cache and then an "album-<trackId>" key so
 * the album screen can look the album up by title/artist.
 */
private fun openAlbumFor(
    track: Track,
    albumId: String?,
    albumTitle: String,
    albumArtist: String?,
    albumArt: String?,
    onAlbumClick: ((com.auralis.music.domain.model.PlaylistResult) -> Unit)?
) {
            val cached = com.auralis.music.data.network.AlbumMetadataResolver.getCached(track.title, track.artist, track.album)
    onAlbumClick?.invoke(
        com.auralis.music.domain.model.PlaylistResult(
            id = albumId?.takeIf { it.isNotBlank() } ?: cached?.albumId?.takeIf { it.isNotBlank() } ?: "album-${track.id}",
            title = albumTitle,
            author = albumArtist ?: cached?.artistName ?: track.artist,
            thumbnail = albumArt ?: cached?.albumArt ?: track.thumbnail
        )
    )
}

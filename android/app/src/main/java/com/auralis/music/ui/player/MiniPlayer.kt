package com.auralis.music.ui.player

import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Person
import com.auralis.music.domain.model.MiniPlayerDesign
import com.auralis.music.ui.theme.ArtworkPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.dynamicSurface
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.ArtworkCard
import com.auralis.music.ui.components.getHighResArtworkUrl
import com.auralis.music.ui.components.getOptimizedThumbnailUrl
import com.auralis.music.ui.components.tactileBounce
import com.auralis.music.ui.glass.liquidGlass
import com.auralis.music.ui.theme.AuralisDuration
import com.auralis.music.ui.theme.AuralisEasing
import com.auralis.music.ui.theme.auralisIconSwapEnter
import com.auralis.music.ui.theme.auralisIconSwapExit
import com.auralis.music.ui.theme.motionTween

/**
 * Standard height of the floating MiniPlayer pill.
 */
val MiniPlayerHeight: Dp = 68.dp

/** The expanded design's two rows (song + controls) need more room than the pill. */
val ExpandedMiniPlayerHeight: Dp = 132.dp

/**
 * Height the app reserves for the mini-player. One fixed 68dp for every design cut the expanded
 * design's control row off (regressed in 52f428a, which clamped the host to MiniPlayerHeight).
 */
/** False while the full player covers the mini player (it stays composed then): its background stops animating. */
val LocalMiniPlayerOnScreen = androidx.compose.runtime.compositionLocalOf { true }

fun miniPlayerHeightFor(design: String): Dp =
    if (design == MiniPlayerDesign.EXPANDED.displayName) ExpandedMiniPlayerHeight else MiniPlayerHeight

/**
 * Normalizes any stored setting string into one of the selectable Mini-Player themes:
 * 1. Gradient (Vibrant dynamic horizontal gradient matching reference)
 * 2. Apple Liquid Glass (Ultra-premium frosted glassmorphism liquid pill)
 * 3. Blur (Atmospheric album artwork blur)
 * 4. Dark Black (Clean deep AMOLED black)
 */
fun normalizeMiniPlayerTheme(style: String): String {
    return PlayerBackgroundStyle.fromKey(style).displayName
}

/**
 * Stable wrapper for mini-player playback progress state.
 * Reading [progress] inside [Modifier.drawWithContent] registers a Compose state read
 * in the draw phase only, triggering draw invalidation on every playback position update
 * without causing any recomposition of the surrounding UI.
 */
@Stable
class ProgressState(
    private val positionState: State<Long>,
    private val durationState: State<Long>,
) {
    val progress: Float
        get() {
            val duration = durationState.value
            return if (duration > 0L) {
                (positionState.value.toFloat() / duration).coerceIn(0f, 1f)
            } else 0f
        }
}

/**
 * Pixel-Perfect Floating MiniPlayer Pill:
 * - Truly floating independently above the UI with transparent surroundings
 * - Exactly 4 selectable visual themes:
 *   1. Gradient: Rich dynamic horizontal gradient (dark moody left -> vibrant neon right) based on album art
 *   2. Apple Liquid Glass: Frosted liquid glassmorphism with specular edges, fluid refraction, and prismatic glow
 *   3. Blur: Atmospheric heavily blurred album artwork with clean contrast overlay
 *   4. Dark Black: Minimal, solid deep AMOLED black
 * - Interactive Horizontal Swipe Gesture: smoothly slide left/right between tracks in queue
 * - Interactive Vertical Drag-Down Gesture: drag/swipe down to dismiss the current track
 * - Left circular album art disc with circular progress indicator ring + centered Play/Pause toggle
 * - Middle track title and subtitle artist name (clicking opens the full Now Playing screen)
 * - Right 3 responsive action buttons: Listen Together, Add to Playlist (+), and Favorite Heart
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MiniPlayer(
    track: Track?,
    isPlaying: Boolean,
    progress: Float = 0f, // 0.0f to 1.0f
    progressProvider: (() -> Float)? = null,
    progressState: ProgressState? = null,
    queue: List<Track> = emptyList(),
    currentIndex: Int = 0,
    isFavorite: Boolean = false,
    userScrollEnabled: Boolean = true,
    hazeState: HazeState? = null,
    onPlayPauseClick: () -> Unit,
    onNextClick: (() -> Unit)? = null,
    onPreviousClick: (() -> Unit)? = null,
    onSelectQueueTrack: ((Int) -> Unit)? = null,
    onSwipeToQueueTrack: ((Int) -> Unit)? = onSelectQueueTrack,
    onFavoriteToggle: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    onClick: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    /** Auralis Connect: the device line and button; null when signed out or nothing to connect. */
    connect: com.auralis.music.ui.connect.MiniConnect? = null,
    /** False while the full player is up; the pill's play/pause fades 5s after this turns true. */
    isFullyCollapsed: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (track == null && queue.isEmpty()) return

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val appearance = com.auralis.music.ui.theme.LocalAppearanceSettings.current
    val sensitivityRatio = (appearance.miniPlayerSwipeSensitivity / 100f).coerceIn(0.10f, 1.0f)

    val effectiveProgressProvider = progressProvider ?: { progressState?.progress ?: progress }

    val queueTracks = remember(track, queue) {
        if (queue.isNotEmpty()) {
            queue
        } else if (track != null) {
            listOf(track)
        } else {
            emptyList()
        }
    }

    val pageCount = queueTracks.size.coerceAtLeast(1)
    val safeCurrentIndex = remember(currentIndex, track, queueTracks) {
        if (currentIndex in queueTracks.indices && track != null && queueTracks[currentIndex].id == track.id) {
            return@remember currentIndex
        }
        if (track != null) {
            val found = queueTracks.indexOfFirst { it.id == track.id }
            if (found >= 0) return@remember found
        }
        if (currentIndex in queueTracks.indices) {
            currentIndex
        } else {
            0
        }
    }

    val pagerState = key(appearance.miniPlayerDesign) {
        rememberPagerState(
            initialPage = safeCurrentIndex.coerceIn(0, pageCount - 1)
        ) { pageCount }
    }

    // Shuffle on/off moves the playing song to a new index: snap there before the frame is
    // measured instead of sliding through the song that took its old place.
    val lastPlayingSlot = remember { arrayOf<Any?>(track?.id, safeCurrentIndex) }
    androidx.compose.runtime.SideEffect {
        val movedFrom = lastPlayingSlot[1] as Int
        if (track != null && lastPlayingSlot[0] == track.id && movedFrom != safeCurrentIndex &&
            pagerState.currentPage == movedFrom && !pagerState.isScrollInProgress && safeCurrentIndex in 0 until pageCount) {
            pagerState.requestScrollToPage(safeCurrentIndex)
        }
        lastPlayingSlot[0] = track?.id
        lastPlayingSlot[1] = safeCurrentIndex
    }

    var pendingTargetIndex by remember(appearance.miniPlayerDesign) { mutableStateOf<Int?>(null) }
    var isProgrammaticScroll by remember(appearance.miniPlayerDesign) { mutableStateOf(false) }
    var userSwipedPager by remember(appearance.miniPlayerDesign) { mutableStateOf(false) }

    val currentSafeIndexState = rememberUpdatedState(safeCurrentIndex)
    val currentQueueTracksState = rememberUpdatedState(queueTracks)
    val currentOnSwipeToQueueTrackState = rememberUpdatedState(onSwipeToQueueTrack)
    val currentOnNextClickState = rememberUpdatedState(onNextClick)
    val currentOnPreviousClickState = rememberUpdatedState(onPreviousClick)

    // Listen strictly to physical drag interactions initiated by user touch
    LaunchedEffect(pagerState) {
        pagerState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is androidx.compose.foundation.interaction.DragInteraction.Start -> {
                    userSwipedPager = true
                }
            }
        }
    }

    // External track index changes (e.g. background completion, notification, playlist tap, full modal, or design switch)
    LaunchedEffect(safeCurrentIndex, track?.id, appearance.miniPlayerDesign) {
        if (pendingTargetIndex != null) {
            if (safeCurrentIndex == pendingTargetIndex) {
                pendingTargetIndex = null
            } else {
                // User explicitly swiped to pendingTargetIndex and playback is still catching up.
                // DO NOT force-scroll backwards to safeCurrentIndex!
                return@LaunchedEffect
            }
        }
        if (safeCurrentIndex in 0 until pageCount && pagerState.currentPage != safeCurrentIndex) {
            isProgrammaticScroll = true
            try {
                if (kotlin.math.abs(pagerState.currentPage - safeCurrentIndex) <= 1) {
                    pagerState.animateScrollToPage(
                        page = safeCurrentIndex,
                        animationSpec = androidx.compose.animation.core.tween(
                            durationMillis = 350,
                            easing = androidx.compose.animation.core.FastOutSlowInEasing
                        )
                    )
                } else {
                    pagerState.scrollToPage(safeCurrentIndex)
                }
            } catch (_: Exception) {
                try {
                    pagerState.scrollToPage(safeCurrentIndex)
                } catch (_: Exception) {}
            } finally {
                isProgrammaticScroll = false
            }
        }
    }

    // Safety timeout: Ensure pendingTargetIndex is never locked indefinitely if track loading fails
    LaunchedEffect(pendingTargetIndex) {
        if (pendingTargetIndex != null) {
            kotlinx.coroutines.delay(2500)
            pendingTargetIndex = null
        }
    }

    val context = LocalContext.current

    // Proactively pre-extract artwork palettes for neighboring tracks in the queue
    // so swiping immediately hits memory cache with zero delay or theme interruption.
    LaunchedEffect(safeCurrentIndex, queueTracks) {
        if (queueTracks.isNotEmpty()) {
            val nextTrack = queueTracks.getOrNull(safeCurrentIndex + 1)
            val prevTrack = queueTracks.getOrNull(safeCurrentIndex - 1)
            val nextNextTrack = queueTracks.getOrNull(safeCurrentIndex + 2)
            withContext(Dispatchers.IO) {
                for (neighborTrack in listOfNotNull(nextTrack, prevTrack, nextNextTrack)) {
                    if (com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(neighborTrack.id) == null) {
                        com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(
                            context = context,
                            key = neighborTrack.id,
                            artworkUrl = neighborTrack.thumbnail
                        )
                    }
                }
            }
        }
    }

    // User swipe gestures settled on a different page -> switch track immediately & update theme
    LaunchedEffect(pagerState) {
        snapshotFlow { Pair(pagerState.isScrollInProgress, pagerState.settledPage) }
            .distinctUntilChanged()
            .collectLatest { (isScrolling, newPage) ->
                val curSafeIndex = currentSafeIndexState.value
                val curTracks = currentQueueTracksState.value
                if (!isScrolling) {
                    if (userSwipedPager && !isProgrammaticScroll) {
                        // Swiping through several songs only plays the one they stop on: a new
                        // swipe cancels this wait, so the song, colours and background change once.
                        kotlinx.coroutines.delay(SWIPE_SETTLE_MS)
                        userSwipedPager = false
                        if (curTracks.isNotEmpty() && newPage in curTracks.indices && newPage != curSafeIndex) {
                            pendingTargetIndex = newPage
                            val targetTrack = curTracks[newPage]
                            // Immediately update dynamic theme palette for target track off main thread
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(context, targetTrack)
                            }
                            val onSelect = currentOnSwipeToQueueTrackState.value
                            if (onSelect != null) {
                                onSelect(newPage)
                            } else if (newPage > curSafeIndex) {
                                currentOnNextClickState.value?.invoke()
                            } else if (newPage < curSafeIndex) {
                                currentOnPreviousClickState.value?.invoke()
                            }
                        } else if (newPage == curSafeIndex) {
                            pendingTargetIndex = null
                        }
                    } else {
                        userSwipedPager = false
                        if (newPage == curSafeIndex) {
                            pendingTargetIndex = null
                        }
                    }
                }
            }
    }

    // Active track directly follows the current visible carousel page during user swipes;
    // otherwise it strictly stays in sync with the currently playing track.
    val activeTrack = if (userSwipedPager || pendingTargetIndex != null || pagerState.isScrollInProgress) {
        if (queueTracks.isNotEmpty() && pagerState.currentPage in queueTracks.indices) {
            val qTrack = queueTracks[pagerState.currentPage]
            if (qTrack.id == track?.id) track else qTrack
        } else {
            track ?: queueTracks.getOrNull(safeCurrentIndex)
        }
    } else {
        track ?: queueTracks.getOrNull(safeCurrentIndex)
    }

    // Shared Dynamic Artwork Palette Extraction via ArtworkPaletteCache
    val sharedPalette by com.auralis.music.ui.theme.ArtworkPaletteCache.currentPalette.collectAsState()
    val currentDisplayTrack = activeTrack ?: track ?: queueTracks.getOrNull(safeCurrentIndex)
    var lastValidPalette by remember { mutableStateOf(com.auralis.music.ui.theme.ArtworkPaletteCache.currentPalette.value) }
    val extractedColors = if (currentDisplayTrack != null) {
        val cached = com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(currentDisplayTrack.id)
            ?: com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(currentDisplayTrack.thumbnail)
        when {
            cached != null && !cached.isDefault -> {
                lastValidPalette = cached
                cached
            }
            !sharedPalette.isDefault && com.auralis.music.ui.theme.ArtworkPaletteCache.isCurrentTrack(currentDisplayTrack.id) -> {
                lastValidPalette = sharedPalette
                sharedPalette
            }
            !lastValidPalette.isDefault -> {
                lastValidPalette
            }
            else -> {
                com.auralis.music.ui.theme.ArtworkPaletteCache.defaultPalette
            }
        }
    } else {
        com.auralis.music.ui.theme.ArtworkPaletteCache.defaultPalette
    }

    val isLightMode = appearance.appTheme == "Light Mode"

    // Active Mini-Player Visual Theme (Follow theme, Gradient, Blur, Glow motion, Apple Music, Live Mesh)
    val activeStyle = remember(appearance.miniPlayerBackgroundStyle) {
        PlayerBackgroundStyle.fromKey(appearance.miniPlayerBackgroundStyle)
    }

    // Derived Gradient Stops from artwork palette using unified PlayerGradientPalette:
    val gradStops = remember(extractedColors) {
        PlayerGradientPalette.create(
            primary = extractedColors.primary,
            secondary = extractedColors.secondary,
            tertiary = extractedColors.tertiary,
            isMonochrome = extractedColors.isMonochrome
        )
    }

    // Smooth animated color transitions when track changes (matching the global 320ms timeline)
    val animGradLeft by animateColorAsState(
        targetValue = gradStops.miniLeft,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "miniGradLeft"
    )
    val animGradMid by animateColorAsState(
        targetValue = gradStops.miniCenter,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "miniGradMid"
    )
    val animGradRight by animateColorAsState(
        targetValue = gradStops.miniRight,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "miniGradRight"
    )
    val animGradEnd by animateColorAsState(
        targetValue = gradStops.glowAccent,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "miniGradEnd"
    )

    // The gradient's lead colour (same as the background draws), for the glow under the pill.
    val animGradTop by animateColorAsState(
        targetValue = remember(extractedColors) { artworkGradientColors(extractedColors).first() },
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "miniGradTop"
    )

    val elevation: Dp = when (activeStyle) {
        PlayerBackgroundStyle.BLUR -> 16.dp
        PlayerBackgroundStyle.FOLLOW_THEME -> 12.dp
        PlayerBackgroundStyle.APPLE_MUSIC -> 18.dp
        PlayerBackgroundStyle.LIVE_MESH -> 18.dp
        PlayerBackgroundStyle.GLOW_MOTION -> 16.dp
        PlayerBackgroundStyle.GRADIENT -> 16.dp
        else -> 16.dp // Full-player-only backgrounds are never offered in this picker.
    }

    val spotShadowColor: Color = when (activeStyle) {
        PlayerBackgroundStyle.GRADIENT -> animGradTop.copy(alpha = 0.55f)
        PlayerBackgroundStyle.APPLE_MUSIC -> Color(0xFFE8F0FE).copy(alpha = 0.30f)
        PlayerBackgroundStyle.LIVE_MESH -> animGradRight.copy(alpha = 0.45f)
        PlayerBackgroundStyle.GLOW_MOTION -> animGradMid.copy(alpha = 0.45f)
        else -> Color.Black.copy(alpha = 0.50f)
    }

    val ambientShadowColor: Color = when (activeStyle) {
        PlayerBackgroundStyle.APPLE_MUSIC -> Color.Black.copy(alpha = 0.40f)
        else -> Color.Black.copy(alpha = 0.30f)
    }

    // Compact floating pill shape matching Photo 2
    val pillShape = RoundedCornerShape(32.dp)
    val favoriteEnter = auralisIconSwapEnter()
    val favoriteExit = auralisIconSwapExit()

    val miniPlayerModifier = modifier

    val displayTrack = track ?: queueTracks.getOrNull(safeCurrentIndex) ?: queueTracks.firstOrNull()

    when (appearance.miniPlayerDesign) {
        MiniPlayerDesign.EXPANDED.displayName -> {
            if (displayTrack != null) {
                ExpandedMiniPlayerView(
                    track = displayTrack,
                    isPlaying = isPlaying,
                    progressProvider = effectiveProgressProvider,
                    isFavorite = isFavorite,
                    dominantColor = animGradMid,
                    isPureBlack = appearance.pureBlackMiniPlayer,
                    palette = extractedColors,
                    onPlayPauseClick = onPlayPauseClick,
                    onPreviousClick = onPreviousClick,
                    onNextClick = onNextClick,
                    onFavoriteToggle = onFavoriteToggle,
                    onArtistClick = onArtistClick,
                    onClick = onClick,
                    connect = connect,
                    modifier = miniPlayerModifier
                )
            }
        }
        MiniPlayerDesign.CLASSIC.displayName -> {
            if (displayTrack != null) {
                ClassicMiniPlayerView(
                    track = displayTrack,
                    isPlaying = isPlaying,
                    progressProvider = effectiveProgressProvider,
                    dominantColor = animGradMid,
                    isPureBlack = appearance.pureBlackMiniPlayer,
                    hazeState = hazeState,
                    activeStyle = activeStyle,
                    extractedColors = extractedColors,
                    onPlayPauseClick = onPlayPauseClick,
                    onPreviousClick = onPreviousClick,
                    onNextClick = onNextClick,
                    onClick = onClick,
                    connect = connect,
                    modifier = miniPlayerModifier
                )
            }
        }
        MiniPlayerDesign.MATERIAL3.displayName -> {
            if (displayTrack != null) {
                Material3MiniPlayerView(
                    track = displayTrack,
                    isPlaying = isPlaying,
                    progressProvider = effectiveProgressProvider,
                    dominantColor = animGradMid,
                    isPureBlack = appearance.pureBlackMiniPlayer,
                    hazeState = hazeState,
                    activeStyle = activeStyle,
                    extractedColors = extractedColors,
                    onPlayPauseClick = onPlayPauseClick,
                    onPreviousClick = onPreviousClick,
                    onNextClick = onNextClick,
                    onClick = onClick,
                    connect = connect,
                    modifier = miniPlayerModifier
                )
            }
        }
        else -> {
            NewMiniPlayerPillView(
                track = track,
                activeTrack = activeTrack,
                queueTracks = queueTracks,
                safeCurrentIndex = safeCurrentIndex,
                pagerState = pagerState,
                isPlaying = isPlaying,
                isFavorite = isFavorite,
                userScrollEnabled = userScrollEnabled,
                effectiveProgressProvider = effectiveProgressProvider,
                progressState = progressState,
                appearance = appearance,
                activeStyle = activeStyle,
                extractedColors = extractedColors,
                isPureBlack = appearance.pureBlackMiniPlayer,
                elevation = elevation,
                pillShape = pillShape,
                ambientShadowColor = ambientShadowColor,
                spotShadowColor = spotShadowColor,
                animGradLeft = animGradLeft,
                animGradMid = animGradMid,
                animGradRight = animGradRight,
                sensitivityRatio = sensitivityRatio,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                hazeState = hazeState,
                onPlayPauseClick = onPlayPauseClick,
                onFavoriteToggle = onFavoriteToggle,
                onAddToPlaylist = onAddToPlaylist,
                onArtistClick = onArtistClick,
                onClick = onClick,
                connect = connect,
                isFullyCollapsed = isFullyCollapsed,
                modifier = miniPlayerModifier
            )
        }
    }
}

/**
 * Expanded Mini Player (Photo 4):
 * - Floating glassmorphic card with blurry transparent cover-synced background.
 * - Respects pure black setting when enabled, otherwise renders a flowing cover-art aura.
 * - Top row: 10.dp rounded square artwork, bold title, artist with SpeakerBoxIcon, chevron down expand button.
 * - Bottom row: Artist navigation button (left), Playback Controls capsule [Prev | Play/Pause | Next] (center), Like button (right).
 * - Bottom edge: subtle cover-tinted progress line.
 */
@Composable
private fun ExpandedMiniPlayerView(
    track: Track,
    isPlaying: Boolean,
    progressProvider: () -> Float,
    isFavorite: Boolean,
    dominantColor: Color,
    isPureBlack: Boolean = false,
    palette: ArtworkPalette,
    onPlayPauseClick: () -> Unit,
    onPreviousClick: (() -> Unit)?,
    onNextClick: (() -> Unit)?,
    onFavoriteToggle: (() -> Unit)?,
    onArtistClick: (() -> Unit)?,
    onClick: () -> Unit,
    connect: com.auralis.music.ui.connect.MiniConnect? = null,
    modifier: Modifier = Modifier
) {
    val cardShape = ExpandedMiniPlayerShape
    val dockCollapse = com.auralis.music.ui.glass.LocalDockCollapse.current
    val expandedAmount = remember(dockCollapse) {
        derivedStateOf { 1f - (dockCollapse?.value ?: 0f).coerceIn(0f, 1f) }
    }
    val favoriteEnter = auralisIconSwapEnter()
    val favoriteExit = auralisIconSwapExit()

    val contentColor = Color.White

    val borderBrush = if (isPureBlack) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.15f),
                Color.White.copy(alpha = 0.05f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.32f),
                dominantColor.copy(alpha = 0.25f),
                Color.White.copy(alpha = 0.10f)
            )
        )
    }

    val backdropIsDark = MaterialTheme.dynamicBackground.luminance() < 0.5f

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 5.dp),
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = 16.dp,
                    shape = cardShape,
                    ambientColor = Color.Black.copy(alpha = 0.40f),
                    spotColor = if (isPureBlack) Color.Black else dominantColor.copy(alpha = 0.50f)
                )
                .clip(cardShape)
                .background(if (isPureBlack) Color.Black else Color(0xFF0C0D14))
                .border(
                    width = 1.dp,
                    brush = borderBrush,
                    shape = cardShape
                )
        ) {
            if (!isPureBlack) {
                ExpandedMiniPlayerAura(
                    artwork = com.auralis.music.data.download.AuralisDownloadManager
                        .artworkForPlayback(track.id, track.thumbnail),
                    palette = palette,
                    modifier = Modifier.matchParentSize()
                )
            }
            Box(Modifier.matchParentSize().winterMiniPlayerFrost(isDark = true, strength = 0.90f, cornerRadius = 24.dp))

            Column(
            modifier = Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val collapse = (dockCollapse?.value ?: 0f).coerceIn(0f, 1f)
                    val horizontal = androidx.compose.ui.unit.lerp(12.dp, 8.dp, collapse).roundToPx()
                    val top = androidx.compose.ui.unit.lerp(11.dp, 4.dp, collapse).roundToPx()
                    val bottom = androidx.compose.ui.unit.lerp(9.dp, 4.dp, collapse).roundToPx()
                    val child = measurable.measure(constraints.offset(-horizontal * 2, -top - bottom))
                    layout(child.width + horizontal * 2, child.height + top + bottom) {
                        child.placeRelative(horizontal, top)
                    }
                }
        ) {
            // Top row: Artwork + Title/Artist info + Expand Chevron
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Album artwork (rounded square 10.dp)
                Box(
                    modifier = Modifier
                        .layout { measurable, constraints ->
                            val collapse = (dockCollapse?.value ?: 0f).coerceIn(0f, 1f)
                            val side = androidx.compose.ui.unit.lerp(46.dp, 36.dp, collapse).roundToPx()
                            val child = measurable.measure(Constraints.fixed(side, side))
                            layout(side, side) { child.placeRelative(0, 0) }
                        }
                        .clip(RoundedCornerShape(10.dp))
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(getOptimizedThumbnailUrl(track.thumbnail) ?: track.thumbnail)
                            .size(256, 256)
                            .allowHardware(true)
                            .crossfade(true)
                            .build(),
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Title + Artist with speaker icon
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        ),
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Column(Modifier.miniPlayerDockReveal(dockCollapse, horizontal = false)) {
                        Spacer(modifier = Modifier.height(2.dp))
                        if (connect?.outputLine != null) {
                            com.auralis.music.ui.connect.ConnectOutputSubtitle(connect, com.auralis.music.ui.connect.connectAccent(dominantColor), 13.sp)
                        } else Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AirPlayAudioIcon(
                                tint = dominantColor.copy(alpha = 0.95f),
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 13.sp,
                                    color = contentColor.copy(alpha = 0.75f)
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Box(Modifier.miniPlayerDockReveal(expandedAmount, horizontal = true)) {
                    IconButton(onClick = onPlayPauseClick, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) str(R.string.pause) else str(R.string.play),
                            tint = contentColor,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            Column(
                Modifier
                    .miniPlayerDockReveal(dockCollapse, horizontal = false)
                    .requiredHeight(56.dp)
                    .graphicsLayer {
                        alpha = (1f - (dockCollapse?.value ?: 0f) * 2f).coerceIn(0f, 1f)
                    }
            ) {
                Spacer(modifier = Modifier.height(6.dp))

                // Bottom row: Artist Button | Playback Controls Capsule | Like Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Left: Artist Button
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(contentColor.copy(alpha = 0.12f))
                            .tactileBounce(scaleDown = 0.88f, onClick = { onArtistClick?.invoke() }),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = str(R.string.artist_x, track.artist),
                            tint = contentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Center: Playback Controls Capsule (Previous | Play/Pause | Next)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(contentColor.copy(alpha = 0.14f))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Previous
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .tactileBounce(scaleDown = 0.85f, onClick = onPreviousClick),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = str(R.string.previous_track),
                                tint = contentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Play / Pause (solid white circular button with black icon)
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .tactileBounce(scaleDown = 0.88f, onClick = onPlayPauseClick),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) str(R.string.pause) else str(R.string.play),
                                tint = Color.Black,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        // Next
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .tactileBounce(scaleDown = 0.85f, onClick = onNextClick),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = str(R.string.next_track),
                                tint = contentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Right: Like Button
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(contentColor.copy(alpha = 0.12f))
                            .tactileBounce(scaleDown = 0.88f, onClick = { onFavoriteToggle?.invoke() }),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = isFavorite,
                            transitionSpec = { favoriteEnter togetherWith favoriteExit },
                            label = "expandedFavorite"
                        ) { fav ->
                            Icon(
                                imageVector = if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = if (fav) str(R.string.favorited) else str(R.string.favorite),
                                tint = if (fav) Color(0xFFFF4081) else contentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Bottom Progress Indicator Line - draw-phase observation prevents recomposition & relayout
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .drawWithContent {
                            drawRect(contentColor.copy(alpha = 0.15f))
                            val progress = progressProvider().coerceIn(0f, 1f)
                            if (progress > 0f) {
                                drawRect(
                                    color = dominantColor.copy(alpha = 0.95f),
                                    size = Size(size.width * progress, size.height)
                                )
                            }
                        }
                )
            }
        }
        }
        WinterMiniPlayerOverlay(
            isDark = true,
            backdropIsDark = backdropIsDark,
            cornerRadius = 24.dp,
            entryBandHeight = 12.dp,
            flakeCount = 18,
            modifier = Modifier.matchParentSize()
        )
    }
}

/**
 * Classic Mini Player (Photo 1):
 * - Flat docked bar with square 8.dp artwork, track info, Play/Pause and Next buttons.
 * - Bottom tan accent progress line.
 * - Supports Pure Black toggle: when enabled, turns solid AMOLED black.
 */
@Composable
private fun ClassicMiniPlayerView(
    track: Track,
    isPlaying: Boolean,
    progressProvider: () -> Float,
    dominantColor: Color,
    isPureBlack: Boolean,
    hazeState: HazeState? = null,
    activeStyle: PlayerBackgroundStyle,
    extractedColors: ArtworkPalette,
    onPlayPauseClick: () -> Unit,
    onPreviousClick: (() -> Unit)?,
    onNextClick: (() -> Unit)?,
    onClick: () -> Unit,
    connect: com.auralis.music.ui.connect.MiniConnect? = null,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    val bgColor = if (isPureBlack) {
        Color.Black
    } else if (activeStyle == PlayerBackgroundStyle.APPLE_MUSIC) {
        Color(0xFF10121A).copy(alpha = 0.85f)
    } else {
        Color(0xFF161616)
    }
    val borderColor = if (isPureBlack) {
        Color.White.copy(alpha = 0.12f)
    } else if (activeStyle == PlayerBackgroundStyle.APPLE_MUSIC) {
        Color.White.copy(alpha = 0.22f)
    } else {
        Color.White.copy(alpha = 0.08f)
    }

    val frosted = LocalFrostedMiniPlayer.current && !isPureBlack
    val contentColor = if (frosted) frostedMiniPlayerContentColor() else Color.White
    val classicHazeModifier = if (hazeState != null && !isPureBlack && !frosted) {
        Modifier.hazeEffect(
            state = hazeState,
            style = HazeStyle(
                backgroundColor = Color.Black.copy(alpha = 0.30f),
                tint = HazeTint(dominantColor.copy(alpha = 0.22f)),
                blurRadius = 24.dp,
                noiseFactor = 0.02f
            )
        )
    } else {
        Modifier
    }

    val effectiveBgColor = if (isPureBlack) {
        Color.Black
    } else if (hazeState != null) {
        if (activeStyle == PlayerBackgroundStyle.APPLE_MUSIC) {
            Color(0xFF10121A).copy(alpha = 0.50f)
        } else {
            Color(0xFF161616).copy(alpha = 0.55f)
        }
    } else {
        bgColor
    }

    val backdropIsDark = MaterialTheme.dynamicBackground.luminance() < 0.5f
    val winterIsDark = if (frosted) frostedMiniPlayerContentColor() == Color.White else true

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp),
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(elevation = 10.dp, shape = shape)
                .clip(shape)
                .then(classicHazeModifier)
                .background(if (frosted) Color.Transparent else effectiveBgColor)
                .then(if (frosted) Modifier.frostedMiniPlayer(hazeState, shape) else Modifier.border(1.dp, borderColor, shape))
        ) {
            if (!isPureBlack && !frosted && activeStyle != PlayerBackgroundStyle.FOLLOW_THEME) {
                PlayerBackground(
                    style = activeStyle,
                    artworkUrl = track.thumbnail,
                    extractedColors = extractedColors,
                    modifier = Modifier.matchParentSize(),
                    isMiniPlayer = true,
                    isPlaying = isPlaying,
                    isVisible = LocalMiniPlayerOnScreen.current
                )
            }
            Box(Modifier.matchParentSize().winterMiniPlayerFrost(isDark = winterIsDark, strength = 0.85f, cornerRadius = 12.dp))

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left clickable section: Artwork + Title/Artist (opens Now Playing modal)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClick
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Square Artwork (8.dp radius) matching Photo 1
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(getOptimizedThumbnailUrl(track.thumbnail) ?: track.thumbnail)
                                .size(256, 256)
                                .allowHardware(true)
                                .crossfade(true)
                                .build(),
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Title + Artist
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            ),
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        if (connect?.outputLine != null) {
                            com.auralis.music.ui.connect.ConnectOutputSubtitle(connect, com.auralis.music.ui.connect.connectAccent(dominantColor), 13.sp)
                        } else Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.sp,
                                color = contentColor.copy(alpha = 0.70f)
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Playback controls: Previous | Play/Pause | Next (completely outside onClick clickable)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (connect?.showButton == true) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .tactileBounce(scaleDown = 0.88f, onClick = connect.onOpen),
                            contentAlignment = Alignment.Center
                        ) {
                            com.auralis.music.ui.connect.ConnectDeviceButtonIcon(connect, contentColor, com.auralis.music.ui.connect.connectAccent(dominantColor), Modifier.size(20.dp))
                        }
                    }
                    // Previous Track Button
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .tactileBounce(scaleDown = 0.88f, onClick = onPreviousClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = str(R.string.previous_track),
                            tint = contentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    // Play/Pause Button
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .tactileBounce(scaleDown = 0.88f, onClick = onPlayPauseClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) str(R.string.pause) else str(R.string.play),
                            tint = contentColor,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    // Next Track Button
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .tactileBounce(scaleDown = 0.88f, onClick = onNextClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = str(R.string.next_track),
                            tint = contentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Bottom tan accent progress line matching Photo 1 - draw-phase observation
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .drawWithContent {
                        drawRect(contentColor.copy(alpha = 0.12f))
                        val progress = progressProvider().coerceIn(0f, 1f)
                        if (progress > 0f) {
                            drawRect(
                                color = Color(0xFFEBA671),
                                size = Size(size.width * progress, size.height)
                            )
                        }
                    }
            )
        }
        }
        WinterMiniPlayerOverlay(
            isDark = winterIsDark,
            backdropIsDark = backdropIsDark,
            cornerRadius = 12.dp,
            entryBandHeight = 12.dp,
            flakeCount = 16,
            modifier = Modifier.matchParentSize()
        )
    }
}

/**
 * New Mini Player Pill View (Photo 2):
 * - Floating pill shape with circular artwork disc + center play/pause, swipable track info, and 3 action buttons.
 * - Supports Pure Black toggle: when enabled, turns solid AMOLED black with clean borders.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun NewMiniPlayerPillView(
    track: Track?,
    activeTrack: Track?,
    queueTracks: List<Track>,
    safeCurrentIndex: Int,
    pagerState: androidx.compose.foundation.pager.PagerState,
    isPlaying: Boolean,
    isFavorite: Boolean,
    userScrollEnabled: Boolean,
    effectiveProgressProvider: () -> Float,
    progressState: ProgressState? = null,
    appearance: com.auralis.music.domain.model.AppearanceSettings,
    activeStyle: PlayerBackgroundStyle,
    extractedColors: ArtworkPalette,
    isPureBlack: Boolean,
    elevation: Dp,
    pillShape: RoundedCornerShape,
    ambientShadowColor: Color,
    spotShadowColor: Color,
    animGradLeft: Color,
    animGradMid: Color,
    animGradRight: Color,
    sensitivityRatio: Float,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    hazeState: HazeState? = null,
    isFullyCollapsed: Boolean = true,
    onPlayPauseClick: () -> Unit,
    onFavoriteToggle: (() -> Unit)?,
    onAddToPlaylist: (() -> Unit)?,
    onArtistClick: (() -> Unit)?,
    onClick: () -> Unit,
    connect: com.auralis.music.ui.connect.MiniConnect? = null,
    modifier: Modifier = Modifier
) {
    val favoriteEnter = auralisIconSwapEnter()
    val favoriteExit = auralisIconSwapExit()
    // Liquid glass theme: glass pill, and a compact form while tucked into the minimized dock.
    val glass = if (isPureBlack) null else com.auralis.music.ui.glass.LocalMiniPlayerGlass.current
    val frosted = LocalFrostedMiniPlayer.current && !isPureBlack
    val lightGlass = glass?.isDark == false
    val contentColor = if (frosted) frostedMiniPlayerContentColor() else if (lightGlass) Color(0xFF1B1B1F) else Color.White
    val glassTint = com.auralis.music.ui.glass.glassBarTint(glass?.isDark ?: true)
    val dockCollapse = com.auralis.music.ui.glass.LocalDockCollapse.current

    val actualBgColor = if (isPureBlack) {
        Color.Black
    } else when (activeStyle) {
        PlayerBackgroundStyle.APPLE_MUSIC -> Color(0xFF10121A).copy(alpha = 0.85f)
        PlayerBackgroundStyle.GLOW_MOTION, PlayerBackgroundStyle.LIVE_MESH -> Color(0xFF050505)
        PlayerBackgroundStyle.GRADIENT -> Color(0xFF08080A)
        else -> Color(0xFF141512)
    }

    val pillHazeModifier = if (hazeState != null && !isPureBlack) {
        Modifier.hazeEffect(
            state = hazeState,
            style = HazeStyle(
                backgroundColor = Color.Black.copy(alpha = 0.28f),
                tint = HazeTint(animGradMid.copy(alpha = 0.22f)),
                blurRadius = 24.dp,
                noiseFactor = 0.02f
            )
        )
    } else {
        Modifier
    }

    val effectiveBgColor = if (isPureBlack) {
        Color.Black
    } else if (hazeState != null) {
        when (activeStyle) {
            PlayerBackgroundStyle.APPLE_MUSIC -> Color(0xFF10121A).copy(alpha = 0.45f)
            PlayerBackgroundStyle.GLOW_MOTION, PlayerBackgroundStyle.LIVE_MESH -> Color(0xFF050505).copy(alpha = 0.40f)
            PlayerBackgroundStyle.GRADIENT -> Color(0xFF08080A).copy(alpha = 0.45f)
            else -> Color(0xFF141512).copy(alpha = 0.45f)
        }
    } else {
        actualBgColor
    }

    val actualBorderModifier = if (isPureBlack) {
        Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), pillShape)
    } else {
        when (activeStyle) {
            // A quiet hairline: the gradient itself carries the colour now.
            PlayerBackgroundStyle.GRADIENT -> Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), pillShape)
            PlayerBackgroundStyle.APPLE_MUSIC -> Modifier.border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.06f)
                    )
                ),
                shape = pillShape
            )
            PlayerBackgroundStyle.BLUR -> Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), pillShape)
            PlayerBackgroundStyle.LIVE_MESH -> Modifier.border(1.dp, Color.White.copy(alpha = 0.15f), pillShape)
            PlayerBackgroundStyle.GLOW_MOTION -> Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), pillShape)
            PlayerBackgroundStyle.FOLLOW_THEME -> Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), pillShape)
            else -> Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), pillShape)
        }
    }

    val backdropIsDark = MaterialTheme.dynamicBackground.luminance() < 0.5f
    val winterIsDark = when {
        isPureBlack -> true
        frosted -> frostedMiniPlayerContentColor() == Color.White
        glass != null -> glass.isDark
        activeStyle == PlayerBackgroundStyle.FOLLOW_THEME -> MaterialTheme.dynamicSurface.luminance() < 0.5f
        else -> true
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 5.dp),
        propagateMinConstraints = true
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (frosted) {
                        Modifier.frostedMiniPlayer(hazeState, pillShape)
                    } else if (glass != null) {
                        Modifier.liquidGlass(glass, pillShape, tint = glassTint).clip(pillShape)
                    } else {
                        Modifier
                            .shadow(
                                elevation = elevation,
                                shape = pillShape,
                                ambientColor = if (isPureBlack) Color.Black else ambientShadowColor,
                                spotColor = if (isPureBlack) Color.Black else spotShadowColor
                            )
                            .clip(pillShape)
                            .then(pillHazeModifier)
                            .background(effectiveBgColor)
                            .then(actualBorderModifier)
                    }
                )
        ) {
            if (!isPureBlack && glass == null && !frosted) {
                PlayerBackground(
                    style = activeStyle,
                    artworkUrl = activeTrack?.thumbnail,
                    extractedColors = extractedColors,
                    modifier = Modifier.matchParentSize(),
                    isMiniPlayer = true,
                    isPlaying = isPlaying,
                    isVisible = LocalMiniPlayerOnScreen.current
                )
            }
            Box(Modifier.matchParentSize().winterMiniPlayerFrost(isDark = winterIsDark, strength = 0.88f, cornerRadius = 32.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isHorizontalSwipeEnabled = userScrollEnabled && appearance.enableSwipeToChangeSong
            val snapPositionalThreshold = (0.45f - (sensitivityRatio * 0.20f)).coerceIn(0.25f, 0.45f)
            val pagerFlingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                state = pagerState,
                snapPositionalThreshold = snapPositionalThreshold
            )

            val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
            val isScrolling = isDragged || pagerState.isScrollInProgress

            HorizontalPager(
                state = pagerState,
                key = { page -> "${queueTracks.getOrNull(page)?.id.orEmpty()}_$page" },
                userScrollEnabled = isHorizontalSwipeEnabled,
                beyondViewportPageCount = 1,
                flingBehavior = pagerFlingBehavior,
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds(),
                pageSpacing = 12.dp,
                verticalAlignment = Alignment.CenterVertically
            ) { page ->
                val qTrack = queueTracks.getOrNull(page)
                val pageTrack = if (qTrack != null && qTrack.id == track?.id) {
                    track
                } else {
                    qTrack ?: track ?: return@HorizontalPager
                }
                val isCurrent = page == pagerState.currentPage
                val isSharedActive = isCurrent && !pagerState.isScrollInProgress && (pageTrack.id == track?.id)

                val trackInfoModifier = playerSharedTrackInfo(
                    sharedTransitionScope = if (isSharedActive) sharedTransitionScope else null,
                    animatedVisibilityScope = if (isSharedActive) animatedVisibilityScope else null,
                    enabled = isSharedActive
                )

                key(pageTrack.id) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onClick
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiniPlayerArtworkDisc(
                            track = pageTrack,
                            isCurrent = isCurrent,
                            isPlaying = isPlaying,
                            progressState = if (isCurrent) progressState else null,
                            progressProvider = effectiveProgressProvider,
                            progressColor = contentColor,
                            isLiquidGlass = !isPureBlack && (activeStyle == PlayerBackgroundStyle.APPLE_MUSIC),
                            sharedTransitionScope = if (isSharedActive) sharedTransitionScope else null,
                            animatedVisibilityScope = if (isSharedActive) animatedVisibilityScope else null,
                            isFullyCollapsed = isFullyCollapsed,
                            onPlayPauseClick = onPlayPauseClick
                        )

                        Spacer(modifier = Modifier.width(10.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().then(trackInfoModifier)) {
                                Text(
                                    text = pageTrack.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = contentColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Column(modifier = Modifier.miniPlayerDockReveal(dockCollapse, horizontal = false)) {
                                Spacer(modifier = Modifier.height(2.dp))
                                if (connect?.outputLine != null && pageTrack.id == activeTrack?.id) {
                                    com.auralis.music.ui.connect.ConnectOutputSubtitle(connect, com.auralis.music.ui.connect.connectAccent(animGradMid), 12.sp)
                                } else Text(
                                    text = pageTrack.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (glass != null || frosted) contentColor.copy(alpha = 0.78f) else if (isPureBlack) Color.White.copy(alpha = 0.70f) else if (activeStyle == PlayerBackgroundStyle.APPLE_MUSIC) Color.White.copy(alpha = 0.85f) else Color(0xFFA6A698),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            val actionButtonBg = if (glass != null || frosted) contentColor.copy(alpha = 0.10f) else if (isPureBlack) Color(0xFF181818) else if (activeStyle == PlayerBackgroundStyle.APPLE_MUSIC) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.08f)
            val actionButtonBorder = if (glass != null) {
                Modifier.border(0.8.dp, contentColor.copy(alpha = 0.16f), CircleShape)
            } else if (!isPureBlack && activeStyle == PlayerBackgroundStyle.APPLE_MUSIC) {
                Modifier.border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            } else Modifier

            Row(
                modifier = Modifier.miniPlayerDockReveal(dockCollapse, horizontal = true),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (connect?.showButton == true) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(actionButtonBg)
                            .then(actionButtonBorder)
                            .tactileBounce(scaleDown = 0.85f, onClick = connect.onOpen),
                        contentAlignment = Alignment.Center
                    ) {
                        com.auralis.music.ui.connect.ConnectDeviceButtonIcon(connect, contentColor, com.auralis.music.ui.connect.connectAccent(animGradMid), Modifier.size(18.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(actionButtonBg)
                        .then(actionButtonBorder)
                        .tactileBounce(scaleDown = 0.85f, onClick = { onArtistClick?.invoke() }),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Person,
                        contentDescription = str(R.string.artist_x, activeTrack?.artist ?: ""),
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(actionButtonBg)
                        .then(actionButtonBorder)
                        .tactileBounce(scaleDown = 0.85f, onClick = { onAddToPlaylist?.invoke() }),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = str(R.string.add_to_playlist),
                        tint = contentColor,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(actionButtonBg)
                        .then(actionButtonBorder)
                        .tactileBounce(scaleDown = 0.85f, onClick = { onFavoriteToggle?.invoke() }),
                    contentAlignment = Alignment.Center
                ) {
                    AnimatedContent(
                        targetState = isFavorite,
                        transitionSpec = { favoriteEnter togetherWith favoriteExit },
                        label = "miniPlayerFavorite"
                    ) { fav ->
                        Icon(
                            imageVector = if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            contentDescription = if (fav) str(R.string.favorited) else str(R.string.favorite),
                            tint = if (fav) { if (lightGlass) Color(0xFFC2185B) else Color(0xFFFF4081) } else contentColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        }
        WinterMiniPlayerOverlay(
            isDark = winterIsDark,
            backdropIsDark = backdropIsDark,
            cornerRadius = 32.dp,
            entryBandHeight = 12.dp,
            flakeCount = 16,
            modifier = Modifier.matchParentSize()
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun MiniPlayerArtworkDisc(
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    progressState: ProgressState? = null,
    progressProvider: () -> Float,
    progressColor: Color = Color.White,
    isLiquidGlass: Boolean = false,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    isFullyCollapsed: Boolean = true,
    onPlayPauseClick: () -> Unit
) {
    val sharedArtwork = playerSharedArtwork(
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        enabled = isCurrent
    )
    val playIconEnter = auralisIconSwapEnter()
    val playIconExit = auralisIconSwapExit()

    val strokeWidth = 3.dp

    // The button rests out of sight during playback so the cover shows. It stays up while paused,
    // and every play/pause or close of the full player brings it back for 5s. The disc's whole
    // tap target keeps working while it is hidden.
    var controlRevealed by remember { mutableStateOf(true) }
    LaunchedEffect(isPlaying, isFullyCollapsed) {
        controlRevealed = true
        if (isFullyCollapsed) {
            kotlinx.coroutines.delay(5_000L)
            controlRevealed = false
        }
    }
    val controlAlpha = animateFloatAsState(
        targetValue = if (controlRevealed || !isPlaying) 1f else 0f,
        animationSpec = if (com.auralis.music.ui.theme.LocalReducedMotion.current) androidx.compose.animation.core.snap()
            else tween(600),
        label = "miniPlayPauseReveal"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .drawWithContent {
                drawContent()

                // Reads progressState directly during draw phase so Compose invalidates on every playback tick without recomposition
                val progress = if (isCurrent) {
                    progressState?.progress ?: progressProvider().coerceIn(0f, 1f)
                } else 0f

                val strokePx = strokeWidth.toPx()
                val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
                val startAngle = -90f
                val sweepAngle = 360f * progress
                // Keep diameter bounded within 48dp so the 3dp stroke doesn't get clipped by outer containers
                val diameter = size.minDimension - strokePx
                val topLeft = Offset(
                    (size.width - diameter) / 2f,
                    (size.height - diameter) / 2f
                )
                val arcSize = Size(diameter, diameter)

                // 1. Subtle dark contrast underlay track - guarantees ring visibility against light artwork / light theme backgrounds
                drawArc(
                    color = Color.Black.copy(alpha = 0.28f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx + 1.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // 2. Full 360-degree background track ring - ALWAYS visible at any playback state (0%, 10%, 50%, 90%, paused)
                val trackColor = progressColor.copy(alpha = if (isLiquidGlass) 0.35f else 0.28f)
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = stroke
                )

                // 3. Active playback progress arc - continuously reflects progress from startAngle (-90f / 12 o'clock)
                if (progress > 0f) {
                    drawArc(
                        color = progressColor,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke
                    )
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onPlayPauseClick
            )
    ) {
        // Inner Circular Artwork Disc (40dp, giving clear clearance from 3dp ring)
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                .background(if (isLiquidGlass) Color(0xFF181A22).copy(alpha = 0.60f) else Color(0xFF22231E)),
            contentAlignment = Alignment.Center
        ) {
            key(track.id) {
                ArtworkCard(
                    url = track.thumbnail,
                    fallbackTrack = track,
                    modifier = sharedArtwork.fillMaxSize(),
                    cornerRadius = 20.dp,
                    elevation = 0.dp,
                    contentDescription = track.title
                )
            }

            // Semi-transparent dark overlay + Crisp white Play/Pause icon
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = controlAlpha.value }
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = isCurrent && isPlaying,
                    transitionSpec = { playIconEnter togetherWith playIconExit },
                    label = "miniPlayPause"
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playing) str(R.string.pause) else str(R.string.play),
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

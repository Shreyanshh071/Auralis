package com.auralis.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.pointerInput
import com.auralis.music.ui.player.ExpandedMiniPlayerAura
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.auralis.music.domain.model.*
import com.auralis.music.ui.lyrics.SyncedLyricsView
import com.auralis.music.ui.lyrics.rememberLyricsClock
import com.auralis.music.ui.player.PlayerBackground
import com.auralis.music.ui.player.PlayerBackgroundStyle
import com.auralis.music.ui.theme.ArtworkPaletteCache
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.viewmodel.PlayerUiState
import com.auralis.music.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay

internal enum class PlayerPanel { DEFAULT, LYRICS, QUEUE }

@Composable
internal fun TvPlayer(
    player: PlayerViewModel, state: PlayerUiState, options: TvOptions, startPanel: PlayerPanel, close: () -> Unit
) {
    val track = state.currentTrack ?: return
    val palette by ArtworkPaletteCache.currentPalette.collectAsState()
    val position = player.playbackPositionMs.collectAsState()
    val focus = remember { FocusRequester() }
    var queue by remember { mutableStateOf(startPanel == PlayerPanel.QUEUE) }
    var lyrics by remember { mutableStateOf(startPanel == PlayerPanel.LYRICS || options.lyrics) }
    val tabs = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val visuals = remember(track.id) { SongVisuals(track, context) }
    var tabsFocused by remember { mutableStateOf(false) }
    val panelOpen = lyrics || queue
    var wakeKey by remember { mutableStateOf<Key?>(null) }
    var hidden by remember { mutableStateOf(false) }
    var activity by remember { mutableIntStateOf(0) }
    var volumeFocused by remember { mutableStateOf(false) }
    LaunchedEffect(activity, volumeFocused, tabsFocused, visuals.menu, queue, state.isPlaying, options.hide) {
        hidden = false
        if (!volumeFocused && !tabsFocused && !visuals.menu && !queue && state.isPlaying && options.hide) {
            delay(6000)
            hidden = true
        }
    }
    Dialog(onDismissRequest = {
        when {
            volumeFocused -> focus.requestFocus()
            queue -> { queue = false; focus.requestFocus() }
            else -> close()
        }
    },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        LaunchedEffect(Unit) { if (!queue || state.queue.isEmpty()) focus.requestFocus() }
        CompositionLocalProvider(
            LocalReducedMotion provides options.reduced,
            com.auralis.music.ui.lyrics.LocalDesktopDots provides !options.reduced,
            LocalAppearanceSettings provides AppearanceSettings(
            lyricsAnimation = if (options.reduced) LyricsAnimationMode.NONE.displayName else LyricsAnimationMode.SPICY_LYRICS.displayName,
            spotifyCanvas = options.canvas && !options.reduced,
            lyricsTextPosition = options.align, respectAgentPositioning = options.align == "Centre",
            standardLyricsBlur = options.blur && !options.reduced,
            lyricsTextSize = options.size.toFloat(), reduceEffects = options.reduced,
            motion = MotionPreferences(reduced = options.reduced)
        )) {
            val canvasUrl = com.auralis.music.ui.player.rememberCanvasBackdrop(track, state.lyrics?.spotifyTrackId) { visuals.missingCanvas = true }
            val stage = rememberTvStage(track, canvasUrl, options, visuals)
            var controlsFocused by remember { mutableStateOf(false) }
            val stageVisible = stage.ready
            // The dock replaces the cover controls when the first frame arrives.
            val restoreControls = remember(stageVisible) { controlsFocused }
            LaunchedEffect(stageVisible) {
                if (restoreControls) focus.requestFocus()
            }
            val opacity by animateFloatAsState(if (hidden) 0f else 1f, label = "Player controls")
            Box(Modifier.fillMaxSize().background(Night).onPreviewKeyEvent {
                // Keep the release of the wake-up key away from the newly focused button.
                if (it.key == wakeKey) {
                    if (it.type == KeyEventType.KeyUp) wakeKey = null
                    return@onPreviewKeyEvent true
                }
                if (it.type == KeyEventType.KeyDown) {
                    wakeKey = null
                    activity++
                    if (hidden && it.key != Key.Back) {
                        wakeKey = it.key
                        hidden = false
                        when (it.key) {
                            Key.DirectionLeft -> player.seekTo((position.value - 10000).coerceAtLeast(0))
                            Key.DirectionRight -> if (state.durationMs > 0) player.seekTo((position.value + 10000).coerceAtMost(state.durationMs))
                            Key.DirectionCenter, Key.Enter -> player.togglePlayPause()
                        }
                        focus.requestFocus()
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }) {
                if (!stageVisible || android.os.Build.VERSION.SDK_INT < 31) {
                    if (options.spicy && options.animated && !options.reduced) {
                        ExpandedMiniPlayerAura(track.thumbnail, palette, Modifier.fillMaxSize())
                    } else PlayerBackground(if (options.animated && !options.reduced) options.style
                        else PlayerBackgroundStyle.BLUR, track.thumbnail, palette, Modifier.fillMaxSize(),
                        isPlaying = state.isPlaying)
                }
                TvStageBackdrop(stage, state.isPlaying)
                Column(Modifier.fillMaxSize().then(if (stageVisible) Modifier else Modifier.background(Brush.verticalGradient(
                    listOf(Color.Black.copy(.20f), Color.Transparent, Color.Black.copy(.20f)))))
                    .padding(horizontal = 32.dp, vertical = 12.dp)) {
                    @Composable
                    fun tabsRow(modifier: Modifier = Modifier) {
                        Row(modifier.fillMaxWidth().alpha(opacity).onFocusChanged { tabsFocused = it.hasFocus }
                            .focusGroup().focusRequester(tabs), verticalAlignment = Alignment.CenterVertically) {
                            if (!panelOpen) Spacer(Modifier.weight(1f))
                            PanelTabs(if (queue) PlayerPanel.QUEUE else if (lyrics) PlayerPanel.LYRICS else PlayerPanel.DEFAULT,
                                Modifier,
                                options.reduced, focus) { selected ->
                                queue = selected == PlayerPanel.QUEUE
                                if (!queue) lyrics = true
                            }
                            if (panelOpen) Spacer(Modifier.weight(1f))
                            if (!options.reduced && (options.canvas || options.animated)) {
                                TvVisualPicker(visuals, options, canvasUrl)
                            }
                        }
                    }
                    if (!panelOpen) tabsRow(Modifier.align(Alignment.End))
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Box(Modifier.weight(if (panelOpen) .43f else 1f).fillMaxHeight()
                            .onFocusChanged { controlsFocused = it.hasFocus }.focusGroup(),
                            contentAlignment = if (stageVisible) Alignment.BottomStart else Alignment.Center) {
                            if (stageVisible) {
                                Column(Modifier.widthIn(max = 300.dp).padding(bottom = 10.dp).alpha(opacity)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(track.title, Modifier.weight(1f, fill = false), color = Color.White,
                                            fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 18.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        LocalTvLibraryRepository.current?.let { repository ->
                                            var adding by remember(track.id) { mutableStateOf(false) }
                                            var addFocus by remember { mutableStateOf(false) }
                                            Box(Modifier.size(28.dp).clip(CircleShape)
                                                .background(if (addFocus) Frost else Color.Transparent)
                                                .onFocusChanged { addFocus = it.isFocused }
                                                .clickable { adding = true }, contentAlignment = Alignment.Center) {
                                                Icon(Icons.Default.AddCircleOutline, "Add to playlist",
                                                    Modifier.size(16.dp), tint = Color.White.copy(.86f))
                                            }
                                            if (adding) TvAddToPlaylistDialog(repository, track) { adding = false }
                                        }
                                    }
                                    Text(track.artist, color = Color.White.copy(.76f), fontSize = 12.sp, lineHeight = 15.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(6.dp))
                                    Progress(position, state.durationMs, player::seekTo, mini = true, dock = true)
                                    Row(Modifier.fillMaxWidth().padding(start = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Transport(player, state, Modifier.focusRequester(focus), mini = true)
                                        Box(Modifier.onFocusChanged { volumeFocused = it.hasFocus }
                                            .focusProperties { right = tabs }) { VolumeRail(false, compact = true) }
                                    }
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Box(Modifier.fillMaxHeight(.63f).aspectRatio(1f)
                                        .shadow(14.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                                        .background(Panel), contentAlignment = Alignment.BottomCenter) {
                                        AsyncImage(track.thumbnail, track.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        Box(Modifier.fillMaxSize().alpha(opacity)
                                            .background(Brush.verticalGradient(listOf(Color.Black.copy(.15f), Color.Black.copy(.25f), Color.Black.copy(.60f))))
                                            .padding(bottom = 18.dp), contentAlignment = Alignment.BottomCenter) {
                                            Box(Modifier.align(Alignment.CenterEnd).onFocusChanged { volumeFocused = it.hasFocus }.focusProperties { left = focus; right = tabs }.padding(end = 14.dp)) { VolumeRail(true) }
                                            Transport(player, state, Modifier.focusRequester(focus))
                                        }
                                    }
                                    Box(Modifier.widthIn(max = 340.dp)) { Progress(position, state.durationMs, player::seekTo) }
                                    Text(track.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist, color = Color.White.copy(.76f), fontSize = 15.sp, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (panelOpen) {
                            Column(Modifier.weight(.58f).fillMaxHeight()) {
                                tabsRow()
                                Spacer(Modifier.height(12.dp))
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    if (queue) {
                                        TvQueueList(player, state) { i ->
                                            val songs = state.queue
                                            if (i in songs.indices) {
                                                player.playTrack(songs[i], songs, i, preserveQueueSource = true, keepQueueOrder = true)
                                                queue = false
                                                focus.requestFocus()
                                            }
                                        }
                                    } else {
                                        val clock = rememberLyricsClock(player.playbackClockSource, true, position)
                                        SyncedLyricsView(lyrics = state.lyrics, positionState = clock,
                                            onSeekTo = player::seekTo, modifier = Modifier.fillMaxSize(),
                                            isLoading = state.isLoadingLyrics, offsetMs = state.lyricsOffsetMs + options.offset,
                                            track = track, lyricsClockSource = player.playbackClockSource,
                                            isPlaying = state.isPlaying, isBuffering = state.isBuffering,
                                            audioLeadingSilenceMs = state.audioLeadingSilenceMs, readingFocusFraction = .5f)
                                    }
                                }
                            }
                        }
                    }
                    state.errorMessage?.let { Text(it, color = Color.White, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
private fun PanelTabs(
    selected: PlayerPanel,
    modifier: Modifier,
    reduced: Boolean,
    playerFocus: FocusRequester,
    onSelect: (PlayerPanel) -> Unit
) {
    val duration = if (reduced) 0 else 180
    Box(modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
        .background(Color.White.copy(.05f)).padding(4.dp)) {
        val offset by animateDpAsState(if (selected == PlayerPanel.QUEUE) 94.dp else 0.dp,
            androidx.compose.animation.core.tween(duration), label = "Panel indicator")
        if (selected != PlayerPanel.DEFAULT) {
            Box(Modifier.offset(x = offset).size(94.dp, 40.dp)
                .background(Color.White.copy(.17f), RoundedCornerShape(10.dp)))
        }
        Row(Modifier.selectableGroup()) {
            listOf(PlayerPanel.LYRICS to "Lyrics", PlayerPanel.QUEUE to "Queue").forEach { (panel, title) ->
                var focused by remember { mutableStateOf(false) }
                val active = panel == selected
                Box(Modifier.size(94.dp, 40.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (focused) Color.White else Color.Transparent)
                    .focusProperties {
                        if (panel == PlayerPanel.LYRICS) left = playerFocus
                        if (selected != PlayerPanel.QUEUE) down = playerFocus
                    }
                    .onFocusChanged { focused = it.isFocused }
                    .selectable(active, role = Role.Tab) {
                        if (!active) {
                            if (selected == PlayerPanel.DEFAULT) playerFocus.requestFocus()
                            onSelect(panel)
                        }
                    }, contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = if (focused) Night else Color.White.copy(if (active) 1f else .62f))
                }
            }
        }
    }
}

@Composable
internal fun Progress(position: State<Long>, duration: Long, seek: (Long) -> Unit, mini: Boolean = false, dock: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    val interaction = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown || duration <= 0) return@onPreviewKeyEvent false
            val change = when (it.key) {
                Key.DirectionLeft -> -10000L
                Key.DirectionRight -> 10000L
                else -> return@onPreviewKeyEvent false
            }
            seek((position.value + change).coerceIn(0L, duration))
            true
        }.focusable()
    val font = if (dock) 11.sp else if (mini) 12.sp else 17.sp
    val tint = Color.White.copy(.8f)
    @Composable
    fun seekTrack(modifier: Modifier) {
        var preview by remember(duration) { mutableStateOf<Float?>(null) }
        val thickness by animateDpAsState(
            if (mini) { if (focused || preview != null) 4.dp else 2.dp } else if (focused || preview != null) 18.dp else 12.dp,
            label = "Seek height"
        )
        val seekNow by rememberUpdatedState(seek)
        Box(modifier
            .pointerInput(duration) {
                if (duration <= 0) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun fraction(x: Float) = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    preview = fraction(down.position.x)
                    try {
                        val completed = drag(down.id) {
                            preview = fraction(it.position.x)
                            it.consume()
                        }
                        if (completed) preview?.let { seekNow((it * duration).toLong()) }
                    } finally {
                        preview = null
                    }
                }
            }, contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(thickness).clip(CircleShape)
                .background(Color.White.copy(if (focused) .28f else .14f))
                .border(.75.dp, Brush.verticalGradient(listOf(Color.White.copy(.20f),
                    Color.White.copy(.04f), Color.White.copy(.11f))), CircleShape)) {
                val fraction = preview ?: (position.value.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Color.White, CircleShape))
            }
            preview?.let { progress ->
                Text(time((progress * duration).toLong()), color = Color.White, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment { bubble, track, _ ->
                        val x = (track.width * progress - bubble.width / 2).toInt()
                        androidx.compose.ui.unit.IntOffset(x.coerceIn(0, (track.width - bubble.width).coerceAtLeast(0)), -bubble.height)
                    }).background(Color(0xCC28252B), RoundedCornerShape(7.dp)).padding(8.dp, 4.dp))
            }
        }
    }
    if (dock) {
        Column(interaction) {
            seekTrack(Modifier.fillMaxWidth().height(30.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(time(position.value), color = tint, fontSize = font, lineHeight = 14.sp)
                Text(time(duration), color = tint, fontSize = font, lineHeight = 14.sp)
            }
        }
    } else {
        Row(interaction.height(if (mini) 22.dp else 34.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(time(position.value), color = tint, fontSize = font)
            seekTrack(Modifier.weight(1f).padding(horizontal = 12.dp).fillMaxHeight())
            Text(time(duration), color = tint, fontSize = font)
        }
    }
}

private fun String.readable() = when (this) {
    "AMLL", "LRCLIB" -> this
    "QQMUSIC" -> "QQ Music"
    "KUGOU" -> "KuGou"
    "NETEASE" -> "NetEase"
    "YOULYPLUS" -> "YouLyPlus"
    "MUSIXMATCH" -> "Musixmatch"
    else -> lowercase().split("_").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
}

@Composable
internal fun LyricsSources(player: PlayerViewModel, state: PlayerUiState, dismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    val picks by player.lyricsProviderPicks.collectAsState()
    val current = state.lyrics?.provider
    Dialog(onDismissRequest = dismiss) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        Column(Modifier.width(340.dp).background(Panel, RoundedCornerShape(22.dp)).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Lyrics provider", Modifier.weight(1f), color = Color.White, fontSize = 21.sp)
                ActionIcon(Icons.Default.Close, "Back", Modifier.focusRequester(focus), click = dismiss)
            }
            Text(state.currentTrack?.title.orEmpty(), color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LazyColumn {
                items(player.selectableLyricsProviders()) { provider ->
                    val status = if (picks.trackId == state.currentTrack?.id)
                        picks.syncTypes[provider]?.name ?: picks.status[provider]?.name else null
                    NavItem(provider.name.readable() + (status?.let { " · " + it.readable() } ?: ""),
                        if (current == provider) Icons.Default.Check else Icons.Default.Search,
                        selected = current == provider) { player.pickLyricsProvider(provider) }
                }
            }
        }
    }
}

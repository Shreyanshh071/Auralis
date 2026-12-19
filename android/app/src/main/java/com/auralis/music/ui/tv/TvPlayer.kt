package com.auralis.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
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
import com.auralis.music.service.SurfaceLibrary
import com.auralis.music.ui.lyrics.SyncedLyricsView
import com.auralis.music.ui.lyrics.rememberLyricsClock
import com.auralis.music.ui.player.PlayerBackground
import com.auralis.music.ui.player.PlayerBackgroundStyle
import com.auralis.music.ui.theme.ArtworkPaletteCache
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.viewmodel.PlayerUiState
import com.auralis.music.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.*

@Composable
internal fun TvPlayer(
    player: PlayerViewModel, state: PlayerUiState, library: SurfaceLibrary, options: TvOptions, startQueue: Boolean, close: () -> Unit
) {
    val track = state.currentTrack ?: return
    val palette by ArtworkPaletteCache.currentPalette.collectAsState()
    val position = player.playbackPositionMs.collectAsState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var queue by remember { mutableStateOf(startQueue) }
    var lyrics by remember { mutableStateOf(options.lyrics) }
    var hidden by remember { mutableStateOf(false) }
    var activity by remember { mutableIntStateOf(0) }
    var radio by remember(track.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(activity, queue, state.isPlaying, options.hide) {
        hidden = false
        if (!queue && state.isPlaying && options.hide) {
            delay(6000)
            hidden = true
        }
    }
    Dialog(onDismissRequest = { if (queue) { queue = false; focus.requestFocus() } else close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        LaunchedEffect(Unit) { if (!startQueue) focus.requestFocus() }
        CompositionLocalProvider(
            LocalReducedMotion provides options.reduced,
            com.auralis.music.ui.lyrics.LocalDesktopDots provides !options.reduced,
            LocalAppearanceSettings provides AppearanceSettings(
            lyricsAnimation = if (options.reduced) LyricsAnimationMode.NONE.displayName else LyricsAnimationMode.SPICY_LYRICS.displayName,
            lyricsTextPosition = options.align, respectAgentPositioning = options.align == "Centre",
            standardLyricsBlur = options.blur && !options.reduced,
            lyricsTextSize = options.size.toFloat(), reduceEffects = options.reduced,
            motion = MotionPreferences(reduced = options.reduced)
        )) {
            val opacity by animateFloatAsState(if (hidden) 0f else 1f, label = "Player controls")
            Box(Modifier.fillMaxSize().background(Night).onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) {
                    activity++
                    if (hidden && it.key != Key.Back) {
                        hidden = false
                        when (it.key) {
                            Key.DirectionLeft -> player.seekTo((position.value - 10000).coerceAtLeast(0))
                            Key.DirectionRight -> player.seekTo((position.value + 10000).coerceAtMost(state.durationMs))
                            Key.DirectionCenter, Key.Enter -> player.togglePlayPause()
                        }
                        focus.requestFocus()
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }) {
                PlayerBackground(if (options.animated && !options.reduced) options.style
                    else PlayerBackgroundStyle.BLUR, track.thumbnail, palette, Modifier.fillMaxSize(),
                    isPlaying = state.isPlaying)
                Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    listOf(Color.Black.copy(.20f), Color.Transparent, Color.Black.copy(.20f))))
                    .padding(horizontal = 32.dp, vertical = 12.dp)) {
                    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                        Column(Modifier.weight(if (lyrics || queue) .43f else 1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.fillMaxHeight(.66f).aspectRatio(1f)
                                .shadow(14.dp, RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                                .background(Panel), contentAlignment = Alignment.BottomCenter) {
                                AsyncImage(track.thumbnail, track.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                Box(Modifier.fillMaxSize().alpha(opacity)
                                    .background(Brush.verticalGradient(listOf(Color.Black.copy(.15f), Color.Black.copy(.25f), Color.Black.copy(.60f))))
                                    .padding(bottom = 14.dp), contentAlignment = Alignment.BottomCenter) {
                                    Box(Modifier.align(Alignment.CenterEnd).focusProperties { left = focus }.padding(end = 14.dp)) { VolumeRail(true) }
                                    Transport(player, state, Modifier.focusRequester(focus))
                                }
                            }
                            Box(Modifier.widthIn(max = 340.dp)) { Progress(position, state.durationMs, player::seekTo) }
                            Text(track.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Color.White.copy(.76f), fontSize = 15.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Row(Modifier.alpha(opacity), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                ActionIcon(if (state.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    "Like", active = state.isFavorite) { player.toggleFavorite() }
                                ActionIcon(Icons.Default.Mic, "Lyrics", active = lyrics && !queue) {
                                    lyrics = queue || !lyrics
                                    queue = false
                                }
                                ActionIcon(Icons.AutoMirrored.Filled.QueueMusic, "Queue", active = queue) { queue = !queue }
                                ActionIcon(Icons.Default.Radio, "Start radio") {
                                    if (radio == null) scope.launch {
                                        radio = "Starting radio…"
                                        val songs = try { withContext(Dispatchers.IO) { library.radio(track) } }
                                            catch (e: CancellationException) { throw e }
                                            catch (_: Exception) { emptyList() }
                                        if (player.uiState.value.currentTrack?.id != track.id) return@launch
                                        if (songs.size > 1) player.playTrack(track, songs, 0, initialPositionMs = position.value)
                                        else {
                                            radio = "Radio unavailable"
                                            delay(2500)
                                        }
                                        radio = null
                                    }
                                }
                            }
                        }
                        if (queue) {
                            Column(Modifier.weight(.58f)) {
                                Heading("Queue · ${state.queue.size}")
                                TrackList(state.queue, { songs, i ->
                                    player.playTrack(songs[i], songs, i, preserveQueueSource = true, keepQueueOrder = true)
                                    queue = false
                                    focus.requestFocus()
                                }, state.currentIndex)
                            }
                        } else if (lyrics) {
                            val clock = rememberLyricsClock(player.playbackClockSource, true, position)
                            SyncedLyricsView(lyrics = state.lyrics, positionState = clock,
                                onSeekTo = player::seekTo, modifier = Modifier.weight(.58f).fillMaxHeight(),
                                isLoading = state.isLoadingLyrics, offsetMs = state.lyricsOffsetMs + options.offset,
                                track = track, lyricsClockSource = player.playbackClockSource,
                                isPlaying = state.isPlaying, isBuffering = state.isBuffering,
                                audioLeadingSilenceMs = state.audioLeadingSilenceMs, readingFocusFraction = .5f)
                        }
                    }
                    (state.errorMessage ?: radio)?.let { Text(it, color = Color.White, maxLines = 1) }
                }
            }
        }
    }
}

@Composable
internal fun Progress(position: State<Long>, duration: Long, seek: (Long) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    Row(Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown || duration <= 0) return@onPreviewKeyEvent false
            val change = when (it.key) {
                Key.DirectionLeft -> -10000L
                Key.DirectionRight -> 10000L
                else -> return@onPreviewKeyEvent false
            }
            seek((position.value + change).coerceIn(0L, duration))
            true
        }.focusable().background(if (focused) Panel else Color.Transparent, RoundedCornerShape(8.dp))
        .padding(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (focused) "−10s   " + time(position.value) else time(position.value), color = Color.White)
        LinearProgressIndicator(progress = { (position.value.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
        Text(if (focused) time(duration) + "   +10s" else time(duration), color = Color.White)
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

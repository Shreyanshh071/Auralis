package com.auralis.music.windows.player

import com.auralis.music.ui.i18n.desktopText
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween

import androidx.compose.foundation.background
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import com.auralis.music.ui.components.DropdownMenuItem
import androidx.compose.material3.Icon
import com.auralis.music.ui.components.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.auralis.music.desktop.playback.DesktopPlaybackController
import com.auralis.music.desktop.playback.VlcAudioPlayer
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.LocalOptionsSheetHost
import com.auralis.music.windows.library.OptionsMenuPopup
import com.auralis.music.windows.search.DesktopArtwork

/**
 * The queue, drawn like the phone's player queue: a History section (with Clear) above
 * "Continue Playing", 44dp artwork with a play/pause overlay on the current song, white title
 * (bold when playing) and "artist · length".
 */
@Composable
fun QueueView(
    playback: DesktopPlaybackController,
    modifier: Modifier = Modifier,
    animateEntrance: Boolean = false,
    songMenu: (@Composable (Track, (() -> Unit)?, () -> Unit) -> Unit)? = null
) {
    val queue by playback.queue.collectAsState()
    val state by playback.state.collectAsState()
    QueueList(queue, state == VlcAudioPlayer.State.PLAYING, playback::playAt, playback::removeAt,
        playback::clearHistory, playback::togglePlayPause, modifier, animateEntrance = animateEntrance,
        songMenu = songMenu)
}

@Composable
internal fun QueueList(queue: DesktopPlaybackController.Queue, isPlaying: Boolean,
    onPlayAt: (Int) -> Unit, onRemoveAt: (Int) -> Unit, onClearHistory: () -> Unit, onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    animateEntrance: Boolean = false,
    songMenu: (@Composable (Track, (() -> Unit)?, () -> Unit) -> Unit)? = null
) {
    val upcomingStart = queue.index.coerceAtLeast(0)
    val history = queue.history
    val historyCount = history.size
    var menuTarget by remember { mutableStateOf<IndexedValue<Track>?>(null) }
    var initiallyPositioned by remember { mutableStateOf(false) }
    val entrance = remember(animateEntrance) { Animatable(if (animateEntrance) 0f else 1f) }

    // Open on the playing song, as the phone's queue does.
    LaunchedEffect(queue.current != null) {
        if (!initiallyPositioned && queue.current != null) {
            if (historyCount > 0) listState.scrollToItem(historyCount + 1)
            initiallyPositioned = true
        }
    }
    LaunchedEffect(animateEntrance, initiallyPositioned) {
        if (animateEntrance && (initiallyPositioned || queue.current == null)) {
            entrance.animateTo(1f, tween(330, easing = LinearEasing))
        }
    }
    fun reveal(index: Int): Modifier = if (!animateEntrance) Modifier else Modifier.graphicsLayer {
        val elapsed = entrance.value
        if (elapsed >= 1f) {
            alpha = 1f
            translationY = 0f
        } else {
            val stagger = (index - listState.firstVisibleItemIndex).coerceIn(0, 8) * 24f
            val progress = FastOutSlowInEasing.transform(((elapsed * 330f - stagger) / 135f).coerceIn(0f, 1f))
            alpha = progress
            translationY = 7.dp.toPx() * (1f - progress)
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
    // Keep enough trailing room to open at Continue Playing even with only one song left.
    val trailing = (maxHeight - 56.dp * (queue.tracks.size - upcomingStart) - 24.dp).coerceAtLeast(24.dp)
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().then(desktopListScroll(listState)), contentPadding = PaddingValues(bottom = trailing)) {
        if (historyCount > 0) {
            item(key = "history_header") {
                QueueSectionHeader("History", modifier = reveal(0), action = {
                    Text(
                        text = desktopText("Clear"),
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onClearHistory)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                })
            }
            items(historyCount, key = { "h${history[it].index}:${history[it].value.id}" }) { offset ->
                val (i, track) = history[offset]
                QueueRow(track, isCurrent = false, isPlaying = false, onClick = { onPlayAt(i) },
                    onRemove = { onRemoveAt(i) }, modifier = reveal(offset + 1),
                    onOpenSongMenu = songMenu?.let { { menuTarget = IndexedValue(i, track) } })
            }
        }
        val upcomingHeaderIndex = if (historyCount > 0) historyCount + 1 else 0
        item(key = "continue_header") {
            QueueSectionHeader("Continue Playing",
                modifier = reveal(upcomingHeaderIndex).padding(top = if (historyCount > 0) 10.dp else 0.dp))
        }
        items(queue.tracks.size - upcomingStart, key = { "u${it + upcomingStart}:${queue.tracks[it + upcomingStart].id}" }) { offset ->
            val i = offset + upcomingStart
            QueueRow(
                queue.tracks[i],
                isCurrent = i == queue.index,
                isPlaying = isPlaying,
                onClick = { if (i == queue.index) onToggle() else onPlayAt(i) },
                onRemove = if (i == queue.index) null else ({ onRemoveAt(i) }),
                modifier = reveal(upcomingHeaderIndex + offset + 1),
                onOpenSongMenu = songMenu?.let { { menuTarget = IndexedValue(i, queue.tracks[i]) } }
            )
        }
    }
    if (songMenu != null) {
        com.auralis.music.windows.AnimatedNullableSlot(menuTarget) { target, targetVisible, onExitComplete ->
            val track = queue.tracks.getOrNull(target.index)
            if (track?.id == target.value.id) {
                key(target.index, track.id) {
                    val remove = if (target.index != queue.index) ({ onRemoveAt(target.index) }) else null
                    CompositionLocalProvider(LocalOptionsSheetHost provides { dismiss, content ->
                        OptionsMenuPopup(
                            onDismiss = dismiss,
                            scrollBehind = listState,
                            visible = targetVisible,
                            onExitComplete = onExitComplete,
                            content = content
                        )
                    }) {
                        songMenu(track, remove) { menuTarget = null }
                    }
                }
            } else {
                LaunchedEffect(target) { menuTarget = null }
                LaunchedEffect(targetVisible) { if (!targetVisible) onExitComplete() }
            }
        }
    }
}
}

@Composable
private fun QueueSectionHeader(title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = desktopText(title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        action?.invoke()
    }
}

@Composable
private fun QueueRow(
    track: Track, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit, onRemove: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onOpenSongMenu: (() -> Unit)?
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 2.dp, top = 6.dp, bottom = 6.dp)
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            DesktopArtwork(track.thumbnail, Modifier.fillMaxSize(), 8.dp, track.title)
            if (isCurrent) {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.30f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = desktopText("Currently playing"),
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (track.duration > 0L) "${track.artist} · ${formatQueueTime(track.duration)}" else track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onOpenSongMenu != null || onRemove != null) {
            Box {
                IconButton(onClick = onOpenSongMenu ?: { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.MoreVert, contentDescription = desktopText("Options"), tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
                }
                if (onOpenSongMenu == null && onRemove != null) {
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        com.auralis.music.ui.components.DesktopModalEffect()
                        DropdownMenuItem(text = { Text(desktopText("Remove from queue")) }, onClick = { menuOpen = false; onRemove() })
                    }
                }
            }
        } else {
            Spacer(Modifier.width(40.dp))
        }
    }
}

private fun formatQueueTime(seconds: Long): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)

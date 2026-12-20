package com.auralis.music.ui.tv

import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.viewmodel.PlayerUiState
import com.auralis.music.ui.viewmodel.PlayerViewModel

@Composable
internal fun TvQueueList(player: PlayerViewModel, state: PlayerUiState, play: (Int) -> Unit) {
    val tracks = state.queue
    val start = state.currentIndex.coerceIn(0, (tracks.size - 1).coerceAtLeast(0))
    val list = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val initial = remember { FocusRequester() }
    val initialIndex = remember { start }
    var entered by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Pair<Int, Track>?>(null) }
    LazyColumn(Modifier.fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (tracks.isEmpty()) item { Text("Queue is empty", color = Muted) }
        itemsIndexed(tracks, key = { index, _ -> index }) { index, song ->
            QueueLine(song, index, index == state.currentIndex,
                if (index == initialIndex) Modifier.focusRequester(initial) else Modifier,
                onMenu = { selected = index to song }) { play(index) }
            if (!entered && index == initialIndex) {
                LaunchedEffect(Unit) {
                    initial.requestFocus()
                    entered = true
                }
            }
        }
    }
    selected?.let { (index, song) ->
        val valid = tracks.getOrNull(index)?.id == song.id
        val dismiss = { selected = null }
        val canMoveUp = valid && index > 0
        val canMoveDown = valid && index < tracks.lastIndex
        val canRemove = valid && index != state.currentIndex
        val focus = remember { FocusRequester() }
        Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val view = LocalView.current
            val shape = RoundedCornerShape(18.dp)
            LaunchedEffect(Unit) {
                (view.parent as? DialogWindowProvider)?.window?.let { window ->
                    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    window.setDimAmount(.22f)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        window.attributes = window.attributes.apply { blurBehindRadius = 28 }
                    }
                }
                focus.requestFocus()
            }
            Column(
                Modifier.padding(24.dp).width(490.dp).clip(shape)
                    .background(Brush.verticalGradient(listOf(Color(0xC43D3B48), Color(0xDE171923))))
                    .border(1.dp, Color.White.copy(.24f), shape).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AsyncImage(song.thumbnail, null, Modifier.size(46.dp).clip(RoundedCornerShape(7.dp)),
                        contentScale = ContentScale.Crop)
                    Column(Modifier.weight(1f)) {
                        Text(song.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val positionLabel = "Position ${index + 1} of ${tracks.size}"
                        Text(if (index == state.currentIndex) "$positionLabel - Currently playing" else positionLabel,
                            color = Color.White.copy(.75f), fontSize = 13.sp)
                    }
                    TvButton("Back", if (!canMoveUp && !canMoveDown && !canRemove) Modifier.focusRequester(focus) else Modifier,
                        onClick = dismiss)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("Move up", Modifier.weight(1f).then(if (canMoveUp) Modifier.focusRequester(focus) else Modifier),
                        Icons.Default.KeyboardArrowUp, enabled = canMoveUp) {
                        player.moveQueueItem(index, index - 1)
                        dismiss()
                    }
                    TvButton("Move down", Modifier.weight(1f).then(if (!canMoveUp && canMoveDown) Modifier.focusRequester(focus) else Modifier),
                        Icons.Default.KeyboardArrowDown, enabled = canMoveDown) {
                        player.moveQueueItem(index, index + 1)
                        dismiss()
                    }
                    TvButton("Remove", Modifier.weight(1f).then(if (!canMoveUp && !canMoveDown && canRemove) Modifier.focusRequester(focus) else Modifier),
                        Icons.Default.Delete, enabled = canRemove) {
                        player.removeQueueItem(index)
                        dismiss()
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueLine(song: Track, index: Int, current: Boolean, modifier: Modifier, onMenu: () -> Unit, play: () -> Unit) {
    val row = remember { FocusRequester() }
    val menu = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val ink = if (focused) Night else Color.White
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(9.dp))
            .background(if (focused) Color.White else if (current) Frost else Color.Transparent)
            .focusRequester(row).focusProperties { right = menu }
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(onClick = play, onLongClick = onMenu).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (current) Icon(Icons.Default.GraphicEq, "Current song", Modifier.size(19.dp), tint = ink)
            else Text("${index + 1}", Modifier.width(19.dp), color = ink.copy(.8f), fontSize = 13.sp)
            AsyncImage(song.thumbnail, null, Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(song.title, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                Text(song.artist, color = ink.copy(.7f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
            }
            if (song.duration > 0) Text("%d:%02d".format(song.duration / 60, song.duration % 60), color = ink.copy(.75f), fontSize = 12.sp)
        }
        ActionIcon(Icons.Default.MoreHoriz, "Queue options",
            Modifier.focusRequester(menu).focusProperties { left = row }, click = onMenu)
    }
}

package com.auralis.music.windows.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import com.auralis.music.ui.components.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.desktop.playback.DesktopPlaybackController.Queue
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.windows.search.DesktopArtwork
import com.auralis.music.windows.PopupGlassSource
import com.kyant.backdrop.Backdrop

internal val Queue.showPreviews get() = current != null && tracks.size > 1
internal val Queue.hasPreviousPreview get() = showPreviews && index > 0

@Composable
internal fun QueuePreviews(
    queue: Queue, playAt: (Int) -> Unit, modifier: Modifier = Modifier,
    backdrop: Backdrop? = null, dockSource: PopupGlassSource? = null
) {
    if (!queue.showPreviews) return
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        val pillWidth = minOf(186.dp, (maxWidth - 8.dp) / 2)
        for (offset in listOf(-1, 1)) {
            val index = queue.index + offset
            val song = queue.tracks.getOrNull(index) ?: continue
            val previous = offset < 0
            // Keep NEXT's transition alive when PREV appears or disappears at the queue boundary.
            key(offset) {
                Row(Modifier.align(if (previous) Alignment.CenterStart else Alignment.CenterEnd)
                    .size(pillWidth, 77.dp).frostedPlayerPill(backdrop, dockSource)
                    .clickable(onClickLabel = song.title) { playAt(index) }.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    QueuePreviewContent(song, previous)
                }
            }
        }
    }
}

@Composable
private fun QueuePreviewContent(song: Track, previous: Boolean) {
    val reduced = LocalReducedMotion.current
    val direction = if (previous) -1 else 1
    if (reduced) {
        PreviewArtwork(song.thumbnail)
    } else {
        AnimatedContent(
            targetState = song.thumbnail,
            transitionSpec = {
                // Keep the old cover behind the new one until the blend is nearly complete.
                (fadeIn(tween(410, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween(150, delayMillis = 260))).using(null)
            },
            label = "Queue preview cover"
        ) { PreviewArtwork(it) }
    }
    Spacer(Modifier.width(9.dp))
    Column {
        Text(if (previous) "PREV" else "NEXT", color = Color.White.copy(alpha = .57f),
            fontSize = 9.sp, lineHeight = 12.sp, fontWeight = FontWeight.Black, letterSpacing = .5.sp)
        if (reduced) {
            PreviewText(song.title, song.artist)
        } else {
            AnimatedContent(
                targetState = song.title to song.artist,
                modifier = Modifier.fillMaxWidth().clipToBounds(),
                transitionSpec = {
                    val enter = fadeIn(tween(290, delayMillis = 90, easing = LinearEasing)) +
                        slideInVertically(tween(420, easing = FastOutSlowInEasing)) { direction * it / 2 }
                    val exit = fadeOut(tween(200, easing = LinearEasing)) +
                        slideOutVertically(tween(300, easing = FastOutSlowInEasing)) { -direction * it / 2 }
                    (enter togetherWith exit).using(null)
                },
                label = "Queue preview title and artist"
            ) { (title, artist) -> PreviewText(title, artist) }
        }
    }
}

@Composable
private fun PreviewArtwork(thumbnail: String?) {
    DesktopArtwork(thumbnail, Modifier.size(51.dp), 26.dp, null, thumbnailSize = 51.dp)
}

@Composable
private fun PreviewText(title: String, artist: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(artist, color = Color.White.copy(alpha = .68f), fontSize = 10.sp,
            lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

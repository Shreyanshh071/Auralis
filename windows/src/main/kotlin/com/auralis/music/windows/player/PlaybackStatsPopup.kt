package com.auralis.music.windows.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.auralis.music.desktop.playback.DesktopPlaybackController
import com.auralis.music.desktop.playback.VlcAudioPlayer
import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.i18n.desktopText
import com.auralis.music.windows.GlassDropdownMenu
import com.auralis.music.windows.GlassDropdownMenuHeader
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackStatsButton(
    playback: DesktopPlaybackController,
    trackId: String,
    tint: Color
) {
    var open by remember(playback) { mutableStateOf(false) }
    val title = desktopText("Stats for nerds")
    val tooltipState = rememberTooltipState()
    Box {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip = { PlainTooltip { Text(title) } },
            state = tooltipState,
            enableUserInput = !open
        ) {
            IconButton(onClick = {
                tooltipState.dismiss()
                open = true
            }) {
                Icon(Icons.Rounded.Insights, title, Modifier.size(24.dp), tint = tint)
            }
        }
        PlaybackStatsPopup(playback, trackId, open, onDismiss = { open = false })
    }
}

@Composable
internal fun PlaybackStatsPopup(
    playback: DesktopPlaybackController,
    trackId: String,
    open: Boolean,
    onDismiss: () -> Unit,
    aboveAnchor: Boolean = false
) {
    GlassDropdownMenu(expanded = open, onDismissRequest = onDismiss, aboveAnchor = aboveAnchor) {
        GlassDropdownMenuHeader(desktopText("Stats for nerds"))
        PlaybackStatsContent(playback, trackId)
    }
}

@Composable
private fun PlaybackStatsContent(playback: DesktopPlaybackController, trackId: String) {
    val remote by playback.connectRemote.collectAsState()
    val resolving by playback.resolving.collectAsState()
    val media by playback.mediaState.collectAsState()
    val remotePlayback = remote != null
    val active = !remotePlayback && !resolving && media.trackId == trackId &&
        (media.state == VlcAudioPlayer.State.PLAYING || media.state == VlcAudioPlayer.State.PAUSED)
    var stats by remember(playback, trackId, active) { mutableStateOf<VlcAudioPlayer.AudioStats?>(null) }

    LaunchedEffect(playback, trackId, active) {
        if (!active) return@LaunchedEffect
        while (isActive) {
            stats = playback.audioStats(trackId)
            delay(1_000)
        }
    }

    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val audio = stats
        when {
            remotePlayback -> Text(desktopText("Playing on another device"))
            resolving || media.state == VlcAudioPlayer.State.BUFFERING -> Text(desktopText("Loading…"))
            audio == null -> Text(desktopText("Playback stats unavailable"))
            else -> {
                StatRow(
                    if (audio.averageBitrate) desktopText("Average bitrate") else desktopText("Bitrate"),
                    audio.bitrateKbps?.let { "$it kbps" } ?: desktopText("Unavailable")
                )
                audio.codec?.let { StatRow(desktopText("Codec"), it) }
                audio.sampleRateHz?.let { StatRow(desktopText("Sample rate"), "$it Hz") }
                audio.channels?.let { StatRow(desktopText("Channels"), it.toString()) }
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Text(value)
    }
}

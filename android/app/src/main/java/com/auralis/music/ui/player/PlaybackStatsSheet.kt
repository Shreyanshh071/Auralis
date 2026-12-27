package com.auralis.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import com.auralis.music.R
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.data.service.PlaybackSignal
import com.auralis.music.data.service.PlaybackSignals
import com.auralis.music.data.service.PcmSpec
import com.auralis.music.data.service.OutputState
import com.auralis.music.data.service.SignalSource
import com.auralis.music.ui.glass.*
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale

// The player's maxBufferMs: a full meter is everything it will hold ahead.
private const val BufferCapacityMs = 50_000L
private const val BufferTicks = 28

internal val LocalPlayerSignal = androidx.compose.runtime.compositionLocalOf<State<PlaybackSignal?>?> { null }

@Composable
internal fun rememberPlayerSignal(trackId: String?): State<PlaybackSignal?>? {
    if (trackId == null || !LocalAppearanceSettings.current.showPlayerAudioStats) return null
    val context = LocalContext.current
    val player = remember(context) { AuralisAudioPlayer.getInstance(context) }
    val signal = remember(trackId) { mutableStateOf<PlaybackSignal?>(null) }
    LaunchedEffect(player, trackId) {
        player.checkingLossless.collectLatest { checking ->
            if (checking) {
                signal.value = PlaybackSignal(SignalSource.NOT_STARTED, checkingLossless = true)
                return@collectLatest
            }
            var fastReads = 5
            while (true) {
                val reading = player.playbackSignal()
                // Keep the previous label through initial preparation and same-item rebuffering.
                val previous = signal.value
                val waiting = reading.codec == null && player.isBuffering.value &&
                    (previous?.checkingLossless == true || previous?.mediaId == reading.mediaId)
                if (!waiting) signal.value = reading
                delay(if (reading.codec == null && fastReads-- > 0) 100L else 500L)
            }
        }
    }
    return signal
}

@Composable
internal fun PlayerAudioStatsLine(modifier: Modifier = Modifier) {
    if (!LocalAppearanceSettings.current.showPlayerAudioStats) return
    val current = LocalPlayerSignal.current?.value
    // A blank line keeps the same height while the decoder is loading or buffering.
    val text = if (current?.codec == null) "" else listOfNotNull(
        current.codec,
        current.sourceBits?.let { "$it-bit" } ?: current.outputBits?.let { str(R.string.stats_inline_output_bits, it) },
        current.sampleRateHz?.let { String.format(Locale.US, "%.1f kHz", it / 1000f) },
        current.kbps?.let { "$it kbps" },
        current.channels?.let { channels -> when (channels) {
            1 -> str(R.string.stats_inline_mono)
            2 -> str(R.string.stats_inline_stereo)
            else -> str(R.string.stats_inline_channel_count, channels)
        } }
    ).joinToString(" · ")
    Text(
        text = text,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
        color = Color.White.copy(alpha = .65f),
        style = MaterialTheme.typography.labelSmall.copy(
            shadow = androidx.compose.ui.graphics.Shadow(
                Color.Black.copy(alpha = .55f), androidx.compose.ui.geometry.Offset(0f, 1f), 4f
            )
        ),
        textAlign = TextAlign.Center,
        minLines = 1,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** Stats for nerds: a live readout of the audio on its way from the source to the speaker. */
@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaybackStatsSheet(onDismiss: () -> Unit) {
    val visualState = LocalPlayerModalVisualState.current
    DisposableEffect(visualState) {
        visualState?.opened()
        onDispose { visualState?.closed() }
    }
    val context = LocalContext.current
    val player = remember { AuralisAudioPlayer.getInstance(context) }
    var signal by remember { mutableStateOf<PlaybackSignal?>(null) }
    LaunchedEffect(player) {
        while (true) {
            signal = player.playbackSignal()
            delay(500L)
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val glass = LocalLiquidGlass.current
    val pageView = LocalView.current
    val foreground = if (glass != null) glassContentColor(glass.isDark) else MaterialTheme.dynamicOnSurface
    val accent = if (glass != null) foreground else MaterialTheme.dynamicPrimary
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val maxHeight = (LocalConfiguration.current.screenHeightDp * .72f).dp
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = if (glass != null) Color.Transparent else MaterialTheme.dynamicSurface,
        contentColor = foreground,
        shape = shape,
        dragHandle = null
    ) {
        Box(Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(shape)) {
            if (glass != null) Box(Modifier.matchParentSize().graphicsLayer()
                .liquidGlassDialog(glass, shape, pageView, showEdgeHighlight = false))
            Column(Modifier.fillMaxWidth().graphicsLayer().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(4.dp).clip(CircleShape).background(foreground.copy(alpha = .35f)))
                }
                Text(str(R.string.stats_for_nerds), color = foreground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                signal?.let { current ->
                    if (current.kbps != null) {
                        SignalHeadline(current.kbps.toString(), "kbps", foreground)
                    } else if (current.codec == "FLAC") {
                        SignalHeadline("Lossless", "FLAC", foreground)
                    }
                    val sourceAndCodec = listOfNotNull(sourceName(current.source, current.codec, current.sourceLabel), current.codec)
                    if (sourceAndCodec.isNotEmpty()) {
                        Text(sourceAndCodec.joinToString(" · "), color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    val output by player.output.state.collectAsState()
                    val direct by player.directUsb.state.collectAsState()
                    AudioPipeline(current, output, direct, player.isUsingExoPlayer, foreground, accent)
                    current.bufferedMs?.let {
                        Spacer(Modifier.height(18.dp))
                        BufferMeter(it, foreground, accent)
                    }
                    val rows = readouts(current)
                    if (rows.isNotEmpty()) {
                        Spacer(Modifier.height(18.dp))
                        ReadoutGrid(rows, foreground)
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun SignalHeadline(value: String, unit: String, color: Color) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, color = color, fontSize = 46.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        Text(unit, color = color.copy(alpha = .6f), fontSize = 14.sp,
            fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
    }
}

/** Ticks rather than a bar, so it reads as the seconds held ahead of the playhead. */
@Composable
private fun BufferMeter(bufferedMs: Long, foreground: Color, accent: Color) {
    val filled = (bufferedMs.coerceIn(0L, BufferCapacityMs) * BufferTicks / BufferCapacityMs).toInt()
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(str(R.string.stats_buffered), color = foreground.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(String.format(Locale.US, "%.1f s", bufferedMs / 1000f), color = foreground, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(BufferTicks) { tick ->
                Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (tick < filled) accent else foreground.copy(alpha = .1f)))
            }
        }
    }
}

@Composable
private fun ReadoutGrid(rows: List<Pair<String, String>>, foreground: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(foreground.copy(alpha = .06f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(label, color = foreground.copy(alpha = .6f), fontSize = 11.sp, maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Text(value, color = foreground, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun sourceName(source: SignalSource, codec: String?, sourceLabel: String?): String? = when (source) {
    SignalSource.NOT_STARTED -> null
    SignalSource.YOUTUBE -> "YouTube"
    SignalSource.JIOSAAVN -> "JioSaavn"
    SignalSource.DOWNLOAD -> str(R.string.stats_source_download)
    SignalSource.LOSSLESS -> if (codec == "FLAC") sourceLabel?.ifBlank { null } ?: "Lossless Source" else str(R.string.stats_source_other)
    SignalSource.OTHER -> str(R.string.stats_source_other)
}

@Composable
private fun readouts(signal: PlaybackSignal): List<Pair<String, String>> = listOfNotNull(
    signal.sampleRateHz?.let { str(R.string.stats_sample_rate) to String.format(Locale.US, "%.1f kHz", it / 1000f) },
    signal.channels?.let { str(R.string.stats_channels) to it.toString() },
    signal.networkKbps?.let { str(R.string.stats_network) to "$it kbps" },
    signal.codec?.let { str(R.string.stats_underruns) to signal.underruns.toString() },
    signal.speed.takeIf { it != 1f }?.let { str(R.string.stats_speed) to String.format(Locale.US, "%.2fx", it) },
    signal.itag?.let { str(R.string.stats_itag) to it.toString() },
    signal.mediaId?.let { str(R.string.stats_media_id) to it }
)

private fun sampleRate(rate: Int?): String? =
    rate?.takeIf { it > 0 }?.let { if (it % 1000 == 0) "${it / 1000} kHz" else "${it / 1000.0} kHz" }

private fun channels(count: Int?) = when (count) {
    1 -> "Mono"
    2 -> "Stereo"
    else -> count?.takeIf { it > 0 }?.let { "$it channels" }
}

private fun pcmDetails(spec: PcmSpec?): String = if (spec == null) "Unavailable" else
    listOfNotNull(PlaybackSignals.outputBits(spec.encoding), sampleRate(spec.rate), channels(spec.channels))
        .joinToString(" · ").ifBlank { "Unknown PCM format" }

@Composable
private fun AudioPipeline(
    signal: PlaybackSignal,
    output: OutputState,
    direct: com.auralis.music.data.service.usb.DirectState,
    native: Boolean,
    foreground: Color,
    accent: Color
) {
    val source = listOfNotNull(signal.codec, signal.sourceBits?.let { "$it-bit" },
        sampleRate(signal.sampleRateHz), channels(signal.channels)).joinToString(" · ")
    val dac = direct.selected.takeIf { native }
    val wire = direct.wire
    val decodedBits = direct.input?.let { com.auralis.music.data.service.usb.BitPerfectPcm.sourceBits(it.encoding) }
    val summary = when {
        !native -> "Web playback"
        dac == null -> output.pipelineSummary
        wire == null -> "Exclusive output requested"
        else -> "${direct.status.driver} · ${wire.bits}-bit PCM"
    }
    val detail = when {
        !native -> "The web player handles decoding and output."
        dac != null -> direct.verdict(signal.sourceBits, signal.codec)
        output.sink == null -> "Play a track to inspect the active route."
        output.usbConfirmed -> "Android reports a matching bit-perfect USB preference."
        else -> "Android may still mix or resample audio after AudioTrack."
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(22.dp))
        .background(foreground.copy(alpha = .055f))) {
        Column(Modifier.fillMaxWidth().background(accent.copy(alpha = .09f)).padding(16.dp)) {
            Text("Audio pipeline", color = foreground.copy(alpha = .72f), fontSize = 12.sp)
            Text(summary, Modifier.padding(vertical = 5.dp), color = accent,
                fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(detail, color = foreground.copy(alpha = .8f), fontSize = 13.sp, lineHeight = 18.sp)
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PipelineStage("Source", source.ifBlank { "Waiting for track details" }, foreground, accent)
            if (native) {
                PipelineStage("Decoder", signal.decoder ?: "Unavailable", foreground, accent)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val formats = if (dac != null) listOf("Decoded PCM" to pcmDetails(direct.input),
                        "Device PCM" to (wire?.description ?: "Waiting"))
                    else listOf("Decoded PCM" to pcmDetails(output.decoded), "AudioTrack" to pcmDetails(output.sink))
                    formats.forEach { (name, description) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                            .background(foreground.copy(alpha = .055f)).padding(10.dp)) {
                            Text(name, color = foreground.copy(alpha = .7f), fontSize = 12.sp)
                            Text(description, Modifier.padding(top = 4.dp), color = foreground,
                                fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                    }
                }
                if (dac != null) {
                    val padding = if (wire != null && decodedBits != null && wire.bits > decodedBits)
                        "\n$decodedBits-bit samples padded to ${wire.bits} bits" else ""
                    PipelineStage("Processing", "Studio effects and normalization bypassed$padding", foreground, accent)
                    val diagnostics by com.auralis.music.data.service.usb.OutputDiagnostics.latest.collectAsState()
                    val mode = direct.status.selectedVolumeMode?.name?.lowercase() ?: "system"
                    PipelineStage("Output", "${dac.name} · $mode volume", foreground, accent)
                    val underruns = if (dac.device != null) " · ${direct.underruns} USB underruns" else ""
                    PipelineStage("Buffer", "${direct.bufferFrames} frames$underruns", foreground, accent)
                    if (diagnostics.isNotBlank()) PipelineStage("Driver diagnostics", diagnostics, foreground, accent)
                } else if (output.sink != null) {
                    val studio = if (output.bypass) "Studio effects and normalization bypassed"
                        else if (output.effects == "Off") "Studio effects off" else output.effects
                    PipelineStage("Processing", (listOf(studio) + output.changes).joinToString("\n"), foreground, accent)
                    PipelineStage("Output", listOfNotNull(output.device, output.status.takeUnless { it == summary }).joinToString("\n"), foreground, accent)
                }
            }
        }
    }
}

@Composable
private fun PipelineStage(label: String, value: String, foreground: Color, accent: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.padding(top = 5.dp).size(7.dp).clip(CircleShape).background(accent))
        Column {
            Text(label, color = foreground.copy(alpha = .68f), fontSize = 12.sp)
            Text(value, color = foreground, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
        }
    }
}

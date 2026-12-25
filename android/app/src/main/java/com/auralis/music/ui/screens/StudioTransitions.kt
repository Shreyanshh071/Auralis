package com.auralis.music.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.auralis.music.R
import com.auralis.music.data.datastore.SettingsDataStore
import com.auralis.music.data.service.AudioTransitionPolicy
import com.auralis.music.data.service.automix.*
import com.auralis.music.ui.i18n.str
import com.auralis.music.ui.theme.dynamicPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun StudioTransitions() {
    val context = LocalContext.current
    val store = remember(context) { SettingsDataStore(context) }
    val flow = remember(store) { store.settingsFlow }
    val settings = flow.collectAsState(initial = null).value ?: return
    val scope = rememberCoroutineScope()
    val auto = settings.automixEnabled
    val fixed = settings.crossfadeEnabled && !auto
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StudioPanel {
            StudioSwitch(str(R.string.audio_crossfade), fixed) {
                scope.launch { store.setCrossfadeEnabled(it) }
            }
            StudioHint(str(R.string.audio_crossfade_description))
            var seconds by remember(settings.crossfadeSeconds) { mutableFloatStateOf(settings.crossfadeSeconds) }
            TransitionGraph((seconds * 1000).toLong(), fixed)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Overlap")
                Text("${seconds.pretty()} s", color = MaterialTheme.dynamicPrimary)
            }
            Slider(seconds, { seconds = it }, Modifier.semantics { contentDescription = "Crossfade duration" },
                valueRange = 1f..12f, steps = 10, onValueChangeFinished = {
                    scope.launch { store.setCrossfadeSeconds(seconds) }
                })
        }
        StudioPanel {
            StudioSwitch(str(R.string.audio_automix), auto) {
                scope.launch { store.setAutomixEnabled(it) }
            }
            StudioHint(str(R.string.audio_automix_description))
            val plan = remember(settings.automixMaxBeats) { exampleMix(settings.automixMaxBeats) }
            TransitionGraph(plan.fadeMs, auto, plan)
            StudioHint("Maximum beat-matched overlap")
            val beats = listOf(4, 8, 16)
            StudioChoices(beats.map { "$it beats" }, beats.indexOf(settings.automixMaxBeats)) { index ->
                scope.launch { store.setAutomixMaxBeats(beats[index]) }
            }
            StudioHint("Example at 120 BPM. The next song eases back to 124 BPM. The diamond marks the bass handoff. Actual timing depends on both songs.")
        }
        StudioPanel {
            StudioSwitch(str(R.string.skip_gapless_albums), settings.skipGaplessAlbums) {
                scope.launch { store.setSkipGaplessAlbums(it) }
            }
            StudioHint(str(R.string.skip_gapless_albums_description))
            StudioHint("Choose either Crossfade or AutoMix. " + str(R.string.audio_transitions_availability))
        }
    }
}

internal fun exampleMix(maxBeats: Int): AutoMixPlan {
    val track = AutoMixTrackInfo("a", 180_000, "", "", "")
    val analysis = AutoMixAnalysis.unusable(track.durationMs).copy(
        bpm = 120.0, beatIntervalMs = 500.0, beatConfidence = .95,
        introEndMs = 8_000, outroStartMs = 168_000, finalFadeOnsetMs = 168_000,
        energyCurve = List(720) { if (it % 8 == 0) .25f else .7f }
    )
    return AutoMixPlanner.plan(analysis, analysis.copy(bpm = 124.0, beatIntervalMs = 60_000.0 / 124),
        track, track.copy(id = "b"), 168_000, 5_000, 1_000, false, maxBeats)
}

@Composable
private fun TransitionGraph(duration: Long, enabled: Boolean, plan: AutoMixPlan? = null) {
    val autoplay = enabled && !com.auralis.music.ui.theme.LocalReducedMotion.current
    var playing by remember(autoplay) { mutableStateOf(autoplay) }
    var progress by remember(enabled) { mutableFloatStateOf(if (enabled) 0f else .35f) }
    LaunchedEffect(playing, duration, enabled, autoplay) {
        if (!playing) return@LaunchedEffect
        while (true) {
            if (progress >= 1f) progress = 0f
            val start = withFrameNanos { it }
            val initial = progress
            while (progress < 1f) {
                progress = withFrameNanos { (initial + (it - start) / 1_000_000f / duration).coerceAtMost(1f) }
            }
            delay(650)
        }
    }
    fun seek(fraction: Float) {
        playing = false
        progress = fraction.coerceIn(0f, 1f)
    }
    StudioTitle("Preview · ${(duration / 1000f).pretty()} s") {
        StudioAction(if (playing) "Pause" else "Play") { playing = !playing }
    }
    val outgoing = MaterialTheme.dynamicPrimary
    val incoming = MaterialTheme.colorScheme.tertiary
    val ink = MaterialTheme.colorScheme.onSurface
    // Keep the playhead at display refresh rate. Text only needs to update as its values change.
    val readout by remember(enabled, autoplay, duration) {
        derivedStateOf {
            if (playing) (progress * duration / 50f).toInt() * 50f / duration else progress
        }
    }
    val (outGain, inGain) = AudioTransitionPolicy.gains(readout)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Current ${outGain.percent()}", color = outgoing, style = MaterialTheme.typography.labelLarge)
        Text("Next ${inGain.percent()}", color = incoming, style = MaterialTheme.typography.labelLarge)
    }
    val curves = remember { List(101) { AudioTransitionPolicy.gains(it / 100f) } }
    Canvas(Modifier.fillMaxWidth().height(110.dp)
        .semantics {
            contentDescription = "Transition preview"
            progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
            setProgress { seek(it); true }
        }
        .pointerInput(enabled, autoplay) { detectTapGestures { seek(it.x / size.width) } }
        .pointerInput(enabled, autoplay) {
            detectHorizontalDragGestures { change, _ -> seek(change.position.x / size.width) }
        }) {
        val h = size.height - 22.dp.toPx()
        val w = size.width
        fun point(p: Float, gain: Float) = Offset(w * p, 6.dp.toPx() + h * (1f - gain))
        val divisions = if (plan == null) (duration / 1000).toInt() else (duration / 500).toInt()
        for (i in 0..divisions) {
            val f = i.toFloat() / divisions
            val pulse = (1f - abs(f - progress) * divisions * 3f).coerceAtLeast(0f)
            drawLine(ink.copy(alpha = .12f + .32f * pulse), point(f, 0f), point(f, 1f), 1.dp.toPx())
            if (plan != null) drawCircle(ink.copy(.4f + .6f * pulse), (2 + 2 * pulse).dp.toPx(), Offset(w * f, size.height - 6.dp.toPx()))
        }
        fun curve(first: Boolean) {
            val color = if (first) outgoing else incoming
            val path = Path()
            curves.forEachIndexed { i, gains ->
                val pt = point(i / 100f, if (first) gains.first else gains.second)
                if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            drawPath(path, color, style = Stroke(2.dp.toPx()))
            path.lineTo(w, point(1f, 0f).y)
            path.lineTo(0f, point(0f, 0f).y)
            path.close()
            drawPath(path, color.copy(.12f))
        }
        curve(true)
        curve(false)
        if (plan?.bassSwap == true) {
            val x = w * plan.bassSwapFraction.toFloat().coerceIn(.1f, .9f)
            val y = size.height - 6.dp.toPx()
            val r = 6.dp.toPx()
            drawPath(Path().apply {
                moveTo(x, y - r)
                lineTo(x + r, y)
                lineTo(x, y + r)
                lineTo(x - r, y)
                close()
            }, ink)
        }
        val (currentGain, nextGain) = AudioTransitionPolicy.gains(progress)
        drawLine(ink, point(progress, 0f), point(progress, 1f), 1.5.dp.toPx())
        drawCircle(outgoing, 5.dp.toPx(), point(progress, currentGain))
        drawCircle(incoming, 5.dp.toPx(), point(progress, nextGain))
    }
    val tempo = if (plan == null) "" else " · Next ${(124 * AudioTransitionPolicy.incomingRate(plan.incomingPlaybackRate, readout)).pretty()} BPM"
    StudioHint("Drag to scrub · ${(readout * duration / 1000f).pretty()} s$tempo")
}

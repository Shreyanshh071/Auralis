package com.auralis.music.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import com.auralis.music.ui.components.AuralisAlertDialog
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import com.auralis.music.studio.*
import com.auralis.music.studio.mixer.*
import com.auralis.music.ui.theme.dynamicPrimary
import kotlin.math.*
import kotlinx.coroutines.delay

private val MixBus.title get() = if (isMaster) "Master" else name.ifBlank { "Channel ${id + 1}" }

@Composable
internal fun StudioMixer(studio: SoundStudio, mix: MixerState, back: () -> Unit) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var showFx by rememberSaveable { mutableStateOf(false) }
    val bus = mix.bus(selected) ?: mix.buses.first()
    val strips = mix.buses + mix.master
    val peaks = remember { mutableStateOf(FloatArray(MixerNative.PeakCount)) }
    val readings = remember { mutableStateOf(FloatArray(5) { -999f }) }
    fun edit(f: MixerState.() -> MixerState) = studio.update { copy(mixer = mixer.f()) }
    fun adjust(id: Int, f: MixBus.() -> MixBus) = edit { withBus(id, f) }
    LaunchedEffect(mix.enabled) {
        if (mix.enabled && MixerNative.loaded) {
            MixerNative.metering(true)
            try {
                while (true) {
                    peaks.value = FloatArray(MixerNative.PeakCount).also(MixerNative::peaks)
                    readings.value = FloatArray(5).also(MixerNative::loudness)
                    delay(80)
                }
            } finally {
                MixerNative.metering(false)
            }
        } else {
            peaks.value = FloatArray(MixerNative.PeakCount)
            readings.value = FloatArray(5) { -999f }
        }
    }
    SettingsPage("Sound mixer", back) {
        item {
            StudioPanel {
                StudioSwitch("Sound mixer", mix.enabled) { edit { copy(enabled = it) } }
                if (!MixerNative.loaded) StudioHint("Mixer engine unavailable on this device.")
                else if (!mix.enabled) StudioHint("The mix is bypassed. Turn it on to hear your edits.")
            }
        }
        item { StudioPresets(studio, true) }
        item {
            StudioPanel {
                StudioTitle("Channels") {
                    TextButton(onClick = {
                        edit { MixerState(enabled = enabled, nextUid = nextUid) }
                        selected = 0
                    }) { Text("Reset mix") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    strips.forEach { b ->
                        key(b.id) {
                            val color = if (b.isMaster) MaterialTheme.dynamicPrimary else sourceColors[b.id % sourceColors.size]
                            Column(Modifier.width(116.dp).clip(RoundedCornerShape(18.dp))
                                .background(color.copy(if (bus.id == b.id) .17f else .055f)).padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                StudioAction(b.title, b.id == bus.id) { selected = b.id }
                                TextButton(onClick = { selected = b.id; showFx = true }) { Text("FX · ${b.slots.size}") }
                                ChannelFader(b, color, peaks) { v -> adjust(b.id) { copy(gainDb = v) } }
                                Text(b.gainDb.db(), style = MaterialTheme.typography.labelMedium)
                                Slider(b.pan, { adjust(b.id) { copy(pan = it) } },
                                    Modifier.semantics { contentDescription = "${b.title} pan" }, valueRange = -1f..1f)
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    StudioAction("M", b.mute) { adjust(b.id) { copy(mute = !mute) } }
                                    if (!b.isMaster) StudioAction("S", b.solo) { adjust(b.id) { copy(solo = !solo) } }
                                }
                                Spacer(Modifier.height(8.dp))
                                if (!b.isMaster) StudioAction("Input", b.songIn) { adjust(b.id) { copy(songIn = !songIn) } }
                                else {
                                    val reading = readings.value[0]
                                    StudioHint(if (reading < -100) "— LUFS" else "${reading.pretty()} LUFS")
                                }
                            }
                        }
                    }
                }
                if (mix.buses.size < MixerNative.MaxBuses) StudioAction("+ New channel") {
                    val id = (0 until MixerNative.MaxBuses).first { mix.bus(it) == null }
                    edit { copy(buses = this.buses.plus(MixBus(id = id))) }
                    selected = id
                }
                StudioHint("M mutes a channel. S solos it. Input sends the song to that channel. New channels start with input off.")
            }
        }
        item {
            StudioPanel {
                StudioTitle(bus.title) { StudioAction("Add FX") { showFx = true } }
                StudioSlider("Pan", bus.pan, -1f..1f, if (abs(bus.pan) < .01f) "Center" else "${abs(bus.pan).percent()} ${if (bus.pan < 0) "L" else "R"}") {
                    adjust(bus.id) { copy(pan = it) }
                }
                if (!bus.isMaster) {
                    StudioHint("Input focus")
                    StudioChoices(BusFocus.entries.map { it.name }, bus.focus.ordinal) { adjust(bus.id) { copy(focus = BusFocus.entries[it]) } }
                    if (bus.focus.surroundOnly) StudioHint("This channel group requires a multichannel track.")
                    strips.filter { mix.canSend(bus.id, it.id) }.forEach { dest ->
                        StudioSlider("Send to ${dest.title}", bus.sends[dest.id] ?: 0f) {
                            adjust(bus.id) { copy(sends = if (it == 0f) sends - dest.id else sends + (dest.id to it)) }
                        }
                    }
                    if (mix.buses.size > 1) TextButton(onClick = {
                        edit { copy(buses = this.buses.filterNot { it.id == bus.id }.map { it.copy(sends = it.sends - bus.id) }) }
                        selected = mix.buses.first { it.id != bus.id }.id
                    }) { Text("Remove channel") }
                }
            }
        }
        bus.slots.forEach { slot ->
            item(key = slot.uid) {
                val kind = studio.fx.mixer.effects.find { it.key == slot.kind } ?: return@item
                StudioPanel {
                    StudioSwitch(kind.name, !slot.bypass) { on -> edit { withSlot(slot.uid) { it.copy(bypass = !on) } } }
                    StudioHint(kind.description)
                    val values = kind.fit(slot.values)
                    if (kind.presets.isNotEmpty()) StudioChoices(kind.presets.map { it.name }, kind.presets.indexOfFirst { it.values == values }) { i ->
                        edit { withSlot(slot.uid) { it.copy(values = kind.presets[i].values) } }
                    }
                    kind.knobs.forEachIndexed { i, knob ->
                        val v = values[i]
                        val label = knob.choices.getOrNull(v.toInt()) ?: "${v.pretty(2)} ${knob.unit}"
                        StudioSlider(knob.name, knob.toFraction(v), display = label) { fraction ->
                            edit { withSlot(slot.uid) { it.copy(values = kind.fit(it.values).toMutableList().apply { set(i, knob.fromFraction(fraction)) }) } }
                        }
                    }
                    Row {
                        TextButton(onClick = { edit { withSlot(slot.uid) { it.copy(values = kind.defaults) } } }) { Text("Reset") }
                        TextButton(onClick = { adjust(bus.id) { copy(slots = slots - slot) } }) { Text("Remove FX") }
                    }
                }
            }
        }
        item {
            StudioPanel {
                StudioTitle("Loudness") {
                    TextButton(onClick = { if (MixerNative.loaded) MixerNative.resetLoudness() }) { Text("Reset meters") }
                }
                listOf("Momentary", "Short-term", "Integrated", "Range", "True peak").forEachIndexed { i, name ->
                    val v = readings.value[i]
                    val unit = when (i) { 3 -> "LU"; 4 -> "dBTP"; else -> "LUFS" }
                    Row {
                        Text(name, Modifier.weight(1f))
                        Text(if (v < -100 || !v.isFinite()) "— $unit" else "${v.pretty()} $unit")
                    }
                }
            }
        }
    }
    if (showFx) AuralisAlertDialog(onDismissRequest = { showFx = false }, title = { Text("Effects · ${bus.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (bus.slots.size >= 16) StudioHint("Remove an effect to add another.")
                else studio.fx.mixer.effects.forEach { effect ->
                    TextButton(onClick = {
                        edit {
                            val slot = MixSlot(nextUid, effect.key, effect.defaults)
                            withBus(bus.id) { it.copy(slots = it.slots + slot) }.copy(nextUid = nextUid + 1)
                        }
                        showFx = false
                    }) { Text(effect.name) }
                }
            }
        }, confirmButton = { TextButton(onClick = { showFx = false }) { Text("Close") } })
}

@Composable
private fun ChannelFader(bus: MixBus, color: Color, peaks: State<FloatArray>, setGain: (Float) -> Unit) {
    val latest by rememberUpdatedState(setGain)
    val y = (12f - bus.gainDb) / 72f
    Canvas(Modifier.fillMaxWidth().height(196.dp).semantics {
        contentDescription = "${bus.title} gain"
        progressBarRangeInfo = ProgressBarRangeInfo(bus.gainDb, -60f..12f)
        setProgress { latest(it.coerceIn(-60f, 12f)); true }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(false)
            fun drag(at: Float) {
                latest(round(10 * (12f - 72f * ((at / size.height - .05f) / .9f).coerceIn(0f, 1f))) / 10)
            }
            down.consume()
            drag(down.position.y)
            verticalDrag(down.id) { drag(it.position.y); it.consume() }
        }
    }) {
        val x = size.width * .38f
        val h = size.height
        drawLine(color.copy(.35f), Offset(x, h * .05f), Offset(x, h * .95f), 5.dp.toPx(), StrokeCap.Round)
        repeat(2) { i ->
            val level = peaks.value[bus.id * 2 + i].coerceAtLeast(.001f)
            val amplitude = (1 + log10(level) / 3).coerceIn(0f, 1f)
            val bar = size.width * (.65f + i * .1f)
            drawLine(color.copy(.16f), Offset(bar, h * .95f), Offset(bar, h * .05f), 4.dp.toPx())
            drawLine(if (level >= 1) Color.Red else color, Offset(bar, h * .95f), Offset(bar, h * (.95f - .9f * amplitude)), 4.dp.toPx())
        }
        drawLine(color, Offset(x, h * .95f), Offset(x, h * (.05f + y * .9f)), 5.dp.toPx())
        drawLine(color, Offset(x - 14.dp.toPx(), h * (.05f + y * .9f)), Offset(x + 14.dp.toPx(), h * (.05f + y * .9f)), 9.dp.toPx(), StrokeCap.Round)
    }
}

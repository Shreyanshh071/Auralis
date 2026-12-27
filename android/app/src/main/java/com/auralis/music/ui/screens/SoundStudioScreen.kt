package com.auralis.music.ui.screens

import androidx.activity.compose.BackHandler
import com.auralis.music.data.service.usb.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.auralis.music.studio.*
import com.auralis.music.studio.audio.*
import com.auralis.music.studio.stage.*
import com.auralis.music.ui.theme.AuralisPushedPage
import kotlin.math.*

@Composable
internal fun SoundStudioScreen(back: () -> Unit) {
    val context = LocalContext.current
    val studio = remember(context) { SoundStudio.get(context) }
    val bank by studio.bank.collectAsState()
    val s = bank.current
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler { if (page != null) page = null else back() }
    Box(Modifier.fillMaxSize()) {
        SettingsPage("Sound Studio", back, progressiveBlur = true, predictiveBack = page == null) {
            item { StudioPresets(studio) }
            item(key = "output") { StudioOutput() }
            item {
                StudioPanel {
                    StudioSwitch("3D room", s.room.enabled) { studio.update { copy(room = room.copy(enabled = it)) } }
                    RoomMap(s.room)
                    StudioTitle(StagePresets.All.find { it.id == s.room.presetId }?.name ?: "Custom room") {
                        StudioAction("Edit room  →") { page = "room" }
                    }
                }
            }
            item {
                StudioPanel {
                    StudioSwitch("Sound mixer", s.mixer.enabled) { studio.update { copy(mixer = mixer.copy(enabled = it)) } }
                    StudioMotion(Motion.Mix, s)
                    StudioTitle("${s.mixer.buses.size} ${if (s.mixer.buses.size == 1) "channel" else "channels"}  ·  ${(s.mixer.buses + s.mixer.master).sumOf { it.slots.size }} FX") {
                        StudioAction("Open mixer  →") { page = "mix" }
                    }
                }
            }
            item { ReverbPanel(studio, s) }
            item { OrbitPanel(studio, s) }
            item { ClarityPanel(studio, s) }
            item { DynamicsPanel(studio, s) }
            item { SpatialPanel(studio, s) }
            item { SurroundPanel(studio, s) }
            item { TempoPanel(studio, s) }
            item { VolumePanel(studio, s) }
            item(key = "transitions") { StudioTransitions() }
            item {
                StudioHint("Effects apply to audio decoded by Auralis on this device. Web playback and remote devices have their own audio paths.")
            }
        }
        AuralisPushedPage(page) {
            if (it == "room") StudioRoom(studio, s.room) { page = null }
            else StudioMixer(studio, s.mixer) { page = null }
        }
    }
}

@Composable
private fun ReverbPanel(studio: SoundStudio, s: StudioSettings) {
    val r = s.reverb
    fun edit(f: ReverbSettings.() -> ReverbSettings) = studio.update { copy(reverb = reverb.f().copy(presetId = null)) }
    StudioPanel {
        StudioSwitch("Reverb", r.enabled) { studio.update { copy(reverb = reverb.copy(enabled = it)) } }
        StudioMotion(Motion.Reflection, s)
        SettingsReveal(r.enabled) {
            Column {
                val list = ReverbPresets.All
                StudioChoices(list.map { it.name }, list.indexOfFirst { it.id == r.presetId }) {
                    studio.update { copy(reverb = reverb.withPreset(list[it])) }
                }
                Spacer(Modifier.height(12.dp))
                StudioSlider("Mix", r.mix) { edit { copy(mix = it) } }
                StudioSlider("Room size", r.roomSize) { edit { copy(roomSize = it) } }
                StudioSlider("Damping", r.damping) { edit { copy(damping = it) } }
                StudioSlider("Wet", r.wet) { edit { copy(wet = it) } }
                StudioSlider("Dry", r.dry) { edit { copy(dry = it) } }
                StudioSlider("Width", r.width) { edit { copy(width = it) } }
                StudioSlider("Pre-delay", r.preDelayMs, 0f..120f, "${r.preDelayMs.toInt()} ms") { edit { copy(preDelayMs = round(it)) } }
                StudioSlider("Low cut", log10(r.lowCutHz), log10(20f)..3f, "${r.lowCutHz.toInt()} Hz") {
                    edit { copy(lowCutHz = round(10f.pow(it))) }
                }
            }
        }
    }
}

@Composable
private fun OrbitPanel(studio: SoundStudio, s: StudioSettings) {
    val o = s.orbit
    val modes = listOf(EightDParams(true, .08f, .45f, .2f), EightDParams(true), EightDParams(true, .5f, 1f, .85f))
    fun edit(f: EightDParams.() -> EightDParams) = studio.update { copy(orbit = orbit.f()) }
    StudioPanel {
        StudioSwitch("8D rotation", o.enabled) { edit { copy(enabled = it) } }
        StudioMotion(Motion.Orbit, s)
        SettingsReveal(o.enabled) {
            Column {
                StudioTitle("Orbit") { TextButton(onClick = { edit { EightDParams(true) } }) { Text("Reset") } }
                StudioChoices(listOf("Chill", "Balanced", "Extreme"), modes.indexOf(o)) { edit { modes[it] } }
                Spacer(Modifier.height(12.dp))
                StudioSlider("Rotation speed", o.rotationSpeedHz, .05f.. .5f, "${o.rotationSpeedHz.pretty(2)} Hz  ·  ${(1f / o.rotationSpeedHz).pretty()} s") {
                    edit { copy(rotationSpeedHz = round(it * 100) / 100) }
                }
                StudioSlider("Spatial depth", o.depth) { edit { copy(depth = it) } }
                StudioSlider("Room reverb", o.reverbLevel, display = o.reverbLevel.percent() + when {
                    o.reverbLevel < .4f -> " · Small"
                    o.reverbLevel < .75f -> " · Medium"
                    else -> " · Large"
                }) { edit { copy(reverbLevel = it) } }
            }
        }
    }
}

@Composable
private fun ClarityPanel(studio: SoundStudio, s: StudioSettings) {
    val c = s.clarity
    fun edit(f: ClarityParams.() -> ClarityParams) = studio.update { copy(clarity = clarity.f()) }
    StudioPanel {
        StudioSwitch("Studio Master Clarity", c.enabled) { edit { copy(enabled = it) } }
        StudioMotion(Motion.Clarity, s)
        SettingsReveal(c.enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val presets = ClarityPresetKind.entries
                StudioChoices(presets.map { it.displayName }, presets.indexOf(c.preset)) {
                    edit { copy(preset = presets[it]) }
                }
                StudioSlider("Clarity mix", c.amount) { edit { copy(amount = it) } }
                StudioHint(c.preset.summary)
            }
        }
    }
}

@Composable
private fun DynamicsPanel(studio: SoundStudio, s: StudioSettings) {
    val l = s.loudness
    val modes = listOf(LoudnessParams(true, 2f, .15f), LoudnessParams(true), LoudnessParams(true, 3f, .85f), LoudnessParams(true, 9f, .5f))
    fun edit(f: LoudnessParams.() -> LoudnessParams) = studio.update { copy(loudness = loudness.f()) }
    StudioPanel {
        StudioSwitch("Loudness", l.enabled) { edit { copy(enabled = it) } }
        StudioMotion(Motion.Dynamics, s)
        SettingsReveal(l.enabled) {
            Column {
                StudioChoices(listOf("Gentle", "Punchy", "Night mode", "Max"), modes.indexOf(l)) { edit { modes[it] } }
                Spacer(Modifier.height(12.dp))
                StudioSlider("Boost", l.boostDb, 0f..12f, l.boostDb.db()) { edit { copy(boostDb = round(it * 2) / 2) } }
                StudioSlider("Compression", l.compression) { edit { copy(compression = it) } }
            }
        }
        StudioSwitch("Audio normalization", s.normalize) { studio.update { copy(normalize = it) } }
        SettingsReveal(s.normalize) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioHint("ReplayGain uses track or album tags. Untagged streams use a running loudness estimate.")
                StudioChoices(listOf("Track", "Album"), s.replay.mode.ordinal) {
                    studio.update { copy(replay = replay.copy(mode = ReplayGainMode.entries[it])) }
                }
                StudioSlider("ReplayGain preamp", s.replay.preampDb, -6f..6f, s.replay.preampDb.db()) {
                    studio.update { copy(replay = replay.copy(preampDb = round(it * 2) / 2)) }
                }
            }
        }
    }
}

@Composable
private fun SpatialPanel(studio: SoundStudio, s: StudioSettings) {
    val p = s.spatial
    val route by studio.output.collectAsState()
    fun edit(f: SpatialParams.() -> SpatialParams) = studio.update { copy(spatial = spatial.f()) }
    StudioPanel {
        StudioSwitch("Spatial audio", p.enabled) { edit { copy(enabled = it) } }
        StudioMotion(Motion.Stereo, s)
        SettingsReveal(p.enabled) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (s.room.playsOn(route.speakerFor(s.room))) StudioHint("The 3D room takes priority. Turn it off to hear these settings.")
                StudioChoices(listOf("Crossfeed", "Speakers"), p.mode.ordinal) { edit { copy(mode = SpatialMode.entries[it]) } }
                AnimatedContent(p.mode, label = "Spatial mode") { mode ->
                    Column {
                        if (mode == SpatialMode.Crossfeed) {
                            val levels = listOf(700f to 4.5f, 700f to 6f, 650f to 9.5f)
                            StudioChoices(listOf("Light", "Natural", "Strong"), levels.indexOf(p.cutoffHz to p.feedDb)) {
                                edit { copy(cutoffHz = levels[it].first, feedDb = levels[it].second) }
                            }
                            Spacer(Modifier.height(10.dp))
                            StudioSlider("Head shadow", p.cutoffHz, 300f..1500f, "${p.cutoffHz.toInt()} Hz") { edit { copy(cutoffHz = round(it / 10) * 10) } }
                            StudioSlider("Crossfeed", 16f - p.feedDb, 1f..15f, (-p.feedDb).db()) { edit { copy(feedDb = round((16 - it) * 2) / 2) } }
                        } else {
                            StudioSlider("Speaker angle", p.speakerAngle, 10f..90f, "±${p.speakerAngle.toInt()}°") { edit { copy(speakerAngle = round(it)) } }
                        }
                    }
                }
                StudioSlider("Amount", p.amount) { edit { copy(amount = it) } }
            }
        }
        StudioSwitch("Mono audio", p.mono) { edit { copy(mono = it) } }
    }
}

@Composable
private fun SurroundPanel(studio: SoundStudio, s: StudioSettings) {
    val context = LocalContext.current
    val status by produceState("Checking decoder…", context) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val decoder = runCatching {
                android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).codecInfos.any {
                    !it.isEncoder && it.supportedTypes.any { type -> type.equals("audio/eac3-joc", true) }
                }
            }.getOrDefault(false)
            val spatializer = if (android.os.Build.VERSION.SDK_INT >= 32) runCatching {
                val sp = context.getSystemService(android.media.AudioManager::class.java)!!.spatializer
                when { !sp.isAvailable -> "unavailable"; sp.isEnabled -> "on"; else -> "off" }
            }.getOrDefault("unavailable") else "unavailable"
            "Atmos decoder ${if (decoder) "detected" else "not detected"}  ·  Android spatializer $spatializer"
        }
    }
    StudioPanel {
        StudioSwitch("Dolby Atmos & surround", s.spatial.surround) { studio.update { copy(spatial = spatial.copy(surround = it)) } }
        StudioMotion(Motion.Surround, s)
        StudioHint("Renders decoded multichannel tracks for headphones from the next track. Atmos requires a compatible source and decoder. Stereo stays stereo.")
        StudioHint(status)
    }
}

@Composable
private fun TempoPanel(studio: SoundStudio, s: StudioSettings) {
    val t = s.tempo
    val presets = listOf(Tempo(), Tempo(.85f, false), Tempo(.85f, false), Tempo(1.25f, false), Tempo(.75f), Tempo(1.25f), Tempo(1.5f), Tempo(2f))
    fun speed(value: Float) = studio.update { copy(tempo = tempo.copy(speed = (round(value * 100) / 100).coerceIn(.1f, 8f))) }
    StudioPanel {
        StudioTitle("Playback speed") { TextButton(onClick = { studio.update { copy(tempo = Tempo()) } }) { Text("Reset") } }
        StudioMotion(Motion.Tempo, s)
        StudioChoices(listOf("Normal", "Slowed", "Slowed + reverb", "Nightcore", "0.75×", "1.25×", "1.5×", "2×"),
            if (t == presets[2] && s.reverb.enabled) 2 else presets.indexOf(t)) { i ->
            studio.update {
                copy(tempo = presets[i], reverb = when {
                    i == 2 -> reverb.withPreset(ReverbPresets.All.first { it.id == "hall" }).copy(enabled = true)
                    tempo == presets[2] && reverb.presetId == "hall" -> reverb.copy(enabled = false)
                    else -> reverb
                })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioAction("−") { speed(t.speed - .05f) }
            Column(Modifier.weight(1f)) {
                StudioSlider("Speed", log10(t.speed), -1f..log10(8f), "${t.speed.pretty(2)}×") { speed(10f.pow(it)) }
            }
            StudioAction("+") { speed(t.speed + .05f) }
        }
        StudioSwitch("Preserve pitch", t.preserve) { studio.update { copy(tempo = tempo.copy(preserve = it)) } }
        SettingsReveal(t.preserve) {
            StudioSlider("Pitch", t.semitones.toFloat(), -12f..12f, "${t.semitones} semitones") {
                studio.update { copy(tempo = tempo.copy(semitones = it.roundToInt())) }
            }
        }
        if (!t.preserve) StudioHint("Pitch follows the playback speed.")
    }
}

@Composable
private fun VolumePanel(studio: SoundStudio, s: StudioSettings) {
    val curve = s.curve
    fun edit(f: VolumeCurve.() -> VolumeCurve) = studio.update { copy(curve = curve.f()) }
    StudioPanel {
        StudioSwitch("Exponential volume", curve.enabled) { edit { copy(enabled = it) } }
        StudioMotion(Motion.Volume, s)
        StudioSlider("App volume", s.volume) { studio.update { copy(volume = it) } }
        SettingsReveal(curve.enabled) {
            Column {
                val powers = listOf(1.6f, 2.2f, 3.2f)
                StudioChoices(listOf("Gentle", "Exponential", "Steep"), powers.indexOf(curve.exponent)) { edit { copy(exponent = powers[it]) } }
                Spacer(Modifier.height(12.dp))
                StudioSlider("Curve", curve.exponent, 1f..4f, "x^${curve.exponent.pretty()}") { edit { copy(exponent = round(it * 10) / 10) } }
                StudioSlider("Volume limit", curve.limit, .2f..1f) { edit { copy(limit = it) } }
                StudioHint("Applies to Auralis volume before the device volume controls.")
            }
        }
    }
}

@Composable
private fun StudioOutput() {
    val context = LocalContext.current
    val player = remember(context) { com.auralis.music.data.service.AuralisAudioPlayer.getInstance(context) }
    val output = player.output
    val state by output.state.collectAsState()
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(player::playAudioDocument) }
    val usb = player.directUsb
    val direct by usb.state.collectAsState()
    val depths = listOf(null, 24, 32)
    var convert by remember { mutableStateOf(false) }
    var wired by remember { mutableStateOf(false) }
    var options by remember(direct.setup) { mutableStateOf(direct.setup?.let(usb::options) ?: DacOptions()) }
    val dac = direct.setup
    LaunchedEffect(player) { usb.refresh() }
    var confirm by remember { mutableStateOf<Int?>(null) }
    var pipeline by remember { mutableStateOf(false) }
    StudioPanel {
        StudioTitle("Audio output") { StudioAction("Pipeline  →") { pipeline = true } }
        StudioAction("Play a local audio file") { filePicker.launch(arrayOf("*/*")) }
        StudioHint("FLAC, WAV and other supported audio files. DSF and DFF are decoded to 176.4 kHz PCM.")
        if (direct.selected == null) StudioHint(listOfNotNull(state.device, state.status).joinToString(" · "))
        HorizontalDivider()
        StudioSwitch("Wired headphone bypass", state.wired, output::wired)
        StudioHint("Skip Studio effects, normalization and transitions on the headphone jack. Android may still mix audio.")
        HorizontalDivider()
        val active = direct.selected
        StudioTitle(if (active == null) "Direct USB" else "Exclusive output")
        direct.message?.let { StudioHint(it) }
        if (active != null) {
            StudioHint(listOfNotNull(active.name, direct.wire?.description).joinToString(" · "))
            direct.level?.let { level ->
                val hardware = direct.status.selectedVolumeMode == UsbVolumeMode.HARDWARE
                StudioSlider(if (hardware) "DAC volume" else "Software volume", level, change = usb::volume)
            }
            StudioAction("Disconnect and pause") { usb.disable() }
        } else if (direct.pending) {
            StudioAction("Cancel") { usb.disable() }
        } else {
            StudioHint("Connect a USB DAC for direct 16, 24 or 32-bit PCM. Android mixing and Studio effects are bypassed.")
            direct.devices.forEach { device ->
                StudioAction("Set up " + (device.productName ?: "USB DAC #${device.deviceId}")) {
                    usb.setup(device)
                }
            }
            HorizontalDivider()
            StudioTitle("Android and wired outputs")
            StudioHint("Play through a wired output to check compatibility. Auralis tries AAudio exclusive for headphones or Android 14+ bit-perfect mixing for USB, then direct PCM when supported.")
            StudioSwitch("Convert unsupported formats", convert) { convert = it }
            StudioHint("Conversion changes the sample rate or depth only when an exact format is unavailable.")
            val route = usb.audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == state.routeId }
            if (route != null && ((state.usb && android.os.Build.VERSION.SDK_INT >= 29) ||
                (ExclusiveTransport.isWiredHiResDevice(route) && android.os.Build.VERSION.SDK_INT >= 27))) {
                StudioAction(if (state.usb) "Use Android USB" else "Use exclusive wired output") {
                    wired = !state.usb
                    confirm = route.id
                }
            }
        }
    }
    dac?.let { device ->
        AlertDialog(
            onDismissRequest = { usb.dismissSetup() },
            title = { Text(device.productName ?: "Direct USB") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("PCM depth")
                    StudioChoices(listOf("Auto", "24-bit", "32-bit"), depths.indexOf(options.bits)) {
                        options = options.copy(bits = depths[it])
                    }
                    Text("Volume control")
                    StudioChoices(listOf("DAC", "Software", "Fixed"), options.volume.ordinal) {
                        options = options.copy(volume = UsbVolumeMode.entries[it])
                    }
                    Text(when (options.volume) {
                        UsbVolumeMode.HARDWARE -> "Uses hardware volume where available. Software volume takes over if the DAC cannot confirm the setting."
                        UsbVolumeMode.SOFTWARE -> "Digital gain changes the samples below full volume."
                        UsbVolumeMode.FIXED -> "Full output level. Only use with a physical volume control."
                    })
                    StudioSwitch("Convert unsupported formats", options.convert) { options = options.copy(convert = it) }
                    StudioHint("Conversion changes the samples. Leave off for exact formats only.")
                    Text("Silence before playback")
                    val delays = listOf(0, 250, 500, 1000)
                    StudioChoices(listOf("Off", "250 ms", "500 ms", "1 s"), delays.indexOf(options.lead)) {
                        options = options.copy(lead = delays[it])
                    }
                    StudioSwitch("Reopen on rate changes", options.reconnect) { options = options.copy(reconnect = it) }
                    if (options.volume != UsbVolumeMode.FIXED) {
                        StudioSwitch("Reconnect this session", options.autoReconnect) { options = options.copy(autoReconnect = it) }
                    }
                    Text("Lower the DAC’s own volume first. Phone volume buttons may have no effect.")
                }
            },
            confirmButton = { TextButton(onClick = {
                usb.dismissSetup()
                usb.request(device, options)
            }) { Text(if (options.volume == UsbVolumeMode.FIXED) "Enable fixed volume" else "Enable direct USB") } },
            dismissButton = { TextButton(onClick = { usb.dismissSetup() }) { Text("Cancel") } }
        )
    }
    if (pipeline) com.auralis.music.ui.player.PlaybackStatsSheet { pipeline = false }
    confirm?.let { id ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Enable exclusive output?") },
            text = { Text("Your phone’s volume buttons may stop working and the DAC may play at full volume. Lower the DAC’s own volume before enabling. Leave this off if it has no volume control.") },
            confirmButton = { TextButton(onClick = { usb.requestAndroid(id, wired, convert); confirm = null }) { Text("Enable") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}

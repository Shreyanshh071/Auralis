package com.auralis.music.studio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.auralis.music.data.datastore.SettingsDataStore
import com.auralis.music.studio.audio.*
import com.auralis.music.studio.mixer.*
import com.auralis.music.studio.stage.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.pow

@Serializable
data class Tempo(val speed: Float = 1f, val preserve: Boolean = true, val semitones: Int = 0) {
    val pitch get() = if (preserve) 2f.pow(semitones / 12f) else speed
}

@Serializable
data class StudioSettings(
    val room: StageSettings = StageSettings(),
    val mixer: MixerState = MixerState(),
    val reverb: ReverbSettings = ReverbSettings(),
    val orbit: EightDParams = EightDParams(),
    val loudness: LoudnessParams = LoudnessParams(),
    val normalize: Boolean = false,
    val replay: ReplayGainParams = ReplayGainParams(),
    val spatial: SpatialParams = SpatialParams(),
    val clarity: ClarityParams = ClarityParams(),
    val tempo: Tempo = Tempo(),
    val curve: VolumeCurve = VolumeCurve(),
    val volume: Float = 1f,
) {
    // A rotating source has its own room send, including when the main reverb is bypassed.
    fun effectiveReverb(): ReverbParams {
        val base = reverb.toParams()
        if (!orbit.enabled || orbit.reverbLevel == 0f) return base
        val send = orbit.reverbLevel * .6f
        return if (base.enabled) base.copy(mix = base.mix + (1f - base.mix) * send)
        else ReverbParams(enabled = true, mix = send, roomSize = .25f + .7f * orbit.reverbLevel)
    }
}

@Serializable
data class StudioBank(
    val current: StudioSettings = StudioSettings(),
    val presets: Map<String, StudioSettings> = emptyMap(),
    val mixes: Map<String, MixerState> = emptyMap(),
)

data class Output(val key: String = "phone", val title: String = "Phone speaker", val speaker: Boolean = true) {
    fun speakerFor(room: StageSettings) = room.outputKinds[key] ?: speaker
}

/** The decoder only reads immutable snapshots. Each player owns its filter history. */
class AudioFxService {
    @Volatile var settings = StudioSettings()
    @Volatile var stage = StageParams.Off
    @Volatile var reverb = ReverbParams()
    @Volatile var loudnessReductionDb = 0f
    val stageLevels = FloatArray(StageNative.Kinds)
    val spatial get() = settings.spatial
    val clarity get() = settings.clarity
    val eightD get() = settings.orbit
    val loudness get() = settings.loudness
    val normalize get() = settings.normalize
    val mixer = MixerEngine()
}

class SoundStudio private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("sound_studio", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableBank = MutableStateFlow(runCatching {
        json.decodeFromString<StudioBank>(prefs.getString("bank", null) ?: "{}")
    }.getOrDefault(StudioBank()))
    val bank = mutableBank.asStateFlow()
    private val route = MutableStateFlow(Output())
    val output = route.asStateFlow()
    val fx = AudioFxService()
    private var hrtfStarted = false

    init {
        refreshOutput(false)
        if (!prefs.contains("bank")) scope.launch {
            val old = SettingsDataStore(context).settingsFlow.first()
            if (old.spatialAudio && bank.value.current.spatial == SpatialParams()) {
                update { copy(spatial = spatial.copy(enabled = true, mode = SpatialMode.Speakers)) }
            } else persist(bank.value)
        }
        scope.launch(Dispatchers.IO) {
            bank.collectLatest {
                delay(180)
                persist(it)
            }
        }
    }

    private fun persist(value: StudioBank) {
        prefs.edit().putString("bank", json.encodeToString(value)).apply()
    }

    fun refreshOutput(forced: Boolean) {
        val manager = context.getSystemService(AudioManager::class.java)
        val device = if (forced) null else manager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
            it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HDMI)
        }
        route.value = device?.let {
            val name = it.productName?.toString().orEmpty().ifBlank { "External audio" }
            Output("${it.type}:$name", name, it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        } ?: Output()
        apply(bank.value.current)
    }

    private fun apply(settings: StudioSettings) {
        val old = fx.settings
        val room = settings.room
        if (room.enabled && !hrtfStarted) {
            hrtfStarted = true
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (StageNative.loaded) StageNative.loadHrtf(context.assets.open("stage_hrtf.bin").use { it.readBytes() })
                }.onFailure { android.util.Log.w("SoundStudio", "Headphone data unavailable", it) }
            }
        }
        if (room.enabled || fx.stage.enabled) fx.stage = room.toParams(output.value.speakerFor(room))
        if (old.mixer != settings.mixer) fx.mixer.apply(settings.mixer)
        if (old.reverb != settings.reverb || old.orbit != settings.orbit) fx.reverb = settings.effectiveReverb()
        fx.settings = settings
    }

    fun update(change: StudioSettings.() -> StudioSettings) {
        val next = bank.value.current.change()
        apply(next)
        mutableBank.value = bank.value.copy(current = next)
    }

    fun save(name: String, mix: Boolean, delete: Boolean = false) {
        val b = bank.value
        mutableBank.value = if (mix) b.copy(mixes = if (delete) b.mixes - name else b.mixes + (name to b.current.mixer))
        else b.copy(presets = if (delete) b.presets - name else b.presets + (name to b.current))
    }

    companion object {
        @Volatile private var instance: SoundStudio? = null
        fun get(context: Context): SoundStudio = instance ?: synchronized(this) {
            instance ?: SoundStudio(context.applicationContext).also { instance = it }
        }
    }
}

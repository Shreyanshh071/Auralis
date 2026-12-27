package com.auralis.music.data.service

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.os.Build
import com.auralis.music.studio.StudioSettings
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import kotlinx.coroutines.flow.MutableStateFlow

internal data class OutputState(
    val wired: Boolean = false,
    val usbDevice: Int? = null,
    val routeId: Int? = null,
    val device: String? = null,
    val usb: Boolean = false,
    val decoded: PcmSpec? = null,
    val sink: PcmSpec? = null,
    val changes: List<String> = emptyList(),
    val usbConfirmed: Boolean = false,
    val bypass: Boolean = false,
    val effects: String = "",
    val status: String = "Waiting for playback"
) {
    val pipelineSummary: String get() = when {
        sink == null -> "Waiting for playback"
        usbConfirmed -> "USB preference confirmed"
        usb && usbDevice != null && usbDevice == routeId -> status
        changes.isNotEmpty() -> "Check audio processing"
        effects != "Off" && !bypass -> "Studio processing enabled"
        decoded == sink -> "PCM format preserved to AudioTrack"
        else -> "Standard output"
    }
}

@UnstableApi
internal class AudioOutput(context: Context, manager: AudioManager) {
    private val prefs = context.getSharedPreferences("audio_output", Context.MODE_PRIVATE)
    val state = MutableStateFlow(OutputState(wired = prefs.getBoolean("wired", false)))
    @Volatile private var track: AudioTrack? = null
    @Volatile private var decoded: PcmSpec? = null
    @Volatile private var sinkVolume = 1f
    private var preparedTrack: AudioTrack? = null
    private val mixer = if (Build.VERSION.SDK_INT >= 34) UsbMixer(manager) else null

    fun sink(builder: DefaultAudioSink.Builder): ForwardingAudioSink {
        val sink = builder.setAudioTrackProvider { config, attributes, session ->
            DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, session)
                .also { track = it }
        }.build()
        return object : ForwardingAudioSink(sink) {
            override fun setVolume(volume: Float) {
                super.setVolume(volume)
                sinkVolume = volume
            }

            override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
                super.configure(inputFormat, specifiedBufferSize, outputChannels)
                decoded = PcmSpec(inputFormat.sampleRate, inputFormat.channelCount, inputFormat.pcmEncoding)
                    .takeIf { outputChannels == null || outputChannels.indices.all { i -> outputChannels[i] == i } }
            }
            override fun reset() {
                track = null
                decoded = null
                super.reset()
            }
        }
    }

    fun wired(enabled: Boolean) {
        prefs.edit().putBoolean("wired", enabled).apply()
        state.value = state.value.copy(wired = enabled)
    }

    // Consent is tied to this connection. A different DAC may have no hardware attenuation.
    fun usb(id: Int?) {
        if (id != null && (!state.value.usb || state.value.routeId != id ||
                runCatching { track?.routedDevice?.id }.getOrNull() != id)) return
        state.value = state.value.copy(usbDevice = id)
        if (id == null) {
            preparedTrack = null
            clearMixer()
            if (state.value.usb) {
                state.value = state.value.copy(usbConfirmed = false, bypass = false, status = "Standard output")
            }
        }
    }

    fun clearMixer() {
        if (Build.VERSION.SDK_INT >= 34) mixer?.clear()
    }

    fun update(player: ExoPlayer?, settings: StudioSettings, mixing: Boolean): Boolean {
        val old = state.value
        val audio = track?.takeIf { player?.isPlaying == true && it.state == AudioTrack.STATE_INITIALIZED }
        val route = runCatching { audio?.routedDevice }.getOrNull()
        if (audio == null || route == null || player == null) {
            preparedTrack = null
            clearMixer()
            state.value = OutputState(old.wired, old.usbDevice)
            return false
        }
        val usb = route.type == AudioDeviceInfo.TYPE_USB_DEVICE || route.type == AudioDeviceInfo.TYPE_USB_HEADSET
        val jack = route.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || route.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
        val requested = (jack && old.wired) || (usb && old.usbDevice == route.id)
        val source = player.audioFormat
        val input = decoded
        val sink = PcmSpec(audio.sampleRate, audio.channelCount, audio.audioFormat)
        val tempo = player.playbackParameters
        val unity = settings.curve.gain(settings.volume) == 1f && player.volume == 1f && sinkVolume == 1f
        val changes = outputChanges(
            input, sink, source?.sampleRate,
            source?.initializationData?.firstNotNullOfOrNull(PlaybackSignals::flacDepth),
            source?.channelCount, unity, tempo.speed, tempo.pitch, player.skipSilenceEnabled, mixing
        )
        val wiredBypass = jack && requested && settings.curve.gain(settings.volume) == 1f &&
            input?.channels == sink.channels
        val reason = when {
            !requested -> "Standard output"
            mixing -> "Finishing transition"
            jack && wiredBypass -> "Wired bypass · Android mixer unverified"
            changes.isNotEmpty() -> changes.first()
            jack -> "Wired bypass unavailable"
            audio.audioFormat != C.ENCODING_PCM_16BIT -> "Unsupported PCM format"
            Build.VERSION.SDK_INT < 34 -> "USB bit-perfect requires Android 14"
            else -> null
        }
        // Arm the processor before requesting the mixer. A rejected request restores Studio.
        val preparing = reason == null && (preparedTrack !== audio || old.routeId != route.id)
        preparedTrack = audio.takeIf { reason == null }
        if (reason != null || old.routeId != route.id) clearMixer()
        val status = when {
            reason != null -> reason
            preparing -> "Preparing USB output"
            Build.VERSION.SDK_INT >= 34 -> mixer!!.request(audio, route)
            else -> "Standard output"
        }
        val confirmed = reason == null && !preparing && Build.VERSION.SDK_INT >= 34 &&
            mixer?.hasPreference == true
        val bypass = !mixing && (wiredBypass || preparing || confirmed)
        val effects = with(settings) {
            buildList {
                if (room.enabled) add("3D room")
                if (mixer.enabled) add("Mixer")
                if (reverb.enabled) add("Reverb")
                if (orbit.enabled) add("8D")
                if (spatial.enabled) add("Spatial")
                if (clarity.enabled) add("Clarity")
                if (loudness.enabled) add("Dynamics")
                if (normalize) add("Normalization")
                if (curve.gain(volume) != 1f) add("Volume scaling")
            }.joinToString(" · ").ifBlank { "Off" }
        }
        val name = route.productName.toString().ifBlank { "Audio device" }
        val device = when (route.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in speaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth · $name"
            else -> when {
                usb -> "USB · $name"
                jack -> "Wired · $name"
                else -> name
            }
        }
        state.value = old.copy(routeId = route.id, usb = usb, decoded = input, sink = sink,
            device = device, changes = changes, usbConfirmed = confirmed,
            bypass = bypass, effects = effects, status = status)
        return bypass
    }
}

@RequiresApi(34)
private class UsbMixer(private val manager: AudioManager) {
    private var target: Pair<android.media.AudioAttributes, AudioDeviceInfo>? = null
    private var previous: AudioMixerAttributes? = null
    private var selected: AudioMixerAttributes? = null
    val hasPreference get() = selected != null
    private var last: AudioTrack? = null
    private var failure = "USB bit-perfect unavailable"

    fun clear() {
        if (selected != null) target?.let { (attributes, route) ->
            runCatching {
                // Only undo our own preference. The system may already have replaced it.
                if (manager.getPreferredMixerAttributes(attributes, route) == selected) {
                    val original = previous
                    if (original != null) manager.setPreferredMixerAttributes(attributes, route, original)
                    else manager.clearPreferredMixerAttributes(attributes, route)
                }
            }
        }
        previous = null
        target = null
        selected = null
        last = null
    }

    fun request(track: AudioTrack, device: AudioDeviceInfo): String {
        try {
            val attributes = track.audioAttributes
            if (last !== track || target?.second?.id != device.id) {
                if (target?.second?.id != device.id || target?.first != attributes ||
                    selected?.format != track.format) clear()
                last = track
                target = attributes to device
                if (selected == null) {
                    val match = manager.getSupportedMixerAttributes(device).firstOrNull {
                        it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT &&
                            it.format.sampleRate == track.sampleRate && it.format.encoding == track.audioFormat &&
                            it.format.channelMask == track.channelConfiguration
                    }
                    failure = "No bit-perfect USB mode for this format"
                    if (match == null) return failure
                    failure = "Android declined USB bit-perfect mode"
                    previous = manager.getPreferredMixerAttributes(attributes, device)
                    if (!manager.setPreferredMixerAttributes(attributes, device, match)) return failure
                    selected = match
                }
            }
            val expected = selected ?: return failure
            if (track.routedDevice?.id != device.id ||
                manager.getPreferredMixerAttributes(attributes, device) != expected
            ) {
                clear()
                // Wait for a fresh track or explicit retry before requesting the mixer again.
                last = track
                target = attributes to device
                failure = "USB preference lost · toggle USB mode to retry"
                return failure
            }
            return "USB bit-perfect · Android preference confirmed"
        } catch (_: RuntimeException) {
            clear()
            return "USB mixer unavailable"
        }
    }
}

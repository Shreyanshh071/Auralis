// Adapted for Auralis from Mochy Music (GPL-3.0), 2026-12-13. See assets/sound-studio-notices.txt.
package com.auralis.music.studio

import com.auralis.music.studio.audio.*
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.auralis.music.studio.mixer.MixerAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder

// single media3 stage that skips idle fx and inspectors in place instead of copying every buffer ten times
@UnstableApi
@Suppress("DEPRECATION")
class StudioProcessor(private val service: AudioFxService, private val bypass: () -> Boolean = { false }) : AudioProcessor {
    private val mixer = MixerAudioProcessor(service.mixer)
    private val stage = StageAudioProcessor(service)
    private val spatial = SpatialAudioProcessor(service)
    private val clarity = ClarityAudioProcessor(service)
    private val reverb = ReverbAudioProcessor(service)
    private val level = TrackLevel()
    private val loudness = LoudnessAudioProcessor(service, level)
    private val eightD = EightDAudioProcessor(service)
    val tags = ReplayGainTags()
    private val gain = StudioGain()
    private var activeMask = 0
    private var pendingMask = 0
    private var pendingSameFormat = false
    private var sameFormat = false
    private var configuredOutput = AudioProcessor.AudioFormat.NOT_SET
    private var passthroughBuffer: ByteBuffer = EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = EMPTY_BUFFER
    private var inputEnded = false

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        var fmt = inputAudioFormat
        var mask = 0

        fun tryConfigure(bit: Int, processor: AudioProcessor) {
            val out = try {
                processor.configure(fmt)
            } catch (_: AudioProcessor.UnhandledAudioFormatException) {
                AudioProcessor.AudioFormat.NOT_SET
            }
            if (out != AudioProcessor.AudioFormat.NOT_SET && processor.isActive()) {
                mask = mask or bit
                fmt = out
            }
        }

        tryConfigure(BitMixer, mixer)
        tryConfigure(BitStage, stage)
        tryConfigure(BitSpatial, spatial)
        tryConfigure(BitClarity, clarity)
        tryConfigure(BitReverb, reverb)
        tryConfigure(BitLoudness, loudness)
        tryConfigure(BitEightD, eightD)

        pendingSameFormat = fmt == inputAudioFormat
        pendingMask = mask
        configuredOutput = if (mask != 0) fmt else AudioProcessor.AudioFormat.NOT_SET
        return configuredOutput
    }

    override fun isActive(): Boolean = pendingMask != 0

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        if (sameFormat && bypass() && service.settings.run { curve.gain(volume) == 1f }) {
            outputBuffer = copyInput(inputBuffer)
            return
        }
        gain.measure(inputBuffer, service.settings, tags, level)
        val result = runDownstream(inputBuffer)
        gain.process(result, service.settings, tags, level)
        outputBuffer = result
    }

    private fun runDownstream(start: ByteBuffer): ByteBuffer {
        var cur = start
        var owned = false

        if ((activeMask and BitMixer) != 0 && !mixer.canBypass()) {
            mixer.queueInput(cur)
            cur = mixer.getOutput()
            owned = true
        }
        if ((activeMask and BitStage) != 0 && !stage.canBypass()) {
            stage.queueInput(cur)
            cur = stage.getOutput()
            owned = true
        }
        if ((activeMask and BitSpatial) != 0 && !spatial.canBypass()) {
            spatial.queueInput(cur)
            cur = spatial.getOutput()
            owned = true
        }
        if ((activeMask and BitClarity) != 0 && !clarity.canBypass()) {
            clarity.queueInput(cur)
            cur = clarity.getOutput()
            owned = true
        }
        if ((activeMask and BitReverb) != 0 && !reverb.canBypass()) {
            reverb.queueInput(cur)
            cur = reverb.getOutput()
            owned = true
        }
        if ((activeMask and BitLoudness) != 0 && !loudness.canBypass()) {
            loudness.queueInput(cur)
            cur = loudness.getOutput()
            owned = true
        }
        if ((activeMask and BitEightD) != 0 && !eightD.canBypass()) {
            eightD.queueInput(cur)
            cur = eightD.getOutput()
            owned = true
        }
        // never hand back the codec's own input buffer unowned since media3 releases it once consumed
        return if (owned) cur else copyInput(cur)
    }

    private fun copyInput(cur: ByteBuffer): ByteBuffer {
        val size = cur.remaining()
        if (passthroughBuffer.capacity() < size) {
            passthroughBuffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        } else {
            passthroughBuffer.clear()
        }
        passthroughBuffer.put(cur)
        passthroughBuffer.flip()
        return passthroughBuffer
    }

    override fun queueEndOfStream() {
        if (inputEnded) return
        inputEnded = true
        if ((activeMask and BitMixer) != 0) mixer.queueEndOfStream()
        if ((activeMask and BitStage) != 0) stage.queueEndOfStream()
        if ((activeMask and BitSpatial) != 0) spatial.queueEndOfStream()
        if ((activeMask and BitClarity) != 0) clarity.queueEndOfStream()
        if ((activeMask and BitReverb) != 0) reverb.queueEndOfStream()
        if ((activeMask and BitLoudness) != 0) loudness.queueEndOfStream()
        if ((activeMask and BitEightD) != 0) eightD.queueEndOfStream()
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean =
        inputEnded && outputBuffer === EMPTY_BUFFER

    @Deprecated("Deprecated in Java")
    override fun flush() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        gain.reset(level)
        sameFormat = pendingSameFormat
        activeMask = pendingMask
        if ((activeMask and BitMixer) != 0) mixer.flush()
        if ((activeMask and BitStage) != 0) stage.flush()
        if ((activeMask and BitSpatial) != 0) spatial.flush()
        if ((activeMask and BitClarity) != 0) clarity.flush()
        if ((activeMask and BitReverb) != 0) reverb.flush()
        if ((activeMask and BitLoudness) != 0) loudness.flush()
        if ((activeMask and BitEightD) != 0) eightD.flush()
    }

    override fun reset() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        sameFormat = false
        pendingSameFormat = false
        activeMask = 0
        pendingMask = 0
        configuredOutput = AudioProcessor.AudioFormat.NOT_SET
        mixer.reset()
        stage.reset()
        spatial.reset()
        clarity.reset()
        reverb.reset()
        loudness.reset()
        eightD.reset()
    }

    private companion object {
        private val EMPTY_BUFFER: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
        private const val BitMixer = 1 shl 1
        private const val BitStage = 1 shl 2
        private const val BitSpatial = 1 shl 3
        private const val BitReverb = 1 shl 4
        private const val BitLoudness = 1 shl 5
        private const val BitEightD = 1 shl 6
        private const val BitClarity = 1 shl 7
    }
}

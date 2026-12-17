package com.auralis.music.studio.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.auralis.music.studio.AudioFxService
import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

@Serializable
enum class ClarityPresetKind(val displayName: String, val summary: String, val trimsDb: FloatArray) {
    Reference(
        displayName = "Reference",
        summary = "Crystal-clear studio contour: 72 Hz punch, clean mids, 3.4 kHz presence, 10.5 kHz air & mono-bass stereo.",
        trimsDb = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
    ),
    Speaker(
        displayName = "Speaker",
        summary = "Reduced 72 Hz sub-bass lift (-1.5 dB) and gentler air (-0.5 dB) tuned for phone and compact speakers.",
        trimsDb = floatArrayOf(0f, -1.5f, 0f, 0f, 0f, -0.5f, 0f, 0f),
    ),
    Headphone(
        displayName = "Headphone",
        summary = "Lighter 72 Hz bass (-0.5 dB) and softer 3.4 kHz presence (-1.0 dB) for close-coupled drivers.",
        trimsDb = floatArrayOf(0f, -0.5f, 0f, 0f, -1.0f, 0f, 0f, 0f),
    ),
    Dac(
        displayName = "DAC",
        summary = "Gentler air shelf (-1.5 dB) and calmer harmonic exciter (-1.0 dB) for revealing external DAC chains.",
        trimsDb = floatArrayOf(0f, 0f, 0f, 0f, 0f, -1.5f, 0f, -1.0f),
    ),
}

@Serializable
data class ClarityParams(
    val enabled: Boolean = false,
    val preset: ClarityPresetKind = ClarityPresetKind.Reference,
    val amount: Float = 1f,
)

/**
 * Studio Master Clarity DSP processor adapted from LastWave's acoustic contour chain:
 * - 24 Hz subsonic high-pass + 72 Hz bass foundation
 * - 280 Hz low-mid anti-mud & 750 Hz boxiness control
 * - 3.4 kHz vocal presence + 10.5 kHz air shelf
 * - 6 kHz harmonic air exciter + 130 Hz mono-bass stereo widening
 * - Soft-knee ceiling protection and clickless wet crossfading
 */
@UnstableApi
@Suppress("DEPRECATION")
class ClarityAudioProcessor(private val service: AudioFxService) : AudioProcessor {

    private var pendingFormat = AudioProcessor.AudioFormat.NOT_SET
    private var sampleRate = 0
    private var channels = 0

    private var buffer: ByteBuffer = EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = EMPTY_BUFFER
    private var pcm = ShortArray(0)
    private var inputEnded = false

    private var currentMix = 0f
    private var appliedPreset: ClarityPresetKind? = null
    private var appliedSampleRate = 0

    private var subBassHighPass = Biquad()
    private var bassFoundation = Biquad()
    private var lowMidSeparation = Biquad()
    private var boxinessControl = Biquad()
    private var presenceDetail = Biquad()
    private var airDetail = Biquad()
    private var monoBassFilter = Biquad()
    private var airExciterFilter = Biquad()
    private var exciterAmount = BASE_AIR_EXCITER_AMOUNT

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount !in 1..2) {
            pendingFormat = AudioProcessor.AudioFormat.NOT_SET
            return AudioProcessor.AudioFormat.NOT_SET
        }
        pendingFormat = inputAudioFormat
        return inputAudioFormat
    }

    override fun isActive(): Boolean = pendingFormat != AudioProcessor.AudioFormat.NOT_SET

    fun canBypass(): Boolean {
        if (channels == 0) return false
        val params = service.clarity
        val target = if (params.enabled) params.amount.coerceIn(0f, 1f) else 0f
        return target == 0f && currentMix == 0f
    }

    private fun ensureFilters(preset: ClarityPresetKind) {
        if (appliedPreset == preset && appliedSampleRate == sampleRate) return
        val sr = max(sampleRate, 8000).toDouble()
        val trims = preset.trimsDb
        subBassHighPass = Biquad.highPass(sr, 24.0, 0.7071067811865476)
        bassFoundation = Biquad.peaking(sr, 72.0, 0.80, BASE_BASS_GAIN_DB + trims[1])
        lowMidSeparation = Biquad.peaking(sr, 280.0, 0.90, BASE_LOW_MID_GAIN_DB + trims[2])
        boxinessControl = Biquad.peaking(sr, 750.0, 0.85, BASE_BOXINESS_GAIN_DB + trims[3])
        presenceDetail = Biquad.peaking(sr, 3400.0, 0.85, BASE_PRESENCE_GAIN_DB + trims[4])
        airDetail = Biquad.highShelf(sr, 10500.0, 0.85, BASE_AIR_GAIN_DB + trims[5])
        monoBassFilter = Biquad.highPass(sr, 130.0, 0.7071067811865476)
        airExciterFilter = Biquad.highPass(sr, 6000.0, 0.7071067811865476)
        exciterAmount = BASE_AIR_EXCITER_AMOUNT * 10f.pow(trims[7] / 20f)
        appliedPreset = preset
        appliedSampleRate = sampleRate
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        if (channels == 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val params = service.clarity
        val targetMix = if (params.enabled) params.amount.coerceIn(0f, 1f) else 0f
        val out = replaceOutputBuffer(bytes)
        if (targetMix == 0f && currentMix == 0f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        ensureFilters(params.preset)

        val frames = bytes / (2 * channels)
        val count = frames * channels
        if (pcm.size < count) pcm = ShortArray(count)
        inputBuffer.order(ByteOrder.nativeOrder())
        inputBuffer.asShortBuffer().get(pcm, 0, count)
        inputBuffer.position(inputBuffer.position() + count * 2)

        val scale = 1f / 32768f
        val mixStep = 1f / max(1f, sampleRate * TOGGLE_SECONDS)
        var idx = 0

        for (f in 0 until frames) {
            if (currentMix < targetMix) {
                currentMix = minOf(targetMix, currentMix + mixStep)
            } else if (currentMix > targetMix) {
                currentMix = maxOf(targetMix, currentMix - mixStep)
            }

            val dryL = pcm[idx] * scale
            val dryR = if (channels == 2) pcm[idx + 1] * scale else dryL

            var wetL = subBassHighPass.tick(dryL, 0)
            var wetR = if (channels == 2) subBassHighPass.tick(dryR, 1) else wetL

            wetL = bassFoundation.tick(wetL, 0)
            wetR = if (channels == 2) bassFoundation.tick(wetR, 1) else wetL

            wetL = lowMidSeparation.tick(wetL, 0)
            wetR = if (channels == 2) lowMidSeparation.tick(wetR, 1) else wetL

            wetL = boxinessControl.tick(wetL, 0)
            wetR = if (channels == 2) boxinessControl.tick(wetR, 1) else wetL

            wetL = presenceDetail.tick(wetL, 0)
            wetR = if (channels == 2) presenceDetail.tick(wetR, 1) else wetL

            wetL = airDetail.tick(wetL, 0)
            wetR = if (channels == 2) airDetail.tick(wetR, 1) else wetL

            // Harmonic air exciter (> 6 kHz silky odd-harmonic sheen)
            val excL = airExciterFilter.tick(dryL, 0)
            val excR = if (channels == 2) airExciterFilter.tick(dryR, 1) else excL
            wetL += (excL - excL * excL * excL * 0.25f) * exciterAmount
            wetR += (excR - excR * excR * excR * 0.25f) * exciterAmount

            if (channels == 2) {
                val mid = (wetL + wetR) * 0.5f
                val rawSide = (wetL - wetR) * 0.5f
                val sideHigh = monoBassFilter.tick(rawSide, 0)
                val wideSide = sideHigh * STEREO_WIDTH
                wetL = mid + wideSide
                wetR = mid - wideSide
            }

            wetL *= MAKEUP_GAIN
            wetR *= MAKEUP_GAIN

            val outL = softSaturate(dryL + (wetL - dryL) * currentMix)
            pcm[idx] = toPcm(outL)
            if (channels == 2) {
                val outR = softSaturate(dryR + (wetR - dryR) * currentMix)
                pcm[idx + 1] = toPcm(outR)
                idx += 2
            } else {
                idx++
            }
        }

        if (targetMix == 0f && currentMix == 0f) {
            clearFilters()
        }

        out.asShortBuffer().put(pcm, 0, count)
        out.position(count * 2)
        out.flip()
    }

    private fun clearFilters() {
        subBassHighPass.clear()
        bassFoundation.clear()
        lowMidSeparation.clear()
        boxinessControl.clear()
        presenceDetail.clear()
        airDetail.clear()
        monoBassFilter.clear()
        airExciterFilter.clear()
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === EMPTY_BUFFER

    @Deprecated("Deprecated in Java")
    override fun flush() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        sampleRate = pendingFormat.sampleRate
        channels = pendingFormat.channelCount
        val params = service.clarity
        currentMix = if (params.enabled) params.amount.coerceIn(0f, 1f) else 0f
        appliedPreset = null
        clearFilters()
        if (sampleRate > 0 && currentMix > 0f) ensureFilters(params.preset)
    }

    override fun reset() {
        flush()
        pendingFormat = AudioProcessor.AudioFormat.NOT_SET
        sampleRate = 0
        channels = 0
        buffer = EMPTY_BUFFER
        pcm = ShortArray(0)
        appliedPreset = null
        appliedSampleRate = 0
    }

    private fun replaceOutputBuffer(bytes: Int): ByteBuffer {
        if (buffer.capacity() < bytes) {
            buffer = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
        } else {
            buffer.clear()
        }
        outputBuffer = buffer
        return buffer
    }

    private class Biquad(
        private val b0: Double = 1.0,
        private val b1: Double = 0.0,
        private val b2: Double = 0.0,
        private val a1: Double = 0.0,
        private val a2: Double = 0.0,
    ) {
        private val x1 = DoubleArray(2)
        private val x2 = DoubleArray(2)
        private val y1 = DoubleArray(2)
        private val y2 = DoubleArray(2)

        fun tick(input: Float, ch: Int): Float {
            val x0 = input.toDouble()
            val out = b0 * x0 + b1 * x1[ch] + b2 * x2[ch] - a1 * y1[ch] - a2 * y2[ch]
            x2[ch] = x1[ch]
            x1[ch] = x0
            y2[ch] = y1[ch]
            y1[ch] = out
            return out.toFloat()
        }

        fun clear() {
            x1.fill(0.0)
            x2.fill(0.0)
            y1.fill(0.0)
            y2.fill(0.0)
        }

        companion object {
            private fun safeFreq(sampleRate: Double, freq: Double): Double =
                freq.coerceIn(1.0, sampleRate * 0.45)

            fun highPass(sampleRate: Double, frequency: Double, q: Double): Biquad {
                val omega = 2.0 * PI * safeFreq(sampleRate, frequency) / sampleRate
                val cosine = cos(omega)
                val alpha = sin(omega) / (2.0 * max(q, 0.01))
                val a0 = 1.0 + alpha
                val b0 = ((1.0 + cosine) * 0.5) / a0
                return Biquad(
                    b0 = b0,
                    b1 = -(1.0 + cosine) / a0,
                    b2 = b0,
                    a1 = (-2.0 * cosine) / a0,
                    a2 = (1.0 - alpha) / a0,
                )
            }

            fun peaking(sampleRate: Double, frequency: Double, q: Double, gainDb: Double): Biquad {
                val omega = 2.0 * PI * safeFreq(sampleRate, frequency) / sampleRate
                val cosine = cos(omega)
                val alpha = sin(omega) / (2.0 * max(q, 0.01))
                val amplitude = 10.0.pow(gainDb / 40.0)
                val a0 = 1.0 + alpha / amplitude
                val b1 = (-2.0 * cosine) / a0
                return Biquad(
                    b0 = (1.0 + alpha * amplitude) / a0,
                    b1 = b1,
                    b2 = (1.0 - alpha * amplitude) / a0,
                    a1 = b1,
                    a2 = (1.0 - alpha / amplitude) / a0,
                )
            }

            fun highShelf(sampleRate: Double, frequency: Double, slope: Double, gainDb: Double): Biquad {
                val omega = 2.0 * PI * safeFreq(sampleRate, frequency) / sampleRate
                val cosine = cos(omega)
                val sine = sin(omega)
                val amplitude = 10.0.pow(gainDb / 40.0)
                val safeSlope = slope.coerceIn(0.1, 1.0)
                val alpha = (sine * 0.5) * sqrt((amplitude + 1.0 / amplitude) * (1.0 / safeSlope - 1.0) + 2.0)
                val beta = 2.0 * sqrt(amplitude) * alpha
                val a0 = (amplitude + 1.0) - (amplitude - 1.0) * cosine + beta
                return Biquad(
                    b0 = amplitude * ((amplitude + 1.0) + (amplitude - 1.0) * cosine + beta) / a0,
                    b1 = -2.0 * amplitude * ((amplitude - 1.0) + (amplitude + 1.0) * cosine) / a0,
                    b2 = amplitude * ((amplitude + 1.0) + (amplitude - 1.0) * cosine - beta) / a0,
                    a1 = 2.0 * ((amplitude - 1.0) - (amplitude + 1.0) * cosine) / a0,
                    a2 = ((amplitude + 1.0) - (amplitude - 1.0) * cosine - beta) / a0,
                )
            }
        }
    }

    private companion object {
        private val EMPTY_BUFFER: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
        private const val TOGGLE_SECONDS = 0.045f
        private const val BASE_BASS_GAIN_DB = 3.2
        private const val BASE_LOW_MID_GAIN_DB = -3.0
        private const val BASE_BOXINESS_GAIN_DB = -1.4
        private const val BASE_PRESENCE_GAIN_DB = 3.8
        private const val BASE_AIR_GAIN_DB = 4.8
        private const val BASE_AIR_EXCITER_AMOUNT = 0.18f
        private const val STEREO_WIDTH = 1.22f
        private const val MAKEUP_GAIN = 1.04f
        private const val SOFT_KNEE_THRESHOLD = 0.84139514f // -1.5 dBFS
        private const val OUTPUT_CEILING = 0.9440609f // -0.5 dBFS

        private fun softSaturate(x: Float): Float {
            val absX = abs(x)
            if (absX <= SOFT_KNEE_THRESHOLD) return x
            val range = OUTPUT_CEILING - SOFT_KNEE_THRESHOLD
            val excess = absX - SOFT_KNEE_THRESHOLD
            val sat = SOFT_KNEE_THRESHOLD + range * tanh(excess / range)
            return if (x >= 0f) sat else -sat
        }

        private fun toPcm(sample: Float): Short =
            (sample.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
    }
}

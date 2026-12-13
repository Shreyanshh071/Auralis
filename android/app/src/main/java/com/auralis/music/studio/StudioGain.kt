package com.auralis.music.studio

import com.auralis.music.studio.audio.ReplayGainTags
import com.auralis.music.studio.audio.TrackLevel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

/** One decoder's normalization history. Untagged streams use a gated running RMS estimate. */
internal class StudioGain {
    private var energy = 0.0
    private var samples = 0L
    private var applied = Float.NaN

    fun reset(level: TrackLevel) {
        energy = 0.0
        samples = 0L
        applied = Float.NaN
        level.set(0f)
    }

    fun measure(input: ByteBuffer, settings: StudioSettings, tags: ReplayGainTags, level: TrackLevel) {
        if (!settings.normalize || tags.present) {
            level.set(0f)
            return
        }
        val pcm = input.order(ByteOrder.nativeOrder())
        val count = pcm.remaining() / 2
        var sum = 0.0
        for (i in pcm.position() until pcm.limit() - 1 step 2) {
            val v = pcm.getShort(i) / 32768.0
            sum += v * v
        }
        if (count == 0 || sum / count < 1e-5) return
        samples += count
        energy += (sum / count - energy) * count / samples
        if (samples >= 24000) level.set((-18 - 10 * log10(energy)).toFloat())
    }

    fun process(output: ByteBuffer, settings: StudioSettings, tags: ReplayGainTags, level: TrackLevel) {
        val normalization = when {
            !settings.normalize -> 1f
            tags.present -> tags.linear(settings.replay, true)
            else -> level.linear
        }
        val target = normalization * settings.curve.gain(settings.volume)
        if (applied.isNaN()) applied = target
        if (applied == 1f && target == 1f) return
        val pcm = output.order(ByteOrder.nativeOrder())
        val delta = (target - applied) / max(1, pcm.remaining() / 2)
        for (i in pcm.position() until pcm.limit() - 1 step 2) {
            applied += delta
            pcm.putShort(i, (pcm.getShort(i) * applied.coerceIn(0f, 1f)).roundToInt().toShort())
        }
        applied = target
    }
}

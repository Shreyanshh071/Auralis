package com.auralis.music.data.service

internal data class PcmSpec(val rate: Int, val channels: Int, val encoding: Int)

internal fun outputChanges(
    decoded: PcmSpec?, output: PcmSpec, sourceRate: Int?, sourceBits: Int?,
    sourceChannels: Int?, unityGain: Boolean, speed: Float, pitch: Float,
    skipSilence: Boolean, mixing: Boolean
): List<String> = buildList {
    if (mixing) add("Transition in progress")
    if (!unityGain) add("Volume scaling is active")
    if (speed != 1f) add("Speed ×$speed")
    if (pitch != 1f) add("Pitch ×$pitch")
    if (skipSilence) add("Skip silence is enabled")
    if (decoded == null || sourceRate == null || sourceRate <= 0 ||
        sourceChannels == null || sourceChannels <= 0) {
        add("Waiting for audio format")
        return@buildList
    }
    if (decoded.rate != sourceRate || decoded.rate != output.rate) add("Sample rate changed")
    if (decoded.channels != sourceChannels || decoded.channels != output.channels) add("Channel count changed")
    if (decoded.encoding != output.encoding || (sourceBits != null && sourceBits != 16)) {
        add("PCM depth conversion")
    }
}

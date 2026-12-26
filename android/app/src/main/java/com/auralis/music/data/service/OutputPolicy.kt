package com.auralis.music.data.service

internal data class PcmSpec(val rate: Int, val channels: Int, val encoding: Int)

internal fun outputBlocker(
    decoded: PcmSpec?, output: PcmSpec, sourceRate: Int?, sourceBits: Int?,
    sourceChannels: Int?, unityGain: Boolean, normalTempo: Boolean, skipSilence: Boolean
): String? = when {
    !unityGain -> "Volume scaling is active"
    !normalTempo -> "Speed or pitch is modified"
    skipSilence -> "Skip silence is enabled"
    decoded == null || sourceRate == null || sourceChannels == null -> "Waiting for audio format"
    decoded.rate != sourceRate || decoded.rate != output.rate -> "Sample rate changed"
    decoded.channels != sourceChannels || decoded.channels != output.channels -> "Channel count changed"
    decoded.encoding != output.encoding || (sourceBits != null && sourceBits != 16) ->
        "PCM depth conversion"
    else -> null
}

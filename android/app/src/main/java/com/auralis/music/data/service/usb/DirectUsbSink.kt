package com.auralis.music.data.service.usb

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.auralis.music.data.service.PcmSpec
import java.nio.ByteBuffer

@UnstableApi
internal class DirectUsbSink(
    fallback: AudioSink, private val usb: DirectUsb, private val unityGain: () -> Boolean
) : ForwardingAudioSink(fallback) {
    private val routes = PlaybackRoutes(usb)
    private val exclusive = BitPerfectAudioSink(routes, wakeAfter = { delay, block ->
        android.os.Looper.myLooper()?.let { android.os.Handler(it).postDelayed({ block() }, delay) }
    })
    private var owner: UsbTarget? = null
    private var playing = false
    private var volume = 1f
    private var speed = PlaybackParameters.DEFAULT

    override fun setListener(listener: AudioSink.Listener) {
        super.setListener(listener)
        exclusive.setListener(listener)
    }

    override fun getFormatSupport(format: Format): Int {
        if (usb.target == null) return super.getFormatSupport(format)
        if (format.sampleMimeType != androidx.media3.common.MimeTypes.AUDIO_RAW ||
            BitPerfectPcm.sourceBits(format.pcmEncoding) == null) return AudioSink.SINK_FORMAT_UNSUPPORTED
        // Only request float from a codec when the source calls for it.
        return if (format.pcmEncoding == C.ENCODING_PCM_FLOAT) AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING
            else AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
    }

    override fun supportsFormat(format: Format) = if (usb.target == null) super.supportsFormat(format)
        else getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        val next = usb.target
        if (owner !== next) {
            if (owner != null) exclusive.reset() else super.reset()
            owner = next
            routes.owner = next
        }
        if (next == null) {
            super.configure(inputFormat, specifiedBufferSize, outputChannels)
            return
        }
        routes.input = PcmSpec(inputFormat.sampleRate, inputFormat.channelCount, inputFormat.pcmEncoding)
        exclusive.configure(inputFormat, specifiedBufferSize, outputChannels)
        if (playing) exclusive.play()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val current = owner ?: return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        if (usb.target !== current) return false
        if (volume != 1f || speed != PlaybackParameters.DEFAULT || !unityGain()) {
            usb.fail(current, "Exclusive playback requires normal speed, pitch and Studio volume")
            return false
        }
        return try {
            exclusive.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        } catch (e: Exception) {
            usb.fail(current, e.cause?.message ?: e.message ?: "Audio output failed")
            false
        } catch (_: LinkageError) {
            usb.fail(current, "Native driver unavailable")
            false
        }
    }

    override fun play() {
        playing = true
        if (owner != null) exclusive.play() else super.play()
    }
    override fun pause() {
        playing = false
        if (owner != null) exclusive.pause() else super.pause()
    }
    override fun setVolume(volume: Float) {
        this.volume = volume
        super.setVolume(volume)
        if (volume != 1f) owner?.let { usb.fail(it, "Exclusive playback paused for audio focus") }
    }
    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        speed = playbackParameters
        super.setPlaybackParameters(playbackParameters)
    }
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        exclusive.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }
    override fun handleDiscontinuity() = if (owner == null) super.handleDiscontinuity() else exclusive.handleDiscontinuity()
    override fun playToEndOfStream() = if (owner == null) super.playToEndOfStream() else exclusive.playToEndOfStream()
    override fun isEnded() = if (owner == null) super.isEnded() else exclusive.isEnded()
    override fun hasPendingData() = if (owner == null) super.hasPendingData() else exclusive.hasPendingData()
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val current = owner ?: return super.getCurrentPositionUs(sourceEnded)
        val pos = exclusive.getCurrentPositionUs(sourceEnded)
        exclusive.pendingFailure()?.let { usb.fail(current, it.message) }
        routes.checkHealth()
        return pos
    }
    override fun flush() {
        if (owner == null) super.flush()
        else if (owner !== usb.target) exclusive.reset() else exclusive.flush()
    }
    override fun reset() {
        exclusive.reset()
        owner = null
        routes.owner = null
        playing = false
        super.reset()
    }
    override fun release() {
        exclusive.release()
        super.release()
    }
}

// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * android/app/src/main/kotlin/com/zarz/mornye/UsbBitPerfectPlugin.kt (UsbPcmPlayback),
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
package com.auralis.music.data.service.usb

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Android 14's bit-perfect mixer: the app asks AudioFlinger to open the USB
 * output at exactly the track's format and stop mixing, resampling and
 * applying volume, then plays one [AudioTrack] pinned to that device.
 *
 * Android's media volume is bypassed in this mode, so ReChord's own volume
 * controls loudness (100% is unity bit-perfect); the track is left at unity
 * and `STREAM_MUSIC` is never touched.
 *
 * The route is re-verified independently of audio writes, including at EOS:
 * the track must still resolve to this DAC and the preferred mixer
 * attributes must still be the ones set here. Another app or the system can
 * change either at any time, and a track that silently fell back to the
 * mixer would keep playing under a "bit-perfect" label.
 */
@RequiresApi(34)
internal class MixerTransport private constructor(
    device: AudioDeviceInfo,
    track: AudioTrack,
    override val sampleRate: Int,
    override val channelCount: Int,
    override val outputBits: Int,
    override val bufferSizeFrames: Long,
    verifyMixer: () -> Boolean,
    restoreMixer: () -> Unit,
    private val lease: Lease,
    freeLease: () -> Unit,
) : BitPerfectTransport {

    override val driver = BitPerfectDriver.ANDROID_MIXER
    override val startHeadroomFrames: Int get() = bufferSizeFrames.toInt()
    override val deviceName: String = device.productName?.toString().orEmpty().ifBlank { "USB audio" }

    private val session = AudioTrackTransportSession(
        track, device, sampleRate, channelCount, outputBits, verifyMixer, restoreMixer,
        onReleased = freeLease,
        driverName = BitPerfectDriver.ANDROID_MIXER.name,
        bits = outputBits,
    )
    override val generation: Long get() = session.generation
    val routeVerified: Boolean get() = session.routeVerified

    override fun write(buffer: ByteBuffer, generation: Long, startFrame: Long) =
        session.write(buffer, generation, startFrame)

    override fun play() = session.play()
    override fun pause() = session.pause()
    override fun flush() = session.flush()
    override fun requestDrain(finalFrame: Long) = session.requestDrain(finalFrame)
    override fun healthCheck() = session.healthCheck()
    override fun close() {
        // From here the DAC is on its way back: the next open may wait for it.
        lease.closing = true
        session.close()
    }

    /** One open track's hold on a DAC, until that track is released. */
    internal class Lease {
        @Volatile var closing = false
        val released = CountDownLatch(1)
    }

    companion object {
        private val leases = ConcurrentHashMap<Int, Lease>()

        /**
         * How long an open waits for the previous track on the same DAC to be
         * released. Only a track already closing is waited for; one still
         * playing means the DAC is busy.
         */
        private const val LEASE_WAIT_MS = 1_000L

        private fun takeLease(deviceId: Int): Lease {
            val lease = Lease()
            val previous = leases.putIfAbsent(deviceId, lease) ?: return lease
            val freed = previous.closing && try {
                previous.released.await(LEASE_WAIT_MS, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
            if (!freed || leases.putIfAbsent(deviceId, lease) != null) {
                throw BitPerfectTransportException(BitPerfectOutput.ANDROID_MIXER_REJECTED)
            }
            return lease
        }

        private fun freeLease(deviceId: Int, lease: Lease) {
            leases.remove(deviceId, lease)
            lease.released.countDown()
        }

        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        fun usbDevice(manager: AudioManager): AudioDeviceInfo? =
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }

        /**
         * The format this DAC would open at for the track: its own when offered.
         * Failing that, with [convert] the best it has, by [BitPerfectPcm.rankRates]
         * and [BitPerfectPcm.dacBits]; without it, null.
         */
        fun bitPerfectProfiles(manager: AudioManager, device: AudioDeviceInfo): List<AudioMixerAttributes>? =
            runCatching { manager.getSupportedMixerAttributes(device) }.getOrNull()?.filter {
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            }

        /**
         * What Android answers when asked for the bit-perfect mixer profiles, as a fixed token for the log:
         * `bitperfect N of M`, or `error <class>` when the query throws (it is otherwise swallowed).
         */
        fun mixerStatus(manager: AudioManager, device: AudioDeviceInfo): String {
            if (Build.VERSION.SDK_INT < 34) return "unavailable (api)"
            return try {
                val all = manager.getSupportedMixerAttributes(device)
                "bitperfect ${all.count { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }} of ${all.size}"
            } catch (error: Exception) {
                "error ${error.javaClass.simpleName.filter { it.isLetterOrDigit() }.take(40)}"
            }
        }

        fun bestFormat(
            profiles: List<AudioMixerAttributes>,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            convert: Boolean,
        ): AudioMixerAttributes? {
            fun pickForMask(mask: Int): AudioMixerAttributes? {
                val offered = profiles.filter {
                    it.format.channelMask == mask && bits(it.format.encoding) > 0
                }
                val bestRate = if (convert) {
                    BitPerfectPcm.rankRates(rate, offered.map { it.format.sampleRate }).firstOrNull() ?: return null
                } else {
                    rate
                }
                val atRate = offered.filter { it.format.sampleRate == bestRate }
                val depths = atRate.map { bits(it.format.encoding) }
                val outputBits = (if (convert) BitPerfectPcm.dacBits(sourceBits, depths) else BitPerfectPcm.outputBits(sourceBits, depths))
                    ?: return null
                return atRate.first { bits(it.format.encoding) == outputBits }
            }
            return pickForMask(channelMask(channels))
                ?: if (channels == 1) pickForMask(AudioFormat.CHANNEL_OUT_STEREO) else null
        }

        /** Opens the DAC at [bestFormat], or explains why not. */
        fun open(
            manager: AudioManager,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            convert: Boolean,
            targetDevice: AudioDeviceInfo? = null,
        ): MixerTransport {
            val usb = targetDevice ?: usbDevice(manager) ?: throw BitPerfectTransportException("no_usb")
            val profiles = bitPerfectProfiles(manager, usb)
                ?: throw BitPerfectTransportException(BitPerfectOutput.ANDROID_MIXER_REJECTED)
            if (profiles.isEmpty()) throw BitPerfectTransportException(
                BitPerfectOutput.NO_ANDROID_MIXER_PROFILE,
                kind = FailureKind.FORMAT_REJECTED,
            )
            val selected = bestFormat(profiles, rate, channels, sourceBits, convert)
                ?: throw BitPerfectTransportException(
                    BitPerfectOutput.ANDROID_MIXER_FORMAT_MISMATCH,
                    kind = FailureKind.FORMAT_REJECTED,
                )
            val outputBits = bits(selected.format.encoding)
            val openedRate = selected.format.sampleRate
            val openedChannels = if (selected.format.channelMask == AudioFormat.CHANNEL_OUT_MONO) 1 else 2
            Log.i("ReChordUsb", "Android USB request: ${rate}Hz/${sourceBits}-bit, profile ${openedRate}Hz/${outputBits}-bit/${openedChannels}ch")
            val lease = takeLease(usb.id)
            val free = { freeLease(usb.id, lease) }
            var track: AudioTrack? = null
            var previous: AudioMixerAttributes? = null
            var installed = false
            var handedOff = false
            // The lease is freed only after the track is released and the mixer
            // preference is restored, so the next open never finds the DAC held.
            val restore: () -> Unit = {
                if (installed && manager.getPreferredMixerAttributes(ATTRIBUTES, usb) == selected) {
                    val restored = previous?.takeIf { it != selected }
                        ?.let { manager.setPreferredMixerAttributes(ATTRIBUTES, usb, it) }
                        ?: manager.clearPreferredMixerAttributes(ATTRIBUTES, usb)
                    check(restored) { "Unable to restore Android USB mixer attributes" }
                }
            }
            try {
                previous = manager.getPreferredMixerAttributes(ATTRIBUTES, usb)
                installed = manager.setPreferredMixerAttributes(ATTRIBUTES, usb, selected)
                if (!installed) throw BitPerfectTransportException(BitPerfectOutput.ANDROID_MIXER_REJECTED)
                val mask = selected.format.channelMask
                val minimum = AudioTrack.getMinBufferSize(openedRate, mask, selected.format.encoding)
                if (minimum <= 0) throw BitPerfectTransportException("format", kind = FailureKind.FORMAT_REJECTED)
                val frameBytes = openedChannels * (outputBits / 8)
                val bufferBytes = maxOf(minimum * 2, openedRate / 5 * frameBytes)
                track = AudioTrack.Builder()
                    .setAudioAttributes(ATTRIBUTES)
                    .setAudioFormat(selected.format)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
                if (track.state != AudioTrack.STATE_INITIALIZED ||
                    track.sampleRate != openedRate || track.audioFormat != selected.format.encoding ||
                    track.channelCount != openedChannels
                ) {
                    throw BitPerfectTransportException("format", kind = FailureKind.FORMAT_REJECTED)
                }
                if (!track.setPreferredDevice(usb)) {
                    throw BitPerfectTransportException(BitPerfectOutput.ANDROID_MIXER_REJECTED)
                }
                // Finishes any track replacement the preferred device caused, before
                // there is audio for it to discard.
                track.playbackHeadPosition
                // Never change STREAM_MUSIC volume: ReChord scales samples when below 100%.
                track.setVolume(1f)
                track.setStartThresholdInFrames(1)
                val transport = MixerTransport(
                    device = usb,
                    track = track,
                    sampleRate = openedRate,
                    channelCount = openedChannels,
                    outputBits = outputBits,
                    bufferSizeFrames = (track.bufferSizeInFrames).toLong(),
                    verifyMixer = { manager.getPreferredMixerAttributes(ATTRIBUTES, usb) == selected },
                    restoreMixer = restore,
                    lease = lease,
                    freeLease = free,
                )
                handedOff = true
                return transport
            } catch (error: BitPerfectTransportException) {
                throw error
            } catch (error: UnsupportedOperationException) {
                throw BitPerfectTransportException("format", error, FailureKind.FORMAT_REJECTED)
            } catch (error: IllegalArgumentException) {
                throw BitPerfectTransportException("format", error, FailureKind.FORMAT_REJECTED)
            } catch (error: Exception) {
                throw BitPerfectTransportException(BitPerfectOutput.ANDROID_MIXER_REJECTED, error)
            } finally {
                if (!handedOff) {
                    try {
                        runCatching { track?.release() }
                    } finally {
                        try {
                            runCatching { restore() }.onFailure {
                                Log.w("ReChordUsb", "Android USB mixer restoration failed", it)
                            }
                        } finally {
                            free()
                        }
                    }
                }
            }
        }

        private fun channelMask(channels: Int): Int =
            if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO

        internal fun bits(encoding: Int): Int = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            AudioFormat.ENCODING_PCM_32BIT -> 32
            else -> 0
        }
    }
}


// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.auralis.music.data.service.usb

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer

/** How a Direct PCM track is steered to its device. */
internal enum class DirectRouting(val requiresReportedRoute: Boolean) {
    /**
     * USB while another output competes: the DAC must accept being the
     * preferred device and be reported as the route.
     */
    PINNED(requiresReportedRoute = true),

    /**
     * USB on its own: Android routes there unasked. Forcing it leaves some DAP
     * HALs with a track that never plays, so only the reported route is checked.
     */
    USB(requiresReportedRoute = true),

    /**
     * A wired jack while a USB DAC competes for the audio: asked for, tolerated
     * if refused, and accepted only once Android reports a wired route.
     */
    REQUESTED(requiresReportedRoute = true),

    /**
     * A wired jack on its own: no preferred device, which some DAP HALs reject
     * once the track is built. Several never report a routed device either, so
     * the advancing playback head is the proof.
     */
    SYSTEM(requiresReportedRoute = false);

    companion object {
        fun of(wired: Boolean, usbAttached: Boolean, competing: Boolean = false): DirectRouting = when {
            !wired -> if (competing) PINNED else USB
            usbAttached -> REQUESTED
            else -> SYSTEM
        }
    }
}

/**
 * Exact-rate, mixer-free PCM through Android's Direct AudioTrack path
 * (`AUDIO_OUTPUT_FLAG_DIRECT`), used on Android 10+ DAPs (HiBy DTA, FiiO,
 * Shanling, iBasso, etc.) whose HAL exposes `direct_pcm` up to 384 kHz /
 * 24- or 32-bit but does not implement AAudio MMAP `SharingMode::Exclusive`.
 *
 * Regular phones without a `direct_pcm` HAL profile return false from
 * [isDirectSupported] and cleanly fall back to standard output with all
 * effects unlocked.
 */
@RequiresApi(29)
internal class DirectAudioTrackTransport private constructor(
    private val device: AudioDeviceInfo,
    track: AudioTrack,
    override val sampleRate: Int,
    override val channelCount: Int,
    override val outputBits: Int,
    override val bufferSizeFrames: Long,
    routing: DirectRouting,
    progressTimeoutMs: Long,
) : BitPerfectTransport {

    override val driver = BitPerfectDriver.DIRECT_PCM
    override val startHeadroomFrames: Int get() = bufferSizeFrames.toInt()
    override val deviceName: String =
        device.productName?.toString().orEmpty().ifBlank { "Wired Hi-Res DAC" }

    private val session = AudioTrackTransportSession(
        track, device, sampleRate, channelCount, outputBits,
        requireReportedRoute = routing.requiresReportedRoute,
        acceptsRoute = { routed ->
            when (routing) {
                DirectRouting.PINNED -> routed.id == device.id
                DirectRouting.USB -> routed.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    routed.type == AudioDeviceInfo.TYPE_USB_HEADSET
                DirectRouting.REQUESTED, DirectRouting.SYSTEM -> ExclusiveTransport.isWiredHiResDevice(routed)
            }
        },
        progressTimeoutMs = progressTimeoutMs,
        driverName = BitPerfectDriver.DIRECT_PCM.name,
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
    override fun close() = session.close()

    companion object {
        private const val TAG = "DirectAudioTrack"

        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        /**
         * Probes every standard PCM rate up to 384 kHz for Direct AudioTrack support
         * without opening any hardware stream. Called once per wired device and persisted.
         */
        fun probeCapabilities(channels: Int = 2): Map<Int, Set<Int>> {
            val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
            val candidateDepths = candidateDepths()
            val result = LinkedHashMap<Int, Set<Int>>()
            for (rate in BitPerfectPcm.STANDARD_RATES.filter { it <= 384_000 }) {
                val supported = candidateDepths.filterTo(LinkedHashSet()) { bits ->
                    val format = buildAudioFormat(rate, mask, bits) ?: return@filterTo false
                    isDirectSupported(format)
                }
                if (supported.isNotEmpty()) result[rate] = supported
            }
            return result
        }

        /** Depths this build of Android can express, for capability queries. */
        fun candidateDepths(): List<Int> =
            if (Build.VERSION.SDK_INT >= 31) listOf(16, 24, 32) else listOf(16)

        fun supports(rate: Int, channels: Int, bits: Int): Boolean {
            val format = buildAudioFormat(rate, channelMask(channels), bits) ?: return false
            return isDirectSupported(format)
        }

        /**
         * Opens exactly [rate] and [bits] on [device], or throws; the route
         * planner owns every retry. [routing] says how hard to steer the track
         * there and what proves it arrived.
         */
        fun open(
            device: AudioDeviceInfo,
            rate: Int,
            channels: Int,
            bits: Int,
            routing: DirectRouting,
            progressTimeoutMs: Long,
        ): DirectAudioTrackTransport {
            val mask = channelMask(channels)
            val encoding = encodingForBits(bits) ?: throw rejected()
            val audioFormat = buildAudioFormat(rate, mask, bits) ?: throw rejected()
            var track: AudioTrack? = null
            try {
                val minimum = AudioTrack.getMinBufferSize(rate, mask, encoding)
                if (minimum <= 0) throw rejected()
                val frameBytes = channels * (bits / 8)
                val bufferBytes = maxOf(minimum * 2, (rate / 2) * frameBytes)
                    .let { (it / frameBytes) * frameBytes }
                    .coerceAtLeast(frameBytes)
                val built = AudioTrack.Builder()
                    .setAudioAttributes(ATTRIBUTES)
                    .setAudioFormat(audioFormat)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
                    .setBufferSizeInBytes(bufferBytes)
                    .build()
                track = built
                val forced = routing == DirectRouting.PINNED || routing == DirectRouting.REQUESTED
                if (forced && !built.setPreferredDevice(device) && routing == DirectRouting.PINNED) {
                    throw BitPerfectTransportException("exclusive_unavailable")
                }
                // A preferred device can make Android replace the track underneath.
                // Reading the position completes that now: left to the first writes,
                // the replacement discards them and a HiBy never starts.
                if (forced) built.playbackHeadPosition
                if (built.state != AudioTrack.STATE_INITIALIZED ||
                    built.sampleRate != rate ||
                    built.audioFormat != encoding ||
                    built.channelCount != channels
                ) {
                    throw rejected()
                }
                built.setVolume(1f)
                val transport = DirectAudioTrackTransport(
                    device = device,
                    track = built,
                    sampleRate = rate,
                    channelCount = channels,
                    outputBits = bits,
                    bufferSizeFrames = built.bufferSizeInFrames.toLong(),
                    routing = routing,
                    progressTimeoutMs = progressTimeoutMs,
                )
                Log.i(TAG, "Opened Direct Hi-Res PCM on ${device.productName}: ${rate}Hz/${bits}-bit")
                track = null
                return transport
            } catch (error: BitPerfectTransportException) {
                throw error
            } catch (error: UnsupportedOperationException) {
                throw BitPerfectTransportException("exclusive_unavailable", error, FailureKind.FORMAT_REJECTED)
            } catch (error: Exception) {
                throw BitPerfectTransportException("exclusive_unavailable", error)
            } finally {
                track?.let { unused -> runCatching { unused.release() } }
            }
        }

        private fun rejected() =
            BitPerfectTransportException("exclusive_unavailable", kind = FailureKind.FORMAT_REJECTED)

        private fun channelMask(channels: Int): Int =
            if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO

        private fun encodingForBits(bits: Int): Int? = when (bits) {
            16 -> AudioFormat.ENCODING_PCM_16BIT
            24 -> if (Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_24BIT_PACKED else null
            32 -> if (Build.VERSION.SDK_INT >= 31) AudioFormat.ENCODING_PCM_32BIT else null
            else -> null
        }

        private fun buildAudioFormat(rate: Int, mask: Int, bits: Int): AudioFormat? {
            val encoding = encodingForBits(bits) ?: return null
            return runCatching {
                AudioFormat.Builder()
                    .setEncoding(encoding)
                    .setSampleRate(rate)
                    .setChannelMask(mask)
                    .build()
            }.getOrNull()
        }

        private fun isDirectSupported(format: AudioFormat): Boolean =
            runCatching { queryDirectSupport(format) }.getOrDefault(false)

        private fun queryDirectSupport(format: AudioFormat): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                AudioManager.getDirectPlaybackSupport(format, ATTRIBUTES) !=
                    AudioManager.DIRECT_PLAYBACK_NOT_SUPPORTED
            } else {
                @Suppress("DEPRECATION")
                AudioTrack.isDirectPlaybackSupported(format, ATTRIBUTES)
            }
    }
}


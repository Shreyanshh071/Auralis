// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Adapted from Mornye (https://github.com/mornyeapp/Mornye),
 * android/app/src/main/kotlin/com/zarz/mornye/HiResPlayback.kt and NativeAudio.kt,
 * Copyright 2026 zarzet.
 *
 * SPDX-License-Identifier: LGPL-3.0-only
 */
package com.auralis.music.data.service.usb

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** JNI over `exclusive_output.cpp`. Handles are opaque ids, never pointers. */
@androidx.annotation.Keep
internal object ExclusiveNative {
    init {
        System.loadLibrary("auralis_exclusive")
    }

    external fun open(rate: Int, channels: Int, bits: Int, device: Int): Long
    external fun bits(handle: Long): Int
    external fun device(handle: Long): Int
    external fun capacity(handle: Long): Int
    external fun write(handle: Long, data: ByteBuffer, offset: Int, count: Int): Int
    external fun start(handle: Long)
    external fun pause(handle: Long)
    external fun flush(handle: Long)
    external fun frames(handle: Long): Long
    external fun failed(handle: Long): Boolean
    external fun close(handle: Long)
}

/**
 * Exact-rate PCM through an AAudio exclusive stream, for a player whose DAC is
 * built in: a DAP's headphone output or line out. The native side opens the
 * stream at the track's own rate and channel count with conversion disabled,
 * and accepts it only if Android granted exclusive mode exactly as asked. If
 * the track's own format is refused and conversion is allowed, the next best
 * is asked for the same way.
 *
 * The output is pinned to the wired headphone device when there is one, as
 * Mornye does, so a DAP whose default route is its speaker still plays
 * through its DAC.
 */
internal class ExclusiveTransport private constructor(
    private val manager: AudioManager,
    private val handle: Long,
    override val sampleRate: Int,
    override val channelCount: Int,
    override val outputBits: Int,
    override val deviceName: String,
    private val deviceId: Int,
) : BitPerfectTransport {

    override val driver = BitPerfectDriver.AAUDIO_EXCLUSIVE
    override val bufferSizeFrames: Long = ExclusiveNative.capacity(handle).toLong()

    override val generation = nextTransportGeneration()

    private val failure = AtomicReference<TransportFailure>()
    private val worker = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "ReChord-AAudio").apply { isDaemon = true }
    }
    @Volatile private var confirmedFrames = 0L
    private var acceptedFrames = 0L
    private var lastFrames = 0L
    private var progressNs = 0L
    private var finalFrame: Long? = null
    private var drainDeadlineNs = 0L
    private var reset: Future<*>? = null
    private var playing = false
    private var closed = false

    private val route = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.id == deviceId }) {
                latch(FailureKind.ROUTE_CHANGED, "AAudio device disconnected")
            }
        }
    }

    init {
        manager.registerAudioDeviceCallback(route, Handler(Looper.getMainLooper()))
        worker.scheduleWithFixedDelay({ nativeControl(::samplePresentation) }, 0, 10, TimeUnit.MILLISECONDS)
    }

    override fun write(buffer: ByteBuffer, generation: Long, startFrame: Long): WriteResult {
        if (generation != this.generation || startFrame != acceptedFrames || finalFrame != null) {
            return WriteResult.Failed(TransportFailure(FailureKind.PROTOCOL, "Invalid AAudio write range"))
        }
        failure.get()?.let { return WriteResult.Failed(it) }
        if (closed) return WriteResult.Failed(TransportFailure(FailureKind.IO, "AAudio output closed"))
        if (reset?.isDone == false) return WriteResult.Backpressure
        val frameBytes = (outputBits / 8) * channelCount
        if (buffer.remaining() % frameBytes != 0) {
            return WriteResult.Failed(TransportFailure(FailureKind.PROTOCOL, "Unaligned AAudio write"))
        }
        val bytes = (minOf(buffer.remaining(), MAX_WRITE) / frameBytes) * frameBytes
        if (bytes == 0) return WriteResult.Backpressure
        val written = try {
            ExclusiveNative.write(handle, buffer, buffer.position(), bytes)
        } catch (error: IllegalStateException) {
            return WriteResult.Failed(latch(FailureKind.IO, error.message ?: "AAudio write failed"))
        }
        if (written == 0) return WriteResult.Backpressure
        if (acceptedFrames == lastFrames) progressNs = System.nanoTime()
        val frames = written / frameBytes
        acceptedFrames += frames
        return WriteResult.Accepted(frames)
    }

    override fun play() {
        if (closed || playing) return
        playing = true
        progressNs = System.nanoTime()
        worker.execute { nativeControl { ExclusiveNative.start(handle) } }
    }

    override fun pause() {
        if (closed || !playing) return
        playing = false
        drainDeadlineNs = 0L
        worker.execute { nativeControl { ExclusiveNative.pause(handle) } }
    }

    override fun flush() {
        if (closed) return
        playing = false
        acceptedFrames = 0
        lastFrames = 0
        finalFrame = null
        drainDeadlineNs = 0L
        progressNs = System.nanoTime()
        reset = worker.submit {
            nativeControl { ExclusiveNative.flush(handle) }
            confirmedFrames = 0L
        }
    }

    override fun requestDrain(finalFrame: Long) {
        if (finalFrame != acceptedFrames) {
            latch(FailureKind.PROTOCOL, "Invalid AAudio drain boundary")
            return
        }
        this.finalFrame = finalFrame
    }

    override fun healthCheck(): HealthSnapshot {
        val now = System.nanoTime()
        if (reset?.isDone != false) {
            val frames = confirmedFrames.coerceIn(lastFrames, acceptedFrames)
            if (frames > lastFrames) progressNs = now
            lastFrames = frames
        }
        if (playing && lastFrames < acceptedFrames && now - progressNs >= PROGRESS_TIMEOUT_NS) {
            latch(FailureKind.TIMEOUT, "AAudio stopped presenting frames")
        }
        checkDrainDeadline(now)
        val fault = failure.get()
        val state = when {
            closed -> TransportState.CLOSED
            fault != null -> TransportState.FAILED
            finalFrame == lastFrames -> TransportState.DRAINED
            finalFrame != null && playing -> TransportState.DRAINING
            playing -> TransportState.RUNNING
            acceptedFrames == 0L -> TransportState.READY
            else -> TransportState.PAUSED
        }
        return HealthSnapshot(generation, state, lastFrames, fault)
    }

    private fun checkDrainDeadline(now: Long) {
        val end = finalFrame ?: return
        if (!playing || lastFrames >= end) return
        if (drainDeadlineNs == 0L) {
            drainDeadlineNs = now + (end - lastFrames) * 1_000_000_000L / sampleRate + PROGRESS_TIMEOUT_NS
        }
        if (now >= drainDeadlineNs) latch(FailureKind.TIMEOUT, "AAudio output drain timed out")
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { manager.unregisterAudioDeviceCallback(route) }
        val completion = worker.submit {
            nativeControl(::samplePresentation)
            nativeControl { ExclusiveNative.pause(handle) }
            nativeControl(::samplePresentation)
            ExclusiveNative.close(handle)
        }
        worker.shutdown()
        try {
            completion.get(CLOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (error: java.util.concurrent.TimeoutException) {
            latch(FailureKind.TIMEOUT, "AAudio handback timed out")
        } catch (error: java.util.concurrent.ExecutionException) {
            latch(FailureKind.IO, "AAudio handback failed")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            latch(FailureKind.IO, "AAudio handback interrupted")
        }
    }

    private fun samplePresentation() {
        confirmedFrames = maxOf(confirmedFrames, ExclusiveNative.frames(handle))
        if (ExclusiveNative.failed(handle)) latch(FailureKind.IO, "AAudio stream failed")
    }

    private fun latch(kind: FailureKind, message: String): TransportFailure {
        val fault = TransportFailure(kind, message)
        return if (failure.compareAndSet(null, fault)) fault else checkNotNull(failure.get())
    }

    private inline fun nativeControl(block: () -> Unit) {
        try {
            block()
        } catch (error: IllegalStateException) {
            latch(FailureKind.IO, error.message ?: "AAudio output failed")
        }
    }

    companion object {
        /** The native side refuses larger single writes. */
        private const val MAX_WRITE = 262_144
        private const val CLOSE_TIMEOUT_MS = 350L
        private const val PROGRESS_TIMEOUT_NS = 1_500_000_000L

        /**
         * Each attempt opens a real stream on the playback thread, and a device
         * that never grants exclusive mode refuses them all.
         */
        private const val MAX_RATE_ATTEMPTS = 3

        /** Wired headphone, balanced, or analog line outputs eligible for built-in Hi-Res exclusive mode. */
        fun isWiredHiResDevice(device: AudioDeviceInfo): Boolean =
            device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                device.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                device.type == AudioDeviceInfo.TYPE_AUX_LINE

        fun wiredHiResDevice(manager: AudioManager): AudioDeviceInfo? =
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull(::isWiredHiResDevice)

        /** With [skipExact], only formats other than the track's own are asked for. */
        fun open(
            manager: AudioManager,
            rate: Int,
            channels: Int,
            sourceBits: Int,
            convert: Boolean,
            skipExact: Boolean = false,
            targetId: Int? = null,
        ): ExclusiveTransport {
            val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val wired = outputs.firstOrNull { isWiredHiResDevice(it) && (targetId == null || targetId == it.id) }
                ?: throw BitPerfectTransportException("no_wired_output")
            val offered = wired.sampleRates.takeIf { it.isNotEmpty() }?.toList() ?: BitPerfectPcm.STANDARD_RATES
            val rates = if (convert) BitPerfectPcm.rankRates(rate, offered + rate).take(MAX_RATE_ATTEMPTS) else listOf(rate)
            val depths = if (convert) listOf(32, 24, 16).filter { it <= sourceBits } else listOf(sourceBits)
            var openedRate = rate
            var failure: Throwable? = null
            var handle = 0L
            search@ for (candidate in rates) {
                for (bits in depths) {
                    if (skipExact && candidate == rate && bits == sourceBits) continue
                    try {
                        handle = ExclusiveNative.open(candidate, channels, bits, wired.id)
                        openedRate = candidate
                        break@search
                    } catch (error: IllegalStateException) {
                        failure = error
                    } catch (error: UnsatisfiedLinkError) {
                        throw BitPerfectTransportException("exclusive_unavailable", error)
                    }
                }
            }
            if (handle == 0L) throw BitPerfectTransportException("exclusive_unavailable", failure)
            try {
                val device = ExclusiveNative.device(handle)
                // AAudio may ignore the requested device and open the default
                // route. Never accept a stream that is not on the wired DAC we
                // asked for; the owner will report the accurate fallback.
                if (device != wired.id) {
                    throw BitPerfectTransportException("exclusive_device_mismatch")
                }
                val name = outputs.firstOrNull { it.id == device }?.productName?.toString()
                    ?.takeIf { it.isNotBlank() } ?: "AAudio"
                return ExclusiveTransport(
                    manager = manager,
                    handle = handle,
                    sampleRate = openedRate,
                    channelCount = channels,
                    outputBits = ExclusiveNative.bits(handle),
                    deviceName = name,
                    deviceId = device,
                )
            } catch (error: Exception) {
                ExclusiveNative.close(handle)
                // Keep a specific reason (exclusive_device_mismatch) intact so
                // the owner can report the accurate fallback.
                throw error as? BitPerfectTransportException
                    ?: BitPerfectTransportException("exclusive_unavailable", error)
            }
        }
    }
}


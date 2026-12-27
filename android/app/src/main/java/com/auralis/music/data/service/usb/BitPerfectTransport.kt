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

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

/**
 * One exclusive, mixer-free output opened at a track's own rate and channel
 * count, or at the closest the DAC offers when it cannot take the track's own;
 * [sampleRate] and [validBits] say which. [BitPerfectAudioSink] owns exactly
 * one at a time and drives it from the playback thread. Direct USB may
 * apply the negotiated software-volume gain to each accepted range.
 *
 * Writes reserve a contiguous prefix. Only hardware presentation or USB
 * completion may advance the confirmed boundary.
 */
internal interface BitPerfectTransport {
    /** Which output path this is, for status and logs. */
    val driver: BitPerfectDriver
    val deviceName: String
    val sampleRate: Int
    val channelCount: Int

    /** Integer precision on the wire: 16, 24 or 32. */
    val outputBits: Int

    /** How many of [outputBits] the DAC actually resolves: 24 of a 32-bit USB slot, say. */
    val validBits: Int get() = outputBits

    /** How much audio the transport itself buffers, in frames. */
    val bufferSizeFrames: Long

    /**
     * Frames the sink must be able to hand over beyond [bufferSizeFrames]. An
     * output that starts only once its buffer is full, and may discard what was
     * written while Android moved the track, needs a whole spare buffer: the
     * sink then keeps writing until the output pushes back, however much of the
     * start was lost.
     */
    val startHeadroomFrames: Int get() = 0

    val generation: Long
    val selectedVolumeMode: UsbVolumeMode? get() = null
    val appliedGain: Float get() = 1f

    /**
     * Accepts a contiguous prefix of whole output frames without changing the caller's cursor.
     * A fault after acceptance is reported by [healthCheck]; the write still returns the prefix.
     */
    fun write(buffer: ByteBuffer, generation: Long, startFrame: Long): WriteResult

    fun play()
    fun pause()
    fun flush()

    /** Declares the exclusive upper bound of the frames in this stream. */
    fun requestDrain(finalFrame: Long)

    /** Returns the latest confirmation and checks progress even when no writes arrive. */
    fun healthCheck(): HealthSnapshot

    /** Fences the endpoint within its transport-specific deadline. */
    fun close()
}

/**
 * [releasesWhenIdle]: whether a long pause or focus loss should hand the device
 * back. Direct PCM enters standby through Android; Direct USB, AAudio exclusive
 * and Android 14's bit-perfect mixer hold exclusive leases (the bit-perfect
 * mixer mutes other apps while active), so all three release when idle.
 */
internal enum class BitPerfectDriver(val label: String, val releasesWhenIdle: Boolean) {
    ANDROID_MIXER("Android 14+ USB", releasesWhenIdle = true),
    USB_DIRECT("Direct USB", releasesWhenIdle = true),
    AAUDIO_EXCLUSIVE("AAudio exclusive", releasesWhenIdle = true),
    DIRECT_PCM("Direct Hi-Res PCM", releasesWhenIdle = false),
}

internal class BitPerfectTransportException(
    message: String,
    cause: Throwable? = null,
    val kind: FailureKind = FailureKind.IO,
    /** Direct USB took the DAC before failing: Android's outputs on it need a moment to return. */
    val awaitsHandback: Boolean = false,
    /** Nothing is wrong with the candidate: try it again, afresh, once the DAC is back. */
    val retrySame: Boolean = false,
) : Exception(message, cause)

internal enum class FailureKind { FORMAT_REJECTED, ROUTE_CHANGED, IO, TIMEOUT, PROTOCOL }

/**
 * [policy] marks a route that is being replaced by our own decision (mode,
 * settings or output change), not an output that misbehaved: it is never
 * blocked, counted against the retry budget or waited on like a fault.
 */
internal data class TransportFailure(val kind: FailureKind, val message: String, val policy: Boolean = false)

internal sealed interface WriteResult {
    data class Accepted(val frames: Int) : WriteResult
    data object Backpressure : WriteResult
    data class Failed(val reason: TransportFailure) : WriteResult
}

internal enum class TransportState { READY, RUNNING, PAUSED, DRAINING, DRAINED, FAILED, CLOSED }

internal data class HealthSnapshot(
    val generation: Long,
    val state: TransportState,
    /** First unconfirmed frame in this generation, measured in the negotiated output format. */
    val confirmedFrame: Long,
    val failureReason: TransportFailure? = null,
)

private val transportGeneration = AtomicLong()

internal fun nextTransportGeneration(): Long = transportGeneration.incrementAndGet()


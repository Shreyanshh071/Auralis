// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
/*
 * Copyright (C) 2026 BitChord Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *      http://www.apache.org/licenses/LICENSE-2.0
 */
package com.auralis.music.data.service.usb

import android.media.AudioDeviceInfo
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import java.nio.ByteBuffer
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

private const val DRAIN_IDLE_MS = 500L

/**
 * Whether a draining track has played all it holds. Frames Android discarded
 * while replacing the track are never presented, so the position stops short of
 * what was accepted: at most one buffer short, after having moved.
 */
internal fun drainedShortOfLostFrames(remaining: Long, confirmed: Long, bufferFrames: Long, idleMs: Long): Boolean =
    confirmed > 0 && remaining <= bufferFrames && idleMs >= DRAIN_IDLE_MS

/** Owns the AudioTrack frame cursor and watchdog for a single pinned Android route. */
internal class AudioTrackTransportSession(
    private val track: AudioTrack,
    private val device: AudioDeviceInfo,
    private val sampleRate: Int,
    channels: Int,
    outputBits: Int,
    private val verifyMixer: (() -> Boolean)? = null,
    private val restoreMixer: () -> Unit = {},
    /** False lets the playback head alone prove progress while Android reports no route. */
    private val requireReportedRoute: Boolean = true,
    private val acceptsRoute: (AudioDeviceInfo) -> Boolean = { it.id == device.id },
    private val progressTimeoutMs: Long = 1_500L,
    /** Runs once the track is released, even when [close] has stopped waiting for it. */
    private val onReleased: () -> Unit = {},
    /** Names the output in diagnostics. */
    private val driverName: String = "AUDIO_TRACK",
    private val bits: Int = 0,
) {
    private val openedAtMs = SystemClock.elapsedRealtime()
    private var reportedUnderruns = 0

    /**
     * Android counts the times the track ran dry. Written only when there was one, with its time after the
     * open, so a glitch at the start of a track can be told from one mid-song.
     */
    private fun reportUnderruns() {
        val count = runCatching { track.underrunCount }.getOrDefault(0)
        if (!OutputDiagnostics.shouldReportUnderruns(count, reportedUnderruns)) return
        reportedUnderruns = count
        OutputDiagnostics.recordUsb(
            OutputDiagnostics.audioTrackUnderrunLine(
                driverName, sampleRate, bits, count, SystemClock.elapsedRealtime() - openedAtMs,
            ),
        )
    }

    private var routeReported = false
    val generation: Long = nextTransportGeneration()
    private val frameBytes = channels * (outputBits / 8)
    private var state = TransportState.READY
    private var failure: TransportFailure? = null
    private var acceptedFrame = 0L
    private var confirmedFrame = 0L
    private var previousHead = 0L
    private var headWrap = 0L
    private var startupDeadlineMs: Long? = null
    private var progressSinceMs: Long? = null
    private var drainEnd: Long? = null
    private var drainDeadlineMs: Long? = null
    private var nextMixerCheckMs = 0L
    private var mixerCheck: Future<Boolean>? = null
    private var mixerVerified = false
    var routeVerified = false
        private set

    fun write(buffer: ByteBuffer, generation: Long, startFrame: Long): WriteResult {
        if (generation != this.generation) {
            return WriteResult.Failed(TransportFailure(FailureKind.PROTOCOL, "Stale Android audio session"))
        }
        failure?.let { return WriteResult.Failed(it) }
        if (state == TransportState.CLOSED || drainEnd != null || startFrame != acceptedFrame) {
            return WriteResult.Failed(fail(FailureKind.PROTOCOL, "Unexpected Android audio write range"))
        }
        val bytes = minOf(buffer.remaining() / frameBytes, MAX_WRITE_FRAMES) * frameBytes
        if (bytes == 0) return WriteResult.Backpressure
        val written = try {
            track.write(buffer.duplicate(), bytes, AudioTrack.WRITE_NON_BLOCKING)
        } catch (error: IllegalStateException) {
            return WriteResult.Failed(fail(FailureKind.IO, "Android audio write failed: ${error.message}"))
        }
        if (written < 0) return WriteResult.Failed(fail(FailureKind.IO, "Android audio write failed: $written"))
        val frames = written.coerceAtMost(bytes) / frameBytes
        acceptedFrame += frames
        if (written > bytes || written % frameBytes != 0) {
            val reason = fail(FailureKind.PROTOCOL, "Android audio accepted an invalid PCM byte count")
            if (frames == 0) return WriteResult.Failed(reason)
        }
        return if (frames == 0) WriteResult.Backpressure else WriteResult.Accepted(frames)
    }

    fun play() {
        if (state != TransportState.READY && state != TransportState.PAUSED) return
        try {
            track.play()
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                fail(FailureKind.IO, "Android audio start failed")
                return
            }
            state = if (drainEnd == null) TransportState.RUNNING else TransportState.DRAINING
            startupDeadlineMs = null
            progressSinceMs = null
            drainDeadlineMs = null
            routeVerified = false
            routeReported = false
            mixerVerified = false
            mixerCheck?.cancel(false)
            mixerCheck = null
            nextMixerCheckMs = 0
        } catch (error: IllegalStateException) {
            fail(FailureKind.IO, "Android audio start failed: ${error.message}")
        }
    }

    fun pause() {
        if (state != TransportState.RUNNING && state != TransportState.DRAINING) return
        try {
            val canReconcile = routeVerified && stillRouted()
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            if (canReconcile) updateConfirmed()
            state = TransportState.PAUSED
        } catch (error: IllegalStateException) {
            fail(FailureKind.IO, "Android audio pause failed: ${error.message}")
        }
    }

    fun flush() {
        if (state == TransportState.CLOSED || state == TransportState.FAILED) return
        pause()
        if (state == TransportState.FAILED) return
        try {
            if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
            track.flush()
            confirmedFrame = 0
            acceptedFrame = 0
            previousHead = 0
            headWrap = 0
            startupDeadlineMs = null
            progressSinceMs = null
            drainEnd = null
            drainDeadlineMs = null
            mixerCheck?.cancel(false)
            mixerCheck = null
            nextMixerCheckMs = 0
            mixerVerified = false
            routeVerified = false
            routeReported = false
            state = TransportState.READY
        } catch (error: IllegalStateException) {
            fail(FailureKind.IO, "Android audio flush failed: ${error.message}")
        }
    }

    fun requestDrain(finalFrame: Long) {
        if (state == TransportState.CLOSED || state == TransportState.FAILED || drainEnd != null) return
        if (finalFrame != acceptedFrame) {
            fail(FailureKind.PROTOCOL, "Invalid Android audio drain range")
            return
        }
        drainEnd = finalFrame
        // Nothing more is coming, so a tail shorter than the buffer must start
        // without waiting for it to fill.
        if (Build.VERSION.SDK_INT >= 31) runCatching { track.setStartThresholdInFrames(1) }
        if (confirmedFrame == finalFrame) {
            state = TransportState.DRAINED
        } else if (state == TransportState.RUNNING) {
            state = TransportState.DRAINING
        }
    }

    fun healthCheck(): HealthSnapshot {
        if (state == TransportState.RUNNING || state == TransportState.DRAINING) {
            if (state == TransportState.RUNNING) reportUnderruns()
            try {
                pollPlaying(SystemClock.elapsedRealtime())
            } catch (error: IllegalStateException) {
                fail(FailureKind.IO, "Android audio health check failed: ${error.message}")
            }
        }
        return HealthSnapshot(generation, state, confirmedFrame, failure)
    }

    private fun pollPlaying(now: Long) {
        val routedDevice = track.routedDevice
        if (routedDevice != null && !acceptsRoute(routedDevice)) {
            fail(FailureKind.ROUTE_CHANGED, "Android audio route changed")
            return
        }
        val verify = verifyMixer
        if (verify != null && routedDevice != null) {
            mixerCheck?.takeIf { it.isDone }?.let { check ->
                mixerCheck = null
                mixerVerified = runCatching { check.get() }.getOrDefault(false)
                if (!mixerVerified) {
                    fail(FailureKind.ROUTE_CHANGED, "Android USB mixer attributes changed")
                    return
                }
            }
            if (mixerCheck == null && now >= nextMixerCheckMs) {
                mixerCheck = mixerChecks.submit<Boolean> { verify() }
                nextMixerCheckMs = now + ROUTE_CHECK_MS
            }
        }
        if (routedDevice == null && routeReported) {
            fail(FailureKind.ROUTE_CHANGED, "Android audio route disappeared")
            return
        }
        if (routedDevice != null) routeReported = true
        routeVerified = if (routedDevice == null) {
            !requireReportedRoute
        } else {
            verify == null || mixerVerified
        }
        val before = confirmedFrame
        if (routeVerified) updateConfirmed()
        if (state == TransportState.DRAINING && confirmedFrame == drainEnd) {
            state = TransportState.DRAINED
            return
        }
        val idleSince = progressSinceMs
        if (state == TransportState.DRAINING && routeVerified && idleSince != null && confirmedFrame == before &&
            drainedShortOfLostFrames(
                remaining = acceptedFrame - confirmedFrame,
                confirmed = confirmedFrame,
                bufferFrames = track.bufferSizeInFrames.toLong(),
                idleMs = now - idleSince,
            )
        ) {
            confirmedFrame = acceptedFrame
            state = TransportState.DRAINED
            return
        }
        if (confirmedFrame >= acceptedFrame) {
            startupDeadlineMs = null
            progressSinceMs = null
            return
        }
        if (!routeVerified) {
            val deadline = startupDeadlineMs ?: (now + START_TIMEOUT_MS).also { startupDeadlineMs = it }
            if (now >= deadline) {
                fail(FailureKind.TIMEOUT, "Android audio route did not start")
                return
            }
        } else {
            startupDeadlineMs = null
            val progressStart = progressSinceMs
            if (progressStart == null || confirmedFrame > before) {
                progressSinceMs = now
            } else if (now - progressStart >= progressTimeoutMs) {
                fail(FailureKind.TIMEOUT, "Android audio stopped progressing")
                return
            }
        }
        if (state == TransportState.DRAINING) {
            val deadline = drainDeadlineMs ?: (now + (acceptedFrame - confirmedFrame) * 1000 / sampleRate +
                START_TIMEOUT_MS).also { drainDeadlineMs = it }
            if (now >= deadline) fail(FailureKind.TIMEOUT, "Android audio drain timed out")
        }
    }

    private fun stillRouted(): Boolean {
        val routed = track.routedDevice ?: return !requireReportedRoute && !routeReported
        return acceptsRoute(routed)
    }

    private fun updateConfirmed() {
        val head = track.playbackHeadPosition.toLong() and 0xffff_ffffL
        if (head < previousHead && previousHead - head > 0x8000_0000L) headWrap += 1L shl 32
        previousHead = head
        confirmedFrame = maxOf(confirmedFrame, (headWrap + head).coerceAtMost(acceptedFrame))
    }

    fun close() {
        if (state == TransportState.CLOSED) return
        val wasStreaming = state == TransportState.RUNNING
        state = TransportState.CLOSED
        mixerCheck?.cancel(false)
        if (wasStreaming) reportUnderruns()
        val canReconcile = routeVerified && failure?.kind != FailureKind.ROUTE_CHANGED
        routeVerified = false
        val fence = cleanup.submit<Long> {
            var finalConfirmed = confirmedFrame
            try {
                val stillRouted = canReconcile && stillRouted()
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                if (stillRouted) {
                    val head = track.playbackHeadPosition.toLong() and 0xffff_ffffL
                    val wrap = if (head < previousHead && previousHead - head > 0x8000_0000L) {
                        headWrap + (1L shl 32)
                    } else {
                        headWrap
                    }
                    finalConfirmed = maxOf(finalConfirmed, (wrap + head).coerceAtMost(acceptedFrame))
                }
                track.flush()
            } finally {
                try {
                    track.release()
                } finally {
                    try {
                        restoreMixer()
                    } finally {
                        onReleased()
                    }
                }
            }
            finalConfirmed
        }
        try {
            confirmedFrame = fence.get(CLOSE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            failure = failure ?: TransportFailure(FailureKind.IO, "Android audio release interrupted")
        } catch (error: TimeoutException) {
            failure = failure ?: TransportFailure(FailureKind.TIMEOUT, "Android audio release timed out")
        } catch (error: ExecutionException) {
            failure = failure ?: TransportFailure(FailureKind.IO, "Android audio release failed")
        }
    }

    private fun fail(kind: FailureKind, message: String): TransportFailure {
        val reason = failure ?: TransportFailure(kind, message)
        failure = reason
        if (state != TransportState.CLOSED) state = TransportState.FAILED
        return reason
    }

    private companion object {
        const val MAX_WRITE_FRAMES = 4096
        const val ROUTE_CHECK_MS = 250L
        const val START_TIMEOUT_MS = 2000L
        const val CLOSE_TIMEOUT_MS = 250L

        val mixerChecks = Executors.newSingleThreadExecutor { work ->
            Thread(work, "Android audio route verification").apply { isDaemon = true }
        }
        val cleanup = Executors.newCachedThreadPool { work ->
            Thread(work, "Android audio release").apply { isDaemon = true }
        }
    }
}


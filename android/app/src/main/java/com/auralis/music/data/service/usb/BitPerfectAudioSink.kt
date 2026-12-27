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

import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Owns decoded PCM from the moment the renderer's cursor advances until the
 * device confirms it. Transport buffers contain only a derived wire format.
 *
 * Media3's ordinary sink can convert integer PCM to float and fade in samples
 * after a start or seek. An exclusive stream bypasses these operations, which
 * also preserves sample patterns used by DoP. The optional DAC-limit converter
 * is the exception when the selected device cannot carry the stream as-is.
 *
 * All calls arrive on the playback thread, as Media3 guarantees for a sink.
 */
@OptIn(UnstableApi::class)
internal class BitPerfectAudioSink(
    private val outputs: BitPerfectOutputs,
    /** Runs a check later on the calling thread; a paused player ticks the sink too rarely to rely on. */
    private val wakeAfter: (Long, () -> Unit) -> Unit = { _, _ -> },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : AudioSink {
    private data class Input(val format: Format) {
        val encoding = format.pcmEncoding
        val sampleRate = format.sampleRate
        val channelCount = format.channelCount
        val sourceBits = BitPerfectPcm.sourceBits(encoding) ?: 0
        val frameBytes = BitPerfectPcm.bytesPerSample(encoding) * channelCount

        /** Whether [other] can follow on the same open output; each stream keeps its own trim. */
        fun continues(other: Input) = encoding == other.encoding &&
            sampleRate == other.sampleRate && channelCount == other.channelCount
    }

    private var configured: Input? = null
    private var current: Input? = null
    private var remainingPrimingAfterSeek: Int? = null
    private var staging: DecodedPcmStaging? = null
    private var transport: BitPerfectTransport? = null
    private var converter: DacFormatConverter? = null
    private var wire = ByteBuffer.allocateDirect(0)
    private var wireFrameBytes = 0
    private var sessionBaseFrame = 0L
    private var convertedSourceFrame = 0L
    private var acceptedWireFrames = 0L
    private var confirmedWireFrames = 0L
    /** Silent wire frames ahead of the music on the open output, so a DAC still switching misses none of it. */
    private var leadFrames = 0L
    private var leadWritten = 0L
    private var transportState = TransportState.READY
    private var drainRequested = false
    private var converterDrained = false
    private var endOfStream = false
    private var suspended = false
    /** One fresh retry when reopening after an idle release (e.g. USB DAC waking from sleep). */
    private var idleResumeRetried = false
    private var resumeRetryAtMs = 0L
    /** The input that was live when the DAC was released idle; only it waits for play. */
    private var releasedInput: Input? = null
    private var handingOff = false
    private var playing = false
    private var started = false
    private var pausedAtMs: Long? = null
    /** Set while the DAC is released to another app: the listener's action count at that moment. */
    private var yieldedAt: Int? = null
    /** The earliest the DAC may be claimed again once the audio is back. */
    private var reclaimAtMs = 0L
    private var firstWriteBlockedAtMs: Long? = null
    private var failure: TransportFailure? = null
    /** Set when [failure] revokes the exclusive output rather than faulting one candidate. */
    private var failureIsFinal = false
    /** Re-plans caused by a policy change in this stream; see [MAX_POLICY_REOPENS]. */
    private var policyReopens = 0

    /** When the current run of faults began; null while audio flows. See [FAILOVER_LIMIT_MS]. */
    private var failingSinceMs: Long? = null
    /** The latest stream fault, kept so a fall back to normal output can say why. */
    internal var lastFault: FaultNote? = null
        private set
    /** When the current output opened, until its first confirmed audio; see [SLOW_START_MS]. */
    private var openedAtMs: Long? = null
    private var playedAtMs: Long? = null
    /** The fault being recovered from, until the next candidate opens with the retained PCM. */
    private var recovering: TransportFailure? = null
    private var listener: AudioSink.Listener? = null
    private var audioAttributes = AudioAttributes.DEFAULT
    private var exact = true
    /** The exactness of a track joined at [joinedFrame], not yet heard; null when none is waiting. */
    private var joinedExact: Boolean? = null
    private var joinedFrame = 0L
    private var advancingReported = false
    private var androidStatusPublished = false
    private var presentedGain = 1f
    private var audioPriorityRaised = false

    /** Whether this exact stream could be opened now; asks nothing of the device beyond a query. */
    fun canAccept(format: Format): Boolean {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return false
        val bits = BitPerfectPcm.sourceBits(format.pcmEncoding) ?: return false
        if (format.channelCount !in 1..2 || format.sampleRate <= 0) return false
        return outputs.canOpen(format.sampleRate, format.channelCount, bits, this)
    }

    fun canContinue(format: Format): Boolean =
        current?.continues(Input(format)) ?: !suspended

    fun reportAndroidMixerFallback(format: Format) {
        if (format.sampleMimeType == MimeTypes.AUDIO_RAW) {
            outputs.reportAndroidMixerFallback(
                format.sampleRate, format.channelCount, BitPerfectPcm.sourceBits(format.pcmEncoding) ?: 0, this,
            )
        }
    }

    /** What normal output must be scaled by while Android's volume cannot be lowered. */
    fun normalReductionGain(): Float = outputs.normalReductionGain()

    /** Normal output is taking over, so the DAC may switch before it is heard here again. */
    fun noteNormalOutput() = outputs.forgetLeadIn()

    /** Whether normal output must wait for the DAC to come back to Android. */
    fun holdsNormalOutput(): Boolean = outputs.normalOutputPending()

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) == AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY

    override fun getFormatSupport(format: Format): Int =
        if (canAccept(format)) AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY else AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun configure(format: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        if (outputChannels != null && (outputChannels.size != format.channelCount ||
                outputChannels.indices.any { outputChannels[it] != it })) {
            throw AudioSink.ConfigurationException("Channel remapping is not bit-perfect", format)
        }
        if (!canAccept(format)) {
            throw AudioSink.ConfigurationException("Bit-perfect output unavailable", format)
        }
        // Opening waits for the first buffer: whatever is being replaced may
        // still be playing out into this same device.
        configured = Input(format)
        remainingPrimingAfterSeek = null
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val input = configured ?: return true
        throwIfFailed()
        val previous = current
        if (previous != null && previous !== input) {
            if (!previous.continues(input) || endOfStream) {
                playToEndOfStream()
                if (!isEnded()) return false
                flush()
            } else {
                continueStream(input)
            }
        }
        if (suspended && yielding()) return false
        if (suspended && !playing) {
            // Only the stream that was released (a resume, or a seek in it) waits for
            // play. A newly configured track must be accepted to reach READY, and the
            // player only plays from READY: waiting here would hold it in BUFFERING
            // forever.
            if (input === releasedInput) return false
            suspended = false
        }
        if (suspended && playing && current != null) {
            tick()
            throwIfFailed()
            if (suspended || transport == null) return false
        }
        val waitingFault = recovering
        if (waitingFault != null) {
            if (reopenWaits(waitingFault)) {
                throwIfFailed()
                return false
            }
            if (current == null) {
                // Flushed during the wait: what comes next is a new stream.
                recovering = null
            } else {
                tick()
                throwIfFailed()
                if (transport == null) return false
            }
        }
        if (transport == null && !openOrAwait(input, newStream = staging == null)) return false
        val pcm = requireNotNull(staging)
        tick()
        throwIfFailed()
        if (suspended) return false
        do {
            val before = buffer.position()
            pcm.offer(buffer, presentationTimeUs)
            tick()
            throwIfFailed()
            if (!buffer.hasRemaining()) return true
        } while (buffer.position() != before && !suspended)
        return false
    }

    /** The next track joins the open output: the old padding is dropped and the new priming skipped. */
    private fun continueStream(input: Input) {
        current = input
        policyReopens = 0
        val pcm = staging
        if (pcm == null) {
            exact = true
        } else {
            // The outgoing track is still playing, and its verdict stands until then.
            joinedExact?.let { exact = it }
            pcm.startStream(input.format)
            joinedFrame = pcm.streamStart
            joinedExact = true
        }
        publishStatus()
    }

    /** Renderer ticks after the last decoded buffer also run health and advance staging. */
    fun tick() {
        if (!handingOff && failure == null) drive()
        settleFailure()
    }

    private fun drive() {
        recovering?.let { fault ->
            // A released USB interface is not an Android output again at once.
            if (reopenWaits(fault)) return
            reopen(fault)
            if (failure != null) return
        }
        if (suspended && playing && !yielding() && current != null && !isEnded()) {
            if (clock() < resumeRetryAtMs) return
            try {
                if (!openOrAwait(requireNotNull(current), newStream = true)) return
            } catch (error: AudioSink.InitializationException) {
                val since = failingSinceMs ?: clock().also { failingSinceMs = it }
                if (!idleResumeRetried && clock() - since + RESUME_RETRY_DELAY_MS < FAILOVER_LIMIT_MS) {
                    idleResumeRetried = true
                    resumeRetryAtMs = clock() + RESUME_RETRY_DELAY_MS
                    wakeAfter(RESUME_RETRY_DELAY_MS + WAKE_MARGIN_MS) { tick() }
                    return
                }
                latch(TransportFailure(FailureKind.IO, error.message.orEmpty()))
            }
        }
        val active = transport ?: return
        val pcm = staging ?: return
        refresh(active, pcm)
        if (failure != null) return
        outputs.policyChange(active)?.let { change ->
            // Our own decision replaced the route: plan again from the confirmed frame. Only a
            // route that keeps being replaced within one stream ends on normal output.
            val reopens = policyReopens++
            latch(
                TransportFailure(FailureKind.ROUTE_CHANGED, "Output policy changed: $change", policy = true),
                final = reopens >= MAX_POLICY_REOPENS,
            )
            return
        }
        if (!playing && active.driver.releasesWhenIdle && acceptedWireFrames > 0) {
            val pausedAt = pausedAtMs ?: clock().also { pausedAtMs = it }
            val taken = outputs.audioTakenByAnotherApp()
            val elapsed = clock() - pausedAt
            if (elapsed >= if (taken) FOCUS_RELEASE_MS else IDLE_RELEASE_MS) {
                yieldedAt = if (taken) outputs.listenerActions() else null
                fenceTransport()
                suspended = true
                idleResumeRetried = false
                resumeRetryAtMs = 0L
                releasedInput = current
                outputs.forgetLeadIn()
                outputs.publishIdle(this)
                return
            }
            if (!taken) {
                val remaining = IDLE_RELEASE_MS - elapsed
                if (remaining > FOCUS_POLL_MS) {
                    wakeAfter(FOCUS_POLL_MS) { tick() }
                }
            }
        }
        try {
            if (!drainRequested) pump(active, pcm)
            if (failure == null) refresh(active, pcm)
        } catch (error: BitPerfectTransportException) {
            latch(TransportFailure(FailureKind.IO, error.message.orEmpty()))
        }
    }

    /**
     * Moves a faulted stream to the next candidate: the device is fenced at its
     * last confirmed frame and the rest of the decoded PCM stays staged. With
     * no candidate left the fault stands, and the router hands off to normal.
     */
    private fun settleFailure() {
        val reason = failure ?: return
        val active = transport ?: return
        if (handingOff || failureIsFinal) return
        val since = failingSinceMs ?: clock().also { failingSinceMs = it }
        if (!outputs.recover(active, reason, this)) return
        if (playing && clock() - since >= FAILOVER_LIMIT_MS) {
            // Bit-perfect has been trying long enough: normal output plays the rest.
            Log.w(TAG, "${active.driver.label} failed; no time left for another output")
            OutputDiagnostics.recordUsb(
                "time limit hit after ${clock() - since} ms, ${active.driver.name} fault ${reason.kind.name}; " +
                    "normal output takes over",
            )
            failureIsFinal = true
            return
        }
        Log.w(TAG, "${active.driver.label} failed; trying the next output")
        fenceTransport()
        outputs.publishIdle(this)
        failure = null
        recovering = reason
    }

    /** With nothing left that opens, [fault] stands as the reason for leaving the exclusive output. */
    private fun reopen(fault: TransportFailure) {
        val input = current
        recovering = null
        if (input == null) return
        try {
            if (!openOrAwait(input, newStream = false)) recovering = fault
        } catch (error: AudioSink.InitializationException) {
            Log.w(TAG, "No other output opened: ${error.message}")
            latch(fault, final = true)
        }
    }

    /**
     * Opens an output for [input]. False when Direct USB took the DAC and failed:
     * the stream, and what it has already ruled out, waits for the handback.
     */
    private fun openOrAwait(input: Input, newStream: Boolean): Boolean {
        if (newStream) outputs.newStream()
        return try {
            open(input)
            recovering = null
            true
        } catch (error: AudioSink.InitializationException) {
            val cause = error.cause as? BitPerfectTransportException
            if (cause?.awaitsHandback != true) throw error
            Log.w(TAG, "Waiting for the DAC to return: ${cause.message}")
            current = input
            suspended = false
            recovering = TransportFailure(
                cause.kind,
                cause.message.orEmpty(),
                policy = recovering?.policy == true && cause.kind == FailureKind.FORMAT_REJECTED,
            )
            if (failingSinceMs == null) failingSinceMs = clock()
            false
        }
    }

    /**
     * Whether the reopen after [fault] must wait. Once [FAILOVER_LIMIT_MS] have
     * passed since the first fault with no audio confirmed, the wait ends and
     * [fault] stands, so normal output takes over: never a long silence.
     */
    private fun reopenWaits(fault: TransportFailure): Boolean {
        val since = failingSinceMs
        if (playing && since != null && clock() - since >= FAILOVER_LIMIT_MS) {
            Log.w(TAG, "No output confirmed audio in time; leaving bit-perfect for this track")
            OutputDiagnostics.recordUsb(
                "time limit hit after ${clock() - since} ms while reopening, fault ${fault.kind.name}; " +
                    "normal output takes over",
            )
            current?.let { outputs.onFailoverTimeout(it.sampleRate, it.channelCount, it.sourceBits, this) }
            recovering = null
            latch(fault, final = true)
            return true
        }
        return outputs.reopenPending()
    }

    private fun pump(active: BitPerfectTransport, pcm: DecodedPcmStaging) {
        repeat(MAX_WRITES_PER_TICK) {
            if (!wire.hasRemaining()) {
                fillWire(active, pcm)
                if (!wire.hasRemaining()) {
                    if (endOfStream && converterDrained) {
                        active.requestDrain(acceptedWireFrames)
                        drainRequested = true
                    }
                    return
                }
            }
            when (val result = active.write(wire.asReadOnlyBuffer(), active.generation, acceptedWireFrames)) {
                WriteResult.Backpressure -> {
                    if (playing && acceptedWireFrames == 0L) {
                        val blockedAt = firstWriteBlockedAtMs ?: clock().also { firstWriteBlockedAtMs = it }
                        if (clock() - blockedAt >= STARTUP_WRITE_TIMEOUT_MS) {
                            latch(TransportFailure(FailureKind.TIMEOUT, "Output did not accept initial PCM"))
                        }
                    }
                    return
                }
                is WriteResult.Failed -> {
                    latch(result.reason)
                    return
                }
                is WriteResult.Accepted -> {
                    if (result.frames !in 1..wire.remaining() / wireFrameBytes) {
                        latch(TransportFailure(FailureKind.PROTOCOL, "Invalid accepted PCM prefix"))
                        return
                    }
                    wire.position(wire.position() + result.frames * wireFrameBytes)
                    acceptedWireFrames += result.frames
                    startIfReady()
                    refresh(active, pcm)
                    if (failure != null) return
                }
            }
        }
    }

    private fun fillWire(active: BitPerfectTransport, pcm: DecodedPcmStaging) {
        val input = requireNotNull(current)
        wire.clear()
        if (leadWritten < leadFrames) {
            // Silence only, so it never shares a write with the music. Exclusive
            // streams are PCM here (DSD arrives converted), where zero is silent.
            val frames = minOf((wire.remaining() / wireFrameBytes).toLong(), leadFrames - leadWritten).toInt()
            repeat(frames * wireFrameBytes) { wire.put(0) }
            leadWritten += frames
            wire.flip()
            return
        }
        val convert = converter
        while (wire.remaining() >= wireFrameBytes) {
            val source = pcm.viewAt(convertedSourceFrame) ?: break
            val before = source.position()
            if (convert != null) {
                convert.process(source, wire)
            } else if (!BitPerfectPcm.convert(source, input.encoding, input.channelCount, active.outputBits, wire, active.channelCount)) {
                markInexact()
            }
            val consumed = (source.position() - before) / input.frameBytes
            convertedSourceFrame += consumed
            if (consumed == 0) break
        }
        if (endOfStream && convertedSourceFrame == pcm.playableEnd) {
            converterDrained = convert?.drain(wire) ?: true
        }
        wire.flip()
        val level = outputs.softwareGain(active) ?: 1.0
        val gain = level * outputs.reductionGain(active)
        if (gain != 1.0) {
            BitPerfectPcm.applyGain(wire, 0, wire, 0, wire.limit(), active.outputBits, active.validBits, gain)
        }
    }

    /** The gain in effect on [active]: the sink's own where it scales, else the transport's. */
    private fun gainOn(active: BitPerfectTransport): Float =
        (outputs.softwareGain(active)?.toFloat() ?: active.appliedGain) *
            outputs.reductionGain(active)

    private fun refresh(active: BitPerfectTransport, pcm: DecodedPcmStaging, fencing: Boolean = false) {
        val health = active.healthCheck()
        if (health.generation != active.generation) return
        transportState = health.state
        val confirmed = health.confirmedFrame
        if (confirmed > acceptedWireFrames) {
            latch(TransportFailure(FailureKind.PROTOCOL, "Transport confirmed unaccepted PCM"))
            return
        }
        val previousGain = presentedGain
        // Audio is flowing again: a later fault starts its own time limit.
        if (confirmed > confirmedWireFrames && health.failureReason == null) failingSinceMs = null
        if (confirmed > 0) noteFirstAudio()
        if (confirmed >= confirmedWireFrames) {
            confirmedWireFrames = confirmed
            val input = requireNotNull(current)
            val sourceFrame = if (drainRequested && health.state == TransportState.DRAINED &&
                confirmed == acceptedWireFrames
            ) {
                pcm.playableEnd
            } else {
                sessionBaseFrame + (confirmed - leadFrames).coerceAtLeast(0) * input.sampleRate / active.sampleRate
            }
            pcm.confirm(sourceFrame.coerceAtMost(convertedSourceFrame))
            val joined = joinedExact
            if (joined != null && pcm.confirmedFrame > joinedFrame) {
                joinedExact = null
                exact = joined
                publishStatus()
            }
        }
        if (fencing) return
        health.failureReason?.let { latch(it) }
        if (health.state == TransportState.FAILED || health.state == TransportState.CLOSED) {
            latch(TransportFailure(FailureKind.IO, "Output stopped"))
        }
        presentedGain = gainOn(active)
        // Nothing counts as heard until the lead-in silence is behind.
        if (playing && confirmedWireFrames > leadFrames && failure == null) {
            val mixerVerified = active.driver == BitPerfectDriver.ANDROID_MIXER &&
                (active !is MixerTransport || active.routeVerified)
            val statusChanged = mixerVerified && !androidStatusPublished
            if (mixerVerified) androidStatusPublished = true
            val routeVerified = active !is DirectAudioTrackTransport || active.routeVerified
            if (!advancingReported && routeVerified) {
                advancingReported = true
                if (leadFrames > 0) outputs.leadInPlayed(active)
                val playedUs = Util.sampleCountToDurationUs(confirmedWireFrames - leadFrames, active.sampleRate)
                listener?.onPositionAdvancing(System.currentTimeMillis() - playedUs / 1000)
                publishStatus()
            } else if (statusChanged || presentedGain != previousGain) {
                publishStatus()
            }
        } else if (presentedGain != previousGain && failure == null) {
            publishStatus()
        }
    }

    /**
     * Whether a DAC released to another app must still be left alone. Apps drop
     * and retake the audio between sounds, so claiming waits a moment after it
     * returns; a listener's own press claims at once.
     */
    private fun yielding(): Boolean {
        val released = yieldedAt ?: return false
        if (released == outputs.listenerActions() && clock() < reclaimAtMs) return true
        yieldedAt = null
        return false
    }

    override fun play() {
        // Time spent paused is not a wait the listener sat through.
        if (!playing) {
            failingSinceMs = failingSinceMs?.let { clock() }
            idleResumeRetried = false
            resumeRetryAtMs = 0L
        }
        playing = true
        pausedAtMs = null
        if (yieldedAt != null) reclaimAtMs = clock() + RECLAIM_DELAY_MS
        try {
            startIfReady()
        } catch (error: BitPerfectTransportException) {
            latch(TransportFailure(FailureKind.IO, error.message.orEmpty()))
        }
    }

    override fun pause() {
        playing = false
        started = false
        pausedAtMs = clock()
        firstWriteBlockedAtMs = null
        try {
            transport?.pause()
        } catch (error: BitPerfectTransportException) {
            latch(TransportFailure(FailureKind.IO, error.message.orEmpty()))
        }
        if (transport?.driver?.releasesWhenIdle == true) {
            wakeAfter(FOCUS_RELEASE_MS + WAKE_MARGIN_MS) { tick() }
            wakeAfter(IDLE_RELEASE_MS + WAKE_MARGIN_MS) { tick() }
        }
    }

    override fun handleDiscontinuity() {
        staging?.handleDiscontinuity()
    }

    override fun playToEndOfStream() {
        endOfStream = true
        staging?.finish()
        tick()
        throwIfFailed()
    }

    override fun isEnded(): Boolean {
        if (failure != null || (recovering != null && current != null)) return false
        if (transport == null) return !suspended || (endOfStream && staging?.hasPlayableFrames != true)
        return endOfStream && drainRequested && transportState == TransportState.DRAINED &&
            staging?.hasPlayableFrames != true
    }

    override fun hasPendingData(): Boolean =
        failure != null || staging?.hasPlayableFrames == true || wire.hasRemaining() ||
            (endOfStream && recovering != null && current != null) ||
            (endOfStream && transport != null && !isEnded())

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        tick()
        return positionSnapshot()
    }

    fun positionSnapshot(): Long =
        staging?.positionUs ?: AudioSink.CURRENT_POSITION_NOT_SET

    fun pendingFailure(): TransportFailure? {
        settleFailure()
        return failure
    }

    /** Fence the session and transfer the remaining decoded PCM to the router. */
    fun beginHandoff(): DecodedPcmStaging? {
        handingOff = true
        lastFault = null
        val fallback = failure?.takeUnless { it.kind == FailureKind.ROUTE_CHANGED }?.let { reason ->
            if (transport is MixerTransport) BitPerfectOutput.ANDROID_MIXER_REJECTED else reason.message
        }
        fenceTransport()
        outputs.forgetLeadIn()
        // A track configured but not yet fed owns what the router offers next.
        val previous = current
        val next = configured
        if (previous != null && next != null && next !== previous && !endOfStream && previous.continues(next)) {
            continueStream(next)
        }
        if (fallback == null) {
            outputs.publishIdle(this)
        } else {
            outputs.publish(BitPerfectOutput.Status(fallbackReason = fallback), this)
        }
        return staging.also { staging = null }
    }

    /** A seek, skip or format change: the DAC may stay claimed for the next open. */
    override fun flush() = flushStream(keepClaim = failure == null && !handingOff)

    private fun flushStream(keepClaim: Boolean) {
        val preserveIdleRelease = suspended && (!playing || yielding())
        if (current === configured) {
            remainingPrimingAfterSeek = staging?.remainingPriming ?: remainingPrimingAfterSeek
        }
        fenceTransport(keepClaim)
        staging = null
        current = null
        suspended = preserveIdleRelease
        idleResumeRetried = false
        resumeRetryAtMs = 0L
        handingOff = false
        failure = null
        failureIsFinal = false
        policyReopens = 0
        failingSinceMs = null
        endOfStream = false
        pausedAtMs = null
    }

    override fun reset() {
        playing = false
        flushStream(keepClaim = false)
        outputs.discardParked(this)
        configured = null
        remainingPrimingAfterSeek = null
        suspended = false
        idleResumeRetried = false
        resumeRetryAtMs = 0L
        releasedInput = null
        recovering = null
        lastFault = null
        outputs.publishIdle(this)
    }

    override fun release() = reset()

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit
    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
    /** A new media item reached the renderer, even in the same format: it no longer waits for a resume. */
    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        releasedInput = null
    }

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) = Unit
    override fun getSkipSilenceEnabled(): Boolean = false
    override fun setVolume(volume: Float) = Unit
    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = Unit
    override fun setAudioSessionId(audioSessionId: Int) = Unit

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes
    override fun enableTunnelingV21() = Unit
    override fun disableTunneling() = Unit

    private fun open(input: Input) {
        if (!audioPriorityRaised) {
            audioPriorityRaised = true
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
                .onFailure { runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) } }
        }
        val active = try {
            outputs.open(input.sampleRate, input.channelCount, input.sourceBits, this)
        } catch (error: BitPerfectTransportException) {
            throw AudioSink.InitializationException(
                "Bit-perfect output unavailable: ${error.message}",
                AudioTrack.STATE_UNINITIALIZED,
                input.format,
                /* isRecoverable = */ true,
                error,
            )
        }
        transport = active
        current = input
        val convertingRate = active.sampleRate != input.sampleRate
        val deviceSourceFrames = active.bufferSizeFrames * input.sampleRate / active.sampleRate
        val headroomSourceFrames = active.startHeadroomFrames.toLong() * input.sampleRate / active.sampleRate
        val stagingFrames = (deviceSourceFrames + if (convertingRate) CONVERSION_LOOKAHEAD_FRAMES else 0)
            .coerceIn(CHUNK_FRAMES.toLong(), maxOf(CHUNK_FRAMES.toLong(), input.sampleRate.toLong() * MAX_STAGING_SECONDS)) +
            headroomSourceFrames
        // A stream that moved to another output keeps its PCM, but the room it
        // may stage must suit the output now open, not the first one tried.
        val pcm = staging?.also { it.capacityFrames = stagingFrames } ?: DecodedPcmStaging(
            input.format, input.frameBytes, stagingFrames, listener,
            encoderDelay = remainingPrimingAfterSeek ?: input.format.encoderDelay,
        ).also { staging = it }
        converter = if (convertingRate || active.validBits < input.sourceBits) {
            DacFormatConverter(
                encoding = input.encoding,
                channels = input.channelCount,
                inputRate = input.sampleRate,
                outputRate = active.sampleRate,
                validBits = active.validBits,
                containerBits = active.outputBits,
                outputChannels = active.channelCount,
            )
        } else null
        wireFrameBytes = active.channelCount * (active.outputBits / 8)
        if (wire.capacity() < CHUNK_FRAMES * wireFrameBytes) {
            wire = ByteBuffer.allocateDirect(CHUNK_FRAMES * wireFrameBytes).order(ByteOrder.LITTLE_ENDIAN)
        }
        wire.clear().limit(0)
        sessionBaseFrame = pcm.confirmedFrame
        convertedSourceFrame = sessionBaseFrame
        acceptedWireFrames = 0
        confirmedWireFrames = 0
        leadFrames = outputs.leadInMs(active).toLong() * active.sampleRate / 1000
        leadWritten = 0
        transportState = TransportState.READY
        drainRequested = false
        converterDrained = false
        suspended = false
        idleResumeRetried = false
        resumeRetryAtMs = 0L
        yieldedAt = null
        exact = true
        joinedExact = null
        advancingReported = false
        androidStatusPublished = false
        presentedGain = gainOn(active)
        pausedAtMs = null
        firstWriteBlockedAtMs = null
        Log.i(
            TAG,
            "Opened ${active.driver.label} on ${active.deviceName}: ${active.sampleRate} Hz, " +
                "${input.sourceBits}-bit source as ${active.outputBits}-bit" +
                if (converter != null) " (DAC limit, source ${input.sampleRate} Hz)" else "",
        )
        openedAtMs = clock()
        playedAtMs = null
        publishStatus()
    }

    private fun noteFirstAudio() {
        val opened = openedAtMs ?: return
        openedAtMs = null
        val now = clock()
        val took = now - opened
        if (took < SLOW_START_MS) return
        val active = transport ?: return
        val played = playedAtMs ?: now
        val leadInMs = if (active.sampleRate > 0) leadFrames * 1000 / active.sampleRate else 0L
        OutputDiagnostics.recordUsb(
            OutputDiagnostics.slowStartLine(active.driver.name, took, played - opened, now - played, leadInMs),
        )
    }

    /** Stops the open output at its last confirmed frame; [keepClaim] asks to leave the device claimed. */
    private fun fenceTransport(keepClaim: Boolean = false) {
        val active = transport ?: return
        val pcm = staging
        if (pcm != null) runCatching { refresh(active, pcm, fencing = true) }
        var parked = false
        try {
            parked = keepClaim && outputs.park(this)
            if (!parked) {
                runCatching { active.close() }.onFailure { Log.w(TAG, "Could not close exclusive output", it) }
            }
            if (pcm != null) runCatching { refresh(active, pcm, fencing = true) }
        } finally {
            transport = null
            converter = null
            started = false
            wire.clear().limit(0)
            if (!parked) outputs.release(this)
        }
    }

    /** Starts the device once it is both wanted and has something to play. */
    private fun startIfReady() {
        val active = transport ?: return
        if (!playing || started || acceptedWireFrames == 0L) return
        playedAtMs = clock()
        active.play()
        started = true
    }

    private fun markInexact() {
        if (joinedExact != null && convertedSourceFrame >= joinedFrame) {
            joinedExact = false
            return
        }
        if (!exact) return
        exact = false
        Log.i(TAG, "Source is not integer PCM; samples are rounded to the DAC's depth")
        publishStatus()
    }

    private fun publishStatus() {
        val active = transport ?: return
        if (active is MixerTransport && (!androidStatusPublished || !active.routeVerified)) {
            outputs.publish(BitPerfectOutput.Status(openingUsb = true, generation = active.generation), this)
            return
        }
        outputs.publish(
            BitPerfectOutput.Status(
                active = true,
                driver = active.driver.label,
                deviceName = active.deviceName,
                sampleRateHz = active.sampleRate,
                outputBits = active.outputBits,
                channelCount = active.channelCount,
                validOutputBits = active.validBits,
                dacOutputVerified = active.driver == BitPerfectDriver.USB_DIRECT && advancingReported,
                androidMixerOutputVerified = androidStatusPublished,
                exclusiveOutputVerified = (active.driver == BitPerfectDriver.AAUDIO_EXCLUSIVE ||
                    active.driver == BitPerfectDriver.DIRECT_PCM) && advancingReported,
                openingUsb = active.driver == BitPerfectDriver.USB_DIRECT && !advancingReported,
                sourceBits = current?.sourceBits ?: 0,
                sourceRateHz = current?.sampleRate ?: 0,
                exact = exact && converter == null,
                dacLimited = converter != null,
                selectedVolumeMode = if (outputs.softwareLevel(active) != null) {
                    UsbVolumeMode.SOFTWARE
                } else {
                    active.selectedVolumeMode
                },
                appliedGain = presentedGain,
                generation = active.generation,
            ),
            this,
        )
    }

    private fun latch(reason: TransportFailure, final: Boolean = false) {
        if (failure != null) return
        failure = reason
        failureIsFinal = final
        val active = transport ?: return
        val detail = "${active.driver.name} ${active.sampleRate} Hz/${active.outputBits}-bit, " +
            "played $confirmedWireFrames of $acceptedWireFrames frames: ${reason.message}"
        Log.w(TAG, "Output fault on $detail")
        if (lastFault == null || failingSinceMs == null) lastFault = FaultNote(clock(), active.driver.name, reason.kind.name, reason.message)
        OutputDiagnostics.recordUsb(
            "Exclusive output fault: kind=${reason.kind.name}, $detail",
        )
    }

    private fun throwIfFailed() {
        settleFailure()
        val reason = failure ?: return
        Log.w(TAG, "Bit-perfect output stopped: ${reason.message}")
        throw AudioSink.WriteException(
            AudioTrack.ERROR_DEAD_OBJECT,
            current?.format ?: requireNotNull(configured).format,
            /* isRecoverable = */ true,
        )
    }

    companion object {
        private const val TAG = "BitPerfectAudioSink"
        private const val MAX_WRITES_PER_TICK = 16

        /** A route replaced this often within one stream is not settling: normal output takes the rest. */
        private const val MAX_POLICY_REOPENS = 3
        private const val STARTUP_WRITE_TIMEOUT_MS = 2_000L

        /**
         * How long bit-perfect may go on trying outputs after a fault before
         * normal output plays instead. Counted while playing, from the first
         * fault until audio is confirmed again.
         */
        internal const val FAILOVER_LIMIT_MS = 2_500L
        private const val SLOW_START_MS = 1_500L
        private const val MAX_STAGING_SECONDS = 2
        private const val CONVERSION_LOOKAHEAD_FRAMES = 4096L
        internal const val CHUNK_FRAMES = 4096

        /** A pause this long releases a direct USB or AAudio exclusive device. */
        /** How long a user pause may last before releasing an exclusive/USB device. */
        const val IDLE_RELEASE_MS = 60_000L

        /** The same when another app took the audio: it cannot play properly until the DAC is back. */
        const val FOCUS_RELEASE_MS = 500L

        /** Interval while paused to detect another app starting audio without an explicit focus loss. */
        private const val FOCUS_POLL_MS = 1_500L

        /** How long the audio must stay ours before a DAC released to another app is claimed again. */
        const val RECLAIM_DELAY_MS = 1_000L
        /** Brief settle before retrying a single failed wake-up after an idle DAC release. */
        const val RESUME_RETRY_DELAY_MS = 250L
        private const val WAKE_MARGIN_MS = 20L
    }
}

/**
 * The source timeline after encoder priming. The final padding stays in the
 * queue until EOS distinguishes it from music. A transport cursor and the
 * replay cursor can both read this queue without modifying its PCM.
 */
@OptIn(UnstableApi::class)
internal class DecodedPcmStaging(
    private var format: Format,
    private val frameBytes: Int,
    /** Unconfirmed frames this queue may hold; set again when the stream changes output. */
    var capacityFrames: Long,
    private val listener: AudioSink.Listener?,
    encoderDelay: Int,
) {
    private data class Chunk(val start: Long, val epochUs: Long, val data: ByteBuffer)

    private val chunks = ArrayDeque<Chunk>()
    private var end = 0L
    /** Where the current stream begins; its padding never reaches into the one before. */
    var streamStart = 0L
        private set
    private var rawFrames = 0L
    var remainingPriming = encoderDelay
        private set
    private var pendingInput: ByteBuffer? = null
    private var epochUs = C.TIME_UNSET
    private var finished = false
    private var resync = false
    private var lastConfirmedUs = AudioSink.CURRENT_POSITION_NOT_SET
    private var replayView: ByteBuffer? = null
    private var replayFrame = 0L

    var confirmedFrame = 0L
        private set
    val playableEnd: Long get() = maxOf(streamStart, end - format.encoderPadding)
    val hasPlayableFrames: Boolean get() = confirmedFrame < playableEnd
    val positionUs: Long get() = lastConfirmedUs

    fun handleDiscontinuity() {
        resync = true
    }

    /**
     * Joins the next stream of the same shape: the outgoing stream's padding is
     * dropped, and [next] brings its own priming and padding.
     */
    fun startStream(next: Format) {
        val cut = playableEnd
        while (chunks.lastOrNull()?.let { it.start >= cut } == true) chunks.removeLast()
        chunks.lastOrNull()?.takeIf { frameAfter(it) > cut }?.let {
            it.data.limit(((cut - it.start) * frameBytes).toInt())
        }
        end = maxOf(cut, confirmedFrame)
        streamStart = end
        format = next
        remainingPriming = next.encoderDelay
        pendingInput = null
        resync = true
    }

    /** A seek within the same configuration keeps only priming still owed. */
    fun fresh(): DecodedPcmStaging = DecodedPcmStaging(format, frameBytes, capacityFrames, listener, remainingPriming)

    fun offer(buffer: ByteBuffer, presentationTimeUs: Long) {
        check(!finished)
        if (buffer !== pendingInput) {
            val relativeUs = durationUs(end)
            val expectedUs = epochUs + relativeUs
            if (epochUs == C.TIME_UNSET || resync || abs(expectedUs - presentationTimeUs) > MAX_TIMESTAMP_DRIFT_US) {
                if (epochUs != C.TIME_UNSET && expectedUs != presentationTimeUs) listener?.onPositionDiscontinuity()
                epochUs = presentationTimeUs - relativeUs
            }
            if (lastConfirmedUs == AudioSink.CURRENT_POSITION_NOT_SET) lastConfirmedUs = epochUs
            resync = false
            pendingInput = buffer
        }
        val delay = minOf(remainingPriming, buffer.remaining() / frameBytes)
        buffer.position(buffer.position() + delay * frameBytes)
        remainingPriming -= delay
        rawFrames += delay

        val room = (capacityFrames + format.encoderPadding - (end - confirmedFrame))
            .coerceIn(0, BitPerfectAudioSink.CHUNK_FRAMES.toLong())
        val frames = minOf(buffer.remaining() / frameBytes, BitPerfectAudioSink.CHUNK_FRAMES, room.toInt())
        if (frames > 0) {
            val slice = buffer.duplicate()
            slice.limit(buffer.position() + frames * frameBytes)
            val data = ByteBuffer.allocateDirect(slice.remaining()).order(buffer.order())
            data.put(slice).flip()
            chunks.addLast(Chunk(end, epochUs, data))
            end += frames
            rawFrames += frames
            buffer.position(slice.limit())
        }
        // A partial frame is never playable.
        if (buffer.remaining() < frameBytes) {
            buffer.position(buffer.limit())
            pendingInput = null
        }
    }

    fun viewAt(frame: Long): ByteBuffer? {
        if (frame >= playableEnd) return null
        val chunk = findChunk(frame) ?: return null
        val view = chunk.data.duplicate().order(chunk.data.order())
        val limit = minOf(frameAfter(chunk), playableEnd)
        view.position(((frame - chunk.start) * frameBytes).toInt())
        view.limit(((limit - chunk.start) * frameBytes).toInt())
        return view
    }

    fun confirm(frame: Long) {
        if (frame <= confirmedFrame) return
        val chunk = findChunk(frame - 1)
        if (chunk != null) lastConfirmedUs = chunk.epochUs + durationUs(frame)
        confirmedFrame = frame
        while (chunks.firstOrNull()?.let { frameAfter(it) <= frame } == true) chunks.removeFirst()
    }

    fun finish() {
        finished = true
        while (chunks.lastOrNull()?.start?.let { it >= playableEnd } == true) chunks.removeLast()
    }

    /** Keep the exact view and timestamp that a backpressured Media3 sink expects on retry. */
    fun replayTo(sink: AudioSink): Boolean {
        while (true) {
            val view = replayView ?: viewAt(confirmedFrame)?.also {
                replayFrame = confirmedFrame
                replayView = it
            } ?: return true
            val chunk = requireNotNull(findChunk(replayFrame))
            val timeUs = chunk.epochUs + durationUs(replayFrame)
            val next = chunk.start + view.limit() / frameBytes
            if (!sink.handleBuffer(view, timeUs, 1)) return false
            replayView = null
            confirm(next)
        }
    }

    private fun findChunk(frame: Long): Chunk? = chunks.firstOrNull { frame < frameAfter(it) }
    private fun frameAfter(chunk: Chunk): Long = chunk.start + chunk.data.limit() / frameBytes
    private fun durationUs(frames: Long) = Util.sampleCountToDurationUs(frames, format.sampleRate)

    private companion object {
        const val MAX_TIMESTAMP_DRIFT_US = 200_000L
    }
}

/** The first fault of a stream: when it happened ([atMs], sink clock), on which driver, and why. */
internal data class FaultNote(val atMs: Long, val driver: String, val kind: String, val code: String)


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
internal interface BitPerfectOutputs {
    fun canOpen(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): Boolean

    fun open(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any): BitPerfectTransport

    fun release(requester: Any)

    fun publish(status: BitPerfectOutput.Status, requester: Any)

    fun publishIdle(requester: Any)

    fun isPolicyCurrent(transport: BitPerfectTransport): Boolean = true

    /** What changed under [transport], for the log; null while its policy still holds. */
    fun policyChange(transport: BitPerfectTransport): String? =
        if (isPolicyCurrent(transport)) null else "unknown"

    /** A new stream may try every candidate again. */
    fun newStream() = Unit

    /**
     * Records that [transport] failed. True when another candidate remains, so
     * the sink should release this one and [open] again.
     */
    fun recover(transport: BitPerfectTransport, reason: TransportFailure, requester: Any): Boolean = false

    fun reportAndroidMixerFallback(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) = Unit

    /** See [BitPerfectOutput.normalOutputPending]. */
    fun normalOutputPending(): Boolean

    /**
     * Whether the reopen after a failure must still wait. Direct USB tried again
     * on the same DAC waits only a short settle; anything else waits for
     * [normalOutputPending].
     */
    fun reopenPending(): Boolean = normalOutputPending()

    /** Called when [BitPerfectAudioSink] stops waiting to reopen at the failover time limit. */
    fun onFailoverTimeout(sampleRate: Int, channels: Int, sourceBits: Int, requester: Any) = Unit

    /** The volume the sink must apply to [transport]'s samples; null when it applies none. */
    fun softwareLevel(transport: BitPerfectTransport): Float? = null

    /** Linear gain the sink must apply to [transport]'s samples; null when it applies none. */
    fun softwareGain(transport: BitPerfectTransport): Double? =
        softwareLevel(transport)?.let(BitPerfectPcm::softwareGain)

    /** The share of the signal let through on [transport] while Android's volume cannot be lowered. */
    fun reductionGain(transport: BitPerfectTransport): Float = 1f

    /** The same for normal output. */
    fun normalReductionGain(): Float = 1f

    /** Silence to play on [transport] before the music; 0 when none is due. */
    fun leadInMs(transport: BitPerfectTransport): Int = 0

    /** The silence asked for on [transport] has been played through. */
    fun leadInPlayed(transport: BitPerfectTransport) = Unit

    /** The DAC may have switched away, so the next open is due its silence again. */
    fun forgetLeadIn() = Unit

    /**
     * Stops [requester]'s output but keeps the DAC claimed for its next open. True
     * when kept; otherwise the transport is still open, to be closed and released.
     */
    fun park(requester: Any): Boolean = false

    /** Gives back whatever [requester] left parked. */
    fun discardParked(requester: Any) = Unit

    /** Another app holds the audio, so an idle DAC is given up quickly. */
    fun audioTakenByAnotherApp(): Boolean = false

    /** Counts the listener's play and pause presses; see [FocusHandoff]. */
    fun listenerActions(): Int = 0
}

/**
 * Process-wide owner of the one exclusive output. [OutputRoutePlanner] decides
 * which outputs a stream may use and an [OutputSupervisor] per sink walks them;
 * this object gathers the device facts for the first and opens what the second
 * picks.
 *
 * Both crossfade players build a [BitPerfectAudioSink], but a DAC opened
 * bit-perfect has room for a single stream: Android's bit-perfect mixer
 * mutes everything else, and a claimed USB interface belongs to one handle.
 * Whichever sink opens first holds it until it releases; the other is told
 * no and stays on the ordinary path.
 *
 * A candidate that failed is remembered in [RouteMemory], so a track that keeps
 * failing is not retried on every buffer.
 */
internal object BitPerfectOutput {

    const val NO_ANDROID_MIXER_PROFILE = "no_android_mixer_profile"
    const val ANDROID_MIXER_FORMAT_MISMATCH = "android_mixer_format_mismatch"
    const val ANDROID_MIXER_REJECTED = "android_mixer_rejected"
    /** How long a stopped Direct USB stream may wait for the next one. */

    data class Status(
        val active: Boolean = false,
        val driver: String? = null,
        val deviceName: String? = null,
        val sampleRateHz: Int = 0,
        val outputBits: Int = 0,
        val channelCount: Int = 0,
        val validOutputBits: Int = 0,
        val dacOutputVerified: Boolean = false,
        val sourceBits: Int = 0,
        val sourceRateHz: Int = 0,
        /** False once any sample of the current track had to be rounded. */
        val exact: Boolean = true,
        /**
         * The DAC can't take this track as it is, so it is being converted to
         * the best format the DAC has. Never [exact]: check this one first.
         */
        val dacLimited: Boolean = false,
        /** Why the last attempt fell back to normal output, if it did. */
        val fallbackReason: String? = null,
        val openingUsb: Boolean = false,
        val androidMixerOutputVerified: Boolean = false,
        val exclusiveOutputVerified: Boolean = false,
        val generation: Long? = null,
        val selectedVolumeMode: UsbVolumeMode? = null,
        val appliedGain: Float = 1f,
    )
}

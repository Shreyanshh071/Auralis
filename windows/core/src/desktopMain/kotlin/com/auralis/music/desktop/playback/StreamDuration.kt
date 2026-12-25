package com.auralis.music.desktop.playback

internal fun expectedDurationMs(durationSec: Long): Long =
    if (durationSec > 0 && durationSec !in RecordingMatch.PLACEHOLDER_LENGTHS) durationSec * 1_000 else 0L

/** A large gap distinguishes previews and truncated files from minor differences in catalog timing. */
internal fun isTruncatedStream(durationSec: Long, streamMs: Long): Boolean {
    val expectedMs = expectedDurationMs(durationSec)
    if (streamMs <= 0 || expectedMs - streamMs < 10_000) return false
    return streamMs in 25_000L..31_000L || streamMs <= expectedMs / 2
}

/**
 * VLC can report a clean finish while its last playback timestamp and the container duration
 * still disagree. Treat the final 5% as normal duration drift, capped at 15 seconds. Relay
 * failures and streams that never started retain the tighter recovery cutoff.
 */
internal fun streamEndedEarly(positionMs: Long, expectedEndMs: Long, hasUpstreamFailure: Boolean): Boolean {
    val toleranceMs = if (hasUpstreamFailure || positionMs <= 0L) {
        5_000L
    } else {
        (expectedEndMs / 20L).coerceIn(5_000L, 15_000L)
    }
    return expectedEndMs - positionMs > toleranceMs
}

/** A sustained stall very late in a full-length stream can be a missing VLC finish event. */
internal fun stalledAtTrackEnd(durationSec: Long, streamMs: Long, positionMs: Long): Boolean {
    if (positionMs <= 0L || isTruncatedStream(durationSec, streamMs)) return false
    val expectedEndMs = streamMs.takeIf { it > 0L } ?: expectedDurationMs(durationSec)
    if (expectedEndMs <= 0L) return false
    val toleranceMs = (expectedEndMs / 16L).coerceAtMost(15_000L)
    return positionMs >= expectedEndMs - toleranceMs
}

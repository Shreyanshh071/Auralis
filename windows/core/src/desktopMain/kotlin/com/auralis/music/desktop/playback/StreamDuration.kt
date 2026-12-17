package com.auralis.music.desktop.playback

internal fun expectedDurationMs(durationSec: Long): Long =
    if (durationSec > 0 && durationSec !in RecordingMatch.PLACEHOLDER_LENGTHS) durationSec * 1_000 else 0L

/** A large gap distinguishes previews and truncated files from minor differences in catalog timing. */
internal fun isTruncatedStream(durationSec: Long, streamMs: Long): Boolean {
    val expectedMs = expectedDurationMs(durationSec)
    if (streamMs <= 0 || expectedMs - streamMs < 10_000) return false
    return streamMs in 25_000L..31_000L || streamMs <= expectedMs / 2
}

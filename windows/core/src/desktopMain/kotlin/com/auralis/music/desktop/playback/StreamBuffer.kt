package com.auralis.music.desktop.playback

/** VLC reads network-caching when a stream opens. Keep extra headroom for retries and nearby tracks. */
internal class StreamBuffer(private val relayOverride: Int? = null) {
    @Volatile private var lastStallNs: Long? = null

    fun onStall(nowNs: Long = System.nanoTime()) {
        lastStallNs = nowNs
    }

    fun cacheMs(relay: Boolean, nowNs: Long = System.nanoTime()): Int {
        if (relay && relayOverride != null) return relayOverride
        val recentStall = lastStallNs?.let { nowNs - it in 0L until 180_000_000_000L } == true
        return when {
            recentStall -> 3000
            relay -> 1200
            else -> 1800
        }
    }
}

internal fun stallDeadlineMs(starting: Boolean, refused: Boolean) = when {
    refused -> 2_000L
    starting -> 4_500L
    else -> 6_000L
}

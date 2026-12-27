package com.auralis.music.data.service

internal class PlaybackRecovery {
    var attempt = 0
        private set
    private var lastFailureMs = 0L
    private var lastStallMs: Long? = null
    private var switched = false
    val bypassLossless get() = attempt >= 2

    fun rebufferDelayMs(nowMs: Long): Long {
        val previous = lastStallMs
        lastStallMs = nowMs
        return if (previous != null && nowMs - previous <= 45_000L) 750L else 6_000L
    }

    fun switchedToStandard() { switched = true }

    val avoidLossless get() = switched || bypassLossless

    fun reset() {
        attempt = 0
        lastFailureMs = 0L
        lastStallMs = null
        switched = false
    }

    fun tryAgain(positionMs: Long): Boolean {
        // Playing a cached prefix can briefly report READY on every retry. Only
        // replenish retries after advancing well beyond the failed read.
        if (positionMs >= lastFailureMs + 10_000L) attempt = 0
        lastFailureMs = positionMs
        if (attempt >= 2) return false
        attempt++
        return true
    }
}

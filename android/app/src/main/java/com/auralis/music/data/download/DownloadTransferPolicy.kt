package com.auralis.music.data.download

/** Bound a source as a whole, including user-agent retries and servers that drip a few bytes. */
internal object DownloadTransferPolicy {
    private const val SPEED_GRACE_MS = 20_000L

    fun sourceBudgetMs(lossless: Boolean): Long = if (lossless) 120_000L else 180_000L

    fun isTooSlow(lossless: Boolean, elapsedMs: Long, bytesRead: Long): Boolean {
        if (elapsedMs < SPEED_GRACE_MS) return false
        val minimumBytesPerSecond = if (lossless) 16_384L else 4096L
        return bytesRead.toDouble() / elapsedMs * 1000 < minimumBytesPerSecond
    }
}

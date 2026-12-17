package com.auralis.music.desktop.playback

import java.io.File
import java.net.NetworkInterface

internal fun hasNetworkInterface(): Boolean = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence().any { network ->
        network.isUp && !network.isLoopback && network.inetAddresses.asSequence().any { !it.isLinkLocalAddress }
    }
}.getOrDefault(true)

internal fun streamKbps(url: String, itag: Int? = PlaybackResource.itagOf(url)): Int? =
    when (itag) {
        139, 249 -> 48
        250 -> 64
        140 -> 128
        251 -> 160
        141, 774 -> 256
        else -> Regex("_(48|96|160|320)\\.(mp4|aac|mp3)$", RegexOption.IGNORE_CASE)
            .find(url.substringBefore('?'))?.groupValues?.get(1)?.toIntOrNull()
    }

internal fun averageKbps(bytes: Long?, seconds: Long): Int? {
    if (bytes == null || bytes <= 0 || expectedDurationMs(seconds) <= 0) return null
    val average = bytes * 8.0 / seconds / 1000
    // Allow for container overhead and variable bitrate in older downloads.
    return listOf(48, 64, 96, 128, 160, 192, 256, 320).firstOrNull {
        kotlin.math.abs(average - it) <= it * .06
    } ?: average.toInt()
}

internal data class DownloadAudio(val file: File, val kbps: Int?) {
    val lossless get() = file.extension.lowercase() in setOf("flac", "wav", "aiff", "alac")

    fun preferLocal(onlineKbps: Int?): Boolean =
        lossless || onlineKbps == null || (kbps != null && kbps >= onlineKbps)
}

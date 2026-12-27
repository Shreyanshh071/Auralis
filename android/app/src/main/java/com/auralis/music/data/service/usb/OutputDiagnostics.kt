// Adapted for Auralis from ReChord 5c30c556. See assets/usb-notices.txt.
package com.auralis.music.data.service.usb

import kotlinx.coroutines.flow.MutableStateFlow

internal enum class VolumeKind { DIRECT_HARDWARE, DIRECT_SOFTWARE }
internal object DacMemory {
    const val START_CAP = .4f
    fun startLevel(saved: Float?) = saved?.coerceIn(0f, START_CAP) ?: START_CAP
}

internal object OutputDiagnostics {
    var context: android.content.Context? = null
    val latest = MutableStateFlow("")
    fun recordUsb(message: String) { latest.value = message.take(260) }
    fun noteUsbOpen(message: String, id: String, details: () -> String) {
        recordUsb("$message · $id · ${details()}")
    }
    private const val MAX_ATTEMPTS = 480
    private const val MAX_DISTINCT = 32
    private val allowed = Regex("[^A-Za-z0-9_@:;/=. |-]")
    fun sanitize(text: String, max: Int = MAX_ATTEMPTS): String = allowed.replace(text, "").take(max)

    /** Native errors read `<reason>` or `<reason> | <attempts>`. */
    fun splitNative(message: String?): Pair<String, String?> {
        val text = message.orEmpty()
        val at = text.indexOf(" | ")
        return if (at < 0) text to null else text.substring(0, at) to sanitize(text.substring(at + 3))
    }
    fun shouldReportUnderruns(count: Int, reported: Int, step: Int = 5): Boolean =
        count >= 1 && (reported == 0 || count - reported >= step)

    fun audioTrackUnderrunLine(driver: String, rate: Int, bits: Int, count: Int, sinceOpenMs: Long): String =
        "AudioTrack underruns: $count on $driver ${rate}Hz/${bits}bit, ${sinceOpenMs} ms after open"

    fun slowStartLine(driver: String, totalMs: Long, openToPlayMs: Long, playToAudioMs: Long, leadInMs: Long): String =
        "slow start: $driver took $totalMs ms from open to first audio " +
            "(open to play $openToPlayMs ms, play to audio $playToAudioMs ms, lead-in silence $leadInMs ms)"

}

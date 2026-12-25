package com.auralis.music.data.network

import com.auralis.music.domain.model.Track
import com.auralis.music.domain.search.SearchQueryMatcher
import okio.BufferedSource
import kotlin.math.abs

/** Only read the first 64 KiB, even when a server ignores the Range header. */
internal object MuzoRecording {
    fun verifiedDuration(input: BufferedSource, requested: Track, exactVideoId: Boolean = false): Long? {
        if (input.readUtf8(4) != "fLaC") return null
        val streamInfoHeader = input.readInt()
        if ((streamInfoHeader and 0x7fffffff) != 34) return null
        // STREAMINFO packs sample rate (20 bits) and total samples (36 bits) in one word.
        input.skip(10)
        val packed = input.readLong()
        val rate = packed ushr 44
        val samples = packed and 0xfffffffffL
        if (rate == 0L || samples == 0L) return null
        val seconds = (samples + rate / 2) / rate
        input.skip(16)
        // Match Android: an untagged file requires the requested video ID and a known duration.
        fun untaggedDuration(): Long? = seconds.takeIf {
            exactVideoId && requested.duration > 0 && abs(requested.duration - seconds) <= 1
        }
        if (streamInfoHeader < 0) return untaggedDuration()
        var remaining = 65536 - 42
        while (remaining >= 4) {
            val header = input.readInt()
            val length = header and 0xffffff
            remaining -= 4 + length
            if (remaining < 0) return null
            if (((header ushr 24) and 0x7f) == 4) {
                val comments = okio.Buffer()
                input.readFully(comments, length.toLong())
                val vendorSize = comments.readIntLe()
                if (vendorSize < 0 || vendorSize > comments.size) return null
                comments.skip(vendorSize.toLong())
                val count = comments.readIntLe()
                if (count < 0 || count > comments.size / 4) return null
                var title = ""
                val artists = mutableListOf<String>()
                repeat(count) {
                    val size = comments.readIntLe()
                    if (size < 0 || size > comments.size) return null
                    val tag = comments.readUtf8(size.toLong())
                    val value = tag.substringAfter('=', "").trim()
                    when (tag.substringBefore('=').uppercase()) {
                        "TITLE" -> title = value
                        "ARTIST" -> artists.add(value)
                    }
                }
                if (title.isBlank() && artists.none { it.isNotBlank() }) return untaggedDuration()
                if (title.isBlank() || artists.none { it.isNotBlank() }) return null
                val actual = Track(title = title, artist = artists.joinToString(", "), duration = seconds)
                if (!SearchQueryMatcher.isSameSong(requested, actual)) {
                    com.auralis.music.util.Log.w("MuzoRecording", "Rejected recording for ${requested.id}: FLAC tags identify another song (${seconds}s)")
                    return null
                }
                val mismatch = SearchQueryMatcher.recordingMismatch(requested, actual)
                if (mismatch != null) {
                    com.auralis.music.util.Log.w("MuzoRecording", "Rejected recording for ${requested.id}: $mismatch")
                    return null
                }
                return seconds
            }
            input.skip(length.toLong())
            if (header < 0) return untaggedDuration()
        }
        return null
    }
}

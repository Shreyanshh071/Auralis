package com.auralis.music.data.service

private val youtubePlaybackId = Regex("[A-Za-z0-9_-]{11}")

fun webPlaybackVideoId(trackId: String, matchedId: String?): String? {
    if (trackId.startsWith("unavailable:")) return null
    return sequenceOf(matchedId, trackId).filterNotNull()
        .firstOrNull { !it.startsWith("sp_") && youtubePlaybackId.matches(it) }
}

fun acceptsWebPlaybackCallback(
    activeVideoId: String?, activeRequestId: Long, callbackRequestId: Long
): Boolean = activeVideoId != null && activeRequestId == callbackRequestId

fun acceptsWebPlaybackPage(
    activeVideoId: String?, activeRequestId: Long, navigationRequestId: Long, pageVideoId: String?
): Boolean = activeVideoId != null && activeVideoId == pageVideoId && activeRequestId == navigationRequestId

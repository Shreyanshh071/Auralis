package com.auralis.music.bot

import com.auralis.music.data.network.SpotifyTrackMatcher
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal class MusicLinkException(message: String) : Exception(message)

internal object MusicLinks {
    private val supportedDomains = setOf(
        "spotify.com", "spotify.link", "spoti.fi", "music.apple.com", "itunes.apple.com", "apple.co",
        "jiosaavn.com", "saavn.com", "soundcloud.com", "snd.sc", "deezer.com", "deezer.page.link",
        "tidal.com", "qobuz.com", "qbz.io", "audiomack.com", "pandora.com", "shazam.com",
        "anghami.com", "boomplay.com", "bandcamp.com", "music.yandex.ru", "audius.co",
        "napster.com", "musiclink.one", "amzn.to"
    )
    private val amazonMusic = Regex("music\\.amazon\\.(?:com|co\\.uk|de|fr|it|es|in|ca|co\\.jp|com\\.au|com\\.br|com\\.mx)")
    private val spotifyUri = Regex("spotify:(track|album|playlist):([a-zA-Z0-9]{22})", RegexOption.IGNORE_CASE)
    private val scheme = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val videoId = Regex("[a-zA-Z0-9_-]{11}")
    private val albumId = Regex("(?:MPRE|OLAK5uy_)[a-zA-Z0-9_-]+")

    fun external(input: String): HttpUrl? {
        val text = input.trim().removeSurrounding("<", ">")
        spotifyUri.matchEntire(text)?.destructured?.let { (kind, id) ->
            return "https://open.spotify.com/${kind.lowercase()}/$id".toHttpUrl()
        }
        if (text.length > 2048 || text.any(Char::isWhitespace)) return null
        val url = webUrl(text) ?: return null
        val host = url.host
        return url.takeIf {
            host.matches(amazonMusic) || supportedDomains.any { host == it || host.endsWith(".$it") }
        }?.newBuilder()?.scheme("https")?.fragment(null)?.apply {
            url.queryParameterNames.filter { it == "si" || it.startsWith("utm_") }.forEach(::removeAllQueryParameters)
        }?.build()
    }

    fun isPlaylist(url: HttpUrl): Boolean = url.pathSegments.dropLast(1).any { it == "playlist" || it == "playlists" }

    private fun webUrl(text: String): HttpUrl? {
        val url = (if (scheme.containsMatchIn(text)) text else "https://$text").toHttpUrlOrNull() ?: return null
        return url.takeIf { it.username.isEmpty() && it.password.isEmpty() && it.port == if (it.isHttps) 443 else 80 }
    }

    private fun youtubeUrl(text: String): HttpUrl? = webUrl(text)?.takeIf {
        it.host in setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
    }

    fun isYouTubeLink(text: String): Boolean = youtubeUrl(text) != null

    fun youtubeVideoId(text: String): String? {
        val url = youtubeUrl(text) ?: return null
        val segments = url.pathSegments
        val id = when {
            url.host == "youtu.be" -> segments.firstOrNull()
            url.encodedPath == "/watch" -> url.queryParameter("v")
            segments.firstOrNull() in setOf("shorts", "embed") -> segments.getOrNull(1)
            else -> null
        }
        return id?.takeIf(videoId::matches)
    }

    fun youtubeAlbumId(text: String): String? {
        val url = youtubeUrl(text) ?: return null
        val id = url.queryParameter("list") ?: url.pathSegments.takeIf { it.firstOrNull() == "browse" }?.getOrNull(1)
        return id?.takeIf(albumId::matches)
    }
}

/** MusicLink supplies catalog references. Playback still goes through AuralisCatalog. */
internal class MusicLinkClient(
    private val apiKey: String,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
) {
    suspend fun resolve(link: HttpUrl): MusicLinkMatch? = withContext(Dispatchers.IO) {
        val url = "https://api.musiclink.one/v2/resolve".toHttpUrl().newBuilder()
            .addQueryParameter("q", link.toString())
            .addQueryParameter("include", "related.album")
            .build()
        val request = Request.Builder().url(url).header("Authorization", "Bearer $apiKey").build()
        try {
            http.newCall(request).execute().use { response ->
                when (response.code) {
                    400, 404, 422 -> null
                    401, 403 -> throw MusicLinkException("Music-app link lookup needs a valid MusicLink API key.")
                    429 -> throw MusicLinkException("Music-app link lookup hit its rate limit. Try again later.")
                    200 -> parseMusicLink(response.body?.string().orEmpty())
                    else -> throw MusicLinkException("Music-app link lookup is temporarily unavailable. Try again later.")
                }
            }
        } catch (_: IOException) {
            throw MusicLinkException("Couldn't reach music-app link lookup. Try again in a moment.")
        } catch (_: org.json.JSONException) {
            throw MusicLinkException("Music-app link lookup returned an unreadable result. Try again later.")
        }
    }
}

internal data class MusicLinkMatch(
    val type: String,
    val title: String,
    val artist: String,
    val durationSeconds: Long,
    val album: String?,
    val youtubeLinks: List<String>,
    val trackCount: Int
) {
    fun recording(): Track? = if (title.isBlank() || artist.isBlank()) null else
        Track(title = title, artist = artist, duration = durationSeconds, album = album)
}

internal fun parseMusicLink(body: String): MusicLinkMatch? {
    val response = JSONObject(body)
    if (!response.optBoolean("success")) return null
    val item = response.optJSONArray("data")?.optJSONObject(0) ?: return null
    val platforms = item.optJSONObject("platforms")
    val youtubeLinks = listOf("youtube_music", "youtube").mapNotNull {
        platforms?.optString(it)?.takeIf(String::isNotBlank)
    }
    return MusicLinkMatch(
        type = item.optString("type"),
        title = item.optString("title"),
        artist = item.optString("artist"),
        durationSeconds = item.optLong("duration_ms") / 1000,
        album = item.optJSONObject("related")?.optJSONObject("album")?.optString("name")?.takeIf(String::isNotBlank),
        youtubeLinks = youtubeLinks,
        trackCount = item.optInt("track_count")
    )
}

/** Require agreement on version and length even when the link service suggests a match. */
internal fun matchRecording(source: Track, candidates: List<Track>): Track? = candidates.asSequence()
    .filter { it.duration > 0 && (source.duration <= 0 || abs(it.duration - source.duration) <= 5) }
    .map { SpotifyTrackMatcher.evaluateCandidate(source, it, minConfidence = 85) }
    .filter { it.isAccepted && it.versionScore == 100 }
    .maxByOrNull { it.confidence }?.candidate

package com.auralis.music.data.network

import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourceGuide
import com.auralis.music.domain.model.LosslessSourceKind
import com.auralis.music.domain.model.ResolvedLosslessStream
import com.auralis.music.domain.model.SourceTestResult
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.search.SearchQueryMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Resolves lossless audio streams from user-configured sources ([LosslessSourceKind.CUSTOM_HTTP]
 * and [LosslessSourceKind.OPENSUBSONIC]) in priority order, with per-source cooldowns on failures.
 */
class LosslessSourceResolver(
    private val clientProvider: () -> OkHttpClient = { NetworkClientProvider.okHttpClient }
) {
    companion object {
        private const val RESOLVE_TIMEOUT_MS = 3_500L
        private const val BITCHORD_TIMEOUT_MS = 6_000L
        private const val TEST_TIMEOUT_MS = 6_000L
        private const val COOLDOWN_MS = 2 * 60 * 1000L
        private const val MISS_CACHE_MS = 10 * 60 * 1000L
        private const val MAX_LENGTH_GAP_SEC = 3L
        private const val MIN_OPENSUBSONIC_SCORE = 40.0
        private const val MIN_BITCHORD_SCORE = 40.0
        private const val MAX_BITCHORD_STREAM_ATTEMPTS = 3
        private const val SUBSONIC_VERSION = "1.16.1"
        private const val SUBSONIC_CLIENT = "Auralis"
        private val LOSSLESS_FORMATS = setOf("flac", "alac", "wav", "aiff", "wv", "ape")

        val default: LosslessSourceResolver by lazy { LosslessSourceResolver() }
    }

    private val cooldownUntil = ConcurrentHashMap<String, Long>()
    private val bitChordAddonCache = ConcurrentHashMap<String, Boolean>()
    private data class MissKey(
        val id: String,
        val title: String,
        val artist: String,
        val album: String?,
        val duration: Long,
        val sourcesHash: Int
    )

    private val missCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<MissKey, Long>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MissKey, Long>?) = size > 512
        }
    )

    fun clearCooldown(sourceId: String) {
        cooldownUntil.remove(sourceId)
        missCache.clear()
    }

    fun isInCooldown(sourceId: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = cooldownUntil[sourceId] ?: return false
        if (nowMs >= until) {
            cooldownUntil.remove(sourceId, until)
            return false
        }
        return true
    }

    private fun markFailed(sourceId: String) {
        cooldownUntil[sourceId] = System.currentTimeMillis() + COOLDOWN_MS
    }

    suspend fun testConnection(rawConfig: LosslessSourceConfig): SourceTestResult = withContext(Dispatchers.IO) {
        val rawUrl = rawConfig.baseUrl.ifBlank {
            if (rawConfig.kind == LosslessSourceKind.MUZO_DIRECT) LosslessSourceGuide.MUZO_PORTAL_URL else ""
        }
        val cleanUrl = LosslessSourcesManager.normalizeBaseUrl(rawUrl)
        val parsed = cleanUrl.toHttpUrlOrNull()
        if (parsed == null || parsed.scheme !in setOf("http", "https")) {
            return@withContext SourceTestResult.Failure("Enter a valid link starting with https:// or http://")
        }
        val config = rawConfig.copy(baseUrl = cleanUrl, apiKey = rawConfig.apiKey.trim(), username = rawConfig.username.trim())
        clearCooldown(config.id)
        when (config.kind) {
            LosslessSourceKind.CUSTOM_HTTP -> testCustomHttp(parsed, config)
            LosslessSourceKind.OPENSUBSONIC -> testOpenSubsonic(parsed, config)
            LosslessSourceKind.MUZO_DIRECT -> testMuzoDirect(parsed, config)
        }
    }

    suspend fun resolve(
        track: Track,
        sources: List<LosslessSourceConfig>,
        isMeteredNetwork: Boolean = false,
        wifiOnly: Boolean = false
    ): ResolvedLosslessStream? = withContext(Dispatchers.IO) {
        if (track.title.isBlank() || (wifiOnly && isMeteredNetwork)) return@withContext null
        val enabledSources = sources.filter {
            it.enabled && !isInCooldown(it.id) &&
                (it.baseUrl.isNotBlank() || (it.kind == LosslessSourceKind.MUZO_DIRECT && it.apiKey.isNotBlank()))
        }
        if (enabledSources.isEmpty()) return@withContext null

        val missKey = MissKey(track.id, track.title, track.artist, track.album, track.duration, enabledSources.hashCode())
        missCache[missKey]?.let { at ->
            if (System.currentTimeMillis() - at < MISS_CACHE_MS) return@withContext null
            missCache.remove(missKey, at)
        }

        val preMuzo = enabledSources.takeWhile { it.kind != LosslessSourceKind.MUZO_DIRECT }
        val rest = enabledSources.drop(preMuzo.size)

        if (preMuzo.size > 1) {
            val parallelHit = coroutineScope {
                val jobs = preMuzo.map { source -> async { resolveSingleSource(source, track) } }
                var hit: ResolvedLosslessStream? = null
                for (job in jobs) {
                    val candidate = job.await()
                    if (candidate != null) {
                        hit = candidate
                        break
                    }
                }
                if (hit != null) {
                    jobs.forEach { it.cancel() }
                }
                hit
            }
            if (parallelHit != null) return@withContext parallelHit
        } else {
            for (source in preMuzo) {
                resolveSingleSource(source, track)?.let { return@withContext it }
            }
        }

        for (source in rest) {
            resolveSingleSource(source, track)?.let { return@withContext it }
        }

        if (enabledSources.none { isInCooldown(it.id) }) {
            missCache[missKey] = System.currentTimeMillis()
        }
        null
    }

    private fun resolveSingleSource(source: LosslessSourceConfig, track: Track): ResolvedLosslessStream? {
        val rawUrl = source.baseUrl.ifBlank {
            if (source.kind == LosslessSourceKind.MUZO_DIRECT) LosslessSourceGuide.MUZO_PORTAL_URL else ""
        }
        val cleanBase = LosslessSourcesManager.normalizeBaseUrl(rawUrl).toHttpUrlOrNull() ?: return null
        return try {
            when (source.kind) {
                LosslessSourceKind.CUSTOM_HTTP -> resolveCustomHttp(cleanBase, source, track)
                LosslessSourceKind.OPENSUBSONIC -> resolveOpenSubsonic(cleanBase, source, track)
                LosslessSourceKind.MUZO_DIRECT -> resolveMuzoDirect(cleanBase, source, track)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            markFailed(source.id)
            null
        }
    }

    private fun timedClient(timeoutMs: Long): OkHttpClient =
        clientProvider().newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()

    private fun testCustomHttp(base: HttpUrl, config: LosslessSourceConfig): SourceTestResult {
        val http = timedClient(TEST_TIMEOUT_MS)
        val infoUrl = base.newBuilder().addPathSegment("info").build()
        return try {
            val req = applyAuth(Request.Builder().url(infoUrl).header("Accept", "application/json"), config).build()
            http.newCall(req).execute().use { res ->
                when {
                    res.code == 401 || res.code == 403 ->
                        SourceTestResult.Failure("Access denied. Check your API key or token.")
                    res.isSuccessful -> {
                        bitChordAddonCache[base.toString()] = false
                        val body = res.body?.string().orEmpty()
                        val json = runCatching { JSONObject(body) }.getOrNull()
                        val formats = json?.optJSONArray("formats")?.let { arr ->
                            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
                        }.orEmpty()
                        val label = json?.optString("name")?.takeIf(String::isNotBlank) ?: config.name.ifBlank { "Source" }
                        SourceTestResult.Success("Connected to $label • Ready for FLAC", formats)
                    }
                    res.code == 404 -> probeBitChordManifest(http, base, config) ?: probeResolveEndpoint(http, base, config)
                    res.code >= 500 -> SourceTestResult.Failure("Source server returned an error (${res.code}).")
                    else -> SourceTestResult.Failure("Could not verify this link (HTTP ${res.code}).")
                }
            }
        } catch (_: Exception) {
            SourceTestResult.Failure("Could not reach this link. Check the URL and your connection.")
        }
    }

    private fun probeBitChordManifest(http: OkHttpClient, base: HttpUrl, config: LosslessSourceConfig): SourceTestResult? {
        val manifest = fetchBitChordManifest(http, base, config) ?: return null
        bitChordAddonCache[base.toString()] = true
        val label = manifest.optString("name").takeIf { it.isNotBlank() } ?: config.name.ifBlank { "Addon" }
        return SourceTestResult.Success("Connected to $label • Ready for FLAC", listOf("flac"))
    }

    private fun fetchBitChordManifest(http: OkHttpClient, base: HttpUrl, config: LosslessSourceConfig): JSONObject? {
        val candidates = listOf(base, base.newBuilder().addPathSegment("manifest.json").build())
        for (url in candidates) {
            val found = runCatching {
                val req = applyAuth(Request.Builder().url(url).header("Accept", "application/json"), config).build()
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use null
                    val json = JSONObject(res.body?.string().orEmpty())
                    val resources = json.optJSONArray("resources") ?: return@use null
                    val names = (0 until resources.length()).mapNotNull { resources.optString(it).takeIf(String::isNotBlank) }.toSet()
                    if ("search" in names && "stream" in names) json else null
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun probeResolveEndpoint(http: OkHttpClient, base: HttpUrl, config: LosslessSourceConfig): SourceTestResult {
        val probeUrl = base.newBuilder()
            .addPathSegment("resolve")
            .addQueryParameter("title", "test")
            .addQueryParameter("artist", "test")
            .addQueryParameter("duration", "180")
            .build()
        val req = applyAuth(Request.Builder().url(probeUrl).header("Accept", "application/json"), config).build()
        return http.newCall(req).execute().use { res ->
            when {
                res.code == 401 || res.code == 403 ->
                    SourceTestResult.Failure("Access denied. Check your API key or token.")
                res.isSuccessful || res.code == 404 ->
                    SourceTestResult.Success("Connected • Ready for FLAC")
                else ->
                    SourceTestResult.Failure("Source did not answer as expected (HTTP ${res.code}).")
            }
        }
    }

    private fun testOpenSubsonic(base: HttpUrl, config: LosslessSourceConfig): SourceTestResult {
        if (config.username.isBlank() || config.apiKey.isBlank()) {
            return SourceTestResult.Failure("Enter both your username and password.")
        }
        val http = timedClient(TEST_TIMEOUT_MS)
        val pingUrl = subsonicBuilder(base, "ping.view", config).addQueryParameter("f", "json").build()
        return try {
            http.newCall(Request.Builder().url(pingUrl).header("Accept", "application/json").build()).execute().use { res ->
                if (!res.isSuccessful) {
                    return SourceTestResult.Failure("Could not reach server (HTTP ${res.code}).")
                }
                val root = JSONObject(res.body?.string().orEmpty()).optJSONObject("subsonic-response")
                    ?: return SourceTestResult.Failure("Server did not respond like Navidrome or OpenSubsonic.")
                if (root.optString("status").equals("ok", ignoreCase = true)) {
                    SourceTestResult.Success("Connected to music server • FLAC ready")
                } else {
                    val msg = root.optJSONObject("error")?.optString("message").orEmpty()
                    SourceTestResult.Failure(msg.ifBlank { "Sign-in failed. Check your username and password." })
                }
            }
        } catch (_: Exception) {
            SourceTestResult.Failure("Could not reach this server. Check the URL and your connection.")
        }
    }

    private fun resolveCustomHttp(base: HttpUrl, source: LosslessSourceConfig, track: Track): ResolvedLosslessStream? {
        val baseKey = base.toString()
        if (bitChordAddonCache[baseKey] == true) {
            return resolveBitChordAddon(base, source, track)
        }

        val cleanTitle = TitleCleaner.cleanTitle(track.title).ifBlank { track.title }
        val cleanArtist = TitleCleaner.cleanArtist(track.artist)
            .takeIf { it.isNotBlank() && !it.equals("Spotify Artist", ignoreCase = true) }
            .orEmpty()
        val url = base.newBuilder()
            .addPathSegment("resolve")
            .addQueryParameter("id", track.id)
            .addQueryParameter("title", cleanTitle)
            .apply {
                if (cleanArtist.isNotBlank()) addQueryParameter("artist", cleanArtist)
                if (!track.album.isNullOrBlank()) addQueryParameter("album", track.album)
                if (track.duration > 0L) addQueryParameter("duration", track.duration.toString())
            }
            .build()
        val req = applyAuth(Request.Builder().url(url).header("Accept", "application/json"), source).build()
        timedClient(RESOLVE_TIMEOUT_MS).newCall(req).execute().use { res ->
            if (res.code == 401 || res.code == 403 || res.code == 429 || res.code >= 500) {
                markFailed(source.id)
                return null
            }
            if (res.code == 404 && bitChordAddonCache[baseKey] == null) {
                val isBitChord = fetchBitChordManifest(timedClient(RESOLVE_TIMEOUT_MS), base, source) != null
                bitChordAddonCache[baseKey] = isBitChord
                if (isBitChord) return resolveBitChordAddon(base, source, track)
                return null
            }
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val streamUrl = json.optString("url").trim()
            val parsedStream = streamUrl.toHttpUrlOrNull() ?: return null
            if (parsedStream.scheme !in setOf("http", "https")) return null

            val returnedDuration = json.optLong("durationSec", 0L)
                .takeIf { it > 0L } ?: json.optLong("duration", 0L).takeIf { it > 0L }
            if (track.duration > 0L && returnedDuration != null && abs(returnedDuration - track.duration) > MAX_LENGTH_GAP_SEC) {
                return null
            }

            val returnedTitle = json.optString("title").trim()
            val returnedArtist = json.optString("artist").trim()
            if (returnedTitle.isNotBlank() && returnedArtist.isNotBlank()) {
                val candidate = Track(
                    id = "source:${source.id}",
                    title = returnedTitle,
                    artist = returnedArtist,
                    duration = returnedDuration ?: track.duration
                )
                if (SearchQueryMatcher.recordingMismatch(track, candidate) != null) return null
            }

            return ResolvedLosslessStream(
                url = streamUrl,
                sourceId = source.id,
                sourceName = source.name,
                format = json.optString("format").ifBlank { "FLAC" },
                bitDepth = json.optInt("bitDepth", 0).takeIf { it > 0 },
                sampleRate = json.optInt("sampleRate", 0).takeIf { it > 0 },
                bitrateKbps = json.optInt("bitrate", 0).takeIf { it > 0 },
                durationSec = returnedDuration,
                headers = parseJsonHeaders(json.optJSONObject("headers"))
            )
        }
    }

    private fun resolveBitChordAddon(base: HttpUrl, source: LosslessSourceConfig, track: Track): ResolvedLosslessStream? {
        val cleanTitle = TitleCleaner.cleanTitle(track.title).ifBlank { track.title }
        val cleanArtist = TitleCleaner.cleanArtist(track.artist)
            .takeIf { it.isNotBlank() && !it.equals("Spotify Artist", ignoreCase = true) }
            .orEmpty()
        val query = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return null

        val http = timedClient(BITCHORD_TIMEOUT_MS)
        val searchUrl = base.newBuilder()
            .addPathSegment("search")
            .addQueryParameter("q", query)
            .build()
        val searchReq = applyAuth(Request.Builder().url(searchUrl).header("Accept", "application/json"), source).build()
        val candidates = http.newCall(searchReq).execute().use { res ->
            if (res.code == 401 || res.code == 403 || res.code == 429 || res.code >= 500) {
                markFailed(source.id)
                return null
            }
            if (!res.isSuccessful) return null
            val root = runCatching { JSONObject(res.body?.string().orEmpty()) }.getOrNull() ?: return null
            val rows = root.optJSONArray("tracks") ?: return null
            data class AddonCandidate(val id: String, val durationSec: Long, val explicitLossless: Boolean, val score: Double)
            (0 until rows.length()).mapNotNull { i ->
                val row = rows.optJSONObject(i) ?: return@mapNotNull null
                val itemId = row.optString("id").trim().takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val format = row.optString("format").trim().lowercase()
                val quality = row.optString("audioQuality").trim().uppercase()
                val explicitLossless = format in LOSSLESS_FORMATS ||
                    (format.isBlank() && (quality.contains("LOSSLESS") || quality.contains("HI_RES")))
                val explicitLossy = (format.isNotBlank() && format !in LOSSLESS_FORMATS) ||
                    (format.isBlank() && quality.isNotBlank() && !quality.contains("LOSSLESS") && !quality.contains("HI_RES"))
                if (explicitLossy) return@mapNotNull null

                val durationSec = row.optLong("duration", 0L)
                if (track.duration > 0L && durationSec > 0L && abs(durationSec - track.duration) > MAX_LENGTH_GAP_SEC) {
                    return@mapNotNull null
                }
                val candidateTrack = Track(
                    id = "bitchord:$itemId",
                    title = row.optString("title"),
                    artist = row.optString("artist"),
                    album = row.optString("album").takeIf { it.isNotBlank() },
                    duration = durationSec
                )
                if (SearchQueryMatcher.recordingMismatch(track, candidateTrack) != null) return@mapNotNull null
                val score = SearchQueryMatcher.scoreTrackCandidate(track, candidateTrack)
                if (score < MIN_BITCHORD_SCORE) return@mapNotNull null
                AddonCandidate(itemId, durationSec, explicitLossless, score)
            }.sortedWith(compareByDescending<AddonCandidate> { it.explicitLossless }.thenByDescending { it.score })
        }

        for (candidate in candidates.take(MAX_BITCHORD_STREAM_ATTEMPTS)) {
            val streamUrl = base.newBuilder()
                .addPathSegment("stream")
                .addPathSegment(candidate.id)
                .build()
            val streamReq = applyAuth(Request.Builder().url(streamUrl).header("Accept", "application/json"), source).build()
            http.newCall(streamReq).execute().use { res ->
                if (res.code == 401 || res.code == 403 || res.code == 429 || res.code >= 500) {
                    markFailed(source.id)
                    return null
                }
                if (!res.isSuccessful) return@use
                val json = runCatching { JSONObject(res.body?.string().orEmpty()) }.getOrNull() ?: return@use
                if (json.optBoolean("encrypted", false)) return@use

                val resolvedUrl = json.optString("url").trim()
                val parsed = resolvedUrl.toHttpUrlOrNull() ?: return@use
                if (parsed.scheme !in setOf("http", "https")) return@use

                val format = json.optString("format").ifBlank { json.optString("codec") }
                    .ifBlank { json.optString("container") }.trim().lowercase()
                val mime = json.optString("mimeType").trim().lowercase()
                val isLosslessStream = format in LOSSLESS_FORMATS ||
                    mime.startsWith("audio/flac") || mime.startsWith("audio/x-flac") ||
                    mime.startsWith("audio/alac") || mime.startsWith("audio/wav") ||
                    mime.startsWith("audio/x-wav") || mime.startsWith("audio/aiff")
                if (!isLosslessStream) return@use

                return ResolvedLosslessStream(
                    url = resolvedUrl,
                    sourceId = source.id,
                    sourceName = source.name,
                    format = format.ifBlank { "flac" }.uppercase(),
                    bitDepth = json.optInt("bitDepth", 0).takeIf { it > 0 },
                    sampleRate = json.optInt("sampleRate", 0).takeIf { it > 0 },
                    bitrateKbps = json.optInt("bitrate", 0).takeIf { it > 0 },
                    durationSec = candidate.durationSec.takeIf { it > 0L },
                    headers = parseJsonHeaders(json.optJSONObject("headers"))
                )
            }
        }
        return null
    }

    private fun parseJsonHeaders(headersObj: JSONObject?): Map<String, String> = buildMap {
        headersObj?.keys()?.forEach { key ->
            val value = headersObj.optString(key)
            if (key.isNotBlank() && value.isNotBlank()) put(key, value)
        }
    }

    private fun resolveOpenSubsonic(base: HttpUrl, source: LosslessSourceConfig, track: Track): ResolvedLosslessStream? {
        if (source.username.isBlank() || source.apiKey.isBlank()) return null
        val cleanTitle = TitleCleaner.cleanTitle(track.title).ifBlank { track.title }
        val cleanArtist = TitleCleaner.cleanArtist(track.artist)
            .takeIf { it.isNotBlank() && !it.equals("Spotify Artist", ignoreCase = true) }
            .orEmpty()
        val query = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return null

        val searchUrl = subsonicBuilder(base, "search3.view", source)
            .addQueryParameter("query", query)
            .addQueryParameter("songCount", "12")
            .addQueryParameter("artistCount", "0")
            .addQueryParameter("albumCount", "0")
            .addQueryParameter("f", "json")
            .build()

        timedClient(RESOLVE_TIMEOUT_MS).newCall(Request.Builder().url(searchUrl).header("Accept", "application/json").build()).execute().use { res ->
            if (res.code == 401 || res.code == 403 || res.code >= 500) {
                markFailed(source.id)
                return null
            }
            if (!res.isSuccessful) return null
            val root = runCatching { JSONObject(res.body?.string().orEmpty()).optJSONObject("subsonic-response") }.getOrNull()
                ?: return null
            if (!root.optString("status").equals("ok", ignoreCase = true)) {
                markFailed(source.id)
                return null
            }
            val songs = root.optJSONObject("searchResult3")?.optJSONArray("song") ?: return null
            data class Candidate(
                val id: String,
                val track: Track,
                val suffix: String,
                val bitDepth: Int?,
                val sampleRate: Int?,
                val bitRate: Int?,
                val score: Double
            )
            val losslessSuffixes = setOf("flac", "alac", "wav", "aiff", "wv", "ape")
            val matches = (0 until songs.length()).mapNotNull { i ->
                val row = songs.optJSONObject(i) ?: return@mapNotNull null
                val songId = row.optString("id").takeIf(String::isNotBlank) ?: return@mapNotNull null
                val durationSec = row.optLong("duration", 0L)
                if (track.duration > 0L && durationSec > 0L && abs(durationSec - track.duration) > MAX_LENGTH_GAP_SEC) {
                    return@mapNotNull null
                }
                val candidateTrack = Track(
                    id = "subsonic:$songId",
                    title = row.optString("title"),
                    artist = row.optString("artist"),
                    album = row.optString("album").takeIf(String::isNotBlank),
                    duration = durationSec
                )
                if (SearchQueryMatcher.recordingMismatch(track, candidateTrack) != null) return@mapNotNull null
                val score = SearchQueryMatcher.scoreTrackCandidate(track, candidateTrack)
                if (score < MIN_OPENSUBSONIC_SCORE) return@mapNotNull null
                Candidate(
                    id = songId,
                    track = candidateTrack,
                    suffix = row.optString("suffix").lowercase(),
                    bitDepth = row.optInt("bitDepth", 0).takeIf { it > 0 },
                    sampleRate = row.optInt("samplingRate", 0).takeIf { it > 0 },
                    bitRate = row.optInt("bitRate", 0).takeIf { it > 0 },
                    score = score
                )
            }
            val best = matches.sortedWith(
                compareByDescending<Candidate> { it.suffix in losslessSuffixes }
                    .thenByDescending { it.bitDepth ?: 0 }
                    .thenByDescending { it.score }
            ).firstOrNull() ?: return null

            val streamUrl = subsonicBuilder(base, "stream.view", source)
                .addQueryParameter("id", best.id)
                .build()
                .toString()

            return ResolvedLosslessStream(
                url = streamUrl,
                sourceId = source.id,
                sourceName = source.name,
                format = best.suffix.ifBlank { "FLAC" }.uppercase(),
                bitDepth = best.bitDepth,
                sampleRate = best.sampleRate,
                bitrateKbps = best.bitRate,
                durationSec = best.track.duration.takeIf { it > 0L }
            )
        }
    }

    private fun testMuzoDirect(base: HttpUrl, config: LosslessSourceConfig): SourceTestResult {
        if (config.apiKey.isBlank()) {
            return SourceTestResult.Failure("Paste your Muzo API key first.")
        }
        val http = timedClient(TEST_TIMEOUT_MS)
        val usageUrl = base.newBuilder()
            .addPathSegments("api/v1/user/usage")
            .build()
        return try {
            val req = Request.Builder()
                .url(usageUrl)
                .header("X-API-Key", config.apiKey)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { res ->
                when {
                    res.isSuccessful -> {
                        val json = runCatching { JSONObject(res.body?.string().orEmpty()) }.getOrNull()
                        val remaining = json?.optInt("remainingToday", -1)?.takeIf { it >= 0 }
                        val limit = json?.optInt("dailyLimit", -1)?.takeIf { it > 0 }
                        val quotaNote = if (remaining != null && limit != null) " ($remaining/$limit daily left)" else ""
                        SourceTestResult.Success("Connected • Muzo FLAC ready$quotaNote", listOf("FLAC"))
                    }
                    res.code == 401 || res.code == 403 ->
                        SourceTestResult.Failure("Invalid Muzo API key. Sign in on data.kouzu.in and copy your key again.")
                    res.code == 429 ->
                        SourceTestResult.Failure("Daily Muzo request limit reached. Try again after quota reset.")
                    else ->
                        SourceTestResult.Failure("Could not verify Muzo key (HTTP ${res.code}).")
                }
            }
        } catch (_: Exception) {
            SourceTestResult.Failure("Could not reach Muzo server. Check your connection.")
        }
    }

    private fun resolveMuzoDirect(base: HttpUrl, source: LosslessSourceConfig, track: Track): ResolvedLosslessStream? {
        if (source.apiKey.isBlank()) return null
        val targetVideoId = track.id.takeIf { isYouTubeVideoId(it) }
            ?: resolveYouTubeVideoId(track.title, track.artist)
            ?: return null

        val resolveUrl = base.newBuilder()
            .addPathSegments("api/v1/stream/lossless")
            .addQueryParameter("id", targetVideoId)
            .build()
        val req = Request.Builder()
            .url(resolveUrl)
            .header("X-API-Key", source.apiKey)
            .header("Accept", "application/json")
            .build()
        timedClient(RESOLVE_TIMEOUT_MS).newCall(req).execute().use { res ->
            if (res.code == 401 || res.code == 403 || res.code == 429 || res.code >= 500) {
                markFailed(source.id)
                return null
            }
            if (!res.isSuccessful) return null
            val json = runCatching { JSONObject(res.body?.string().orEmpty()) }.getOrNull() ?: return null
            val urls = buildList {
                add(json.optString("url"))
                json.optJSONArray("urls")?.let { alternatives ->
                    for (i in 0 until alternatives.length()) add(alternatives.optString(i))
                }
            }.mapNotNull { it.trim().toHttpUrlOrNull() }
                .filter { it.isHttps || (!base.isHttps && it.host == base.host) }
                .distinct().take(3).map { it.toString() }
            val stream = ResolvedLosslessStream(
                url = urls.firstOrNull() ?: return null,
                sourceId = source.id,
                sourceName = source.name.ifBlank { "Muzo Data FLAC" },
                format = json.optString("format").ifBlank { "FLAC" }.uppercase(),
                headers = mapOf("Authorization" to "Bearer ${source.apiKey}"),
                remainingMuzoUrls = urls,
                verifiedMuzoVideoId = targetVideoId.takeIf { track.id == it && json.optString("id") == it }
            )
            return verifyNextMuzoUrl(stream, track)
        }
    }

    suspend fun nextMuzoStream(stream: ResolvedLosslessStream, track: Track): ResolvedLosslessStream? =
        withContext(Dispatchers.IO) { verifyNextMuzoUrl(stream, track) }

    private fun verifyNextMuzoUrl(stream: ResolvedLosslessStream, track: Track): ResolvedLosslessStream? {
        val client = timedClient(RESOLVE_TIMEOUT_MS)
        for ((index, url) in stream.remainingMuzoUrls.withIndex()) {
            val probe = Request.Builder().url(url)
                .header("Authorization", stream.headers.getValue("Authorization"))
                .header("Range", "bytes=0-65535")
                .header("Accept-Encoding", "identity")
                .build()
            val duration = try {
                client.newCall(probe).execute().use { audio ->
                    if (!audio.isSuccessful) return@use null
                    val input = audio.body?.source() ?: return@use null
                    MuzoRecording.verifiedDuration(
                        input, track, exactVideoId = stream.verifiedMuzoVideoId == track.id
                    )
                }
            } catch (_: java.io.IOException) {
                null
            } ?: continue
            return stream.copy(url = url, durationSec = duration, remainingMuzoUrls = stream.remainingMuzoUrls.drop(index + 1))
        }
        return null
    }

    private fun isYouTubeVideoId(id: String): Boolean =
        id.length == 11 && !id.startsWith("sp_") && !id.startsWith("spotify:") &&
            id.all { it.isLetterOrDigit() || it == '_' || it == '-' }

    private fun resolveYouTubeVideoId(title: String, artist: String): String? {
        val cleanTitle = TitleCleaner.cleanTitle(title).ifBlank { title }.trim()
        val cleanArtist = TitleCleaner.cleanArtist(artist)
            .takeIf { it.isNotBlank() && !it.equals("Spotify Artist", ignoreCase = true) }
            .orEmpty()
        val query = listOf(cleanTitle, cleanArtist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return null

        val searchUrl = "https://www.youtube.com/results".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("search_query", query)
            ?.build() ?: return null
        val req = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()
        return runCatching {
            timedClient(RESOLVE_TIMEOUT_MS).newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val html = res.body?.string().orEmpty()
                Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(html)?.groupValues?.get(1)
            }
        }.getOrNull()
    }

    private fun applyAuth(builder: Request.Builder, config: LosslessSourceConfig): Request.Builder {
        if (config.apiKey.isNotBlank()) {
            builder.header("Authorization", "Bearer ${config.apiKey}")
            builder.header("X-API-Key", config.apiKey)
        }
        return builder
    }

    private fun subsonicBuilder(base: HttpUrl, endpoint: String, config: LosslessSourceConfig): HttpUrl.Builder {
        val salt = java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        val token = md5Hex(config.apiKey + salt)
        return base.newBuilder()
            .addPathSegment("rest")
            .addPathSegment(endpoint)
            .addQueryParameter("u", config.username)
            .addQueryParameter("t", token)
            .addQueryParameter("s", salt)
            .addQueryParameter("v", SUBSONIC_VERSION)
            .addQueryParameter("c", SUBSONIC_CLIENT)
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

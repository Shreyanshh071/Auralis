package com.auralis.music.data.network

import android.util.Log
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * High-Speed Direct Audio Stream Resolver.
 * Resolves direct audio streams with ultra-fast failover for pure native background playback in ExoPlayer.
 */
object AudioStreamResolver {

    private const val TAG = "AuralisPlayback"
    private fun diagLog(msg: String) {
        try {
            Log.d(TAG, msg)
        } catch (_: Throwable) {}
        println("[AudioStreamResolver] $msg")
    }

    private val client = OkHttpClient.Builder().proxyAuthenticator(com.auralis.music.data.network.ContentProxy.authenticator)
        .connectTimeout(8000, TimeUnit.MILLISECONDS)
        .readTimeout(8000, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    // Host blacklisting with timestamp (clears after 5 minutes)
    private val blacklistedHosts = ConcurrentHashMap<String, Long>()
    private const val BLACKLIST_DURATION_MS = 5 * 60 * 1000L

    fun blacklistHost(host: String) {
        blacklistedHosts[host] = System.currentTimeMillis()
        try {
            Log.w(TAG, "[Resolver Blacklist] Host blacklisted for 5 min: $host")
        } catch (_: Throwable) {}
    }

    private fun isHostBlacklisted(url: String): Boolean {
        return try {
            val uri = java.net.URI(url)
            val host = uri.host ?: return false
            val time = blacklistedHosts[host] ?: return false
            if (System.currentTimeMillis() - time > BLACKLIST_DURATION_MS) {
                blacklistedHosts.remove(host)
                false
            } else {
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private var isNewPipeInitialized = false

    private data class CachedStream(val url: String, val expiresAtMs: Long)
    private val streamCache = ConcurrentHashMap<String, CachedStream>()
    private val failedNativeExtractions = ConcurrentHashMap<String, Long>()
    private const val NATIVE_FAILURE_RETRY_NS = 5L * 60L * 1_000_000_000L

    internal fun rememberNativeExtractionFailure(videoId: String) {
        failedNativeExtractions[videoId] = System.nanoTime()
    }

    private fun nativeExtractionRecentlyFailed(videoId: String): Boolean {
        val failedAt = failedNativeExtractions[videoId] ?: return false
        if (System.nanoTime() - failedAt < NATIVE_FAILURE_RETRY_NS) return true
        failedNativeExtractions.remove(videoId, failedAt)
        return false
    }

    fun getSongFingerprintKey(title: String, artist: String): String {
        val cleanT = TitleCleaner.cleanTitle(title).lowercase().trim()
        val cleanA = TitleCleaner.cleanArtist(artist).lowercase().trim()
        return if (cleanT.isNotBlank() && cleanA.isNotBlank()) "fp:${cleanA}_${cleanT}" else ""
    }

    private var initialized = false

    // Both the player and the application can start first. Only the first successful
    // setup should populate the caches and schedule background warmup.
    @Synchronized
    fun init(context: android.content.Context) {
        if (initialized) return
        try {
            clearCache()
            matchPreferences = context.getSharedPreferences("auralis_recording_matches_v3", android.content.Context.MODE_PRIVATE)
            matchPreferences?.all?.forEach { (id, value) ->
                if ((id.startsWith("sp_") || id.startsWith("spotify:")) && value is String &&
                    value.matches(Regex("[A-Za-z0-9_-]{11}"))) {
                    matchedVideoIdCache[id] = value
                    val seconds = matchPreferences?.getLong("${id}:duration", 0L) ?: 0L
                    if (seconds > 0L) matchedDurationCache[id] = seconds
                }
            }
            // After the recording matches: its remembered swaps go on top of them.
            AudioVersionPreference.init(context)
            losslessCachePreferences = context.getSharedPreferences("auralis_lossless_cache_v1", android.content.Context.MODE_PRIVATE)
            com.auralis.music.data.datastore.LosslessSourcesManager.init(
                com.auralis.music.util.SharedPreferencesKeyValueStore(
                    context.getSharedPreferences("auralis_lossless_sources", android.content.Context.MODE_PRIVATE)
                )
            )
            NewPipeDownloader.init(context.cacheDir)
            PlayerJsCache.init(context)
            ensureNewPipeInitialized()
            // Asynchronous background warmup so first search/playback doesn't hit cold Rhino JS init
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                try {
                    ensureNewPipeInitialized()
                    PlayerJsCache.ensurePlayerJsLoaded()
                    try {
                        org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=opwZ_PJ-F_E")
                    } catch (_: Throwable) {}
                    InnerTubePlayerResolver.warmUpPoTokens()
                } catch (_: Exception) {}
            }
            initialized = true
        } catch (_: Exception) {}
    }

    fun getCachedStream(videoId: String): String? {
        val cached = streamCache[videoId] ?: return null
        if (System.currentTimeMillis() >= (cached.expiresAtMs - 60_000L)) {
            streamCache.remove(videoId)
            return null
        }
        return cached.url
    }

    fun getCachedStreamByFingerprint(fingerprintKey: String): String? {
        return null
    }

    fun clearCache() {
        streamCache.clear()
        premiumMissCache.clear()
        losslessMissCache.clear()
        // Download retries and cache cleanup expire URLs, not recording matches.
    }

    fun clearLosslessCache(context: android.content.Context?) {
        losslessMissCache.clear()
        losslessPrefs(context)?.edit()?.clear()?.apply()
    }

    fun invalidateStream(videoId: String) {
        // An expired stream URL does not invalidate the verified recording identity.
        val ids = setOfNotNull(videoId, getMatchedVideoId(videoId))
        for (key in streamCache.keys()) {
            if (ids.any { id -> key == id || key.startsWith("${id}_") || key == "LOSSLESS_$id" }) {
                streamCache.remove(key)
            }
        }
        for (id in ids) {
            premiumMissCache.remove(id)
        }
    }

    fun cacheStream(videoId: String, url: String, title: String = "", artist: String = "") {
        val expireParam = Regex("expire=([0-9]+)").find(url)?.groupValues?.get(1)?.toLongOrNull()
        val expiresAtMs = if (expireParam != null) {
            expireParam * 1000L
        } else {
            System.currentTimeMillis() + (4 * 3600 * 1000L)
        }
        val entry = CachedStream(url, expiresAtMs)
        streamCache[videoId] = entry
    }

    fun ensureNewPipeInitialized() {
        if (!isNewPipeInitialized) {
            synchronized(this) {
                if (!isNewPipeInitialized) {
                    try {
                        org.schabi.newpipe.extractor.NewPipe.init(NewPipeDownloader.instance)
                        isNewPipeInitialized = true
                        Log.d(TAG, "[Resolver] NewPipeExtractor initialized successfully")
                    } catch (e: Exception) {
                        Log.e(TAG, "[Resolver] NewPipe init error: ${e.message}")
                    }
                }
            }
        }
    }

    // Owned by shared RecordingMatches (search and lyrics read them on every platform).
    val KNOWN_STUDIO_REPLACEMENTS get() = RecordingMatches.KNOWN_STUDIO_REPLACEMENTS
    val KNOWN_STUDIO_DURATIONS get() = RecordingMatches.KNOWN_STUDIO_DURATIONS

    private val matchedVideoIdCache get() = RecordingMatches.matchedVideoIds
    private val matchedDurationCache get() = RecordingMatches.matchedDurations
    private var matchPreferences: android.content.SharedPreferences? = null
    private var losslessCachePreferences: android.content.SharedPreferences? = null

    fun getMatchedVideoId(id: String): String? = RecordingMatches.getMatchedVideoId(id)

    fun rememberMatchedVideoId(spotifyId: String, youtubeId: String, durationSec: Long = 0L) {
        if ((spotifyId.startsWith("sp_") || spotifyId.startsWith("spotify:")) &&
            youtubeId.isNotBlank() && !youtubeId.startsWith("sp_") && !youtubeId.startsWith("spotify:")) {
            matchedVideoIdCache[spotifyId] = youtubeId
            if (durationSec > 0L) matchedDurationCache[spotifyId] = durationSec
            matchPreferences?.edit()?.putString(spotifyId, youtubeId)?.apply {
                if (durationSec > 0L) putLong("${spotifyId}:duration", durationSec)
            }?.apply()
        }
    }

    fun getEffectiveDurationSec(videoId: String, originalDurationSec: Long): Long =
        RecordingMatches.getEffectiveDurationSec(videoId, originalDurationSec)

    @Volatile
    var isPlaybackResolving: Boolean = false
        private set

    /**
     * The YouTube recording for a Spotify track, matched from the whole track and remembered.
     * Downloads need the album too: it is how an album cut that YouTube Music lists without the
     * song's featured artist is told from a different version.
     */
    suspend fun matchSpotifyRecording(
        track: com.auralis.music.domain.model.Track,
        importer: SpotifyPlaylistImporter = SpotifyPlaylistImporter()
    ): String? {
        getMatchedVideoId(track.id)?.let { return it }
        val recording = importer.matchToYouTube(track) ?: return null
        rememberMatchedVideoId(track.id, recording.id, recording.duration)
        return recording.id
    }

    suspend fun resolvePlaybackVideoId(track: com.auralis.music.domain.model.Track): String? {
        if (track.id.startsWith("unavailable:")) return null
        getMatchedVideoId(track.id)?.let { return it }
        // A music video plays its audio-only release when Settings asks for it (see AudioVersionPreference).
        // Playback never waits for that lookup: an undecided song starts now and is looked up behind it.
        if (!track.id.startsWith("sp_") && !track.id.startsWith("spotify:")) return AudioVersionPreference.decidedAudioVersionFor(track) ?: track.id
        return withContext(Dispatchers.IO) {
            isPlaybackResolving = true
            try {
                val recording = SpotifyPlaylistImporter().matchToYouTube(track) ?: return@withContext null
                rememberMatchedVideoId(track.id, recording.id, recording.duration)
                recording.id
            } finally { isPlaybackResolving = false }
        }
    }

    const val PREMIUM_LOOKUP_TIMEOUT_MS = 6_000L
    private const val PREMIUM_HEAD_START_MS = 2_500L
    private const val LOSSLESS_HEAD_START_MS = 3_500L
    private const val MUZO_HEAD_START_MS = 8_000L
    private const val LOSSLESS_MISS_TTL_MS = 10 * 60 * 1000L

    private val premiumMissCache = ConcurrentHashMap<String, Long>()
    private val losslessMissCache = ConcurrentHashMap<String, Long>()

    private fun isLosslessMiss(missKey: String): Boolean {
        val at = losslessMissCache[missKey] ?: return false
        if (System.currentTimeMillis() - at < LOSSLESS_MISS_TTL_MS) return true
        losslessMissCache.remove(missKey, at)
        return false
    }

    fun prefersPremium(quality: AudioQuality): Boolean =
        YouTubeSession.isSignedIn &&
            !YouTubeSession.isKnownNonPremium &&
            (quality == AudioQuality.HIGH || quality == AudioQuality.AUTO)

    /** An authenticated upgrade for playback, kept apart from the public stream cache keys. */
    suspend fun resolvePremiumPlaybackStream(videoId: String, quality: AudioQuality): String? {
        if (!prefersPremium(quality)) return null
        val target = KNOWN_STUDIO_REPLACEMENTS[videoId] ?: videoId
        val session = YouTubeSession.revision
        val key = "${target}_premium_$session"
        getCachedStream(key)?.let { return it }
        if (premiumMissCache[target] == session) return null
        val outcome = withTimeoutOrNull(PREMIUM_LOOKUP_TIMEOUT_MS) {
            try {
                InnerTubePlayerResolver.resolvePremiumStream(target)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                InnerTubePlayerResolver.PremiumStreamResult.Unavailable
            }
        } ?: return null
        if (session != YouTubeSession.revision || !YouTubeSession.isSignedIn) return null
        return when (outcome) {
            is InnerTubePlayerResolver.PremiumStreamResult.Found -> {
                YouTubeSession.recordPremiumAudioFound()
                cacheStream(key, outcome.url)
                outcome.url
            }
            InnerTubePlayerResolver.PremiumStreamResult.StandardOnly -> {
                premiumMissCache[target] = session
                YouTubeSession.recordStandardOnlyAudio(target)
                null
            }
            InnerTubePlayerResolver.PremiumStreamResult.Unavailable -> null
        }
    }

    private fun isMeteredConnection(context: android.content.Context?): Boolean {
        if (context == null) return false
        return try {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return cm.isActiveNetworkMetered
            !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun resolveAudioStream(
        videoId: String,
        title: String = "",
        artist: String = "",
        quality: com.auralis.music.domain.model.AudioQuality = com.auralis.music.domain.model.AudioQuality.AUTO,
        context: android.content.Context? = null,
        duration: Long = 0L,
        // Playback skips a recent failure because its web engine can take over; downloads have no such fallback.
        retryFailedExtraction: Boolean = false,
        allowLossless: Boolean = true,
        premiumRecordingId: String? = null,
        allowJioSaavn: Boolean = true,
        preparingBackup: Boolean = false,
        onLosslessLookup: ((Boolean) -> Unit)? = null
    ): String? = withContext(Dispatchers.IO) {
        if (videoId.startsWith("unavailable:")) return@withContext null
        val effectiveTargetId = KNOWN_STUDIO_REPLACEMENTS[videoId] ?: videoId
        if (effectiveTargetId != videoId) {
            diagLog("[Diag-Resolver] Redirecting bloated video ID $videoId -> authentic studio audio ID $effectiveTargetId for '$title'")
            matchedVideoIdCache[videoId] = effectiveTargetId
        }
        val t0Resolve = System.currentTimeMillis()
        val cacheKey = "${effectiveTargetId}_${quality.name}"
        val mappedId = matchedVideoIdCache[effectiveTargetId] ?: matchedVideoIdCache[videoId]
        val actualTargetId = if (!mappedId.isNullOrBlank() && !mappedId.startsWith("sp_") && !mappedId.startsWith("spotify:")) mappedId else effectiveTargetId
        val canUseLossless = allowLossless &&
            quality != com.auralis.music.domain.model.AudioQuality.LOW && canRequestLossless(context, title)
        if (allowLossless && quality != com.auralis.music.domain.model.AudioQuality.LOW) {
            completeLosslessStream(context, videoId, effectiveTargetId)?.let { cached ->
                com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, cached)
                return@withContext cached.url
            }
            if (canUseLossless) {
                cachedMuzoStream(context, actualTargetId)?.let { cached ->
                    com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, cached)
                    diagLog("[Diag-Resolver] Reusing saved Muzo stream for '$title'")
                    return@withContext cached.url
                }
                getCachedStream("LOSSLESS_$effectiveTargetId")?.let { cached ->
                    readPersistedLossless(context, effectiveTargetId, videoId)?.takeIf { it.url == cached }?.let {
                        com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, it)
                        return@withContext cached
                    }
                }
            }
        }

        val session = YouTubeSession.revision
        val premiumTarget = premiumRecordingId?.let { KNOWN_STUDIO_REPLACEMENTS[it] ?: it }
        val shouldAttemptPremium = premiumTarget != null && prefersPremium(quality) &&
            premiumMissCache[premiumTarget] != session
        if (premiumTarget != null && prefersPremium(quality)) {
            getCachedStream("${premiumTarget}_premium_$session")?.let { cachedPremium ->
                if (!canUseLossless) {
                    if (!preparingBackup) com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, null)
                    return@withContext cachedPremium
                }
            }
        }

        val losslessMissKey = "${com.auralis.music.data.datastore.LosslessSourcesManager.settings.value.hashCode()}:$actualTargetId"
        val shouldAttemptLossless = canUseLossless && !isLosslessMiss(losslessMissKey)

        // 1. Memory Cache Check by exact or mapped video ID
        val memCached = getCachedStream(cacheKey) ?: getCachedStream(effectiveTargetId) ?: getCachedStream(videoId)
            ?: if (!mappedId.isNullOrBlank()) {
                (getCachedStream("${mappedId}_${quality.name}") ?: getCachedStream(mappedId))?.also { mappedUrl ->
                    cacheStream(effectiveTargetId, mappedUrl)
                    cacheStream(videoId, mappedUrl)
                }
            } else null

        if (!memCached.isNullOrBlank() && !shouldAttemptLossless && !shouldAttemptPremium) {
            if (!preparingBackup) com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, null)
            diagLog("[Diag-Resolver] Memory Cache HIT for $effectiveTargetId ('$title') [$quality] - 0ms")
            return@withContext memCached
        }

        isPlaybackResolving = true
        try {
            diagLog("[Diag-Resolver] Starting stream resolution for '$title' ($effectiveTargetId)")

            suspend fun resolveNonLossless(): String? {
                if (!shouldAttemptPremium) {
                    return memCached ?: resolveStandardAudioStream(
                        videoId, effectiveTargetId, actualTargetId, title, artist, quality,
                        context, duration, retryFailedExtraction, cacheKey, t0Resolve, allowJioSaavn
                    )
                }
                return coroutineScope {
                    val premiumJob = async { resolvePremiumPlaybackStream(premiumRecordingId!!, quality) }
                    val standardJob = async {
                        memCached ?: resolveStandardAudioStream(
                            videoId, effectiveTargetId, actualTargetId, title, artist, quality,
                            context, duration, retryFailedExtraction, cacheKey, t0Resolve, allowJioSaavn
                        )
                    }
                    awaitWithHeadStart(PREMIUM_HEAD_START_MS, premiumJob, standardJob).second
                }
            }

            if (shouldAttemptLossless) {
                val (wonLossless, resolvedUrl) = coroutineScope {
                    val losslessJob = async {
                        onLosslessLookup?.invoke(true)
                        try {
                            resolveLosslessSource(context, videoId, actualTargetId, title, artist, duration)?.also {
                                com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, it)
                            }?.url ?: run {
                                losslessMissCache[losslessMissKey] = System.currentTimeMillis()
                                null
                            }
                        } finally {
                            onLosslessLookup?.invoke(false)
                        }
                    }
                    val fallbackJob = async { resolveNonLossless() }
                    awaitWithHeadStart(losslessHeadStartMs(), losslessJob, fallbackJob)
                }
                if (!wonLossless) {
                    com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, null)
                }
                diagLog("[Diag-Resolver] ${if (wonLossless) "Selected lossless" else "Lossless unavailable; using fallback"} for '$title'")
                return@withContext resolvedUrl
            }

            if (!preparingBackup) com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(videoId, null)
            return@withContext resolveNonLossless()
        } finally {
            isPlaybackResolving = false
        }
    }

    private suspend fun <T : Any> awaitWithHeadStart(
        headStartMs: Long,
        primary: kotlinx.coroutines.Deferred<T?>,
        fallback: kotlinx.coroutines.Deferred<T?>
    ): Pair<Boolean, T?> {
        val preferred = withTimeoutOrNull(headStartMs) { primary.await() }
        if (preferred != null) {
            fallback.cancel()
            return true to preferred
        }
        if (primary.isCompleted) {
            return false to fallback.await()
        }
        return select {
            primary.onAwait { res ->
                if (res != null) {
                    fallback.cancel()
                    true to res
                } else {
                    false to fallback.await()
                }
            }
            fallback.onAwait { fb ->
                if (fb != null) {
                    primary.cancel()
                    false to fb
                } else {
                    val res = primary.await()
                    (res != null) to res
                }
            }
        }
    }

    internal suspend fun resolveJioSaavn320(track: Track): String? {
        val key = "${track.id}_saavn320|${track.title}|${track.artist}|${track.album.orEmpty()}|${track.duration}"
        getCachedStream(key)?.takeUnless(::isHostBlacklisted)?.let { return it }
        return try {
            // Search and song details may each take up to 2.5 s.
            withTimeoutOrNull(5_000L) { JioSaavnAudio.find320(track) }
                ?.takeUnless(::isHostBlacklisted)
                ?.also {
                    cacheStream(key, it)
                    diagLog("[Diag-Resolver] Matched JioSaavn 320kbps for '${track.title}'")
                }
        } catch (_: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "[Resolver] JioSaavn notice: ${e.message}")
            null
        }
    }

    private suspend fun resolveStandardAudioStream(
        videoId: String,
        effectiveTargetId: String,
        actualTargetId: String,
        title: String,
        artist: String,
        quality: AudioQuality,
        context: android.content.Context?,
        duration: Long,
        retryFailedExtraction: Boolean,
        cacheKey: String,
        t0Resolve: Long,
        allowJioSaavn: Boolean
    ): String? {
        val isSpotifyId = actualTargetId.startsWith("sp_") || actualTargetId.startsWith("spotify:")

        // 0. High quality means JioSaavn's 320kbps copy of the same recording; any miss carries on to YouTube.
        val target = Track(id = videoId, title = title, artist = artist, duration = duration)
        if (allowJioSaavn && JioSaavnAudio.canVerify320(target, quality)) {
            resolveJioSaavn320(target)?.let { return it }
        }

        // 1. Tier 1: Native Stream Extractor for exact YouTube ID
        if (!isSpotifyId) {
            if (!retryFailedExtraction && nativeExtractionRecentlyFailed(actualTargetId)) {
                diagLog("[Diag-Resolver] Recent native extraction failure for $actualTargetId; using YouTubeEngine without retry delay")
                return null
            }
            try {
                val tNpStart = System.currentTimeMillis()
                ensureNewPipeInitialized()
                val nativeStream = NewPipeDownloader.withRequestBudget(6000L) {
                    val streamExtractor = org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$actualTargetId")
                    streamExtractor.fetchPage()
                    val audioStreams = streamExtractor.audioStreams ?: emptyList()
                    val selectedAudio = selectStreamForQuality(audioStreams, quality, context)
                    selectedAudio?.content
                }
                val npMs = System.currentTimeMillis() - tNpStart
                if (!nativeStream.isNullOrBlank()) {
                    val totalMs = System.currentTimeMillis() - t0Resolve
                    diagLog("[Diag-Resolver] WINNER: Native Stream Extractor for $actualTargetId ('$title') in ${totalMs}ms [$quality, extraction took ${npMs}ms]")
                    cacheStream(cacheKey, nativeStream)
                    cacheStream(actualTargetId, nativeStream)
                    cacheStream(effectiveTargetId, nativeStream)
                    cacheStream(videoId, nativeStream)
                    return nativeStream
                } else {
                    rememberNativeExtractionFailure(actualTargetId)
                    diagLog("[Diag-Resolver] Native Extractor returned no stream for $actualTargetId ('$title') in ${npMs}ms; returning null for YouTubeEngine fallback")
                    return null
                }
            } catch (e: Throwable) {
                // Throwable: a missing platform API in the extractor is an Error, and the web engine can still play.
                if (e is kotlinx.coroutines.CancellationException) throw e
                rememberNativeExtractionFailure(actualTargetId)
                diagLog("[Diag-Resolver] Native Extractor exception for $actualTargetId ('$title'): ${e.javaClass.simpleName} - ${e.message}; returning null for YouTubeEngine fallback")
                return null
            }
        } else {
            diagLog("[Diag-Resolver] Spotify Track ID detected ($effectiveTargetId) - resolving official YouTube release")
            val altStream = withTimeoutOrNull(11500L) {
                resolveNonRestrictedAlternative(title, artist, effectiveTargetId, quality, context, duration)
            }
            if (!altStream.isNullOrBlank()) {
                val totalMs = System.currentTimeMillis() - t0Resolve
                diagLog("[Diag-Resolver] WINNER: Alternative Track for Spotify $effectiveTargetId ('$title') in ${totalMs}ms [$quality]")
                cacheStream(cacheKey, altStream)
                cacheStream(effectiveTargetId, altStream)
                cacheStream(videoId, altStream)
                return altStream
            }
            return null
        }
    }

    suspend fun resolveNonRestrictedAlternative(
        title: String,
        artist: String,
        originalVideoId: String,
        quality: com.auralis.music.domain.model.AudioQuality = com.auralis.music.domain.model.AudioQuality.AUTO,
        context: android.content.Context? = null,
        duration: Long = 0L
    ): String? {
        if (originalVideoId.startsWith("unavailable:") || title.isBlank()) return null
        return try {
            val cleanedTitle = TitleCleaner.cleanTitle(title)
            val cleanCoreTitle = cleanedTitle
                .replace(Regex("""(?i)\s*-\s*\d{4}\s*remaster(ed)?.*"""), "")
                .replace(Regex("""(?i)\s*-\s*remaster(ed)?.*"""), "")
                .replace(Regex("""(?i)\s*-\s*deluxe\s*(edition|version)?.*"""), "")
                .replace(Regex("""(?i)\s*\([^)]*remaster(ed)?[^)]*\)"""), "")
                .replace(Regex("""(?i)\s*\([^)]*deluxe[^)]*\)"""), "")
                .replace(Regex("""\(.*\)|\[.*\]|(?i)- (from|original|remix|audio).*"""), "")
                .trim()
            val cleanedArtist = TitleCleaner.cleanArtist(artist)
            val primaryArtist = if (cleanedArtist.isNotBlank() && !cleanedArtist.equals("Spotify Artist", ignoreCase = true)) {
                cleanedArtist.split(Regex("[,&/]|\\b(feat|ft|with)\\b", RegexOption.IGNORE_CASE)).firstOrNull()?.trim() ?: cleanedArtist
            } else ""
            val primaryQuery = if (primaryArtist.isNotBlank() && !cleanCoreTitle.contains(primaryArtist, ignoreCase = true)) {
                "$cleanCoreTitle $primaryArtist"
            } else {
                cleanCoreTitle
            }
            val searchClient = InnerTubeClient()
            val isSpotifyImport = originalVideoId.startsWith("sp_") || originalVideoId.startsWith("spotify:")
            val songs = if (isSpotifyImport) emptyList() else
                searchClient.search(primaryQuery, InnerTubeClient.FILTER_SONGS).songs
            var allCandidates = songs.distinctBy { it.id }

            val dummyTarget = com.auralis.music.domain.model.Track(
                id = originalVideoId,
                title = title,
                artist = if (artist.equals("Spotify Artist", ignoreCase = true)) "" else artist,
                duration = duration
            )

            fun ranked(candidates: List<com.auralis.music.domain.model.Track>) = candidates
                .filter { it.id != originalVideoId && isSameSongTitle(title, it.title) }
                .mapNotNull { cand ->
                    val score = com.auralis.music.domain.search.SearchQueryMatcher.scoreTrackCandidate(dummyTarget, cand)
                    if (score >= 40.0) cand to score else null
                }
                .sortedByDescending { it.second }
                .map { it.first }
            var scoredCandidates = ranked(allCandidates)
            if (scoredCandidates.isEmpty() && !isSpotifyImport) {
                // Some releases are absent from YouTube Music's Songs filter but have
                // an exact recording in general search. Keep the same version gates.
                allCandidates = (allCandidates + searchClient.search(primaryQuery).songs).distinctBy { it.id }
                scoredCandidates = ranked(allCandidates)
            }

            // No fallback to an unscored candidate: playing some other version desyncs lyrics.
            // The one exception is the same song whose lengths differ only by rounding.
            val bestCandidate = if (isSpotifyImport) {
                // Use the same artist/title fallback queries and recording gates as import.
                // The previous foreground shortcut missed releases credited to co-singers.
                SpotifyPlaylistImporter(innerTubeClient = searchClient).matchToYouTube(dummyTarget)
            } else scoredCandidates.firstOrNull()
                ?: allCandidates.firstOrNull {
                    it.id != originalVideoId &&
                        com.auralis.music.domain.search.SearchQueryMatcher.isRoundingOnlyLengthGap(dummyTarget, it)
                }

            if (bestCandidate == null) {
                diagLog("[Diag-Resolver] No match found for track '$title' by '$artist'")
                return null
            }

            // Register the selected source so the web player can use it if extraction fails.
            // A YouTube id plays as itself: mapping it to a stand-in would reroute its playback
            // and lyrics after a single failed download.
            if (isSpotifyImport) {
                matchedVideoIdCache[originalVideoId] = bestCandidate.id
                rememberMatchedVideoId(originalVideoId, bestCandidate.id, bestCandidate.duration)
            }
            if (nativeExtractionRecentlyFailed(bestCandidate.id)) return null
            ensureNewPipeInitialized()
            val candidatesToTry = (listOf(bestCandidate) + scoredCandidates.filter { it.id != bestCandidate.id }).take(2)
            for ((index, candidate) in candidatesToTry.withIndex()) {
                try {
                    val streamUrl = NewPipeDownloader.withRequestBudget(if (index == 0) 4500L else 2200L) {
                        val streamExtractor = org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=${candidate.id}")
                        streamExtractor.fetchPage()
                        val audioStreams = streamExtractor.audioStreams ?: emptyList()
                        val selectedAudio = selectStreamForQuality(audioStreams, quality, context)
                        selectedAudio?.content
                    }
                    if (!streamUrl.isNullOrBlank()) {
                        diagLog("[Diag-Resolver] Resolved alternative via NewPipe for '$title' by '$artist' -> ${candidate.id} ('${candidate.title}' by '${candidate.artist}') [$quality]")
                        val cacheKey = "${candidate.id}_${quality.name}"
                        cacheStream(cacheKey, streamUrl)
                        cacheStream(candidate.id, streamUrl)
                        if (isSpotifyImport) {
                            matchedVideoIdCache[originalVideoId] = candidate.id
                            rememberMatchedVideoId(originalVideoId, candidate.id, candidate.duration)
                            cacheStream(originalVideoId, streamUrl)
                        }
                        return streamUrl
                    }
                } catch (e: Throwable) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    rememberNativeExtractionFailure(candidate.id)
                    diagLog("[Diag-Resolver] Candidate ${candidate.id} ('${candidate.title}') failed: ${e.message}; trying next candidate...")
                }
            }

            null
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            diagLog("[Diag-Resolver] Alternative search failed: ${e.message}")
            null
        }
    }


    /** Film tags don't name the song: `Piya Milenge (From "Raanjhanaa")` is not `Raanjhanaa`. */
    internal fun isSameSongTitle(target: String, candidate: String): Boolean {
        fun core(title: String): String {
            val full = com.auralis.music.domain.search.SearchQueryMatcher.normalize(title)
            val bare = TitleCleaner.cleanTitle(title).replace(Regex("""\(.*\)|\[.*\]|(?i)\s-\s.*"""), "")
            return com.auralis.music.domain.search.SearchQueryMatcher.normalize(bare).ifBlank { full }
        }
        return core(target) == core(candidate)
    }

    /**
     * Selects optimal AudioStream according to the user's AudioQuality preference.
     */
    fun selectStreamForQuality(
        audioStreams: List<org.schabi.newpipe.extractor.stream.AudioStream>,
        quality: com.auralis.music.domain.model.AudioQuality,
        context: android.content.Context? = null
    ): org.schabi.newpipe.extractor.stream.AudioStream? {
        val playable = audioStreams.filter { !it.content.isNullOrBlank() && !isHostBlacklisted(it.content) }
        if (playable.isEmpty()) return null

        // Auto-dubbed and audio-description tracks share the itags of the original,
        // so max-bitrate alone can land on another language. Keep the original track
        // (or untyped, single-track videos) whenever one exists.
        val originalTrack = playable.filter {
            it.audioTrackType == null || it.audioTrackType == org.schabi.newpipe.extractor.stream.AudioTrackType.ORIGINAL
        }
        val validStreams = originalTrack.ifEmpty { playable }

        val selected = when (quality) {
            com.auralis.music.domain.model.AudioQuality.LOW -> {
                // Minimum bitrate for mobile data saving (~48-64 kbps Opus/AAC)
                validStreams.minByOrNull { streamKbps(it) }
            }
            com.auralis.music.domain.model.AudioQuality.STANDARD -> {
                // Target ~128 kbps (AAC itag 140)
                validStreams.minByOrNull { kotlin.math.abs(streamKbps(it) - 128) }
            }
            // AUTO takes the best free stream on any network: Opus 251 (~160 kbps)
            // when YouTube serves it, else AAC 140.
            com.auralis.music.domain.model.AudioQuality.HIGH,
            com.auralis.music.domain.model.AudioQuality.AUTO -> {
                validStreams.maxByOrNull { streamKbps(it) }
            }
        } ?: validStreams.firstOrNull()

        selected?.let {
            diagLog(
                "[Diag-Quality] [$quality] itag=${it.itag} codec=${it.codec} ${streamKbps(it)}kbps " +
                    "track=${it.audioTrackType ?: "default"} (of ${audioStreams.size} streams, " +
                    "itags=${validStreams.map { s -> s.itag }})"
            )
        }
        return selected
    }

    /** NewPipe's averageBitrate is kbps; fall back to the DASH bitrate (bps) when it's unknown. */
    private fun streamKbps(stream: org.schabi.newpipe.extractor.stream.AudioStream): Int =
        stream.averageBitrate.takeIf { it > 0 } ?: (stream.bitrate / 1000)

    internal fun losslessHeadStartMs(): Long =
        if (com.auralis.music.data.datastore.LosslessSourcesManager.settings.value.sources.any {
                it.enabled && it.kind == com.auralis.music.domain.model.LosslessSourceKind.MUZO_DIRECT && it.apiKey.isNotBlank()
            }) MUZO_HEAD_START_MS else LOSSLESS_HEAD_START_MS

    internal fun canRequestLossless(context: android.content.Context?, title: String): Boolean {
        val settings = com.auralis.music.data.datastore.LosslessSourcesManager.settings.value
        return title.isNotBlank() && settings.enabled && settings.sources.any { it.enabled } &&
            (!settings.wifiOnly || !isMeteredConnection(context))
    }

    internal suspend fun resolveLosslessSource(
        context: android.content.Context?, trackId: String, recordingId: String?,
        title: String, artist: String, duration: Long
    ): com.auralis.music.domain.model.ResolvedLosslessStream? {
        if (!canRequestLossless(context, title)) return null
        val target = KNOWN_STUDIO_REPLACEMENTS[trackId] ?: trackId
        cachedMuzoStream(context, recordingId ?: target)?.let { return it }
        return try {
            LosslessSourceResolver.default.resolve(
                com.auralis.music.domain.model.Track(id = recordingId ?: target, title = title, artist = artist, duration = duration),
                com.auralis.music.data.datastore.LosslessSourcesManager.settings.value.sources
            )?.also {
                NetworkClientProvider.registerStreamHeaders(it.url, it.headers)
                persistLosslessStream(context, it, trackId, target, recordingId ?: target)
                cacheStream("LOSSLESS_$target", it.url)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "[Resolver] Lossless source lookup failed: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun losslessIds(vararg trackIds: String): List<String> = trackIds.flatMap { id ->
        val target = KNOWN_STUDIO_REPLACEMENTS[id] ?: id
        listOfNotNull(id, target, getMatchedVideoId(target), getMatchedVideoId(id))
    }.distinct()

    /** Muzo CDN URLs are reusable, unlike signed YouTube URLs. Restore authorization from the
     * current source configuration rather than storing credentials alongside the cached URL. */
    private fun cachedMuzoStream(
        context: android.content.Context?, recordingId: String
    ): com.auralis.music.domain.model.ResolvedLosslessStream? {
        val settings = com.auralis.music.data.datastore.LosslessSourcesManager.settings.value
        if (!settings.enabled) return null
        val sources = settings.sources.filter {
            it.enabled && it.kind == com.auralis.music.domain.model.LosslessSourceKind.MUZO_DIRECT && it.apiKey.isNotBlank()
        }
        val cached = readPersistedLossless(context, recordingId) ?: return null
        val source = sources.firstOrNull { it.id == cached.sourceId } ?: return null
        return cached.copy(headers = mapOf("Authorization" to "Bearer ${source.apiKey}")).also {
            NetworkClientProvider.registerStreamHeaders(it.url, it.headers)
            cacheStream("LOSSLESS_$recordingId", it.url)
        }
    }

    /** A CDN rejection invalidates only that saved URL. Fully cached audio needs no new lookup. */
    internal fun invalidateUnavailableMuzoStream(
        context: android.content.Context?, trackId: String, url: String?, httpCode: Int?
    ) {
        if (url == null || httpCode !in listOf(401, 403, 404, 410)) return
        val app = context?.applicationContext ?: return
        val prefs = losslessPrefs(app) ?: return
        val sourceIds = com.auralis.music.data.datastore.LosslessSourcesManager.settings.value.sources
            .filter { it.kind == com.auralis.music.domain.model.LosslessSourceKind.MUZO_DIRECT }.map { it.id }.toSet()
        val aliases = prefs.all.keys.filter { id ->
            readPersistedLossless(app, id)?.let { it.url == url && it.sourceId in sourceIds } == true
        }
        if (aliases.isEmpty() || completeLosslessKey(app, url, trackId, *aliases.toTypedArray()) != null) return
        val editor = prefs.edit()
        aliases.forEach { id ->
            editor.remove(id)
            streamCache.remove("LOSSLESS_$id")
        }
        editor.apply()
        losslessMissCache.clear()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    internal fun completeLosslessKey(context: android.content.Context, url: String, vararg trackIds: String): String? =
        losslessIds(*trackIds).asSequence()
            .map { com.auralis.music.data.service.SongCache.keyFor(it, url) }
            .firstOrNull { com.auralis.music.data.service.SongCache.hasCompleteTrack(context, it) }

    internal fun completeLosslessStream(
        context: android.content.Context?, vararg trackIds: String
    ): com.auralis.music.domain.model.ResolvedLosslessStream? {
        val app = context?.applicationContext ?: return null
        if (!com.auralis.music.data.datastore.LosslessSourcesManager.settings.value.enabled) return null
        return losslessIds(*trackIds).asSequence()
            .mapNotNull { readPersistedLossless(app, it) }
            .distinctBy { it.url }
            .firstOrNull { completeLosslessKey(app, it.url, *trackIds) != null }
    }

    private fun losslessPrefs(context: android.content.Context?): android.content.SharedPreferences? {
        val app = context?.applicationContext ?: return losslessCachePreferences
        return app.getSharedPreferences("auralis_lossless_cache_v1", android.content.Context.MODE_PRIVATE)
    }

    private fun persistLosslessStream(
        context: android.content.Context?,
        stream: com.auralis.music.domain.model.ResolvedLosslessStream,
        vararg ids: String?
    ) {
        val prefs = losslessPrefs(context) ?: return
        val encoded = runCatching {
            org.json.JSONObject().apply {
                put("url", stream.url)
                put("sourceId", stream.sourceId)
                put("sourceName", stream.sourceName)
                put("cacheVersion", 2)
                put("format", stream.format)
                stream.bitDepth?.let { put("bitDepth", it) }
                stream.sampleRate?.let { put("sampleRate", it) }
                stream.bitrateKbps?.let { put("bitrateKbps", it) }
                stream.durationSec?.let { put("durationSec", it) }
            }.toString()
        }.getOrNull() ?: return
        val editor = prefs.edit()
        ids.filterNotNull().filter { it.isNotBlank() }.distinct().forEach { id ->
            editor.putString(id, encoded)
        }
        editor.apply()
    }

    private fun readPersistedLossless(
        context: android.content.Context?,
        vararg ids: String?
    ): com.auralis.music.domain.model.ResolvedLosslessStream? {
        val prefs = losslessPrefs(context) ?: return null
        for (id in ids) {
            if (id.isNullOrBlank()) continue
            val raw = prefs.getString(id, null) ?: continue
            val decoded = runCatching {
                val obj = org.json.JSONObject(raw)
                val url = obj.optString("url").trim()
                if (url.isBlank()) return@runCatching null
                // Older Muzo entries could point to an entirely different recording.
                if (obj.optInt("cacheVersion") < 2) {
                    val source = com.auralis.music.data.datastore.LosslessSourcesManager.settings.value.sources
                        .firstOrNull { it.id == obj.optString("sourceId") }
                    if (source?.kind == com.auralis.music.domain.model.LosslessSourceKind.MUZO_DIRECT ||
                        obj.optString("sourceName").startsWith("Muzo", ignoreCase = true)
                    ) return@runCatching null
                }
                com.auralis.music.domain.model.ResolvedLosslessStream(
                    url = url,
                    sourceId = obj.optString("sourceId"),
                    sourceName = obj.optString("sourceName"),
                    format = obj.optString("format", "FLAC").ifBlank { "FLAC" },
                    bitDepth = if (obj.has("bitDepth")) obj.optInt("bitDepth").takeIf { it > 0 } else null,
                    sampleRate = if (obj.has("sampleRate")) obj.optInt("sampleRate").takeIf { it > 0 } else null,
                    bitrateKbps = if (obj.has("bitrateKbps")) obj.optInt("bitrateKbps").takeIf { it > 0 } else null,
                    durationSec = if (obj.has("durationSec")) obj.optLong("durationSec").takeIf { it > 0L } else null
                )
            }.getOrNull()
            if (decoded != null) return decoded
        }
        return null
    }
}

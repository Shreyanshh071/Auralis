package com.auralis.music.data.download

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.auralis.music.data.network.AudioStreamResolver
import com.auralis.music.data.service.SongCache
import com.auralis.music.ui.components.AppPillManager
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import com.auralis.music.data.datastore.DownloadMetadataDataStore
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * High-performance Offline Download Manager for Auralis Music.
 * Handles audio downloading, file caching, persistent metadata storage, and instant offline playback.
 */
object AuralisDownloadManager {

    private const val TAG = "AuralisDownload"
    private const val MAX_DOWNLOAD_ATTEMPTS = 3
    private val FULL_CONTENT_RANGE = Regex("bytes 0-(\\d+)/(\\d+)")
    /** YouTube only serves this video to a signed-in, age-verified account. */
    const val AGE_RESTRICTED_ERROR = "Age-restricted on YouTube. Sign in to YouTube in Profile to download it"
    /** Signed in, but no YouTube client handed over a downloadable stream. */
    const val AGE_RESTRICTED_ACCOUNT_ERROR = "Age-restricted on YouTube. Couldn't download it even with your YouTube sign-in"

    /** YouTube says the video itself is gone, so retrying can't help. */
    const val NOT_ON_YOUTUBE_ERROR = "Not available on YouTube"
    /** The search finished without finding this recording. It can be a bad moment, so it gets its retries. */
    const val NO_YOUTUBE_MATCH_ERROR = "This version isn't on YouTube"

    fun isAgeRestrictedError(error: String?) = error == AGE_RESTRICTED_ERROR || error == AGE_RESTRICTED_ACCOUNT_ERROR
    fun isNotOnYouTubeError(error: String?) = error == NOT_ON_YOUTUBE_ERROR || error == NO_YOUTUBE_MATCH_ERROR
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var appContext: Context? = null

    private val httpClient = OkHttpClient.Builder().proxyAuthenticator(com.auralis.music.data.network.ContentProxy.authenticator)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val _downloadedTracks = MutableStateFlow<List<Track>>(emptyList())
    val downloadedTracks: StateFlow<List<Track>> = _downloadedTracks.asStateFlow()

    private val _downloadedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedTrackIds: StateFlow<Set<String>> = _downloadedTrackIds.asStateFlow()

    private val _individualDownloadIds = MutableStateFlow<Set<String>>(emptySet())
    val individualDownloadIds: StateFlow<Set<String>> = _individualDownloadIds.asStateFlow()
    private val _downloadedLyricsChoices = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val downloadedLyricsChoices: StateFlow<Map<String, Boolean>> = _downloadedLyricsChoices.asStateFlow()
    private val _downloadedCoverChoices = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val downloadedCoverChoices: StateFlow<Map<String, Boolean>> = _downloadedCoverChoices.asStateFlow()

    private val _activeDownloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, Float>> = _activeDownloads.asStateFlow()

    private val _activeTrackDetails = MutableStateFlow<Map<String, Track>>(emptyMap())
    val activeTrackDetails = _activeTrackDetails.asStateFlow()

    private val jobsLock = Any()
    private val activeDownloadJobs = mutableMapOf<String, Deferred<TrackDownloadResult>>()
    private val playlistJobs = mutableMapOf<String, Deferred<PlaylistDownloadState>>()
    private val blockedIds = mutableSetOf<String>()
    private var clearingDownloads = false
    private val transferSlots = Semaphore(2)
    // Download-only cooldown; playback and the saved lossless preference are untouched.
    @Volatile private var slowLosslessUntilMs = 0L
    private val initialized = CompletableDeferred<Unit>()
    @Volatile private var store: DownloadStore? = null
    private val _playlistDownloads = MutableStateFlow<Map<String, PlaylistDownloadState>>(emptyMap())
    val playlistDownloads = _playlistDownloads.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        scope.launch {
            try {
                val loadedStore = DownloadStore(context.applicationContext.filesDir)
                synchronized(loadedStore) {
                    val tracks = loadedStore.load()
                    store = loadedStore
                    publishDownloads(tracks)
                }
                initialized.complete(Unit)
                Log.d(TAG, "Loaded ${_downloadedTracks.value.size} verified offline tracks")
            } catch (e: Exception) {
                Log.e(TAG, "Error loading saved downloads: ${e.message}", e)
                initialized.completeExceptionally(e)
            }
        }
    }

    private fun getDownloadsDir(): File {
        val ctx = checkNotNull(appContext) { "AuralisDownloadManager not initialized" }
        val dir = File(ctx.filesDir, "audio_downloads")
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create audio download directory" }
        return dir
    }

    private fun publishDownloads(tracks: List<Track>) {
        _individualDownloadIds.value = store?.individualTrackIds().orEmpty()
        _downloadedLyricsChoices.value = store?.downloadLyricsChoices().orEmpty()
        val covers = store?.downloadCoverChoices().orEmpty()
        _downloadedCoverChoices.value = covers
        _downloadedTracks.value = tracks.map { DownloadArtworkPolicy.display(it, covers[it.id]) }
        _downloadedTrackIds.value = tracks.map { it.id }.toSet()
    }

    fun getDownloadedFile(trackId: String): File? = store?.downloadedFile(trackId)

    internal fun recordDownloadLyricsChoice(trackId: String, requested: Boolean) {
        val downloadStore = store ?: return
        synchronized(downloadStore) {
            publishDownloads(downloadStore.recordLyricsChoice(trackId, requested))
        }
    }

    fun useCachedLyricsOnly(trackId: String): Boolean =
        _downloadedLyricsChoices.value[trackId] == false && isDownloaded(trackId)

    fun getDownloadedArtworkFile(trackId: String): File? =
        if (isDownloadedCoverHidden(trackId)) null else store?.artworkFile(trackId)?.takeIf { it.exists() && it.length() > 500 }

    fun isDownloadedCoverHidden(trackId: String?): Boolean =
        trackId != null && _downloadedCoverChoices.value[trackId] == false

    internal fun recordDownloadCoverChoice(trackId: String, requested: Boolean) {
        val downloadStore = store ?: return
        synchronized(downloadStore) { publishDownloads(downloadStore.recordCoverChoice(trackId, requested)) }
    }

    fun artworkForPlayback(trackId: String?, remoteArtwork: String?): String? =
        if (isDownloadedCoverHidden(trackId) || remoteArtwork == DownloadArtworkPolicy.HIDDEN) null
        else trackId?.let(::getDownloadedArtworkFile)?.toURI()?.toString() ?: remoteArtwork

    /** Keep an existing offline song's metadata and artwork aligned with a verified library repair. */
    suspend fun applyVerifiedTrackMetadata(track: Track, context: Context) {
        if (track.thumbnail.isBlank() || track.thumbnail == DownloadArtworkPolicy.HIDDEN) return
        awaitInitialized(context)
        val downloadStore = store ?: return
        val saved = _downloadedTracks.value.firstOrNull { it.id == track.id } ?: return
        val artFile = downloadStore.artworkFile(track.id)
        val localArt = if (downloadArtworkBytes(track.thumbnail, artFile)) {
            Uri.fromFile(artFile).toString()
        } else track.thumbnail
        publishDownloads(downloadStore.add(saved.copy(album = track.album, thumbnail = localArt)))
    }

    fun isDownloaded(trackId: String): Boolean = getDownloadedFile(trackId) != null

    fun isDownloading(trackId: String): Boolean =
        synchronized(jobsLock) { activeDownloadJobs.containsKey(trackId) }

    suspend fun awaitInitialized(context: Context) {
        init(context.applicationContext)
        initialized.await()
    }

    suspend fun downloadTrackAwait(track: Track): TrackDownloadResult = requestTrack(track).await()

    fun cancelActiveDownload(trackId: String) {
        synchronized(jobsLock) { activeDownloadJobs[trackId] }?.cancel()
    }

    private suspend fun saveTaggedIndividualSong(track: Track, metadata: DownloadMetadataChoice) {
        val ctx = appContext ?: return
        try {
            val file = checkNotNull(store?.downloadedFile(track.id)) { "Saved file is missing" }
            DownloadMetadataExport.saveTaggedCopy(
                ctx, PlaylistDownloadFiles(ctx), file, PlaylistDownloadPaths.INDIVIDUAL_SONGS,
                PlaylistDownloadPaths.individualFileName(track), track, metadata
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't save the tagged copy of '${track.title}': ${e.message}")
        }
    }

    /** [individualMetadata] marks a song downloaded on its own and saves a copy with those tags. */
    private fun requestTrack(track: Track, individualMetadata: DownloadMetadataChoice? = null): Deferred<TrackDownloadResult> = synchronized(jobsLock) {
        // A cancelled transfer stays listed until its body returns (a stream lookup can block for
        // seconds). Handing it out made a playlist downloaded again right after Cancel await a
        // cancelled job and stop without a word (user report 2026-11-29); the new one waits for it.
        val cancelled = activeDownloadJobs[track.id]?.let { if (!it.isCancelled) return@synchronized it else it }
        if (clearingDownloads || track.id in blockedIds) {
            return@synchronized CompletableDeferred(TrackDownloadResult(
                track.id, DownloadOutcome.SKIPPED, "queue", "Download removal in progress"
            ))
        }
        val job = scope.async(start = CoroutineStart.LAZY) {
            try {
                cancelled?.join()
                initialized.await()
                transferSlots.withPermit {
                    if (isDownloaded(track.id)) TrackDownloadResult(track.id, DownloadOutcome.ALREADY_DOWNLOADED)
                    else downloadWithRetries(track)
                }.also {
                    if (individualMetadata != null && it.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES) {
                        markIndividualDownload(track.id)
                        saveTaggedIndividualSong(track, individualMetadata)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Download failed for '${track.title}' (${track.id}) at initialization: ${e.message}", e)
                TrackDownloadResult(track.id, DownloadOutcome.FAILURE, "initialization", e.message ?: e.javaClass.simpleName)
            }
        }
        activeDownloadJobs[track.id] = job
        _activeTrackDetails.update { it + (track.id to track) }
        _activeDownloads.update { it + (track.id to 0f) }
        job.invokeOnCompletion {
            synchronized(jobsLock) {
                if (activeDownloadJobs[track.id] === job) {
                    activeDownloadJobs.remove(track.id)
                    _activeDownloads.update { it - track.id }
                    _activeTrackDetails.update { it - track.id }
                }
            }
        }
        job.start()
        job
    }

    fun downloadTrack(track: Track, context: Context? = null, askMetadata: Boolean = true) {
        if (appContext == null && context != null) {
            init(context)
        }
        if (isDownloaded(track.id)) {
            scope.launch { markIndividualDownload(track.id) }
            showToast("Download already completed")
            return
        }
        if (isDownloading(track.id)) {
            scope.launch {
                val active = synchronized(jobsLock) { activeDownloadJobs[track.id] }
                if (active?.await()?.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES) {
                    markIndividualDownload(track.id)
                }
            }
            showToast("Download already in progress")
            return
        }

        val start: (DownloadMetadataChoice) -> Unit = { metadata ->
            showToast("Downloading '${track.title}'...")
            val transfer = requestTrack(track, individualMetadata = metadata)
            // A playlist may have started the same transfer while the metadata prompt
            // was open. Keep the individual request even when its transfer is shared.
            scope.launch {
                if (transfer.await().outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES) {
                    markIndividualDownload(track.id)
                }
            }
        }
        val ctx = appContext
        if (ctx != null && askMetadata) DownloadMetadataPrompt.ask(ctx, start) else start(DownloadMetadataChoice.BASIC)
    }

    private fun markIndividualDownload(trackId: String) {
        val downloadStore = store ?: return
        synchronized(downloadStore) { publishDownloads(downloadStore.markIndividual(trackId)) }
    }

    private class StreamSource(val name: String, val timeoutMs: Long, val resolve: suspend () -> String?)

    /** YouTube's refusals pass within seconds, so one song gets several rounds before it counts as failed. */
    private suspend fun downloadWithRetries(track: Track): TrackDownloadResult {
        var result = performDownload(track)
        var attempt = 1
        while (attempt < MAX_DOWNLOAD_ATTEMPTS && result.outcome == DownloadOutcome.FAILURE &&
            !isAgeRestrictedError(result.error) && result.error != NOT_ON_YOUTUBE_ERROR) {
            attempt++
            AudioStreamResolver.invalidateStream(track.id)
            delay(1200L * attempt)
            Log.w(TAG, "Retrying '${track.title}' (attempt $attempt): ${result.error}")
            result = performDownload(track)
        }
        if (result.outcome == DownloadOutcome.FAILURE) {
            showToast(
                if (isAgeRestrictedError(result.error) || isNotOnYouTubeError(result.error)) "'${track.title}': ${result.error}"
                else "Download failed for '${track.title}'"
            )
        }
        return result
    }

    private suspend fun performDownload(track: Track): TrackDownloadResult {
        var stage = "storage"
        var tempFile: File? = null
        try {
            val ctx = checkNotNull(appContext)
            val downloadStore = checkNotNull(store)
            getDownloadsDir()
            val temporary = downloadStore.audioFile(track.id, "tmp")
            tempFile = temporary
            _activeDownloads.update { it + (track.id to 0.05f) }
            stage = "resolution"
            Log.d(TAG, "Starting download for '${track.title}' (${track.id})")

            val isSpotifyId = track.id.startsWith("sp_") || track.id.startsWith("spotify:")
            var searchFinished = false
            // A music video downloads its audio-only release when Settings asks for it, as playback does.
            val audioVersionId = if (isSpotifyId) null else
                com.auralis.music.data.network.AudioVersionPreference.audioVersionFor(track)
            val mappedId = if (!isSpotifyId) audioVersionId ?: AudioStreamResolver.getMatchedVideoId(track.id) else try {
                withTimeoutOrNull(15000L) { AudioStreamResolver.matchSpotifyRecording(track).also { searchFinished = true } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Spotify match notice for '${track.title}': ${e.message}")
                null
            }
            val youtubeId = if (isSpotifyId) mappedId else audioVersionId ?: track.id
            var ageRestricted = false
            var signedInStreamTried = false

            val preferFlac = DownloadMetadataDataStore(ctx).settingsFlow.first().preferFlac
            val cachedLossless = if (!preferFlac) null else
                AudioStreamResolver.completeLosslessStream(ctx, track.id, mappedId ?: track.id)
                ?.takeIf { it.format.equals("FLAC", ignoreCase = true) }
            val cachedKey = cachedLossless?.let {
                AudioStreamResolver.completeLosslessKey(ctx, it.url, track.id, mappedId ?: track.id)
            }
            stage = "transfer"
            var losslessDownloaded = cachedLossless != null && cachedKey != null &&
                SongCache.copyCompleteTrack(ctx, cachedLossless.url, cachedKey, temporary) && hasFlacSignature(temporary)
            if (preferFlac && !losslessDownloaded && SystemClock.elapsedRealtime() >= slowLosslessUntilMs) {
                val lossless = withTimeoutOrNull(20_000L) {
                    AudioStreamResolver.resolveLosslessSource(
                        ctx, track.id, mappedId, track.title, track.artist, track.duration
                    )
                }
                if (lossless?.format.equals("FLAC", ignoreCase = true) && lossless != null) {
                    losslessDownloaded = downloadStreamBytes(lossless.url, temporary, track.id, lossless.headers, lossless = true) &&
                        hasFlacSignature(temporary)
                }
            }

            val sources = listOf(
                StreamSource("memory cache", 1000L) {
                    // A swapped video's own cached stream is the video's sound: skip it.
                    listOfNotNull(audioVersionId ?: track.id, mappedId).distinct().firstNotNullOfOrNull { id ->
                        AudioStreamResolver.getCachedStream(id)
                            ?: AudioStreamResolver.getCachedStream("${id}_HIGH")
                            ?: AudioStreamResolver.getCachedStream("${id}_AUTO")
                    }
                },
                StreamSource("resolver", 20000L) {
                    AudioStreamResolver.resolveAudioStream(
                        videoId = track.id,
                        title = track.title,
                        artist = track.artist,
                        quality = AudioQuality.HIGH,
                        context = ctx,
                        duration = track.duration,
                        retryFailedExtraction = true,
                        allowLossless = false
                    )
                },
                // InnerTube /player API (bypasses NewPipe cipher issues); VISIONOS opens what NewPipe can't
                StreamSource("InnerTube player", 12000L) {
                    youtubeId?.let { com.auralis.music.data.network.InnerTubePlayerResolver.resolveStream(it) }
                },
                StreamSource("direct NewPipe", 30000L) {
                    if (youtubeId.isNullOrBlank()) return@StreamSource null
                    try {
                        AudioStreamResolver.ensureNewPipeInitialized()
                        val extractor = org.schabi.newpipe.extractor.ServiceList.YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$youtubeId")
                        extractor.fetchPage()
                        val audioStreams = extractor.audioStreams
                        if (audioStreams.isNullOrEmpty()) Log.w(TAG, "Direct NewPipe found no audio streams for $youtubeId")
                        audioStreams?.maxByOrNull { it.averageBitrate }?.content
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException) {
                        ageRestricted = true
                        Log.w(TAG, "Direct NewPipe notice: ${e.message}")
                        null
                    } catch (e: Throwable) {
                        // Older Androids lack Java APIs NewPipe calls: that's a linkage Error, not an Exception.
                        Log.w(TAG, "Direct NewPipe notice: ${e.message}")
                        null
                    }
                },
                // Search-based alternative (finds same song under different video ID)
                StreamSource("alternative search", 15000L) {
                    if (track.title.isBlank()) return@StreamSource null
                    AudioStreamResolver.resolveNonRestrictedAlternative(
                        title = track.title,
                        artist = track.artist,
                        originalVideoId = track.id,
                        quality = AudioQuality.HIGH,
                        context = ctx,
                        duration = track.duration
                    )
                },
                // Last resort: age-restricted videos and "confirm you're not a bot" refusals
                // ("Like Him") only open for a signed-in YouTube account.
                StreamSource("YouTube sign-in", 30000L) {
                    if (youtubeId == null || !com.auralis.music.data.network.YouTubeSession.isSignedIn) {
                        return@StreamSource null
                    }
                    signedInStreamTried = true
                    com.auralis.music.data.network.InnerTubePlayerResolver.resolveSignedInStream(youtubeId)
                },
                // A refused signed-in stream can mean a stale player config: refresh it, then retry.
                StreamSource("YouTube sign-in refresh", 30000L) {
                    if (!signedInStreamTried || youtubeId == null) return@StreamSource null
                    com.auralis.music.data.network.InnerTubePlayerResolver.onSignedInStreamRejected()
                    com.auralis.music.data.network.InnerTubePlayerResolver.resolveSignedInStream(youtubeId)
                }
            )

            // A stream the CDN refuses moves on to the next source; it doesn't end the attempt.
            val triedUrls = mutableSetOf<String>()
            var downloadSuccess = losslessDownloaded
            for (source in sources) {
                if (downloadSuccess) break
                currentCoroutineContext().ensureActive()
                stage = "resolution"
                val url = try {
                    withTimeoutOrNull(source.timeoutMs) { source.resolve() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Stream source '${source.name}' notice: ${e.message}")
                    null
                }
                if (url.isNullOrBlank() || !triedUrls.add(url)) continue

                Log.d(TAG, "Resolved download for '${track.title}' via ${source.name}")
                _activeDownloads.update { it + (track.id to 0.15f) }
                stage = "transfer"
                // Download bytes to temp file with automatic retry and user-agent rotation
                downloadSuccess = downloadStreamBytes(url, temporary, track.id)
                if (downloadSuccess) break
                Log.w(TAG, "Stream from ${source.name} refused for '${track.title}'; trying next source")
                AudioStreamResolver.invalidateStream(track.id)
            }

            if (!downloadSuccess && triedUrls.isEmpty()) {
                // Every signed-out YouTube client asks for an account here; retrying can't help.
                if (ageRestricted) {
                    throw IllegalStateException(
                        if (com.auralis.music.data.network.YouTubeSession.isSignedIn) AGE_RESTRICTED_ACCOUNT_ERROR
                        else AGE_RESTRICTED_ERROR
                    )
                }
                if (youtubeId != null && com.auralis.music.data.network.InnerTubePlayerResolver.isUnavailable(youtubeId)) {
                    throw IllegalStateException(NOT_ON_YOUTUBE_ERROR)
                }
                if (isSpotifyId && youtubeId == null && searchFinished) throw IllegalStateException(NO_YOUTUBE_MATCH_ERROR)
                throw IllegalStateException("Unable to resolve audio stream URL for '${track.title}'")
            }

            currentCoroutineContext().ensureActive()
            stage = "transfer"
            if (!downloadSuccess || temporary.length() < 1024) {
                throw IllegalStateException("Downloaded audio file is incomplete or empty")
            }

            stage = "persistence"
            currentCoroutineContext().ensureActive()

            // Download and save high-resolution artwork to local disk for 100% offline cover display
            var trackToStore = track
            try {
                val artFile = downloadStore.artworkFile(track.id)
                if (!artFile.exists() || artFile.length() < 500) {
                    val candidateArtUrl = when {
                        !track.thumbnail.isNullOrBlank() -> com.auralis.music.ui.components.getHighResArtworkUrl(track.thumbnail) ?: track.thumbnail
                        else -> {
                            val matched = AudioStreamResolver.getMatchedVideoId(track.id)
                            if (!matched.isNullOrBlank() && matched.length in 8..15) {
                                "https://i.ytimg.com/vi/$matched/hq720.jpg"
                            } else {
                                com.auralis.music.data.network.ArtworkResolver.resolveArtwork(track)
                            }
                        }
                    }
                    if (!candidateArtUrl.isNullOrBlank()) {
                        val artDownloaded = downloadArtworkBytes(candidateArtUrl, artFile)
                        if (artDownloaded && artFile.exists() && artFile.length() > 500) {
                            trackToStore = track.copy(thumbnail = Uri.fromFile(artFile).toString())
                        } else if (track.thumbnail.isBlank()) {
                            trackToStore = track.copy(thumbnail = candidateArtUrl)
                        }
                    }
                } else {
                    trackToStore = track.copy(thumbnail = Uri.fromFile(artFile).toString())
                }
            } catch (e: Exception) {
                Log.w(TAG, "Artwork save notice for '${track.title}': ${e.message}")
            }

            val targetFile = downloadStore.audioFile(track.id, if (losslessDownloaded) "flac" else "m4a")
            synchronized(downloadStore) {
                if (targetFile.exists()) targetFile.delete()
                if (!temporary.renameTo(targetFile)) {
                    temporary.copyTo(targetFile, overwrite = true)
                    temporary.delete()
                }

                // Publish success only after a safe metadata replacement.
                publishDownloads(downloadStore.add(trackToStore))
            }
            check(isDownloaded(track.id)) { "Persisted download could not be verified" }
            showToast("Downloaded '${track.title}'")
            Log.d(TAG, "Successfully downloaded track '${track.title}' (${track.id}, ${targetFile.length() / 1024} KB)")
            return TrackDownloadResult(track.id, DownloadOutcome.SUCCESS)
        } catch (e: CancellationException) {
            Log.i(TAG, "Download cancelled for '${track.title}' (${track.id}) at $stage")
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Download failed for '${track.title}' (${track.id}) at $stage: ${e.message}", e)
            return TrackDownloadResult(track.id, DownloadOutcome.FAILURE, stage, e.message ?: e.javaClass.simpleName)
        } finally {
            tempFile?.takeIf { it.exists() }?.delete()
        }
    }

    private fun hasFlacSignature(file: File): Boolean = file.inputStream().use {
        it.read() == 'f'.code && it.read() == 'L'.code && it.read() == 'a'.code && it.read() == 'C'.code
    }

    private suspend fun downloadStreamBytes(
        streamUrl: String,
        tempFile: File,
        trackId: String,
        headers: Map<String, String> = emptyMap(),
        lossless: Boolean = false
    ): Boolean {
        val userAgents = listOf(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36",
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            "Auralis/2.1.0 (Android; ExoPlayer)"
        )

        val deadline = SystemClock.elapsedRealtime() + DownloadTransferPolicy.sourceBudgetMs(lossless)
        for (ua in userAgents) {
            currentCoroutineContext().ensureActive()
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return false
            try {
                if (tempFile.exists()) tempFile.delete()

                val request = Request.Builder()
                    .url(streamUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=0-")
                    .apply { headers.forEach { (name, value) -> header(name, value) } }
                    .build()

                val call = httpClient.newCall(request)
                call.timeout().timeout(remaining, TimeUnit.MILLISECONDS)
                call.execute().use { response ->
                    if (lossless && ua == userAgents.first() && downloadFlacRanges(
                            httpClient, request, response, tempFile, deadline - SystemClock.elapsedRealtime()
                        ) { fraction ->
                            _activeDownloads.update { it + (trackId to (0.15f + 0.80f * fraction)) }
                        }) return true
                    if ((response.isSuccessful || response.code == 206) && response.body != null) {
                        val body = response.body!!
                        val expectedBytes = body.contentLength()
                        val contentLength = expectedBytes.coerceAtLeast(1L)
                        var bytesReadTotal = 0L
                        val transferStarted = SystemClock.elapsedRealtime()
                        _activeDownloads.update { it + (trackId to 0.15f) }

                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var bytesRead: Int
                                var lastProgressUpdate = System.currentTimeMillis()

                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    currentCoroutineContext().ensureActive()
                                    output.write(buffer, 0, bytesRead)
                                    bytesReadTotal += bytesRead
                                    if (DownloadTransferPolicy.isTooSlow(lossless,
                                            SystemClock.elapsedRealtime() - transferStarted, bytesReadTotal)) {
                                        if (lossless) {
                                            slowLosslessUntilMs = SystemClock.elapsedRealtime() + 5 * 60_000L
                                        }
                                        Log.w(TAG, "Audio source is too slow for $trackId; trying the next source")
                                        return false
                                    }

                                    val now = System.currentTimeMillis()
                                    if (now - lastProgressUpdate > 200) {
                                        val progress = 0.15f + (0.80f * (bytesReadTotal.toFloat() / contentLength)).coerceIn(0f, 0.80f)
                                        _activeDownloads.update { it + (trackId to progress) }
                                        lastProgressUpdate = now
                                    }
                                }
                                output.flush()
                            }
                        }

                        // Some YouTube streams stop after a free first MiB instead of failing outright;
                        // a cut-off file must not be saved as the song.
                        val range = response.header("Content-Range")?.let {
                            FULL_CONTENT_RANGE.matchEntire(it)
                        }
                        val fullRange = response.code != 206 || range?.let {
                            val last = it.groupValues[1].toLongOrNull()
                            val total = it.groupValues[2].toLongOrNull()
                            last != null && total != null && last == total - 1L && bytesReadTotal == total
                        } == true
                        val complete = fullRange && (expectedBytes <= 0L || bytesReadTotal == expectedBytes)
                        if (!complete) {
                            Log.w(TAG, "Stream ended early: $bytesReadTotal of $expectedBytes bytes")
                        } else if (tempFile.exists() && tempFile.length() > 5000) {
                            return true
                        }
                    } else {
                        Log.w(TAG, "Download attempt with UA '$ua' returned HTTP ${response.code}")
                        AudioStreamResolver.invalidateUnavailableMuzoStream(appContext, trackId, streamUrl, response.code)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SlowFlacTransfer) {
                slowLosslessUntilMs = SystemClock.elapsedRealtime() + 5 * 60_000L
                return false
            } catch (e: Exception) {
                Log.w(TAG, "Download attempt failed with UA '$ua': ${e.message}")
            }
        }
        return false
    }

    private suspend fun downloadArtworkBytes(artUrl: String, targetFile: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(artUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (res.isSuccessful && res.body != null) {
                    val tempArt = File(targetFile.parentFile, ".${targetFile.name}.tmp")
                    FileOutputStream(tempArt).use { out ->
                        res.body!!.byteStream().copyTo(out)
                        out.flush()
                    }
                    if (tempArt.exists() && tempArt.length() > 500) {
                        if (targetFile.exists()) targetFile.delete()
                        return@withContext tempArt.renameTo(targetFile)
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun downloadPlaylist(
        tracks: List<Track>,
        playlistTitle: String = "Playlist",
        playlistId: String = playlistTitle,
        context: Context? = null
    ): Deferred<PlaylistDownloadState> {
        val ctx = context ?: appContext
        if (ctx != null) {
            init(ctx)
            PlaylistDownloadCoordinator.enqueue(ctx, playlistId, playlistTitle, tracks)
        }
        return synchronized(jobsLock) {
            playlistJobs[playlistId]?.let { return@synchronized it }
            val job = scope.async(start = CoroutineStart.LAZY) {
                if (ctx != null) {
                    var finalState: PlaylistDownloadState? = null
                    try {
                        PlaylistDownloadCoordinator.jobs.collect { jobs ->
                            val entity = jobs[playlistId]
                            if (entity != null) {
                                val state = PlaylistDownloadState(
                                    trackIds = PlaylistDownloadCoordinator.tracks(entity).map { it.id },
                                    results = PlaylistDownloadCoordinator.results(entity),
                                    status = runCatching { PlaylistDownloadStatus.valueOf(entity.status) }
                                        .getOrDefault(PlaylistDownloadStatus.DOWNLOADING)
                                )
                                _playlistDownloads.update { it + (playlistId to state) }
                                if (state.status in setOf(
                                        PlaylistDownloadStatus.COMPLETE,
                                        PlaylistDownloadStatus.ALREADY_DOWNLOADED,
                                        PlaylistDownloadStatus.PARTIAL_FAILURE,
                                        PlaylistDownloadStatus.FAILED,
                                        PlaylistDownloadStatus.CANCELLED,
                                        PlaylistDownloadStatus.EMPTY
                                    )) {
                                    finalState = state
                                    throw CancellationException("Playlist download job finished")
                                }
                            }
                        }
                    } catch (_: CancellationException) {
                        // Expected when terminal state is reached
                    }
                    finalState ?: PlaylistDownloadState(tracks.map { it.id }, status = PlaylistDownloadStatus.COMPLETE)
                } else {
                    runPlaylistDownload(tracks, ::isDownloaded, { track -> requestTrack(track).await() }) { state ->
                        _playlistDownloads.update { it + (playlistId to state) }
                    }
                }
            }
            playlistJobs[playlistId] = job
            job.invokeOnCompletion {
                synchronized(jobsLock) {
                    if (playlistJobs[playlistId] === job) playlistJobs.remove(playlistId)
                }
            }
            job.start()
            job
        }
    }

    fun removeDownload(trackId: String) {
        synchronized(jobsLock) {
            if (clearingDownloads || !blockedIds.add(trackId)) return
        }
        scope.launch {
            try {
                initialized.await()
                val job = synchronized(jobsLock) { activeDownloadJobs[trackId] }
                job?.cancel()
                job?.join()
                val downloadStore = checkNotNull(store)
                val saved = _downloadedTracks.value.firstOrNull { it.id == trackId }
                synchronized(downloadStore) {
                    val file = downloadStore.downloadedFile(trackId)
                    val artFile = downloadStore.artworkFile(trackId)
                    publishDownloads(downloadStore.remove(trackId))
                    file?.delete()
                    if (artFile.exists()) artFile.delete()
                }
                if (saved != null) appContext?.let { ctx ->
                    PlaylistDownloadFiles(ctx).deleteCopies(
                        PlaylistDownloadPaths.INDIVIDUAL_SONGS, PlaylistDownloadPaths.individualFileName(saved))
                }
                showToast("Removed download")
                Log.d(TAG, "Removed download: $trackId")
            } catch (e: Exception) {
                Log.e(TAG, "Error removing download: ${e.message}", e)
            } finally {
                synchronized(jobsLock) { blockedIds.remove(trackId) }
            }
        }
    }

    fun getTotalDownloadSizeBytes(): Long {
        val ctx = appContext ?: return 0L
        val dir = File(ctx.filesDir, "audio_downloads")
        var total = 0L
        try {
            dir.listFiles()?.forEach { file ->
                if (file.isFile) total += file.length()
            }
        } catch (_: Exception) {}
        return total + PlaylistDownloadFiles(ctx).taggedSizeBytes()
    }

    fun clearAllDownloads() {
        synchronized(jobsLock) {
            if (clearingDownloads) return
            clearingDownloads = true
        }
        scope.launch {
            try {
                initialized.await()
                // Background playlist downloads first, or they download everything again afterwards.
                appContext?.let { PlaylistDownloadCoordinator.clearAllJobs(it) }
                val jobs = synchronized(jobsLock) { playlistJobs.values.toList() + activeDownloadJobs.values.toList() }
                jobs.forEach { it.cancel() }
                jobs.forEach { it.join() }
                val downloadStore = checkNotNull(store)
                synchronized(downloadStore) {
                    publishDownloads(downloadStore.clear())
                    getDownloadsDir().listFiles()?.forEach { it.delete() }
                    val ctx = appContext
                    if (ctx != null) {
                        File(ctx.filesDir, "artwork_downloads").listFiles()?.forEach { it.delete() }
                    }
                }
                _playlistDownloads.value = emptyMap()
                appContext?.let { PlaylistDownloadFiles(it).deleteAll() }
                showToast("All downloads cleared")
            } catch (e: Exception) {
                Log.e(TAG, "Error clearing all downloads: ${e.message}", e)
            } finally {
                synchronized(jobsLock) { clearingDownloads = false }
            }
        }
    }

    private fun showToast(message: String) {
        AppPillManager.showPill(message)
    }
}

package com.auralis.music.ui.viewmodel

import com.auralis.music.data.network.LyricsClient
import com.auralis.music.data.network.AiLyricsTranslator
import com.auralis.music.domain.model.withInlineLyrics
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.auralis.music.data.network.InnerTubeClient
import com.auralis.music.data.datastore.PlaylistListeningStore
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.domain.model.*
import com.auralis.music.domain.repository.HistoryRepository
import com.auralis.music.domain.repository.LibraryRepository
import com.auralis.music.domain.repository.LyricsRepository
import com.auralis.music.domain.repository.SearchRepository
import com.auralis.music.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@androidx.compose.runtime.Immutable
data class PlayerUiState(
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val playbackPositionMs: Long = 0,
    val durationMs: Long = 0,
    val isBuffering: Boolean = false,
    val isFavorite: Boolean = false,
    val queue: List<Track> = emptyList(),
    val listenedQueueIndices: Set<Int> = emptySet(),
    val currentIndex: Int = -1,
    val queueSourceTitle: String? = null,
    val isShuffled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val lyrics: LyricsData? = null,
    val isLoadingLyrics: Boolean = false,
    val lyricsOffsetMs: Long = 0,
    val sleepTimerSeconds: Long = 0,
    val isSleepTimerEndOfSong: Boolean = false,
    val showLyricsView: Boolean = false,
    val showInlineLyrics: Boolean = false,
    val lyricsViewRequestId: Int = 0,
    val errorMessage: String? = null,
    val audioLeadingSilenceMs: Long? = null
)

enum class LyricsProviderStatus { FETCHING, NOT_FOUND, FOUND, UNAVAILABLE, OTHER_VERSION }

/** What the lyrics provider sheet knows for one song; [trackId] scopes it to that song. */
data class LyricsProviderPicks(
    val trackId: String? = null,
    val status: Map<LyricsProvider, LyricsProviderStatus> = emptyMap(),
    /** Timing of what each source returned, so the sheet can say word / line / unsynced. */
    val syncTypes: Map<LyricsProvider, SyncType> = emptyMap()
)

/** Keep the best timed lyrics already displayed when the search settles. */
/** How long a faster provider's lyrics wait for a Spicy lookup still in flight. */
internal const val SPICY_WAIT_MS = 5_000L

internal fun selectSettledLyrics(cached: LyricsData?, displayed: LyricsData?, result: LyricsData?): LyricsData? {
    val cachedTier = lyricsTier(cached)
    val displayedTier = lyricsTier(displayed)
    val resultTier = lyricsTier(result)
    // Explicit source preference precedes word/line tier and duet enrichment.
    // Spicy leads only when nothing on hand has better timing: word sync beats line-synced Spicy.
    val candidates = listOfNotNull(result, displayed, cached)
    val bestProviderTier = candidates.maxOfOrNull(LyricsClient::tierOf)
    candidates.firstOrNull {
        it.provider == LyricsProvider.SPICY_LYRICS && LyricsClient.tierOf(it) >= LyricsClient.TIER_LINE &&
            LyricsClient.tierOf(it) == bestProviderTier
    }?.let { return it }
    // Timing confidence must not let line-synced Spicy displace genuine word timing.
    if (bestProviderTier == LyricsClient.TIER_WORD && candidates.any { it.provider == LyricsProvider.SPICY_LYRICS }) {
        return selectSettledLyrics(
            cached?.takeIf { LyricsClient.tierOf(it) == LyricsClient.TIER_WORD },
            displayed?.takeIf { LyricsClient.tierOf(it) == LyricsClient.TIER_WORD },
            result?.takeIf { LyricsClient.tierOf(it) == LyricsClient.TIER_WORD }
        )
    }
    val verified = candidates.filter { it.timingConfidence > 0 && lyricsTier(it) >= 2 }
    if (verified.isNotEmpty()) {
        val topTier = verified.maxOf(::lyricsTier)
        val top = verified.filter { lyricsTier(it) == topTier }
        return top.firstOrNull { com.auralis.music.data.network.LyricsClient.hasSpeakerMetadata(it) } ?: top.first()
    }
    // A settled/cache/background result must not erase equally timed duet credits.
    val highestTier = maxOf(cachedTier, displayedTier, resultTier)
    val duet = listOfNotNull(result, displayed, cached).firstOrNull {
        lyricsTier(it) == highestTier && com.auralis.music.data.network.LyricsClient.hasSpeakerMetadata(it)
    }
    val winner = when {
        result != null && result.timingSelectionVersion > maxOf(cached?.timingSelectionVersion ?: 0, displayed?.timingSelectionVersion ?: 0) &&
            resultTier >= maxOf(cachedTier, displayedTier) -> result
        // A cached Musixmatch word result is a fallback, not a terminal winner.
        // Let a different word source replace it even though both have the same tier.
        result != null && resultTier == 3 && result.provider != LyricsProvider.MUSIXMATCH &&
            ((cachedTier == 3 && cached?.provider == LyricsProvider.MUSIXMATCH) ||
                (displayedTier == 3 && displayed?.provider == LyricsProvider.MUSIXMATCH)) -> result
        result != null && resultTier > cachedTier && resultTier >= displayedTier -> result
        displayedTier > cachedTier -> displayed
        else -> cached ?: result ?: displayed
    }
    // Automatic playback never exposes plain text as a temporary lyric screen.
    val selected = if (duet != null && winner != null &&
        !com.auralis.music.data.network.LyricsClient.hasSpeakerMetadata(winner)) duet else winner
    return selected?.takeIf { lyricsTier(it) >= 2 }
}

/** Genuine word starts beat line timestamps beat untimed text. */
internal fun lyricsTier(data: LyricsData?): Int = when {
    data == null || data.lines.isEmpty() -> 0
    com.auralis.music.data.parser.WordTiming.hasGenuineWordStarts(data.lines) -> 3
    data.syncType != SyncType.PLAIN && data.lines.any { it.time > 0L } -> 2
    else -> 1
}

internal fun needsResolvedLyricsRefresh(
    lookupTrackId: String?,
    playingTrackId: String,
    lookupVideoId: String?,
    playingVideoId: String,
    lookupDurationMs: Long,
    playingDurationMs: Long
): Boolean = lookupTrackId == playingTrackId && playingDurationMs > 0L &&
    (lookupVideoId != playingVideoId || kotlin.math.abs(playingDurationMs - lookupDurationMs) >= 1500L)

internal fun retainLyricsForResolvedPlayback(
    lyrics: LyricsData?,
    track: Track,
    playbackVideoId: String,
    playbackDurationMs: Long
): LyricsData? = lyrics?.takeIf { candidate ->
    lyricsTier(candidate) >= 2 &&
        com.auralis.music.domain.lyrics.LyricsAlignmentEngine.isAcceptableMasterMatch(
            lyrics = candidate,
            playbackDurationMs = playbackDurationMs,
            playbackTitle = track.title,
            candidateTitle = candidate.trackName ?: track.title,
            playbackVideoId = playbackVideoId,
            playbackArtist = track.artist,
            candidateArtist = candidate.artistName ?: track.artist
        )
}

/** A plain or empty first lookup can precede a timed result while providers warm up. */
internal suspend fun searchForTimedLyrics(
    maxAttempts: Int = 3,
    retryDelayMs: Long = 500L,
    timedLyricsVisible: () -> Boolean,
    /** Called when a full pass found no timed lyrics; the retries continue in the background. */
    onUntimedAttempt: () -> Unit = {},
    search: suspend (attempt: Int) -> LyricsData?
): LyricsData? {
    require(maxAttempts > 0)
    var best: LyricsData? = null
    repeat(maxAttempts) { attempt ->
        val result = try {
            search(attempt)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (lyricsTier(result) > lyricsTier(best)) best = result
        if (lyricsTier(best) >= 2 || timedLyricsVisible()) return best
        if (attempt < maxAttempts - 1) {
            onUntimedAttempt()
            delay(retryDelayMs)
        }
    }
    return best
}

internal fun resolveQueueSourceTitle(
    queueSize: Int,
    sourcePlaylistTitle: String?,
    previousTitle: String?,
    preservePrevious: Boolean
): String? = when {
    queueSize <= 1 -> null
    preservePrevious -> previousTitle
    else -> sourcePlaylistTitle?.trim()?.takeIf { it.isNotEmpty() }
}

@OptIn(UnstableApi::class)
class PlayerViewModel(
    private val libraryRepository: LibraryRepository,
    private val historyRepository: HistoryRepository,
    private val lyricsRepository: LyricsRepository,
    private val settingsRepository: SettingsRepository,
    private val audioPlayer: AuralisAudioPlayer? = null,
    private val innerTubeClient: InnerTubeClient = InnerTubeClient(),
    private val searchRepository: SearchRepository? = null,
    private val context: android.content.Context? = null
) : ViewModel() {

    private val queueManager = audioPlayer?.queueManager ?: AudioQueueManager()
    private val sleepTimerManager = SleepTimerManager()
    private val currentPlaybackRequestId = java.util.concurrent.atomic.AtomicLong(0L)

    private val initialPlayerPosition: Long = audioPlayer?.let { player ->
        val raw = player.rawPositionMs()
        if (raw > 0L) raw else player.playbackPositionMs.value
    } ?: 0L

    private val _playbackPositionMs = MutableStateFlow(initialPlayerPosition)
    /** Auralis Connect: set while another device of the account plays; this phone then mirrors it. */
    private val connectRemote = com.auralis.music.data.connect.AuralisConnect.remote
    val playbackPositionMs: StateFlow<Long> = ConnectOverlayPosition(_playbackPositionMs, connectRemote)

    private val _uiState = MutableStateFlow(
        audioPlayer?.let { player ->
            val track = player.currentTrack.value
            val qState = player.queueState.value
            val pos = initialPlayerPosition
            PlayerUiState(
                currentTrack = track,
                isPlaying = player.isPlaying.value,
                isBuffering = player.isBuffering.value,
                playbackPositionMs = pos,
                durationMs = player.durationMs.value.takeIf { it > 0L } ?: ((track?.duration ?: 0L) * 1000L),
                queue = qState.queue,
                currentIndex = qState.currentIndex,
                listenedQueueIndices = qState.listenedIndices,
                isShuffled = qState.isShuffled,
                repeatMode = qState.repeatMode,
                sleepTimerSeconds = player.sleepTimerSeconds.value,
                isSleepTimerEndOfSong = player.isSleepTimerEndOfSong.value
            )
        } ?: PlayerUiState()
    )
    private val remoteLyricsState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = ConnectOverlayState(_uiState, connectRemote, remoteLyricsState)

    private val _playerSettings = MutableStateFlow(com.auralis.music.domain.model.PlayerSettings())
    val playerSettings: StateFlow<com.auralis.music.domain.model.PlayerSettings> = _playerSettings.asStateFlow()

    fun getPlaybackPosition(): Long = _playbackPositionMs.value

    /**
     * The player's own fine-grained clock, exposed as the narrow
     * [com.auralis.music.data.service.PlaybackClockSource] interface so the
     * lyrics UI can sample it per frame without pulling `@UnstableApi` Media3
     * types — or the whole audio player — into the composable layer.
     */
    val playbackClockSource: com.auralis.music.data.service.PlaybackClockSource? = audioPlayer?.let { ConnectOverlayClock(it, connectRemote) }

    private var sleepTimerJob: Job? = null
    private var playJob: Job? = null
    private var seekJob: Job? = null
    private var lyricsJob: Job? = null
    private var lyricsLookupTrackId: String? = null
    private var lyricsLookupVideoId: String? = null
    private var lyricsLookupDurationMs: Long = 0L
    private val lyricsLookupGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var translationJob: Job? = null
    private var translationInput: Pair<Long, LyricsData>? = null

    /**
     * Tracks whose cached line-synced lyrics have already been given one chance to
     * be upgraded to word sync this session, so replaying a track that genuinely
     * has no word timing does not re-run the provider cascade every time.
     */
    private val lyricsUpgradeAttempted =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private var radioJob: Job? = null
    private var radioAdvanceJob: Job? = null
    private var palettePreloadJob: Job? = null
    private var isAutoRadioMode: Boolean = true
    @Volatile private var sourcePlaylistId: String? = null
    @Volatile private var sourcePlaylistTrackIds: Set<String> = emptySet()
    @Volatile private var listeningHistoryPaused = true

    init {
        viewModelScope.launch {
            com.auralis.music.data.local.ImportedLyricsStore.changes.drop(1).collect {
                _uiState.value.currentTrack?.let { track ->
                    _uiState.update { it.copy(lyrics = null) }
                    loadLyrics(track, forceSourceRefresh = true)
                }
            }
        }

        viewModelScope.launch {
            connectRemote.map { remote -> remote?.let {
                it.track.copy(duration = it.durationMs.takeIf { value -> value > 0 }?.div(1000L) ?: it.track.duration) to it.lyricsSelection
            } }.distinctUntilChanged().collectLatest { remote ->
                val track = remote?.first
                val selection = remote?.second
                remoteLyricsState.value = PlayerUiState(currentTrack = track, isLoadingLyrics = track != null)
                if (track != null) {
                    try {
                        val duration = connectRemote.value?.durationMs?.takeIf { it > 0 } ?: track.duration * 1000L
                        val result = withContext(Dispatchers.IO) {
                            if (selection != null) {
                                if (selection.provider == LyricsProvider.LOCAL)
                                    com.auralis.music.data.local.ImportedLyricsStore.read(track.id)
                                else com.auralis.music.data.network.LyricsClient().searchProvider(
                                    selection.provider, selection.title ?: track.title, selection.artist ?: track.artist,
                                    (selection.durationMs ?: duration) / 1000L, track.id,
                                    track.album, track.channelTitle, selection.durationMs ?: duration, spotifyId = selection.spotifyId,
                                    reportFailures = true)
                            } else {
                                // Older outputs do not publish a provider. Prefer Spicy before exposing a fallback.
                                val spicy = kotlinx.coroutines.withTimeoutOrNull(12_000L) {
                                    lyricsRepository.upgradeSpicy(track.title, track.artist, duration / 1000L,
                                        track.id, track.album, track.channelTitle, duration, null,
                                        com.auralis.music.data.network.SpicyRecordingMatcher.spotifyId(track.id))
                                }
                                spicy ?: lyricsRepository.getLyrics(title = track.title, artist = track.artist,
                                    durationSec = duration / 1000L, videoId = track.id, album = track.album,
                                    channelTitle = track.channelTitle, durationMs = duration, forceRefresh = false)
                            }
                        }
                        val aligned = result?.let { if (duration > 0L && it.provider != LyricsProvider.LOCAL)
                            com.auralis.music.domain.lyrics.LyricsAlignmentEngine.alignToPlayback(it, duration, null) else it }
                        remoteLyricsState.value = PlayerUiState(currentTrack = track, lyrics = aligned,
                            errorMessage = if (selection != null && result == null) "The playing device's lyrics source is unavailable on this device." else null)
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { remoteLyricsState.update { it.copy(isLoadingLyrics = false,
                        errorMessage = "Could not reach the playing device's lyrics source. Try again shortly.") } }
                }
            }
        }
        viewModelScope.launch {
            _uiState.map { it.currentTrack?.id to it.lyrics }.distinctUntilChanged().collect { (id, lyrics) ->
                com.auralis.music.data.connect.ConnectLyricsState.publish(id, lyrics)
            }
        }
        context?.let { ctx ->
            viewModelScope.launch {
                com.auralis.music.data.datastore.PrivacyDataStore(ctx).settingsFlow.collect {
                    listeningHistoryPaused = it.pauseListenHistory
                }
            }
            // Count only playback time that actually advances. Seeks and repeated taps do not
            // manufacture listening time; the small batch keeps disk writes inexpensive.
            viewModelScope.launch(Dispatchers.IO) {
                var previousTrackId: String? = null
                var previousPosition = -1L
                var pendingMs = 0L
                var pendingPlaylistId: String? = null
                _playbackPositionMs.collect { position ->
                    val playlistId = sourcePlaylistId
                    val trackId = audioPlayer?.currentTrack?.value?.id ?: _uiState.value.currentTrack?.id
                    if (playlistId != pendingPlaylistId || trackId != previousTrackId) {
                        pendingPlaylistId?.let { if (pendingMs > 0) PlaylistListeningStore.recordListening(ctx, it, pendingMs) }
                        pendingMs = 0L
                        pendingPlaylistId = playlistId
                        previousTrackId = trackId
                        previousPosition = position
                    } else {
                        val delta = position - previousPosition
                        val playing = audioPlayer?.isPlaying?.value ?: _uiState.value.isPlaying
                        if (playlistId != null && trackId in sourcePlaylistTrackIds && playing && !listeningHistoryPaused && delta in 1..5000) {
                            pendingMs += delta
                            if (pendingMs >= 5000) {
                                PlaylistListeningStore.recordListening(ctx, playlistId, pendingMs)
                                pendingMs = 0L
                            }
                        }
                        previousPosition = position
                    }
                }
            }
        }
        // Collect current track favorite state reactively
        viewModelScope.launch {
            _uiState.map { it.currentTrack?.id }
                .distinctUntilChanged()
                .collectLatest { trackId ->
                    if (trackId != null) {
                        libraryRepository.isFavorite(trackId).collect { isFav ->
                            _uiState.update { it.copy(isFavorite = isFav) }
                            audioPlayer?.setIsFavorite(isFav)
                        }
                    } else {
                        _uiState.update { it.copy(isFavorite = false) }
                        audioPlayer?.setIsFavorite(false)
                    }
                }
        }

        // Bind AudioPlayer reactive flows if available
        audioPlayer?.let { player ->
            player.setNavigationCallbacks(
                onNext = {
                    val rId = currentPlaybackRequestId.incrementAndGet()
                    if (_playerSettings.value.autoLoadMore) {
                        handleInfiniteRadioAdvance(rId)
                    } else {
                        player.pause()
                    }
                },
                onPrevious = {
                    previous()
                }
            )

            val initialTrack = player.currentTrack.value
            val initialQState = player.queueState.value
            val currentPos = if (player.rawPositionMs() > 0L) player.rawPositionMs() else player.playbackPositionMs.value
            _playbackPositionMs.value = currentPos
            if (initialTrack != null) {
                _uiState.update {
                    it.copy(
                        currentTrack = initialTrack,
                        queue = initialQState.queue,
                        currentIndex = initialQState.currentIndex,
                        isShuffled = initialQState.isShuffled,
                        repeatMode = initialQState.repeatMode,
                        isPlaying = player.isPlaying.value,
                        isBuffering = player.isBuffering.value,
                        playbackPositionMs = currentPos,
                        durationMs = player.durationMs.value.takeIf { d -> d > 0 } ?: (initialTrack.duration * 1000L)
                    )
                }
                loadLyrics(initialTrack, restoringQueue = true)
            }

            viewModelScope.launch {
                player.queueState.collect { qState ->
                    isAutoRadioMode = !qState.isUserQueue
                    _uiState.update {
                        it.copy(
                            queue = qState.queue,
                            currentIndex = qState.currentIndex,
                            listenedQueueIndices = qState.listenedIndices,
                            isShuffled = qState.isShuffled,
                            repeatMode = qState.repeatMode
                        )
                    }
                }
            }

            // A saved song with no cover (Spotify imports without art) gets the cover the player
            // finds for it: the matched recording's own art, checked against its title and artist.
            // Only empty covers are filled, so a release cover is never replaced.
            viewModelScope.launch(Dispatchers.IO) {
                player.currentTrack.map { it?.id }.distinctUntilChanged().collectLatest { id ->
                    val playing = player.currentTrack.value?.takeIf { it.id == id } ?: return@collectLatest
                    // Give the YouTube match a moment to land for Spotify-catalog songs.
                    delay(4_000)
                    try {
                        val art = playing.thumbnail.takeIf { it.isNotBlank() }
                            ?: com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(playing.id)
                                ?.let { matched -> com.auralis.music.data.network.ArtworkResolver.resolveArtwork(playing.copy(id = matched)) }
                        if (!art.isNullOrBlank()) libraryRepository.fillMissingTrackThumbnail(playing.id, art)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                    }
                }
            }

            viewModelScope.launch {
                player.currentTrack.collectLatest { activeTrack ->
                    if (activeTrack != null) {
                        palettePreloadJob?.cancel()
                        context?.let { ctx ->
                            palettePreloadJob = viewModelScope.launch(Dispatchers.Default) {
                                com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(ctx, activeTrack)
                            }
                        }
                        val isNewTrack = _uiState.value.currentTrack?.id != activeTrack.id
                        if (isNewTrack) {
                            val reqId = currentPlaybackRequestId.incrementAndGet()
                            _uiState.update {
                                it.copy(
                                    currentTrack = activeTrack,
                                    lyrics = null,
                                    isLoadingLyrics = true,
                                    durationMs = player.durationMs.value.takeIf { d -> d > 0 } ?: (activeTrack.duration * 1000L)
                                )
                            }
                            loadLyrics(activeTrack, reqId)
                        } else {
                            _uiState.update {
                                it.copy(
                                    currentTrack = activeTrack,
                                    durationMs = player.durationMs.value.takeIf { d -> d > 0 } ?: (activeTrack.duration * 1000L)
                                )
                            }
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                currentTrack = null,
                                lyrics = null,
                                isLoadingLyrics = false
                            )
                        }
                    }
                }
            }

            viewModelScope.launch {
                player.isPlaying.collect { playing ->
                    _uiState.update { it.copy(isPlaying = playing) }
                    if (playing) refreshLyricsForResolvedPlayback()
                }
            }

            viewModelScope.launch {
                player.playbackPositionMs.collect { pos ->
                    _playbackPositionMs.value = pos
                }
            }

            viewModelScope.launch {
                player.durationMs
                    .collect { dur ->
                        if (dur > 0 && dur != _uiState.value.durationMs) {
                            _uiState.update { it.copy(durationMs = dur) }
                        }
                        if (dur > 0) refreshLyricsForResolvedPlayback()
                    }
            }

            viewModelScope.launch {
                player.isBuffering
                    .collect { buffering ->
                        if (buffering != _uiState.value.isBuffering) {
                            _uiState.update { it.copy(isBuffering = buffering) }
                        }
                    }
            }

            viewModelScope.launch {
                player.playbackError.collect { error ->
                    _uiState.update { it.copy(errorMessage = error) }
                }
            }

            viewModelScope.launch {
                player.sleepTimerSeconds.collect { sec ->
                    _uiState.update { it.copy(sleepTimerSeconds = sec) }
                }
            }

            viewModelScope.launch {
                player.isSleepTimerEndOfSong.collect { endOfSong ->
                    _uiState.update { it.copy(isSleepTimerEndOfSong = endOfSong) }
                }
            }

            viewModelScope.launch {
                player.audioLeadingSilenceMs.collect { silenceMs ->
                    if (silenceMs != null) {
                        _uiState.update { current ->
                            val currentLyrics = current.lyrics ?: return@update current
                            val playbackMs = current.durationMs.takeIf { it > 0L }
                                ?: ((current.currentTrack?.duration ?: 0L) * 1000L)
                            val aligned = com.auralis.music.domain.lyrics.LyricsAlignmentEngine.alignToPlayback(
                                currentLyrics,
                                playbackMs,
                                silenceMs
                            )
                            current.copy(lyrics = aligned, audioLeadingSilenceMs = silenceMs)
                        }
                    }
                }
            }

            player.setOnGaplessTransitionCallback { nextTrack ->
                val effectiveTrack = nextTrack
                val reqId = currentPlaybackRequestId.incrementAndGet()
                val qState = player.queueState.value
                _uiState.update {
                    it.copy(
                        currentTrack = effectiveTrack,
                        lyrics = null,
                        isLoadingLyrics = true,
                        queue = qState.queue,
                        currentIndex = qState.currentIndex,
                        listenedQueueIndices = qState.listenedIndices,
                        isPlaying = true,
                        playbackPositionMs = 0L,
                        durationMs = effectiveTrack.duration * 1000L,
                        errorMessage = null
                    )
                }
                loadLyrics(effectiveTrack, reqId)

                viewModelScope.launch(Dispatchers.IO) {
                    if (com.auralis.music.data.network.AlbumMetadataResolver.needsResolving(effectiveTrack.album, effectiveTrack.title)) {
                        try {
                            val resolved = com.auralis.music.data.network.AlbumMetadataResolver.resolveAlbum(
                                trackTitle = effectiveTrack.title,
                                artistName = effectiveTrack.artist,
                                knownAlbum = effectiveTrack.album
                            )
                            if (resolved != null && !resolved.isSingle && resolved.albumTitle.isNotBlank() && reqId == currentPlaybackRequestId.get()) {
                                val updatedTrack = (_uiState.value.currentTrack ?: effectiveTrack).copy(
                                    album = resolved.albumTitle,
                                    albumId = resolved.albumId ?: effectiveTrack.albumId
                                )
                                _uiState.update { state ->
                                    if (state.currentTrack?.id == effectiveTrack.id) {
                                        state.copy(currentTrack = updatedTrack)
                                    } else state
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }

                // Pre-enqueue next song in queue for continuous gapless playback
                val nextInQueue = qState.queue.getOrNull(qState.currentIndex + 1)
                audioPlayer?.prefetchTrack(nextInQueue)

                // Background pre-fetch lyrics for next song in queue for 0ms instant display upon transition
                if (nextInQueue != null && !com.auralis.music.data.download.AuralisDownloadManager.useCachedLyricsOnly(nextInQueue.id)) {
                    val nextEffectiveId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(nextInQueue.id) ?: nextInQueue.id
                    val nextEffectiveDuration = com.auralis.music.data.network.AudioStreamResolver.getEffectiveDurationSec(nextInQueue.id, nextInQueue.duration)
                    viewModelScope.launch(Dispatchers.IO) {
                        try {
                            lyricsRepository.getLyrics(
                                title = nextInQueue.title,
                                artist = nextInQueue.artist,
                                durationSec = nextEffectiveDuration,
                                videoId = nextEffectiveId,
                                album = nextInQueue.album,
                                channelTitle = nextInQueue.channelTitle,
                                durationMs = nextEffectiveDuration * 1000L,
                                forceRefresh = false
                            )
                        } catch (_: Exception) {}
                    }
                }

                val isNear = audioPlayer?.queueManager?.isNearEnd(threshold = 4) ?: queueManager.isNearEnd(threshold = 4)
                if (_playerSettings.value.autoLoadMore && isNear) {
                    fetchAndAppendRadioTracks(effectiveTrack)
                }
            }
        }

        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                val autoLoadChanged = _playerSettings.value.autoLoadMore != settings.autoLoadMore
                _playerSettings.value = settings
                val isNear = audioPlayer?.queueManager?.isNearEnd(threshold = 4) ?: queueManager.isNearEnd(threshold = 4)
                if (!settings.autoLoadMore) {
                    radioJob?.cancel()
                    radioAdvanceJob?.cancel()
                } else if (autoLoadChanged && isNear) {
                    (audioPlayer?.currentTrack?.value ?: queueManager.state.currentTrack)?.let { fetchAndAppendRadioTracks(it) }
                }
                audioPlayer?.setAudioQuality(settings.audioQuality)
                audioPlayer?.setGaplessEnabled(settings.gaplessPlayback)
                audioPlayer?.setSkipSilenceEnabled(settings.skipSilence)
            }
        }
    }

    fun updateAudioQuality(quality: com.auralis.music.domain.model.AudioQuality) {
        viewModelScope.launch {
            settingsRepository.setAudioQuality(quality)
        }
    }

    fun toggleGaplessPlayback(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setGaplessPlayback(enabled)
        }
    }

    fun toggleSkipSilence(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSkipSilence(enabled)
        }
    }

    fun updateThemeMode(mode: com.auralis.music.domain.model.ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    private fun triggerPlayback(
        track: Track,
        debounceMs: Long = 0L,
        requestId: Long = currentPlaybackRequestId.get(),
        initialPositionMs: Long = 0L
    ) {
        playJob?.cancel()
        lyricsJob?.cancel()

        // 1. Instantly trigger audio playback at 0ms latency
        audioPlayer?.play(track, initialPositionMs, requestId)

        playJob = viewModelScope.launch(Dispatchers.IO) {
            if (requestId != currentPlaybackRequestId.get()) return@launch

            // Asynchronously resolve thumbnail in background without delaying playback startup
            if (track.thumbnail.isNullOrBlank()) {
                try {
                    val resolvedThumb = com.auralis.music.data.network.ArtworkResolver.resolveArtwork(track)
                    if (!resolvedThumb.isNullOrBlank() && requestId == currentPlaybackRequestId.get()) {
                        audioPlayer?.updateCurrentTrackArtwork(resolvedThumb)
                        _uiState.update { state ->
                            val updatedQueue = state.queue.map { q ->
                                if (q.id == track.id) q.copy(thumbnail = resolvedThumb) else q
                            }
                            val updatedTrack = if (state.currentTrack?.id == track.id) {
                                state.currentTrack.copy(thumbnail = resolvedThumb)
                            } else state.currentTrack
                            state.copy(currentTrack = updatedTrack, queue = updatedQueue)
                        }
                    }
                } catch (_: Exception) {}
            }

            // Asynchronously resolve authentic album if missing or redundant with title
            if (com.auralis.music.data.network.AlbumMetadataResolver.needsResolving(track.album, track.title)) {
                try {
                    val resolved = com.auralis.music.data.network.AlbumMetadataResolver.resolveAlbum(
                        trackTitle = track.title,
                        artistName = track.artist,
                        knownAlbum = track.album
                    )
                    if (resolved != null && !resolved.isSingle && resolved.albumTitle.isNotBlank() && requestId == currentPlaybackRequestId.get()) {
                        val updatedTrack = (_uiState.value.currentTrack ?: track).copy(
                            album = resolved.albumTitle,
                            albumId = resolved.albumId ?: track.albumId
                        )
                        _uiState.update { state ->
                            if (state.currentTrack?.id == track.id) {
                                state.copy(currentTrack = updatedTrack)
                            } else state
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        loadLyrics(track, requestId)
    }

    fun playTrack(
        track: Track,
        newQueue: List<Track> = emptyList(),
        startIndex: Int = 0,
        isUserQueue: Boolean = false,
        initialPositionMs: Long = 0L,
        sourcePlaylistTitle: String? = null,
        preserveQueueSource: Boolean = false,
        sourcePlaylistId: String? = null,
        // A swipe walks the cards in order. Moving the skipped songs ahead of the rest, as a queue
        // tap does, would change which song sits under every card, so it must leave them in place.
        keepQueueOrder: Boolean = false,
        allowAutoplay: Boolean = !preserveQueueSource || (audioPlayer?.queueManager ?: queueManager).state.allowAutoplay
    ) {
        // A Listen Together guest's pick goes to the room; this phone changes song only when the
        // host's does. Updating the screen first showed a new cover and lyrics over the old audio.
        if (audioPlayer?.isGuestListenTogether?.value == true) {
            audioPlayer.playTrack(track, newQueue, startIndex, isUserQueue, initialPositionMs, preserveQueueSource)
            return
        }
        // Auralis Connect: another device of the account is playing, so the pick plays there.
        val connectContext = sourcePlaylistTitle?.let {
            com.auralis.music.data.connect.ConnectContext(
                if (allowAutoplay) "playlist" else "artist_radio", sourcePlaylistId.orEmpty(), it
            )
        } ?: audioPlayer?.connectContext?.takeIf { preserveQueueSource }
        if (audioPlayer?.connectIntercept(com.auralis.music.data.connect.ConnectIntent.Load(
                newQueue.ifEmpty { listOf(track) }, if (newQueue.isEmpty()) 0 else startIndex,
                connectContext)) == true) return
        audioPlayer?.connectContext = connectContext
        this.sourcePlaylistId = if (preserveQueueSource) this.sourcePlaylistId else sourcePlaylistId
        if (!preserveQueueSource) sourcePlaylistTrackIds = if (sourcePlaylistId != null) {
            (newQueue.ifEmpty { listOf(track) }).mapTo(mutableSetOf()) { it.id }
        } else emptySet()
        if (sourcePlaylistId != null) {
            context?.let { ctx ->
                viewModelScope.launch(Dispatchers.IO) {
                    val paused = com.auralis.music.data.datastore.PrivacyDataStore(ctx).settingsFlow.first().pauseListenHistory
                    if (!paused) PlaylistListeningStore.recordSession(ctx, sourcePlaylistId)
                }
            }
        }
        // One song from a single, or from a one-song playlist, is not a list the user chose to end
        // on: treating it as one stopped the queue from ever filling.
        val effectiveIsUserQueue = !allowAutoplay || (isUserQueue || sourcePlaylistTitle != null) && newQueue.size != 1
        val reqId = currentPlaybackRequestId.incrementAndGet()
        val isAutoQueue = !effectiveIsUserQueue
        isAutoRadioMode = isAutoQueue

        Log.d("AuralisPlayback", "[UI Tap] playTrack #$reqId: id=${track.id}, title='${track.title}', queueSize=${newQueue.size}, isAutoRadio=$isAutoRadioMode, initialPos=${initialPositionMs}ms")
        
        val isSingleSongSelection = !preserveQueueSource && !effectiveIsUserQueue && (newQueue.isEmpty() || newQueue.size == 1)
        val targetQueue = if (isSingleSongSelection) {
            listOf(track)
        } else if (newQueue.isNotEmpty()) {
            newQueue
        } else {
            _uiState.value.queue
        }
        val queueSourceTitle = resolveQueueSourceTitle(
            queueSize = targetQueue.size,
            sourcePlaylistTitle = sourcePlaylistTitle,
            previousTitle = _uiState.value.queueSourceTitle,
            preservePrevious = preserveQueueSource
        )
        val targetIndex = if (isSingleSongSelection) {
            0
        } else if (startIndex in targetQueue.indices && targetQueue[startIndex].id == track.id) {
            startIndex
        } else {
            targetQueue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: startIndex.coerceIn(0, (targetQueue.size - 1).coerceAtLeast(0))
        }

        context?.let { ctx ->
            // Dispatch palette extraction off the main thread — toHct() + Coil mem-cache lookup
            // must not block the UI thread during the song-skip tap.
            palettePreloadJob?.cancel()
            palettePreloadJob = viewModelScope.launch(Dispatchers.Default) {
                com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(ctx, track)
            }
            // Pre-extract palette for neighboring tracks in background
            viewModelScope.launch(Dispatchers.IO) {
                listOfNotNull(
                    targetQueue.getOrNull(targetIndex + 1),
                    targetQueue.getOrNull(targetIndex - 1),
                    targetQueue.getOrNull(targetIndex + 2)
                ).forEach { neighbor ->
                    if (com.auralis.music.ui.theme.ArtworkPaletteCache.getCached(neighbor.id) == null) {
                        com.auralis.music.ui.theme.ArtworkPaletteCache.extractPalette(ctx, neighbor.id, neighbor.thumbnail)
                    }
                }
            }
        }

        _uiState.update {
            it.copy(
                currentTrack = track,
                queue = targetQueue,
                currentIndex = targetIndex,
                queueSourceTitle = queueSourceTitle,
                isPlaying = true,
                lyrics = null,
                isLoadingLyrics = true,
                playbackPositionMs = initialPositionMs,
                durationMs = track.duration * 1000L,
                errorMessage = null
            )
        }

        if (audioPlayer != null) {
            audioPlayer.playTrack(
                track = track,
                newQueue = targetQueue,
                startIndex = targetIndex,
                isUserQueue = effectiveIsUserQueue,
                initialPositionMs = initialPositionMs,
                preserveQueueSource = preserveQueueSource,
                keepQueueOrder = keepQueueOrder,
                allowAutoplay = allowAutoplay
            )
        } else {
            val isSameQueue = queueManager.state.queue.isNotEmpty() &&
                              targetQueue.map { it.id } == queueManager.state.queue.map { it.id }
            val preserveOrder = isSameQueue && preserveQueueSource
            val qState = if (preserveOrder && queueManager.state.allowAutoplay == allowAutoplay) queueManager.selectIndex(targetIndex)
                else queueManager.setQueue(targetQueue, targetIndex, preserveOrderIfSame = preserveOrder,
                    isUserQueue = effectiveIsUserQueue, allowAutoplay = allowAutoplay)
            _uiState.update {
                it.copy(
                    currentTrack = qState.currentTrack,
                    queue = qState.queue,
                    currentIndex = qState.currentIndex,
                    listenedQueueIndices = qState.listenedIndices,
                    isShuffled = qState.isShuffled,
                    isPlaying = true,
                    playbackPositionMs = initialPositionMs,
                    durationMs = track.duration * 1000,
                    errorMessage = null
                )
            }
            triggerPlayback(track, debounceMs = 0L, requestId = reqId, initialPositionMs = initialPositionMs)
        }

        playJob?.cancel()
        lyricsJob?.cancel()
        loadLyrics(track, reqId)

        if (_playerSettings.value.autoLoadMore && (audioPlayer?.queueManager ?: queueManager).isNearEnd(4)) {
            fetchAndAppendRadioTracks(track)
        }
    }

    private fun fetchAndAppendRadioTracks(seedTrack: Track) {
        if (audioPlayer != null) {
            audioPlayer.requestAutoQueueExtension()
            return
        }
        if (!_playerSettings.value.autoLoadMore || !queueManager.state.allowAutoplay) return
        if (radioJob?.isActive == true) return
        val requestId = currentPlaybackRequestId.get()
        radioJob = viewModelScope.launch {
            val batch = withContext(Dispatchers.IO) {
                com.auralis.music.domain.recommendations.RelatedQueueLoader.load(seedTrack, queueManager.state.queue,
                    radio = { song -> com.auralis.music.data.network.LocalizedContent.run {
                        innerTubeClient.getRadioTracks(song.id, song.artist, song.title)
                    } },
                    artistSongs = { artist -> innerTubeClient.search("$artist songs", InnerTubeClient.FILTER_SONGS).songs },
                    anchors = queueManager.state.let { st ->
                        st.listenedIndices.filter { it != st.currentIndex }.sortedDescending().mapNotNull { st.queue.getOrNull(it) }
                    })
            }
            if (!_playerSettings.value.autoLoadMore || requestId != currentPlaybackRequestId.get()) return@launch
            val qState = queueManager.appendTracks(batch)
            _uiState.update { it.copy(queue = qState.queue) }
        }
    }

    fun resume() {
        Log.d("AuralisPlayback", "[Action] resume (currently isPlaying=${_uiState.value.isPlaying})")
        if (audioPlayer != null) {
            audioPlayer.resume()
        } else {
            _uiState.update { it.copy(isPlaying = true) }
        }
    }

    fun pause() {
        Log.d("AuralisPlayback", "[Action] pause (currently isPlaying=${_uiState.value.isPlaying})")
        if (audioPlayer != null) {
            audioPlayer.pause()
        } else {
            _uiState.update { it.copy(isPlaying = false) }
        }
    }

    fun togglePlayPause() {
        Log.d("AuralisPlayback", "[UI Tap] togglePlayPause (currently isPlaying=${_uiState.value.isPlaying})")
        if (audioPlayer != null) {
            audioPlayer.togglePlayPause()
        } else {
            _uiState.update { it.copy(isPlaying = !it.isPlaying) }
        }
    }

    fun closePlayer() {
        if (connectRemote.value != null && !com.auralis.music.data.connect.AuralisConnect.dismissInactiveRemote()) return
        Log.d("AuralisPlayback", "[Action] closePlayer / stop and clear current song")
        currentPlaybackRequestId.incrementAndGet()
        playJob?.cancel()
        radioJob?.cancel()
        radioAdvanceJob?.cancel()
        lyricsJob?.cancel()
        if (audioPlayer != null) {
            audioPlayer.stop()
            audioPlayer.clearQueue()
            audioPlayer.clearCurrentTrack()
        } else {
            queueManager.setQueue(emptyList())
        }
        _uiState.update {
            it.copy(
                currentTrack = null,
                queue = emptyList(),
                currentIndex = 0,
                isPlaying = false,
                playbackPositionMs = 0L,
                durationMs = 0L,
                lyrics = null
            )
        }
        com.auralis.music.ui.theme.ArtworkPaletteCache.resetToDefault()
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0, _uiState.value.durationMs.coerceAtLeast(0))
        _playbackPositionMs.value = clamped
        _uiState.update { it.copy(playbackPositionMs = clamped) }
        if (audioPlayer != null) {
            val trackId = _uiState.value.currentTrack?.id
            seekJob?.cancel()
            // Rapid lyric taps should send only the latest seek to the audio engine.
            seekJob = viewModelScope.launch {
                delay(40L)
                if (_uiState.value.currentTrack?.id == trackId) audioPlayer.seekTo(clamped)
            }
        }
    }

    fun next() {
        Log.d("AuralisPlayback", "[PlayerViewModel] next() triggered")
        seekJob?.cancel()
        palettePreloadJob?.cancel()
        val reqId = currentPlaybackRequestId.incrementAndGet()

        context?.let { ctx ->
            val nextIdx = _uiState.value.currentIndex + 1
            _uiState.value.queue.getOrNull(nextIdx)?.let { nextTrack ->
                palettePreloadJob = viewModelScope.launch(Dispatchers.Default) {
                    com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(ctx, nextTrack)
                }
            }
        }

        if (audioPlayer != null) {
            val advanced = audioPlayer.next()
            if (advanced) {
                val cur = audioPlayer.currentTrack.value
                val isNear = audioPlayer.queueManager.isNearEnd(threshold = 4)
                if (cur != null && _playerSettings.value.autoLoadMore && isNear) {
                    fetchAndAppendRadioTracks(cur)
                }
                return
            }
            Log.d("AuralisPlayback", "[PlayerViewModel] audioPlayer.next() returned false (end of queue or single track). Handled by onNextCallback.")
            return
        }

        val nextTrack = queueManager.advanceNext(isUserSkip = true)
        if (nextTrack != null) {
            val qState = queueManager.state
            _uiState.update {
                it.copy(
                    currentTrack = nextTrack,
                    lyrics = null,
                    isLoadingLyrics = true,
                    currentIndex = qState.currentIndex,
                    listenedQueueIndices = qState.listenedIndices,
                    isPlaying = true,
                    playbackPositionMs = 0,
                    durationMs = nextTrack.duration * 1000,
                    errorMessage = null
                )
            }
            triggerPlayback(nextTrack, debounceMs = 0L, requestId = reqId)
            loadLyrics(nextTrack, reqId)

            if (_playerSettings.value.autoLoadMore && queueManager.isNearEnd(threshold = 4)) {
                fetchAndAppendRadioTracks(nextTrack)
            }
        } else {
            if (_playerSettings.value.autoLoadMore) {
                Log.d("AuralisPlayback", "[AutoRadio] End of queue reached in auto-radio mode -> advancing infinitely")
                handleInfiniteRadioAdvance(reqId)
            } else {
                _uiState.update { it.copy(isPlaying = false) }
            }
        }
    }

    private fun handleInfiniteRadioAdvance(reqId: Long) {
        if (audioPlayer != null) {
            audioPlayer.requestAutoQueueExtension(advanceWhenLoaded = true)
            return
        }
        if (!_playerSettings.value.autoLoadMore || !queueManager.state.allowAutoplay) {
            _uiState.update { it.copy(isPlaying = false) }
            return
        }
        radioAdvanceJob?.cancel()
        val curTrack = _uiState.value.currentTrack ?: audioPlayer?.currentTrack?.value
        Log.d("AuralisPlayback", "[AutoRadio] handleInfiniteRadioAdvance for '${curTrack?.title}' (reqId=$reqId)")
        radioAdvanceJob = viewModelScope.launch {
            var nextCandidate: Track? = null

            if (curTrack != null) {
                val batch = withContext(Dispatchers.IO) {
                    com.auralis.music.domain.recommendations.RelatedQueueLoader.load(curTrack, queueManager.state.queue,
                        radio = { song -> com.auralis.music.data.network.LocalizedContent.run {
                            innerTubeClient.getRadioTracks(song.id, song.artist, song.title)
                        } },
                        artistSongs = { artist -> innerTubeClient.search("$artist songs", InnerTubeClient.FILTER_SONGS).songs },
                        anchors = queueManager.state.let { st ->
                            st.listenedIndices.filter { it != st.currentIndex }.sortedDescending().mapNotNull { st.queue.getOrNull(it) }
                        })
                }
                if (!_playerSettings.value.autoLoadMore || reqId != currentPlaybackRequestId.get()) return@launch
                queueManager.appendTracks(batch)
                nextCandidate = batch.firstOrNull()
            }

            if (!_playerSettings.value.autoLoadMore || reqId != currentPlaybackRequestId.get()) return@launch
            // 4. Play found candidate seamlessly
            if (nextCandidate != null) {
                Log.d("AuralisPlayback", "[AutoRadio] Advancing to: '${nextCandidate.title}' by ${nextCandidate.artist}")
                if (audioPlayer != null) {
                    audioPlayer.appendTracks(listOf(nextCandidate))
                    val advanced = queueManager.advanceNext() ?: nextCandidate
                    _uiState.update {
                        it.copy(
                            currentTrack = advanced,
                            queue = queueManager.state.queue,
                            currentIndex = queueManager.state.currentIndex,
                            isPlaying = true,
                            playbackPositionMs = 0,
                            durationMs = advanced.duration * 1000,
                            errorMessage = null
                        )
                    }
                    audioPlayer.play(advanced, initialSeekMs = 0L)
                    audioPlayer.syncUpcomingGaplessTrack()
                    audioPlayer.persistQueue()
                } else {
                    queueManager.appendTracks(listOf(nextCandidate))
                    val advanced = queueManager.advanceNext() ?: nextCandidate
                    _uiState.update {
                        it.copy(
                            currentTrack = advanced,
                            queue = queueManager.state.queue,
                            currentIndex = queueManager.state.currentIndex,
                            isPlaying = true,
                            playbackPositionMs = 0,
                            durationMs = advanced.duration * 1000,
                            errorMessage = null
                        )
                    }
                    triggerPlayback(advanced, debounceMs = 0L, requestId = reqId)
                }
                loadLyrics(nextCandidate, reqId)

                if (_playerSettings.value.autoLoadMore && queueManager.isNearEnd(threshold = 4)) {
                    fetchAndAppendRadioTracks(nextCandidate)
                }
            } else {
                _uiState.update { it.copy(isPlaying = false, isBuffering = false,
                    errorMessage = "No related songs available yet. Try again shortly.") }
            }
        }
    }

    private var lastPreviousTapMs = 0L

    fun previous() {
        Log.d("AuralisPlayback", "[PlayerViewModel] previous() triggered")
        seekJob?.cancel()
        palettePreloadJob?.cancel()
        val now = System.currentTimeMillis()
        val isDoubleTap = (now - lastPreviousTapMs) <= 2000L
        lastPreviousTapMs = now

        if (_playbackPositionMs.value <= 3000 || isDoubleTap) {
            context?.let { ctx ->
                val prevIdx = _uiState.value.currentIndex - 1
                _uiState.value.queue.getOrNull(prevIdx)?.let { prevTrack ->
                    palettePreloadJob = viewModelScope.launch(Dispatchers.Default) {
                        com.auralis.music.ui.theme.ArtworkPaletteCache.updateForTrack(ctx, prevTrack)
                    }
                }
            }
        }
        if (audioPlayer != null) {
            audioPlayer.previous()
        } else {
            if (_playbackPositionMs.value > 3000 && !isDoubleTap) {
                seekTo(0)
                return
            }
            val reqId = currentPlaybackRequestId.incrementAndGet()
            val prevTrack = queueManager.advancePrevious(isUserSkip = true)
            if (prevTrack != null) {
                val qState = queueManager.state
                _uiState.update {
                    it.copy(
                        currentTrack = prevTrack,
                        lyrics = null,
                        isLoadingLyrics = true,
                        currentIndex = qState.currentIndex,
                        listenedQueueIndices = qState.listenedIndices,
                        isPlaying = true,
                        playbackPositionMs = 0,
                        durationMs = prevTrack.duration * 1000,
                        errorMessage = null
                    )
                }
                triggerPlayback(prevTrack, debounceMs = 0L, requestId = reqId)
                loadLyrics(prevTrack, reqId)
            } else {
                seekTo(0)
            }
        }
    }

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (audioPlayer != null) {
            audioPlayer.addToQueue(tracks)
        } else {
            val qState = queueManager.addToQueue(tracks)
            _uiState.update { it.copy(queue = qState.queue) }
            if (_uiState.value.currentTrack == null && tracks.isNotEmpty()) {
                playTrack(tracks.first(), qState.queue, 0, isUserQueue = true)
            }
        }
    }

    fun toggleShuffle() = setShuffle(!_uiState.value.isShuffled)

    /**
     * Play button for a whole list. With shuffle on it starts on a random song and shuffles the
     * rest (like Spotify); otherwise it plays from the top.
     */
    fun playAll(tracks: List<Track>, sourcePlaylistTitle: String? = null) {
        if (tracks.isEmpty()) return
        val start = if (_uiState.value.isShuffled) tracks.indices.random() else 0
        playTrack(tracks[start], tracks, start, sourcePlaylistTitle = sourcePlaylistTitle)
    }

    /** "Shuffle play": turns the device-wide shuffle on and plays [tracks] from a random song. */
    fun playShuffled(tracks: List<Track>, sourcePlaylistTitle: String? = null) {
        if (tracks.isEmpty()) return
        if (!_uiState.value.isShuffled) setShuffle(true)
        val start = tracks.indices.random()
        playTrack(tracks[start], tracks, start, sourcePlaylistTitle = sourcePlaylistTitle)
    }

    fun setShuffle(on: Boolean) {
        if (audioPlayer != null) {
            audioPlayer.setShuffle(on)
        } else {
            val qState = queueManager.setShuffle(on)
            _uiState.update {
                it.copy(
                    queue = qState.queue,
                    currentIndex = qState.currentIndex,
                    listenedQueueIndices = qState.listenedIndices,
                    isShuffled = qState.isShuffled
                )
            }
        }
    }

    fun toggleRepeat() {
        if (audioPlayer != null) {
            val nextMode = audioPlayer.toggleRepeat()
            _uiState.update { it.copy(repeatMode = nextMode) }
        } else {
            val nextMode = when (_uiState.value.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            queueManager.setRepeatMode(nextMode)
            _uiState.update { it.copy(repeatMode = nextMode) }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (audioPlayer != null) {
            audioPlayer.moveQueueItem(fromIndex, toIndex)
        } else {
            val qState = queueManager.moveItem(fromIndex, toIndex)
            _uiState.update { it.copy(queue = qState.queue, currentIndex = qState.currentIndex, listenedQueueIndices = qState.listenedIndices) }
        }
    }

    fun removeQueueItem(removeIndex: Int) {
        if (audioPlayer != null) {
            audioPlayer.removeQueueItem(removeIndex)
        } else {
            val qState = queueManager.removeItem(removeIndex)
            _uiState.update { it.copy(queue = qState.queue, currentIndex = qState.currentIndex, listenedQueueIndices = qState.listenedIndices) }
        }
    }

    /** False when nothing was queued because [track] is the song already playing. */
    fun playNext(track: Track): Boolean = playNext(listOf(track))

    /**
     * Queues [tracks] right after the current song. The song already playing is never queued
     * again behind itself; asking for only that song shows an "already playing" pill instead.
     * Returns false when nothing was queued.
     */
    fun playNext(tracks: List<Track>): Boolean {
        if (tracks.isEmpty()) return false
        val playingId = _uiState.value.currentTrack?.id
        val toQueue = if (playingId == null) tracks else tracks.filter { it.id != playingId }
        if (toQueue.isEmpty()) {
            com.auralis.music.ui.components.AppPillManager.showPill(
                com.auralis.music.ui.i18n.str(com.auralis.music.R.string.already_playing_x, tracks.first().title)
            )
            return false
        }
        // Asking again for the song that's already lined up next would only stack copies of it.
        if (toQueue.size == 1 && isAlreadyNext(toQueue.first())) {
            com.auralis.music.ui.components.AppPillManager.showPill(
                com.auralis.music.ui.i18n.str(com.auralis.music.R.string.already_playing_next_x, toQueue.first().title)
            )
            return false
        }
        playNextFiltered(toQueue)
        return true
    }

    /** True when [track] is the song queued right after the one playing. */
    private fun isAlreadyNext(track: Track): Boolean {
        val (queue, index) = audioPlayer?.queueState?.value?.let { it.queue to it.currentIndex }
            ?: _uiState.value.let { it.queue to it.currentIndex }
        if (index < 0) return false
        return queue.getOrNull(index + 1)?.id == track.id
    }

    private fun playNextFiltered(tracks: List<Track>) {
        if (audioPlayer != null) {
            audioPlayer.playNext(tracks)
        } else {
            if (_uiState.value.currentTrack == null) {
                playTrack(tracks.first(), tracks, 0, isUserQueue = true)
                return
            }
            val qState = queueManager.playNext(tracks)
            _uiState.update { it.copy(queue = qState.queue) }
        }
    }

    fun toggleFavorite(track: Track? = null) {
        val target = track ?: _uiState.value.currentTrack ?: return
        viewModelScope.launch {
            libraryRepository.toggleFavorite(target)
        }
    }

    fun setLyricsOffset(offsetMs: Long) {
        _uiState.update { it.copy(lyricsOffsetMs = offsetMs) }
    }

    private var inlineLyricsDesign = com.auralis.music.domain.model.PlayerDesign.NEW

    /** The saved choice for the design on screen: it lives in the account's synced settings. */
    fun applyInlineLyrics(design: com.auralis.music.domain.model.PlayerDesign, shown: Boolean) {
        inlineLyricsDesign = design
        _uiState.update { it.copy(showInlineLyrics = shown) }
    }

    private fun saveInlineLyrics(shown: Boolean) {
        val ctx = context ?: return
        val design = inlineLyricsDesign
        viewModelScope.launch(Dispatchers.IO) {
            val store = com.auralis.music.data.datastore.AppearanceSettingsDataStore(ctx)
            store.updateSettings(store.settingsFlow.first().withInlineLyrics(design, shown))
        }
    }

    fun showLyrics() {
        saveInlineLyrics(true)
        _uiState.update { it.copy(showLyricsView = false, showInlineLyrics = true, lyricsViewRequestId = it.lyricsViewRequestId + 1) }
    }

    fun hideLyrics() {
        saveInlineLyrics(false)
        _uiState.update { it.copy(showLyricsView = false, showInlineLyrics = false, lyricsViewRequestId = it.lyricsViewRequestId + 1) }
    }

    fun toggleLyricsView() {
        _uiState.update { it.copy(showLyricsView = !it.showLyricsView) }
    }

    fun setSleepTimer(minutes: Int) {
        if (audioPlayer != null) {
            if (minutes == -1) {
                audioPlayer.setSleepTimerEndOfTrack()
            } else if (minutes <= 0) {
                audioPlayer.cancelSleepTimer()
            } else {
                audioPlayer.setSleepTimer(minutes)
            }
            return
        }

        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            sleepTimerManager.cancel()
            _uiState.update { it.copy(sleepTimerSeconds = 0, isSleepTimerEndOfSong = false) }
        } else {
            sleepTimerManager.setTimer(minutes)
            _uiState.update { it.copy(sleepTimerSeconds = sleepTimerManager.getRemainingSeconds(), isSleepTimerEndOfSong = false) }
            startSleepTimerTicker()
        }
    }

    fun cancelSleepTimer() {
        setSleepTimer(0)
    }

    private fun startSleepTimerTicker() {
        sleepTimerJob = viewModelScope.launch {
            while (sleepTimerManager.isSet) {
                val remaining = sleepTimerManager.getRemainingSeconds()
                _uiState.update { it.copy(sleepTimerSeconds = remaining) }
                if (remaining <= 0L || sleepTimerManager.isExpired()) {
                    sleepTimerManager.cancel()
                    if (audioPlayer != null) {
                        audioPlayer.pause()
                    }
                    _uiState.update { it.copy(isPlaying = false, sleepTimerSeconds = 0, isSleepTimerEndOfSong = false) }
                    break
                }
                delay(1000L)
            }
        }
    }

    private fun refreshLyricsForResolvedPlayback() {
        val track = _uiState.value.currentTrack ?: return
        val player = audioPlayer ?: return
        if (player.currentTrack.value?.id != track.id) return
        val resolvedId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
        val playbackDuration = player.durationMs.value.takeIf { it > 0L } ?: return
        if (needsResolvedLyricsRefresh(lyricsLookupTrackId, track.id, lyricsLookupVideoId, resolvedId, lyricsLookupDurationMs, playbackDuration)) {
            Log.d("AuralisLyrics", "Refreshing lyrics for resolved playback: ${track.title}, videoId=$resolvedId, duration=$playbackDuration")
            loadLyrics(track, currentPlaybackRequestId.get(), forceSourceRefresh = true)
        }
    }

    private fun loadLyrics(
        track: Track,
        requestId: Long = currentPlaybackRequestId.get(),
        forceSourceRefresh: Boolean = false,
        restoringQueue: Boolean = false
    ) {
        lyricsJob?.cancel()
        val generation = lyricsLookupGeneration.incrementAndGet()
        fun isActive() = requestId == currentPlaybackRequestId.get() && generation == lyricsLookupGeneration.get()
        val resolvedIdAtStart = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
        val resolvedDurationAtStart = audioPlayer?.durationMs?.value?.takeIf { it > 0L }
            ?: _uiState.value.durationMs.takeIf { it > 0L } ?: track.duration * 1000L
        val safeFallback = if (forceSourceRefresh) {
            retainLyricsForResolvedPlayback(_uiState.value.lyrics, track, resolvedIdAtStart, resolvedDurationAtStart)
        } else null
        _uiState.update {
            it.copy(
                lyrics = if (forceSourceRefresh) safeFallback else
                    it.lyrics?.takeIf { lyricsTier(it) >= 2 && it.trackName?.equals(track.title, ignoreCase = true) == true },
                isLoadingLyrics = true
            )
        }
        lyricsJob = viewModelScope.launch {
            val imported = kotlinx.coroutines.withContext(Dispatchers.IO) {
                com.auralis.music.data.local.ImportedLyricsStore.read(track.id)
                    ?: com.auralis.music.data.local.ImportedLyricsStore.read(resolvedIdAtStart)
            }
            if (!isActive()) return@launch
            if (imported != null) {
                _uiState.update { it.copy(lyrics = imported, isLoadingLyrics = false) }
                return@launch
            }
            val effectiveVideoId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
            val effectiveDurationSec = com.auralis.music.data.network.AudioStreamResolver.getEffectiveDurationSec(track.id, track.duration)

            // 1. Instant check in local cache (memory + Room DB) for 0ms display
            val exactDurationMs = audioPlayer?.durationMs?.value?.takeIf { it > 0L }
                ?: _uiState.value.durationMs.takeIf { it > 0L }
                ?: (effectiveDurationSec * 1000L)
            lyricsLookupTrackId = track.id
            lyricsLookupVideoId = effectiveVideoId
            lyricsLookupDurationMs = exactDurationMs

            val currentSilence = audioPlayer?.audioLeadingSilenceMs?.value
            val cachedOnly = com.auralis.music.data.download.AuralisDownloadManager.useCachedLyricsOnly(track.id)
            val cached = if (forceSourceRefresh && !cachedOnly) null else withContext(Dispatchers.IO) {
                lyricsRepository.getCachedLyrics(
                    title = track.title,
                    artist = track.artist,
                    durationSec = effectiveDurationSec,
                    videoId = effectiveVideoId,
                    album = track.album,
                    channelTitle = track.channelTitle,
                    durationMs = exactDurationMs,
                    audioLeadingSilenceMs = currentSilence
                )
            }
            if (cachedOnly) {
                if (isActive()) _uiState.update { it.copy(lyrics = cached, isLoadingLyrics = false) }
                return@launch
            }
            val manualProvider = withContext(Dispatchers.IO) {
                com.auralis.music.data.local.LyricsProviderChoices.read(track.id, effectiveVideoId, track.title, track.artist, exactDurationMs)
            }
            if (manualProvider != null && isActive()) {
                val cachedPick = cached?.takeIf { it.provider == manualProvider }
                val needsBetterLyricsUpgrade = manualProvider == LyricsProvider.BETTER_LYRICS &&
                    lyricsTier(cachedPick) < 2 && exactDurationMs > 0L
                val selected = try { withContext(Dispatchers.IO) {
                    if (cachedPick != null && !needsBetterLyricsUpgrade) cachedPick
                    else lyricsRepository.fetchFromProvider(
                        manualProvider, track.title, track.artist, effectiveDurationSec, effectiveVideoId,
                        track.album, track.channelTitle, exactDurationMs, currentSilence) ?: cachedPick
                } } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                  catch (_: Exception) { null }
                if (selected != null && isActive()) {
                    _uiState.update { it.copy(lyrics = selected, isLoadingLyrics = false) }
                    triggerAiTranslation(track, selected, requestId)
                    return@launch
                }
            }
            suspend fun upgradeSpicy(): Boolean {
                // The source and the animation are separate choices: Spicy leads whichever style is on.
                if (!isActive()) return false
                val upgraded = try {
                    withContext(Dispatchers.IO) {
                        lyricsRepository.upgradeSpicy(track.title, track.artist, effectiveDurationSec,
                            effectiveVideoId, track.album, track.channelTitle, exactDurationMs,
                            audioPlayer?.audioLeadingSilenceMs?.value ?: currentSilence,
                            com.auralis.music.data.network.SpicyRecordingMatcher.spotifyId(track.id))
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    null
                }
                if (upgraded != null && isActive()) {
                    _uiState.update { state -> state.copy(
                        lyrics = selectSettledLyrics(null, state.lyrics, upgraded),
                        isLoadingLyrics = false) }
                    if (_uiState.value.lyrics === upgraded) triggerAiTranslation(track, upgraded, requestId)
                    return true
                }
                return false
            }
            // Spicy runs beside the normal race. Its answer usually lands 2-3s after a faster
            // provider's, so the race's pick is held back (up to SPICY_WAIT_MS from here) while
            // Spicy is still looking, instead of showing one source and swapping to Spicy.
            // A paused, restored queue can wait for the first interaction before
            // racing remote providers. Playback or opening lyrics wakes it immediately.
            if (restoringQueue) {
                kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                    _uiState.first { it.isPlaying || it.isBuffering || it.showLyricsView || it.showInlineLyrics }
                }
                if (!isActive()) return@launch
            }
            val spicyStartedAt = android.os.SystemClock.elapsedRealtime()
            val spicyJob = async { upgradeSpicy() }
            fun spicyPending() = spicyJob.isActive &&
                android.os.SystemClock.elapsedRealtime() - spicyStartedAt < SPICY_WAIT_MS
            suspend fun awaitSpicyPriorityWindow() {
                if (spicyPending()) {
                    val left = SPICY_WAIT_MS - (android.os.SystemClock.elapsedRealtime() - spicyStartedAt)
                    kotlinx.coroutines.withTimeoutOrNull(left.coerceAtLeast(0L)) { spicyJob.await() }
                }
            }
            // Non-Musixmatch word sync can settle from cache. Musixmatch remains
            // visible while the other word sources get one chance to replace it.
            if (cached != null && lyricsTier(cached) == 3 && cached.provider != LyricsProvider.MUSIXMATCH &&
                cached.timingSelectionVersion >= com.auralis.music.data.network.LyricsTimingConsensus.VERSION) {
                if (cached.provider != LyricsProvider.SPICY_LYRICS) awaitSpicyPriorityWindow()
                if (isActive()) {
                    _uiState.update { it.copy(lyrics = selectSettledLyrics(cached, it.lyrics, null), isLoadingLyrics = false) }
                    triggerAiTranslation(track, _uiState.value.lyrics, requestId)
                }
                // MetroLyrics speaker layout (7.7): a cached word-sync entry written without
                // line-level speakers (older cache rows, or a speaker-less source that won the
                // race) gets one background look per session for a speaker-tagged copy. The
                // cached lyrics stay on screen; they are only replaced if one is found.
                val enrichKey = (effectiveVideoId.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}::$effectiveDurationSec").lowercase()
                if (!com.auralis.music.data.network.LyricsClient.hasSpeakerMetadata(cached) &&
                    isMetroLyricsMode() && lyricsUpgradeAttempted.add(enrichKey)
                ) {
                    val enriched = try {
                        withContext(Dispatchers.IO) {
                            lyricsRepository.enrichSpeakerMetadata(
                                title = track.title,
                                artist = track.artist,
                                durationSec = effectiveDurationSec,
                                videoId = effectiveVideoId,
                                album = track.album,
                                channelTitle = track.channelTitle,
                                durationMs = exactDurationMs,
                                audioLeadingSilenceMs = audioPlayer?.audioLeadingSilenceMs?.value ?: currentSilence
                            )
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        null
                    }
                    if (enriched != null && isActive()) {
                        _uiState.update { it.copy(lyrics = selectSettledLyrics(null, it.lyrics, enriched), isLoadingLyrics = false) }
                        triggerAiTranslation(track, _uiState.value.lyrics, requestId)
                    }
                }
                return@launch
            }

            // Show cached line sync while searching, but hold Musixmatch word sync until
            // the other word providers have had a chance to answer.
            // A network upgrade is only attempted once per unique (title, artist, duration)
            // track per session, and the result is kept only if it ranks higher.
            val cachedIsUsable = lyricsTier(cached) >= 2 && cached?.provider != LyricsProvider.MUSIXMATCH
            val showCached = cachedIsUsable && (cached?.provider == LyricsProvider.SPICY_LYRICS || !spicyPending())
            if (isActive()) {
                _uiState.update {
                    val visible = selectSettledLyrics(cached.takeIf { showCached }, it.lyrics, safeFallback)
                    it.copy(lyrics = visible, isLoadingLyrics = visible == null)
                }
                if (showCached) {
                    triggerAiTranslation(track, _uiState.value.lyrics, requestId)
                }
            }

            val trackKey = (effectiveVideoId.takeIf { it.isNotBlank() } ?: "${track.title}::${track.artist}::$effectiveDurationSec").lowercase()
            if (cachedIsUsable && !lyricsUpgradeAttempted.add(trackKey)) {
                awaitSpicyPriorityWindow()
                if (isActive()) {
                    _uiState.update {
                        it.copy(lyrics = selectSettledLyrics(cached, it.lyrics, null), isLoadingLyrics = false)
                    }
                    if (!showCached) triggerAiTranslation(track, _uiState.value.lyrics, requestId)
                }
                return@launch
            }

            try {
                // 2. Background network cascade (LRCLIB, JioSaavn, NetEase, KuGou, Musixmatch, etc.)
                // Early synced results are shown only if they beat what's on screen,
                // and never after the final answer has landed.
                val finalDelivered = java.util.concurrent.atomic.AtomicBoolean(false)
                val data = searchForTimedLyrics(
                    timedLyricsVisible = {
                        !forceSourceRefresh && isActive() && lyricsTier(_uiState.value.lyrics) >= 2
                    },
                    // A full pass can take 8-13s when only another version's lyrics exist (e.g. a
                    // radio edit). End the spinner after it instead of holding it through every
                    // retry; a retry's timed interim still replaces the empty state.
                    onUntimedAttempt = {
                        if (isActive()) _uiState.update { it.copy(isLoadingLyrics = false) }
                    },
                    search = { attempt ->
                        if (attempt > 0) Log.d("AuralisLyrics", "Retrying timed lyrics lookup: attempt ${attempt + 1}")
                        // Audio resolution can finish after the first lyrics request starts.
                        // Refresh its matched ID, duration and leading silence on every pass.
                        val resolvedVideoId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
                        val resolvedDurationSec = com.auralis.music.data.network.AudioStreamResolver.getEffectiveDurationSec(track.id, track.duration)
                        val resolvedDurationMs = audioPlayer?.durationMs?.value?.takeIf { it > 0L }
                            ?: _uiState.value.durationMs.takeIf { it > 0L }
                            ?: (resolvedDurationSec * 1000L)
                        val lookupDurationSec = if (resolvedDurationMs > 0L) {
                            (resolvedDurationMs + 500L) / 1000L
                        } else resolvedDurationSec
                        withContext(Dispatchers.IO) {
                            lyricsRepository.getLyricsWithInterim(
                                title = track.title,
                                artist = track.artist,
                                durationSec = lookupDurationSec,
                                videoId = resolvedVideoId,
                                album = track.album,
                                channelTitle = track.channelTitle,
                                durationMs = resolvedDurationMs,
                                audioLeadingSilenceMs = audioPlayer?.audioLeadingSilenceMs?.value ?: currentSilence,
                                // A prior plain/empty result may be cached; retry the sources.
                                forceRefresh = true,
                                onInterim = { interim ->
                                    if (!finalDelivered.get() && lyricsTier(interim) >= 2 && isActive() && !spicyPending()) {
                                        _uiState.update { state ->
                                            if (!finalDelivered.get() && lyricsTier(state.lyrics) < 2) {
                                                state.copy(lyrics = interim, isLoadingLyrics = false)
                                            } else state
                                        }
                                    }
                                }
                            )
                        }
                    }
                )
                finalDelivered.set(true)
                // Let a Spicy lookup still in flight answer first; past the wait, the race's pick
                // shows and a late Spicy result can still replace it.
                awaitSpicyPriorityWindow()

                if (isActive()) {
                    _uiState.update { state ->
                        state.copy(
                            lyrics = selectSettledLyrics(cached, state.lyrics, data),
                            isLoadingLyrics = false
                        )
                    }
                    if (data != null || !showCached) {
                        triggerAiTranslation(track, _uiState.value.lyrics, requestId)
                    }
                }
                if (data == null || lyricsTier(data) <= lyricsTier(cached)) {
                    lyricsUpgradeAttempted.remove(trackKey)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lyricsUpgradeAttempted.remove(trackKey)
                if (isActive()) {
                    _uiState.update { it.copy(lyrics = selectSettledLyrics(cached, it.lyrics, safeFallback), isLoadingLyrics = false) }
                }
            }
        }
    }

    /** Whether MetroLyrics (the only view with a speaker-aware layout) is the active lyrics style. */
    private suspend fun isMetroLyricsMode(): Boolean {
        val ctx = context ?: return false
        return try {
            val settings = com.auralis.music.data.datastore.AppearanceSettingsDataStore(ctx).settingsFlow.first()
            com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(settings.lyricsAnimation) ==
                com.auralis.music.domain.model.LyricsAnimationMode.METRO_LYRICS
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            false
        }
    }

    @Synchronized
    private fun triggerAiTranslation(track: Track, lyricsData: LyricsData?, requestId: Long) {
        if (lyricsData == null || lyricsData.lines.isEmpty() || requestId != currentPlaybackRequestId.get()) return
        val previous = translationInput
        if (translationJob?.isActive == true && previous?.first == requestId &&
            AiLyricsTranslator.sameTranslationInput(lyricsData, previous.second)) return
        translationJob?.cancel()
        translationInput = requestId to lyricsData
        translationJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val settings = context?.let { ctx ->
                    val dataStore = com.auralis.music.data.datastore.AiTranslationDataStore(ctx)
                    dataStore.settingsFlow.first()
                } ?: com.auralis.music.domain.model.AiTranslationSettings()

                val translated = AiLyricsTranslator.translateLyrics(
                    trackId = track.id,
                    lyrics = lyricsData,
                    settings = settings
                )
                if (translated != null && requestId == currentPlaybackRequestId.get()) {
                    _uiState.update { current ->
                        if (current.currentTrack?.id != track.id) return@update current
                        val visible = current.lyrics ?: return@update current
                        val result = AiLyricsTranslator
                            .applyTranslation(visible, translated) ?: return@update current
                        current.copy(lyrics = result)
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun searchLyricsManually(customTitle: String, customArtist: String) {
        val track = _uiState.value.currentTrack ?: return
        val reqId = currentPlaybackRequestId.get()
        _uiState.update { it.copy(isLoadingLyrics = true) }
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            val effectiveVideoId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
            val effectiveDurationSec = com.auralis.music.data.network.AudioStreamResolver.getEffectiveDurationSec(track.id, track.duration)
            val exactDurationMs = audioPlayer?.durationMs?.value?.takeIf { it > 0L }
                ?: _uiState.value.durationMs.takeIf { it > 0L }
                ?: (effectiveDurationSec * 1000L)
            val data = withContext(Dispatchers.IO) {
                lyricsRepository.getLyrics(
                    title = customTitle.ifBlank { track.title },
                    artist = customArtist.ifBlank { track.artist },
                    durationSec = effectiveDurationSec,
                    videoId = effectiveVideoId,
                    album = track.album,
                    channelTitle = track.channelTitle,
                    durationMs = exactDurationMs,
                    forceRefresh = true
                )
            }
            if (reqId == currentPlaybackRequestId.get()) {
                _uiState.update { it.copy(lyrics = data, isLoadingLyrics = false) }
                triggerAiTranslation(track, data, reqId)
            }
        }
    }

    // ── Lyrics provider sheet: ask one source at a time and switch to its lyrics ──
    private val _lyricsProviderPicks = MutableStateFlow(LyricsProviderPicks())
    val lyricsProviderPicks: StateFlow<LyricsProviderPicks> = _lyricsProviderPicks.asStateFlow()
    private val providerPickResults = java.util.concurrent.ConcurrentHashMap<LyricsProvider, LyricsData>()

    fun selectableLyricsProviders(): List<LyricsProvider> = lyricsRepository.selectableProviders()

    private fun providerPicksFor(trackId: String): LyricsProviderPicks {
        val picks = _lyricsProviderPicks.value
        if (picks.trackId == trackId) return picks
        providerPickResults.clear()
        return LyricsProviderPicks(trackId = trackId).also { _lyricsProviderPicks.value = it }
    }

    private fun setProviderStatus(
        trackId: String,
        provider: LyricsProvider,
        status: LyricsProviderStatus,
        syncType: SyncType? = null
    ) {
        _lyricsProviderPicks.update { picks ->
            if (picks.trackId != trackId) picks else picks.copy(
                status = picks.status + (provider to status),
                syncTypes = if (syncType != null) picks.syncTypes + (provider to syncType) else picks.syncTypes
            )
        }
    }

    /**
     * Fetches [provider] alone for the playing song, or reuses what it already returned.
     * Found lyrics replace the shown ones at once and become this song's cached choice.
     */
    fun pickLyricsProvider(provider: LyricsProvider) {
        val track = _uiState.value.currentTrack ?: return
        val requestId = currentPlaybackRequestId.get()
        val picks = providerPicksFor(track.id)
        providerPickResults[provider]?.let { found ->
            if (provider != LyricsProvider.BETTER_LYRICS || lyricsTier(found) >= 2) {
                applyPickedLyrics(track, found)
                return
            }
        }
        if (picks.status[provider] == LyricsProviderStatus.FETCHING) return
        setProviderStatus(track.id, provider, LyricsProviderStatus.FETCHING)
        viewModelScope.launch {
            val effectiveVideoId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
            val effectiveDurationSec = com.auralis.music.data.network.AudioStreamResolver.getEffectiveDurationSec(track.id, track.duration)
            val player = audioPlayer?.takeIf { it.currentTrack.value?.id == track.id }
            val loadedDuration = player?.durationMs?.value?.takeIf { it > 0L }
            val playbackDuration = loadedDuration ?: if (provider == LyricsProvider.BETTER_LYRICS && player != null) {
                kotlinx.coroutines.withTimeoutOrNull(2_000L) {
                    player.durationMs.first { it > 0L }
                }
            } else null
            if (requestId != currentPlaybackRequestId.get()) return@launch
            val exactDurationMs = playbackDuration
                ?: _uiState.value.durationMs.takeIf { it > 0L }
                ?: (effectiveDurationSec * 1000L)
            val data = try {
                withContext(Dispatchers.IO) {
                    suspend fun fetch(duration: Long) = lyricsRepository.fetchFromProvider(
                        provider = provider,
                        title = track.title,
                        artist = track.artist,
                        durationSec = effectiveDurationSec,
                        videoId = effectiveVideoId,
                        album = track.album,
                        channelTitle = track.channelTitle,
                        durationMs = duration,
                        audioLeadingSilenceMs = audioPlayer?.audioLeadingSilenceMs?.value
                    )
                    val first = fetch(exactDurationMs)
                    val measured = player?.durationMs?.value ?: 0L
                    if (provider == LyricsProvider.BETTER_LYRICS && lyricsTier(first) < 2 &&
                        requestId == currentPlaybackRequestId.get() && measured > 0L &&
                        (measured + 500L) / 1000L != (exactDurationMs + 500L) / 1000L
                    ) fetch(measured) ?: first else first
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (_uiState.value.currentTrack?.id == track.id)
                    setProviderStatus(track.id, provider,
                        if (e is com.auralis.music.data.network.LyricsClient.OtherVersionTiming) LyricsProviderStatus.OTHER_VERSION
                        else LyricsProviderStatus.UNAVAILABLE)
                Log.w("AuralisLyrics", "[pickLyricsProvider] $provider failed: ${e.message}")
                return@launch
                null
            }
            if (requestId != currentPlaybackRequestId.get() || _uiState.value.currentTrack?.id != track.id) return@launch
            if (data == null || data.lines.isEmpty()) {
                setProviderStatus(track.id, provider, LyricsProviderStatus.NOT_FOUND)
            } else {
                providerPickResults[provider] = data
                setProviderStatus(track.id, provider, LyricsProviderStatus.FOUND, data.syncType)
                applyPickedLyrics(track, data)
            }
        }
    }

    private fun applyPickedLyrics(track: Track, data: LyricsData) {
        // The copy being replaced stays one tap away as "found".
        _uiState.value.lyrics?.takeIf { it.lines.isNotEmpty() && it.provider != data.provider }?.let { shown ->
            providerPickResults.putIfAbsent(shown.provider, shown)
            setProviderStatus(track.id, shown.provider, LyricsProviderStatus.FOUND, shown.syncType)
        }
        // A race still running for this song must not overwrite the user's pick.
        lyricsLookupGeneration.incrementAndGet()
        lyricsJob?.cancel()
        val reqId = currentPlaybackRequestId.get()
        _uiState.update { it.copy(lyrics = data, isLoadingLyrics = false) }
        triggerAiTranslation(track, data, reqId)
        viewModelScope.launch(Dispatchers.IO) {
            val effectiveVideoId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
            val effectiveDurationSec = com.auralis.music.data.network.AudioStreamResolver.getEffectiveDurationSec(track.id, track.duration)
            lyricsRepository.useLyrics(data, track.title, track.artist, effectiveDurationSec, effectiveVideoId)
            com.auralis.music.data.local.LyricsProviderChoices.save(track.id, effectiveVideoId, track.title, track.artist,
                audioPlayer?.durationMs?.value?.takeIf { it > 0 } ?: effectiveDurationSec * 1000L, data.provider)
        }
    }

    fun getAudioPlayer(): AuralisAudioPlayer? = audioPlayer

    override fun onCleared() {
        super.onCleared()
        // Do NOT call closePlayer() here.
        // PlayerViewModel lifecycle is bound to the Activity/UI, while AuralisAudioPlayer
        // and AuralisMediaService are bound to the application/service lifecycle for
        // persistent background playback. Clearing the UI must never stop or reset audio.
    }
}

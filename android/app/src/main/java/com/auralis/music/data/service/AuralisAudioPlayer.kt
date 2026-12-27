package com.auralis.music.data.service

import com.auralis.music.data.service.usb.DirectUsb
import com.auralis.music.data.service.usb.DirectUsbSink
import com.auralis.music.studio.SoundStudio
import com.auralis.music.studio.StudioProcessor
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.data.local.mapper.toEntity
import com.auralis.music.data.network.AudioStreamResolver
import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.data.network.JioSaavnAudio
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.Track
import com.auralis.music.service.AuralisMediaService
import com.auralis.music.ui.components.getHighResArtworkUrl
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * High-Reliability Dual-Engine Audio Player for Auralis.
 * 
 * - Primary Engine: Native AndroidX ExoPlayer with configured HttpDataSource headers (User-Agent, Referer, Origin)
 *   and automatic host blacklisting on 429/403 errors.
 * - Fallback Engine: YouTube Audio Engine embedded in hardware WebView (used only when direct streams fail).
 * - Coordinated Engine Handoff: Zero conflicting play()/pause() calls to prevent AbortError.
 */
@UnstableApi
class AuralisAudioPlayer private constructor(context: Context) : PlaybackClockSource {

    private val appContext = context.applicationContext
    val youTubeEngine = YouTubeAudioEngine(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val studio = SoundStudio.get(appContext)
    val playbackSpeed = studio.bank.map { it.current.tempo.speed }
        .stateIn(scope, SharingStarted.Eagerly, studio.bank.value.current.tempo.speed)

    fun setPlaybackSpeed(speed: Float) {
        if (speed.isFinite()) studio.update { copy(tempo = tempo.copy(speed = speed.coerceIn(.1f, 8f))) }
    }

    private val settingsDataStore = com.auralis.music.data.datastore.SettingsDataStore(appContext)
    private var settingsLoaded = false
    private var runtimeSettings = com.auralis.music.domain.model.PlayerSettings()
    private val queuePersistenceMutex = Mutex()
    private var savedSnapshot: Pair<com.auralis.music.domain.model.QueueState, String>? = null
    private val awaitingAutoAdvance = MutableStateFlow(false)
    private var queueRestoreComplete = false
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    internal val output = AudioOutput(appContext, audioManager)
    internal val directUsb = DirectUsb(appContext, ::restartForUsb)

    private fun restartForUsb(enabled: Boolean) {
        transitionController?.cancel(resetAttempt = true)
        output.usb(null)
        val player = exoPlayer
        if (!enabled) syncWantsPlay = false
        if (enabled && !isUsingExoPlayer && _currentTrack.value != null) {
            youTubeEngine.pause()
            directUsb.disable("Start a native track before enabling exclusive output. Web audio uses Android playback.")
            return
        }
        val resume = enabled && player.playWhenReady && isUsingExoPlayer
        val position = player.currentPosition
        player.pause()
        player.stop()
        player.setHandleAudioBecomingNoisy(!enabled)
        if (isUsingExoPlayer && player.currentMediaItem != null) {
            player.seekTo(position)
            player.prepare()
            if (resume) player.play()
        }
    }

    private var outputMonitor: Job? = null
    private fun refreshOutput() {
        val settings = studio.bank.value.current
        val direct = directUsb.target
        if (direct != null && (settings.curve.gain(settings.volume) != 1f ||
                exoPlayer.playbackParameters != androidx.media3.common.PlaybackParameters.DEFAULT ||
                exoPlayer.skipSilenceEnabled)) {
            directUsb.disable("Exclusive output paused. Check Studio volume, speed, pitch and skip silence.")
            return
        }
        val bypass = output.update(if (isUsingExoPlayer && direct == null) exoPlayer else null,
            settings, transitionController?.isMixing == true)
        if (bypass && transitionController?.isMixing != true && !studioBypass) transitionController?.cancel(resetAttempt = true)
        studioBypass = bypass
    }
    @Volatile private var studioBypass = false

    private val connectedAudioDevices = mutableSetOf<Int>()
    private val audioDeviceCallback = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(devices: Array<out android.media.AudioDeviceInfo>) {
            studio.refreshOutput(_isSpeakerForced.value)
            if (directUsb.target == null) directUsb.refresh()
            val newBluetoothOutput = devices.any { device ->
                device.id !in connectedAudioDevices && device.isSink && device.type in setOf(
                    android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
                    android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER
                )
            }
            connectedAudioDevices.addAll(devices.map { it.id })
            if (newBluetoothOutput && runtimeSettings.resumeOnBluetoothConnect &&
                !_isSpeakerForced.value && !_isPlaying.value && !_isBuffering.value &&
                !syncWantsPlay && audioManager.mode == android.media.AudioManager.MODE_NORMAL &&
                _currentTrack.value != null && !isGuestListenTogether.value && !isMediaMuted()) {
                resume()
            }
        }

        override fun onAudioDevicesRemoved(devices: Array<out android.media.AudioDeviceInfo>) {
            studio.refreshOutput(_isSpeakerForced.value)
            if (devices.any { it.id == directUsb.target?.android?.id }) directUsb.disable("Audio device disconnected")
            if (devices.any { it.id == output.state.value.usbDevice }) output.usb(null)
            connectedAudioDevices.removeAll(devices.map { it.id }.toSet())
        }
    }
    private val mediaVolumeObserver = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) { pauseIfMediaMuted() }
    }

    private fun isMediaMuted(): Boolean = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) == 0 ||
        audioManager.isStreamMute(android.media.AudioManager.STREAM_MUSIC)

    private fun pauseIfMediaMuted() {
        if (runtimeSettings.pauseOnMediaMute && _isPlaying.value && isMediaMuted()) pause()
    }

    private val queueDataStore = com.auralis.music.data.datastore.QueueDataStore(appContext)
    private val database by lazy { AuralisDatabase.getInstance(appContext) }
    private val trackDao by lazy { database.trackDao() }

    val queueManager = com.auralis.music.domain.model.AudioQueueManager()
    private val _queueState = MutableStateFlow(queueManager.state)
    val queueState: StateFlow<com.auralis.music.domain.model.QueueState> = _queueState.asStateFlow()

    var isGaplessEnabled: Boolean = true
        private set
    var currentAudioQuality: com.auralis.music.domain.model.AudioQuality = com.auralis.music.domain.model.AudioQuality.AUTO
        private set
    private var enqueuedNextTrack: Track? = null
    private var onGaplessTransitionCallback: ((Track) -> Unit)? = null
    private val transitionFilter = com.auralis.music.data.service.automix.AutoMixFilterProcessor()
    private var transitionController: AudioTransitionController? = null
    /** Includes hosting a room; mixing locally would put listeners on a different timeline. */
    var synchronizedPlaybackActive: () -> Boolean = { false }

    private fun transitionsEligible(): Boolean = directUsb.target == null && !studioBypass && isUsingExoPlayer && !stopAtEndOfTrack &&
        !isGuestListenTogether.value && !roomHoldActive && !synchronizedPlaybackActive() && connectHook?.remote() == null

    private var lastPrefetchRetryMs = 0L

    /** A preload skipped while the song was still buffering (or paused) is never retried by events alone. */
    private fun retryMissedPrefetch() {
        if (!isUsingExoPlayer || !_isPlaying.value || stopAtEndOfTrack || isGuestListenTogether.value) return
        if (!(isGaplessEnabled || runtimeSettings.crossfadeEnabled || runtimeSettings.automixEnabled)) return
        if (enqueuedNextTrack != null || exoPlayer.mediaItemCount != 1 || prefetchJob?.isActive == true) return
        if (transitionController?.isMixing == true) return
        val next = queueManager.gaplessNextTrack() ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastPrefetchRetryMs < 5_000L) return
        lastPrefetchRetryMs = now
        prefetchTrack(next)
    }

    private fun updateAudioTransitions() {
        retryMissedPrefetch()
        val current = _currentTrack.value ?: return
        if (!(runtimeSettings.crossfadeEnabled || runtimeSettings.automixEnabled) || !transitionsEligible()) {
            transitionController?.cancel()
            return
        }
        val controller = transitionController ?: AudioTransitionController(
            primary = exoPlayer, primaryFilter = transitionFilter, scope = scope,
            createIncoming = ::createTransitionPlayer,
            createAnalyzer = { com.auralis.music.data.service.automix.AutoMixAnalyzer(appContext) },
            eligible = ::transitionsEligible,
            onTransition = ::commitQueuedTransition,
            onFinished = {
                if (isUsingExoPlayer) {
                    _isPlaying.value = exoPlayer.isPlaying
                    _isBuffering.value = exoPlayer.playbackState == Player.STATE_BUFFERING
                    _playbackPositionMs.value = exoPlayer.currentPosition.coerceAtLeast(0L)
                }
            }
        ).also { transitionController = it }
        runCatching { controller.tick(current, enqueuedNextTrack, queueManager.state.currentIndex, runtimeSettings) }
            .onFailure { controller.cancel(); Log.w("AuralisPlayback", "Audio transition unavailable; continuing normal playback", it) }
    }

    private fun createTransitionPlayer(filter: com.auralis.music.data.service.automix.AutoMixFilterProcessor): ExoPlayer {
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
            com.auralis.music.data.network.NetworkClientProvider.okHttpClient
        ).setUserAgent("Mozilla/5.0").setDefaultRequestProperties(mapOf("Accept" to "*/*"))
        val sources = androidx.media3.datasource.DefaultDataSource.Factory(appContext, SongCache.dataSourceFactory(appContext, http))
        val effects = StudioProcessor(studio.fx)
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false).setAudioProcessors(arrayOf(filter, effects)).build()
        }
        return ExoPlayer.Builder(appContext, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(appContext).setDataSourceFactory(sources))
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(5_000, 20_000, 250, 500).build())
            .build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
                setHandleAudioBecomingNoisy(false)
                setPreferredAudioDevice(preferredAudioDevice)
                setWakeMode(C.WAKE_MODE_NETWORK)
                addListener(object : Player.Listener {
                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = effects.tags.update(tracks)
                })
                volume = 0f
            }
    }

    private fun commitQueuedTransition(nextTrack: Track, positionMs: Long) {
        recovery.reset()
        val advancedTrack = queueManager.advanceNext() ?: nextTrack
        _queueState.value = queueManager.state
        _currentTrack.value = com.auralis.music.data.download.DownloadArtworkPolicy.display(advancedTrack,
            com.auralis.music.data.download.AuralisDownloadManager.downloadedCoverChoices.value[advancedTrack.id])
        _durationMs.value = advancedTrack.duration * 1000L
        _playbackPositionMs.value = positionMs
        // Drop only consumed items; the playing item becomes index zero before the next preload.
        val consumed = exoPlayer.currentMediaItemIndex
        if (consumed > 0) exoPlayer.removeMediaItems(0, consumed)
        publishDiscordPresenceNow()
        enqueuedNextTrack = null
        persistQueue()
        onGaplessTransitionCallback?.invoke(_currentTrack.value ?: advancedTrack)
        // Don't tear down the overlapping decoder while it hands audio back to the session player.
        scope.launch {
            while (transitionController?.isMixing == true) delay(50)
            syncUpcomingGaplessTrack()
        }
        if (canExtendQueue() && queueManager.isNearEnd(4)) requestAutoQueueExtension()
    }

    private val sleepTimerManager = com.auralis.music.domain.model.SleepTimerManager()
    private var sleepTimerJob: Job? = null
    private val _sleepTimerSeconds = MutableStateFlow(0L)
    val sleepTimerSeconds: StateFlow<Long> = _sleepTimerSeconds.asStateFlow()

    private val _isSleepTimerEndOfSong = MutableStateFlow(false)
    val isSleepTimerEndOfSong: StateFlow<Boolean> = _isSleepTimerEndOfSong.asStateFlow()

    @Volatile
    var stopAtEndOfTrack: Boolean = false
        private set

    private val _needsWebView = MutableStateFlow(false)
    val needsWebView: StateFlow<Boolean> = _needsWebView.asStateFlow()

    init {

        Log.d("AuralisPlayback", "[AuralisAudioPlayer] Initialized singleton instance")
        com.auralis.music.data.network.AudioStreamResolver.init(appContext)

        // Restore persisted queue asynchronously if player is freshly initialized
        scope.launch(Dispatchers.IO) {
            try {
                if (!settingsDataStore.settingsFlow.first().persistentQueue) {
                    queuePersistenceMutex.withLock { queueDataStore.clearPersistedQueue() }
                    return@launch
                }
                val persisted = queueDataStore.persistedQueueFlow.first()
                if (persisted.tracks.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        if (settingsDataStore.settingsFlow.first().persistentQueue && queueManager.state.queue.isEmpty()) {
                            val repeatMode = try {
                                com.auralis.music.domain.model.RepeatMode.valueOf(persisted.repeatMode)
                            } catch (_: Exception) {
                                com.auralis.music.domain.model.RepeatMode.OFF
                            }
                            queueManager.setQueue(
                                tracks = persisted.tracks,
                                startIndex = persisted.currentIndex,
                                preserveOrderIfSame = false,
                                isUserQueue = persisted.isUserQueue && (persisted.tracks.size > 1 || !persisted.allowAutoplay),
                                keepShuffle = false,
                                allowAutoplay = persisted.allowAutoplay
                            )
                            queueManager.setRepeatMode(repeatMode)
                            // Shuffle was saved but never restored, so it silently turned off
                            // every time the app restarted.
                            queueManager.restoreShuffleFlag(persisted.isShuffled, persisted.originalOrderIds)
                            queueManager.restoreListenedIndices(persisted.listenedIndices)
                            _queueState.value = queueManager.state
                            val cur = queueManager.state.currentTrack
                            if (cur != null && _currentTrack.value == null) {
                                _currentTrack.value = com.auralis.music.data.download.DownloadArtworkPolicy.display(cur,
                                    com.auralis.music.data.download.AuralisDownloadManager.downloadedCoverChoices.value[cur.id])
                                _playbackPositionMs.value = persisted.lastPositionMs
                                _durationMs.value = cur.duration * 1000L
                            }
                            Log.d("AuralisPlayback", "[Persistence] Restored queue from disk: ${persisted.tracks.size} tracks, index=${persisted.currentIndex}, isUserQueue=${persisted.isUserQueue}")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("AuralisPlayback", "[Persistence] Failed to restore queue on init: ${e.message}")
            } finally {
                // Shuffle is one device-wide switch: it comes back even when the queue wasn't saved.
                val shuffleMode = try { settingsDataStore.shuffleMode() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                withContext(Dispatchers.Main) {
                    if (shuffleMode != null && shuffleMode != queueManager.state.isShuffled) {
                        _queueState.value = queueManager.setShuffle(shuffleMode)
                        syncUpcomingGaplessTrack()
                    }
                    queueRestoreComplete = true
                    persistQueue()
                    if (com.auralis.music.domain.recommendations.AutoQueuePolicy.needsRefill(queueManager.state)) requestAutoQueueExtension()
                }
            }
        }

        // Broadcast real-time playback state to Discord Gateway Rich Presence
        scope.launch {
            combine(
                _currentTrack,
                _isPlaying,
                _isBuffering,
                _playbackPositionMs,
                _durationMs
            ) { track, isPlaying, isBuffering, pos, duration ->
                if (isPlaying && !isBuffering && pos > 0 && track?.id == queueManager.state.currentTrack?.id &&
                    queueManager.markCurrentListened()) {
                    _queueState.value = queueManager.state
                    persistQueue()
                }
                com.auralis.music.data.network.discord.DiscordGatewayManager.getInstance(appContext)
                    .onPlaybackStateChanged(track, isPlaying, isBuffering, pos, duration)
            }.collect()
        }

        // Observe favorite state directly from Room database for currently playing track
        scope.launch {
            _currentTrack.map { it?.id }.distinctUntilChanged().collectLatest { trackId ->
                if (trackId != null) {
                    trackDao.isFavoriteFlow(trackId).collect { fav ->
                        _isFavorite.value = (fav == true)
                    }
                } else {
                    _isFavorite.value = false
                }
            }
        }
    }

    var isUsingExoPlayer: Boolean = false
    private var signalDecoder: String? = null
    private var signalOutputBits: String? = null
    private var signalNetworkKbps: Int? = null
    private var signalUnderruns = 0
        private set
    private val recovery = PlaybackRecovery()
    private var rebufferJob: Job? = null
    private var playedSinceSeek = false

    private fun watchLosslessRebuffer(player: ExoPlayer) {
        if (!playedSinceSeek || !player.playWhenReady || !syncWantsPlay) return
        val track = _currentTrack.value ?: return
        val item = player.currentMediaItem ?: return
        val uri = item.localConfiguration?.uri ?: return
        if (uri.scheme !in listOf("https", "http") ||
            LosslessSourcesManager.resolvedStreamFor(track.id)?.url != uri.toString()) return
        val waitMs = recovery.rebufferDelayMs(android.os.SystemClock.elapsedRealtime())
        val session = currentSessionId.get()
        rebufferJob = scope.launch {
            delay(waitMs)
            fun stillStalled() = currentSessionId.get() == session && isUsingExoPlayer &&
                player.currentMediaItem == item && player.playWhenReady && syncWantsPlay &&
                player.playbackState == Player.STATE_BUFFERING && playedSinceSeek
            if (!stillStalled()) return@launch
            // Keep the current stream open while looking for a smaller copy. A resumed
            // connection, pause, seek or track change must win over a late lookup.
            val url = try {
                AudioStreamResolver.resolveAudioStream(
                    videoId = track.id, title = track.title, artist = track.artist,
                    quality = currentAudioQuality, context = appContext, duration = track.duration,
                    allowLossless = false, premiumRecordingId = item.mediaId, preparingBackup = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AuralisPlayback", "Backup stream lookup failed: ${e.javaClass.simpleName}")
                null
            }
            if (!isActive || url.isNullOrBlank() || url == uri.toString() || !stillStalled()) return@launch
            val position = player.currentPosition.coerceAtLeast(0L)
            Log.i("AuralisPlayback", "Lossless rebuffer at ${position}ms, switching to standard audio")
            recovery.switchedToStandard()
            LosslessSourcesManager.recordResolvedStream(track.id, null)
            transitionController?.cancel()
            enqueuedNextTrack = null
            playedSinceSeek = false
            val backup = item.buildUpon().setUri(url)
                .setCustomCacheKey(SongCache.keyFor(item.mediaId, url)).build()
            player.setMediaItem(backup, position)
            player.prepare()
        }
    }
    private var streamResolveJob: Job? = null
    private var nativeStreamPreparation: Deferred<String?>? = null

    private val _isSpeakerForced = MutableStateFlow(false)
    val isSpeakerForced: StateFlow<Boolean> = _isSpeakerForced.asStateFlow()
    private var preferredAudioDevice: android.media.AudioDeviceInfo? = null

    fun routeAudio(toSpeaker: Boolean) {
        if (toSpeaker && directUsb.target != null) directUsb.disable()
        transitionController?.cancel()
        _isSpeakerForced.value = toSpeaker
        studio.refreshOutput(toSpeaker)
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        try {
            val outputs = audioManager.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            val speakerDevice = outputs.firstOrNull { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            // Returning from an explicit speaker override lets Android select Bluetooth/wired
            // media routing. Never pin music to a call's transient SCO endpoint.
            preferredAudioDevice = if (toSpeaker) speakerDevice else null

            // Direct ExoPlayer AudioTrack routing
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                exoPlayer.setPreferredAudioDevice(preferredAudioDevice)
            }

            // Calls and game voice chat own the communication mode. A music route change must
            // not reset it, disconnect their Bluetooth route, or force call audio to the speaker.

            Log.d("AuralisPlayback", "[AudioRoute] Switched audio route: toSpeaker=$toSpeaker (device=${preferredAudioDevice?.productName ?: "Default"})")
        } catch (e: Throwable) {
            Log.e("AuralisPlayback", "[AudioRoute] Failed to switch audio route: ${e.message}", e)
        }
    }

    val audioLeadingSilenceProcessor = AudioLeadingSilenceProcessor().apply {
        onLeadingSilenceDetected = { silenceMs ->
            Log.d("AuralisPlayback", "[AudioLeadingSilence] Detected stream leading silence: ${silenceMs}ms for '${_currentTrack.value?.title}'")
            _audioLeadingSilenceMs.value = silenceMs
        }
    }
    private val _audioLeadingSilenceMs = MutableStateFlow<Long?>(null)
    val audioLeadingSilenceMs: StateFlow<Long?> = _audioLeadingSilenceMs.asStateFlow()

    val exoPlayer: ExoPlayer by lazy {
        val httpDataSourceFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
            com.auralis.music.data.network.NetworkClientProvider.okHttpClient
        )
            .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36")
            .setDefaultRequestProperties(
                mapOf(
                    "Accept" to "*/*"
                )
            )

        // DefaultDataSource.Factory seamlessly handles local file:// (offline downloads), content://, and network streams
        // Network audio goes through the on-disk song cache (Settings > Storage). DefaultDataSource
        // only uses this factory for http(s), so downloaded files never get copied into the cache.
        SongCache.observeSettings(appContext)
        val defaultDataSourceFactory = androidx.media3.datasource.DefaultDataSource.Factory(
            appContext,
            SongCache.dataSourceFactory(appContext, httpDataSourceFactory)
        )

        val mediaSourceFactory = DefaultMediaSourceFactory(defaultDataSourceFactory, com.auralis.music.data.service.usb.DsdExtractorsFactory())

        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 35_000,
                /* maxBufferMs = */ 50_000,
                /* bufferForPlaybackMs = */ 200,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val effects = StudioProcessor(studio.fx) { studioBypass }
        val renderersFactory = object : androidx.media3.exoplayer.DefaultRenderersFactory(appContext) {
            override fun buildAudioRenderers(
                context: Context, extensionRendererMode: Int,
                mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean, audioSink: androidx.media3.exoplayer.audio.AudioSink,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener,
                out: ArrayList<androidx.media3.exoplayer.Renderer>
            ) {
                out.add(object : androidx.media3.exoplayer.audio.MediaCodecAudioRenderer(
                    context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink
                ) {
                    override fun getMediaFormat(format: androidx.media3.common.Format, codecMimeType: String,
                        maxInputSize: Int, codecOperatingRate: Float): android.media.MediaFormat {
                        val media = super.getMediaFormat(format, codecMimeType, maxInputSize, codecOperatingRate)
                        if (directUsb.target != null && codecMimeType == androidx.media3.common.MimeTypes.AUDIO_FLAC) {
                            val depth = format.initializationData.firstNotNullOfOrNull(PlaybackSignals::flacDepth)
                            if (depth != null && depth in 17..24) media.setInteger(android.media.MediaFormat.KEY_PCM_ENCODING,
                                android.media.AudioFormat.ENCODING_PCM_FLOAT)
                            if (depth == 32 && Build.VERSION.SDK_INT >= 31) media.setInteger(
                                android.media.MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_32BIT)
                        }
                        return media
                    }
                })
            }

            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): androidx.media3.exoplayer.audio.AudioSink? {
                val standard = output.sink(androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(audioLeadingSilenceProcessor, transitionFilter, effects)))
                return DirectUsbSink(standard, directUsb) {
                    studio.fx.settings.run { curve.gain(volume) == 1f && tempo.speed == 1f && tempo.pitch == 1f }
                }
            }
        }

        ExoPlayer.Builder(appContext, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build().apply {
                val audioAttributes = AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build()
                setAudioAttributes(audioAttributes, true)
                setHandleAudioBecomingNoisy(true)

                addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                    override fun onMediaItemTransition(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        mediaItem: MediaItem?,
                        reason: Int
                    ) {
                        signalUnderruns = 0
                        signalNetworkKbps = null
                    }

                    override fun onAudioDecoderInitialized(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        decoderName: String,
                        initializedTimestampMs: Long,
                        initializationDurationMs: Long
                    ) {
                        signalDecoder = decoderName
                    }

                    override fun onAudioTrackInitialized(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig
                    ) {
                        signalOutputBits = PlaybackSignals.outputBits(audioTrackConfig.encoding)
                    }

                    override fun onAudioUnderrun(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        bufferSize: Int,
                        bufferSizeMs: Long,
                        elapsedSinceLastFeedMs: Long
                    ) {
                        signalUnderruns++
                    }

                    override fun onBandwidthEstimate(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        totalLoadTimeMs: Int,
                        totalBytesLoaded: Long,
                        bitrateEstimate: Long
                    ) {
                        signalNetworkKbps = (bitrateEstimate / 1000).toInt().takeIf { it > 0 }
                    }
                })

                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(playing: Boolean) {
                        outputMonitor?.cancel()
                        outputMonitor = scope.launch {
                            do {
                                refreshOutput()
                                if (!playing) break
                                delay(500)
                            } while (isActive)
                        }
                        if (!isUsingExoPlayer) return
                        if (!playing && transitionController?.isHandoff == true) return
                        _isPlaying.value = playing
                        Log.d("AuralisPlayback", "[ExoPlayer Listener] onIsPlayingChanged: $playing")
                        if (playing && isUsingExoPlayer) {
                            playedSinceSeek = true
                            activeTimingTracker?.let { tracker ->
                                if (tracker.tFirstAudioMs == 0L) {
                                    tracker.tFirstAudioMs = System.currentTimeMillis()
                                    tracker.streamEngine = "Native ExoPlayer"
                                    tracker.logSummary()
                                }
                            }
                        }
                    }

                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        reason: Int
                    ) {
                        if (!isUsingExoPlayer) return
                        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                            rebufferJob?.cancel()
                            playedSinceSeek = exoPlayer.isPlaying
                            val seekMs = newPosition.positionMs
                            _playbackPositionMs.value = seekMs
                            youTubeEngine.seekTo(seekMs)
                            _isBuffering.value = (playbackState == Player.STATE_BUFFERING)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        rebufferJob?.cancel()
                        if (!isUsingExoPlayer || transitionController?.isHandoff == true) return
                        when (playbackState) {
                            Player.STATE_BUFFERING -> {
                                _isBuffering.value = true
                                watchLosslessRebuffer(exoPlayer)
                                activeTimingTracker?.let { tracker ->
                                    if (tracker.tBufferingMs == 0L) tracker.tBufferingMs = System.currentTimeMillis()
                                }
                            }
                            Player.STATE_READY -> {
                                _isBuffering.value = false
                                if (duration > 0) _durationMs.value = duration
                                activeTimingTracker?.let { tracker ->
                                    if (tracker.tReadyMs == 0L) tracker.tReadyMs = System.currentTimeMillis()
                                }
                            }
                            Player.STATE_ENDED -> {
                                // A controller can prepare the empty ExoPlayer while the selected
                                // track is still resolving. Only an actual media item can finish.
                                if (exoPlayer.playbackState != Player.STATE_ENDED || exoPlayer.currentMediaItem == null) return
                                if (isUsingExoPlayer) {
                                    val curPos = try { exoPlayer.currentPosition } catch (_: Exception) { _playbackPositionMs.value }
                                    val dur = try { exoPlayer.duration } catch (_: Exception) { _durationMs.value }
                                    val effectiveDur = if (dur > 0) dur else (_currentTrack.value?.duration ?: 0L) * 1000L

                                    // Natural track end validation:
                                    // Only advance if track duration is unknown/short or playback genuinely reached within 4s of track end.
                                    // Prevents premature stream drop / socket close from skipping the song or resetting to 0.
                                    val reachedNaturalEnd = effectiveDur <= 3000L || curPos >= (effectiveDur - 4000L)
                                    if (reachedNaturalEnd) {
                                        _isPlaying.value = false
                                        _isBuffering.value = false
                                        try {
                                            exoPlayer.stop()
                                            exoPlayer.clearMediaItems()
                                        } catch (_: Exception) {}
                                        dispatchTrackCompleted()
                                    } else {
                                        // Premature stream EOF / socket close: reconnect without falsely publishing not-playing.
                                        // Mark as buffering so the UI shows the rebuffering state rather than a paused flash.
                                        _isBuffering.value = true
                                        Log.w("AuralisPlayback", "[Premature Stream EOF] pos=${curPos}ms vs dur=${effectiveDur}ms. Reconnecting from ${curPos}ms instead of skipping track!")
                                        _currentTrack.value?.let { cur ->
                                            play(cur, initialSeekMs = curPos)
                                        }
                                    }
                                } else {
                                    _isPlaying.value = false
                                    _isBuffering.value = false
                                }
                            }
                            Player.STATE_IDLE -> _isBuffering.value = false
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        rebufferJob?.cancel()
                        // Gapless transitions can keep isPlaying true without another callback.
                        playedSinceSeek = exoPlayer.isPlaying
                        if (!isUsingExoPlayer) return
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem != null) {
                            if (isGuestListenTogether.value) {
                                syncPause()
                                return
                            }
                            if (stopAtEndOfTrack) {
                                Log.d("AuralisPlayback", "[SleepTimer] Stop at end of track triggered at gapless boundary. Pausing playback.")
                                cancelSleepTimer()
                                pause()
                                return
                            }
                            val nextId = mediaItem.mediaId
                            Log.d("AuralisPlayback", "[Gapless Auto-Transition] Seamlessly crossed boundary into next track: $nextId (0ms delay)")
                            val nextTrack = enqueuedNextTrack
                            if (nextTrack != null && (nextTrack.id == nextId || AudioStreamResolver.getMatchedVideoId(nextTrack.id) == nextId)) {
                                commitQueuedTransition(nextTrack, 0L)
                            } else {
                                dispatchTrackCompleted()
                            }
                        }
                    }

                    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = effects.tags.update(tracks)

                    override fun onPlayerError(error: PlaybackException) {
                        if (directUsb.target != null) {
                            directUsb.disable("Exclusive output stopped · ${error.errorCodeName}")
                            return
                        }
                        if (!isUsingExoPlayer) return
                        if (_currentTrack.value?.id?.startsWith("audio-doc-") == true) {
                            _playbackError.value = "Local audio error · ${error.errorCodeName}"
                            _isBuffering.value = false
                            return
                        }
                        val cause = error.cause
                        val httpCode = if (cause is HttpDataSource.InvalidResponseCodeException) cause.responseCode else null
                        val failedUri = if (cause is HttpDataSource.HttpDataSourceException) cause.dataSpec.uri.toString() else null
                        val failedHost = failedUri?.let { try { Uri.parse(it).host } catch (_: Exception) { null } }

                        Log.e("AuralisPlayback", "[ExoPlayer Error] code=${error.errorCodeName}, httpCode=$httpCode, host=$failedHost, uri=$failedUri, message=${error.message}", error)
                        _playbackError.value = error.message

                        // Blacklist failing host on 429 / 403
                        failedHost?.let { host ->
                            if (httpCode in listOf(403, 429, 500, 502, 503)) {
                                AudioStreamResolver.blacklistHost(host)
                            }
                        }

                        if (isUsingExoPlayer) {
                            val savedPos = _playbackPositionMs.value
                            val curTrack = _currentTrack.value
                            if (curTrack == null) return
                            if (recovery.tryAgain(savedPos)) {
                                Log.w("AuralisPlayback", "[ExoPlayer Auto-Recovery #${recovery.attempt}] Re-resolving direct audio stream for '${curTrack.title}' at ${savedPos}ms (error=${error.errorCodeName})...")
                                AudioStreamResolver.invalidateUnavailableMuzoStream(
                                    appContext, curTrack.id, exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString(), httpCode
                                )
                                AudioStreamResolver.invalidateStream(curTrack.id)
                                restartFailedPlayback(curTrack, savedPos)
                            } else {
                                Log.d("AuralisPlayback", "[Fallback] Switching to YouTube HTML5 engine after ExoPlayer error (seek=${savedPos}ms)")
                                startWebPlayback(curTrack, savedPos, currentSessionId.incrementAndGet())
                            }
                        }
                    }
                })
            }
    }

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    // ── PlaybackClockSource ──────────────────────────────────────────────────
    // Sampled once per displayed frame by the lyrics renderer, so these three
    // must stay allocation-free and never throw. ExoPlayer is not thread-safe:
    // touch it only from the thread that owns it, and otherwise hand back the
    // coarse mirror the 16 ms ticker maintains. `exoPlayer` is `by lazy`, but
    // the `isUsingExoPlayer` guard means the clock can never be what creates it.

    override fun rawPositionMs(): Long {
        if (!isUsingExoPlayer) return _playbackPositionMs.value
        return try {
            if (exoPlayer.applicationLooper == android.os.Looper.myLooper()) {
                exoPlayer.currentPosition
            } else {
                _playbackPositionMs.value
            }
        } catch (_: Exception) {
            _playbackPositionMs.value
        }
    }

    /**
     * Engine-agnostic: covers the WebView fallback path too. Returns true only
     * when the track is unpaused AND not stalled on a buffer refill, so the
     * lyrics highlight freezes during rebuffer rather than sprinting ahead.
     */
    override fun isPlaying(): Boolean = _isPlaying.value && !_isBuffering.value

    override fun isBuffering(): Boolean = _isBuffering.value

    override fun speed(): Float {
        if (!isUsingExoPlayer) return 1.0f
        return try {
            if (exoPlayer.applicationLooper == android.os.Looper.myLooper()) {
                exoPlayer.playbackParameters.speed
            } else {
                1.0f
            }
        } catch (_: Exception) {
            1.0f
        }
    }

    private val onTrackCompletedListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    private val lastCompletedSessionId = java.util.concurrent.atomic.AtomicLong(-1L)

    private fun dispatchTrackCompleted(completedSessionId: Long = currentSessionId.get()) {
        if (completedSessionId != currentSessionId.get()) {
            Log.d("AuralisPlayback", "[Stale Track Completed dropped] completedSessionId=$completedSessionId vs currentSession=${currentSessionId.get()}")
            return
        }
        if (lastCompletedSessionId.getAndSet(completedSessionId) != completedSessionId) {
            if (isGuestListenTogether.value) {
                // A Listen Together guest waits at the end for the host's next song instead of
                // starting its own next queue item (which put guests on a different song).
                Log.d("AuralisPlayback", "[Track Completed #$completedSessionId] Guest: waiting for the host's next song")
                _isPlaying.value = false
                return
            }
            if (stopAtEndOfTrack) {
                Log.d("AuralisPlayback", "[SleepTimer] Stop at end of track triggered for #$completedSessionId in dispatchTrackCompleted. Pausing playback.")
                cancelSleepTimer()
                pause()
                return
            }
            Log.d("AuralisPlayback", "[Track Completed #$completedSessionId] Advancing queue directly from background audio player")
            val nextTrack = queueManager.advanceNext()
            if (nextTrack != null) {
                _queueState.value = queueManager.state
                play(nextTrack, initialSeekMs = 0L)
                syncUpcomingGaplessTrack()
                persistQueue()
                if (canExtendQueue() && queueManager.isNearEnd(4)) {
                    requestAutoQueueExtension()
                }
            } else {
                continueAfterListEnded()
                if (canExtendQueue()) {
                    _isBuffering.value = true
                    persistQueue()
                    requestAutoQueueExtension(advanceWhenLoaded = true)
                } else {
                    syncWantsPlay = false
                    if (queueManager.state.repeatMode == com.auralis.music.domain.model.RepeatMode.OFF) {
                        _isPlaying.value = false
                    }
                    persistQueue()
                }
            }
            for (listener in onTrackCompletedListeners) {
                try {
                    listener.invoke()
                } catch (e: Exception) {
                    Log.e("AuralisPlayback", "Error in onTrackCompletedListener: ${e.message}")
                }
            }
        }
    }

    init {
        scope.launch {
            com.auralis.music.data.download.AuralisDownloadManager.downloadedCoverChoices.collect { choices ->
                val current = _currentTrack.value ?: return@collect
                if (choices[current.id] == false) {
                    _currentTrack.value = com.auralis.music.data.download.DownloadArtworkPolicy.display(current, false)
                } else if (choices[current.id] == true && current.thumbnail == com.auralis.music.data.download.DownloadArtworkPolicy.HIDDEN) {
                    com.auralis.music.data.download.AuralisDownloadManager.getDownloadedArtworkFile(current.id)?.let {
                        _currentTrack.value = current.copy(thumbnail = it.toURI().toString())
                    }
                }
            }
        }
        scope.launch {
            var initial = true
            studio.bank.map { it.current.tempo }.distinctUntilChanged().collect { tempo ->
                if (!initial || tempo != com.auralis.music.studio.Tempo()) {
                    transitionController?.cancel(resetAttempt = true)
                    exoPlayer.playbackParameters = androidx.media3.common.PlaybackParameters(tempo.speed, tempo.pitch)
                }
                initial = false
            }
        }
        // Observe preferences for the lifetime of the existing player, including background playback.
        connectedAudioDevices.addAll(audioManager.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).map { it.id })
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, android.os.Handler(android.os.Looper.getMainLooper()))
        appContext.contentResolver.registerContentObserver(android.provider.Settings.System.CONTENT_URI, true, mediaVolumeObserver)
        scope.launch {
            settingsDataStore.settingsFlow.collect { settings ->
                val persistenceChanged = runtimeSettings.persistentQueue != settings.persistentQueue
                val autoLoadEnabled = (!settingsLoaded || !runtimeSettings.autoLoadMore) && settings.autoLoadMore
                settingsLoaded = true
                val transitionsChanged = runtimeSettings.crossfadeEnabled != settings.crossfadeEnabled ||
                    runtimeSettings.automixEnabled != settings.automixEnabled ||
                    runtimeSettings.crossfadeSeconds != settings.crossfadeSeconds ||
                    runtimeSettings.automixMaxBeats != settings.automixMaxBeats ||
                    runtimeSettings.skipGaplessAlbums != settings.skipGaplessAlbums || runtimeSettings.skipSilence != settings.skipSilence
                if (transitionsChanged) transitionController?.cancel(resetAttempt = true)
                if (runtimeSettings.automixEnabled && !settings.automixEnabled) transitionController?.stopAnalysis()
                runtimeSettings = settings
                if (isUsingExoPlayer && transitionsChanged) syncUpcomingGaplessTrack()
                if (!settings.autoLoadMore) {
                    if (advanceAfterAutoLoad) {
                        _isBuffering.value = false
                        _isPlaying.value = false
                        syncWantsPlay = false
                    }
                    autoQueueJob?.cancel()
                    advanceAfterAutoLoad = false
                } else if (autoLoadEnabled && (queueManager.state.queue.size == 1 || _isPlaying.value && queueManager.isNearEnd(4))) {
                    requestAutoQueueExtension()
                }
                if (persistenceChanged) persistQueue()
                pauseIfMediaMuted()
            }
        }
        scope.launch { _isPlaying.collect { if (it) pauseIfMediaMuted() } }
        // Collect YouTube engine states
        scope.launch {
            youTubeEngine.isPlaying.collect { playing ->
                if (!isUsingExoPlayer) {
                    _isPlaying.value = playing
                    if (playing) {
                        recovery.reset()
                        _playbackError.value = null
                        activeTimingTracker?.let { tracker ->
                            if (tracker.tFirstAudioMs == 0L) {
                                tracker.tFirstAudioMs = System.currentTimeMillis()
                                tracker.streamEngine = "YouTube Web Engine"
                                tracker.logSummary()
                            }
                        }
                    }
                }
            }
        }
        var lastYtPersistTickMs = System.currentTimeMillis()
        scope.launch {
            youTubeEngine.playbackPositionMs.collect { pos ->
                if (!isUsingExoPlayer) {
                    _playbackPositionMs.value = pos
                    val now = System.currentTimeMillis()
                    if (now - lastYtPersistTickMs >= 3000L && _isPlaying.value) {
                        lastYtPersistTickMs = now
                        checkpointPosition()
                    }
                }
            }
        }
        scope.launch {
            youTubeEngine.durationMs.collect { dur ->
                if (!isUsingExoPlayer && dur > 0) {
                    _durationMs.value = dur
                }
            }
        }
        scope.launch {
            youTubeEngine.isBuffering.collect { buffering ->
                if (!isUsingExoPlayer) {
                    _isBuffering.value = buffering
                }
            }
        }

        youTubeEngine.setOnTrackCompletedCallback {
            if (!isUsingExoPlayer) {
                dispatchTrackCompleted()
            }
        }

        youTubeEngine.setOnRendererGoneCallback {
            val curTrack = _currentTrack.value
            if (!isUsingExoPlayer && curTrack != null && syncWantsPlay) {
                if (recovery.tryAgain(_playbackPositionMs.value)) {
                    Log.w("AuralisPlayback", "[WebView Auto-Recovery #${recovery.attempt}] Restarting '${curTrack.title}' after the renderer was lost")
                    restartFailedPlayback(curTrack, _playbackPositionMs.value)
                } else {
                    recovery.reset()
                    syncWantsPlay = false
                    _isBuffering.value = false
                    _playbackError.value = "Couldn't play '${curTrack.title}'. Try again in a moment."
                }
            }
        }

        // Real-time progress ticker for ExoPlayer UI seekbars & time indicators (100ms is completely smooth
        // for seekbars and stops main-thread flooding. Lyrics has its own dedicated 60fps withFrameMillis clock).
        scope.launch {
            var lastPersistTickMs = System.currentTimeMillis()
            while (isActive) {
                delay(100)
                // Both playback and pending radio advancement can wake an idle player.
                if (!_isPlaying.value && !advanceAfterAutoLoad && !(isUsingExoPlayer && exoPlayer.isPlaying)) {
                    combine(_isPlaying, awaitingAutoAdvance) { playing, pending -> playing || pending }.first { it }
                    continue
                }
                pauseIfMediaMuted()
                updateAudioTransitions()
                if (canExtendQueue() && (_isPlaying.value || advanceAfterAutoLoad) &&
                    com.auralis.music.domain.recommendations.AutoQueuePolicy.needsRefill(queueManager.state) &&
                    android.os.SystemClock.elapsedRealtime() - lastAutoQueueAttemptMs >= 15_000L) {
                    requestAutoQueueExtension()
                }
                if (isUsingExoPlayer && (exoPlayer.isPlaying || _isPlaying.value)) {
                    val pos = exoPlayer.currentPosition
                    if (pos >= 0L && pos != _playbackPositionMs.value) {
                        _playbackPositionMs.value = pos
                    }
                    val dur = exoPlayer.duration
                    if (dur > 0 && dur != _durationMs.value) {
                        _durationMs.value = dur
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastPersistTickMs >= 3000L) {
                        lastPersistTickMs = now
                        checkpointPosition()
                    }
                }
            }
        }
    }

    fun setOnTrackCompletedCallback(callback: () -> Unit) {
        onTrackCompletedListeners.clear()
        onTrackCompletedListeners.add(callback)
    }

    fun addOnTrackCompletedListener(listener: () -> Unit) {
        if (!onTrackCompletedListeners.contains(listener)) {
            onTrackCompletedListeners.add(listener)
        }
    }

    fun removeOnTrackCompletedListener(listener: () -> Unit) {
        onTrackCompletedListeners.remove(listener)
    }

    private val lookupSession = MutableStateFlow<Long?>(null)
    private val currentSessionId = java.util.concurrent.atomic.AtomicLong(0L)
    private var activeTimingTracker: PlaybackTimingTracker? = null

    data class PlaybackTimingTracker(
        val requestId: Long,
        val trackTitle: String,
        val t0TapMs: Long = System.currentTimeMillis(),
        var tResolveStartMs: Long = 0L,
        var tStreamResolvedMs: Long = 0L,
        var tMediaItemPreparedMs: Long = 0L,
        var tBufferingMs: Long = 0L,
        var tReadyMs: Long = 0L,
        var tFirstAudioMs: Long = 0L,
        var streamEngine: String = "Unknown"
    ) {
        fun logSummary() {
            val totalMs = if (tFirstAudioMs > 0) tFirstAudioMs - t0TapMs else (System.currentTimeMillis() - t0TapMs)
            val resolveMs = if (tStreamResolvedMs > 0) tStreamResolvedMs - t0TapMs else -1
            val prepMs = if (tMediaItemPreparedMs > 0) tMediaItemPreparedMs - t0TapMs else -1
            val bufferMs = if (tBufferingMs > 0) tBufferingMs - t0TapMs else -1
            val readyMs = if (tReadyMs > 0) tReadyMs - t0TapMs else -1
            val audioMs = if (tFirstAudioMs > 0) tFirstAudioMs - t0TapMs else -1

            Log.i("AuralisPlaybackTiming", """
                ==================== PLAYBACK TIMING [#$requestId] ====================
                Track:             $trackTitle
                Engine:            $streamEngine
                Tap:               0ms
                Track Resolution:  ${if (resolveMs >= 0) "${resolveMs}ms" else "N/A"}
                MediaItem/Prepare: ${if (prepMs >= 0) "${prepMs}ms" else "N/A"}
                Buffering:         ${if (bufferMs >= 0) "${bufferMs}ms" else "N/A"}
                Ready:             ${if (readyMs >= 0) "${readyMs}ms" else "N/A"}
                First Audio:       ${if (audioMs >= 0) "${audioMs}ms" else "N/A"}
                Total Startup:     ${totalMs}ms
                ========================================================================
            """.trimIndent())
        }
    }

    fun updateCurrentTrackArtwork(artworkUrl: String) {
        if (artworkUrl.isBlank()) return
        val current = _currentTrack.value ?: return
        if (com.auralis.music.data.download.AuralisDownloadManager.isDownloadedCoverHidden(current.id)) return
        if (current.thumbnail.isBlank() || current.thumbnail != artworkUrl) {
            _currentTrack.value = current.copy(thumbnail = artworkUrl)
        }
    }

    fun applyVerifiedTrackMetadata(track: Track) {
        if (isGuestListenTogether.value) return
        if (queueManager.applyVerifiedMetadata(track)) {
            _queueState.value = queueManager.state
            persistQueue()
        }
        val active = _currentTrack.value
        if (active?.id == track.id) {
            _currentTrack.value = com.auralis.music.data.download.DownloadArtworkPolicy.display(
                active.copy(album = track.album, thumbnail = track.thumbnail),
                com.auralis.music.data.download.AuralisDownloadManager.downloadedCoverChoices.value[track.id])
        }
    }

    /** Synchronous action hook; room synchronization methods do not emit user actions. */
    var roomActionObserver: ((com.auralis.music.data.sync.GuestCommand) -> Unit)? = null

    fun play(
        track: Track,
        initialSeekMs: Long = 0L,
        requestId: Long = currentSessionId.incrementAndGet()
    ) = startPlayback(track, initialSeekMs, requestId, recovering = false)

    private fun restartFailedPlayback(track: Track, positionMs: Long) {
        startPlayback(track, positionMs, currentSessionId.incrementAndGet(), recovering = true)
    }

    private fun startWebPlayback(track: Track, positionMs: Long, requestId: Long): Boolean {
        if (directUsb.target != null) {
            _playbackError.value = "Exclusive output needs a native audio stream. Web playback is unavailable in this mode."
            _isBuffering.value = false
            return false
        }
        val videoId = webPlaybackVideoId(track.id, AudioStreamResolver.getMatchedVideoId(track.id))
        if (videoId == null) {
            Log.w("AuralisPlayback", "[Audio Engine] No playable YouTube recording for '${track.title}' (${track.id})")
            _playbackError.value = "No playable match found for '${track.title}' by ${track.artist} on YouTube Music"
            _isBuffering.value = false
            return false
        }
        isUsingExoPlayer = false
        _needsWebView.value = true
        activeTimingTracker?.streamEngine = "YouTube Web Engine"
        Log.d("AuralisPlayback", "[Audio Engine] Routing to YouTube Web Engine for '${track.title}' ($videoId) [reqId=$requestId, seek=${positionMs}ms]")
        youTubeEngine.loadVideo(videoId, positionMs, requestId)
        if (!syncWantsPlay) youTubeEngine.pause()
        return true
    }

    private val localAudio by lazy { appContext.getSharedPreferences("local.dac.audio", Context.MODE_PRIVATE) }

    fun playAudioDocument(uri: Uri) {
        if (uri.scheme != "content" || isGuestListenTogether.value) return
        scope.launch {
            val title = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    appContext.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
                }.getOrNull()
            }
            // Keep content provider URIs local, including when queue metadata is synced.
            val id = "audio-doc-" + java.util.UUID.nameUUIDFromBytes(uri.toString().toByteArray())
            localAudio.edit().putString(id, uri.toString()).apply()
            val track = Track(id = id, title = title ?: "Local audio", artist = "On this device",
                source = com.auralis.music.domain.model.TrackSource.LOCAL)
            playTrack(track, listOf(track), isUserQueue = true, allowAutoplay = false)
        }
    }

    private fun startPlayback(
        track: Track,
        initialSeekMs: Long,
        requestId: Long,
        recovering: Boolean
    ) {
        val track = if (track.thumbnail == com.auralis.music.data.download.DownloadArtworkPolicy.HIDDEN &&
            !com.auralis.music.data.download.AuralisDownloadManager.isDownloadedCoverHidden(track.id)) track.copy(thumbnail = "") else track
        transitionController?.cancel()
        if (!recovering) {
            recovery.reset()
            syncWantsPlay = true
            roomHoldActive = false
        }
        seekWhileLoadingMs = null
        val tracker = PlaybackTimingTracker(
            requestId = requestId,
            trackTitle = track.title,
            t0TapMs = System.currentTimeMillis()
        )
        activeTimingTracker = tracker
        currentSessionId.set(requestId)
        lookupSession.value = null
        streamResolveJob?.cancel()
        nativeStreamPreparation?.cancel()
        nativeStreamPreparation = null

        // 1. Immediately and synchronously stop & flush all previous playback
        try {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        } catch (_: Exception) {}
        youTubeEngine.stop()

        audioLeadingSilenceProcessor.resetDetection()
        _audioLeadingSilenceMs.value = null

        val initialTrack = if (com.auralis.music.data.download.AuralisDownloadManager.isDownloadedCoverHidden(track.id)) {
            com.auralis.music.data.download.DownloadArtworkPolicy.display(track, false)
        } else if (track.thumbnail.isBlank()) {
            val localArt = com.auralis.music.data.download.AuralisDownloadManager.getDownloadedArtworkFile(track.id)
            if (localArt != null && localArt.exists()) {
                track.copy(thumbnail = Uri.fromFile(localArt).toString())
            } else {
                track
            }
        } else {
            track
        }

        _currentTrack.value = initialTrack
        _playbackError.value = null
        _durationMs.value = track.duration * 1000L
        _playbackPositionMs.value = initialSeekMs
        _isBuffering.value = true
        _isPlaying.value = false
        publishDiscordPresenceNow()

        Log.d("AuralisPlayback", "[Play Request #$requestId] id=${track.id}, title='${track.title}', artist='${track.artist}', duration=${track.duration}s, initialSeek=${initialSeekMs}ms")

        // Start MediaSessionService synchronously for uninterrupted background audio and immediate foreground notification
        startMediaService(AuralisMediaService.ACTION_START)

        // Fast-path resolution for native ExoPlayer audio stream (stutter-free native AudioTrack)
        streamResolveJob = scope.launch {
            tracker.tResolveStartMs = System.currentTimeMillis()
            var directUrl: String? = null

            // Check for offline downloaded track first for instant playback
            val isExplicitlyDownloaded = com.auralis.music.data.download.AuralisDownloadManager.isDownloaded(track.id)
            val localDownloadedFile = if (isExplicitlyDownloaded) com.auralis.music.data.download.AuralisDownloadManager.getDownloadedFile(track.id) else null
            val document = track.id.startsWith("audio-doc-") &&
                track.source == com.auralis.music.domain.model.TrackSource.LOCAL
            if (document) {
                directUrl = localAudio.getString(track.id, null)
            } else if (localDownloadedFile != null && localDownloadedFile.exists()) {
                directUrl = Uri.fromFile(localDownloadedFile).toString()
                Log.d("AuralisPlayback", "[Offline Engine] Playing '${track.title}' from local storage: $directUrl")
            } else {
                try {
                    val quality = currentAudioQuality
                    // Give a transient interruption one reconnect, then try a different source.
                    // Both the complete file and the persisted URL can otherwise win every retry.
                    val bypassLossless = recovering && recovery.avoidLossless
                    val losslessActive = !bypassLossless && quality != AudioQuality.LOW && AudioStreamResolver.canRequestLossless(appContext, track.title)
                    val preferJioSaavn = !losslessActive && quality == AudioQuality.HIGH && JioSaavnAudio.canVerify320(track, quality)
                    val cachedLossless = if (!bypassLossless && quality != AudioQuality.LOW) {
                        withContext(Dispatchers.IO) { AudioStreamResolver.completeLosslessStream(appContext, track.id) }
                    } else null
                    if (cachedLossless != null) {
                        directUrl = cachedLossless.url
                        com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(track.id, cachedLossless)
                    }
                    val preferredRecordingId = if (directUrl == null && preferJioSaavn) AudioStreamResolver.resolvePlaybackVideoId(track) else null
                    // Finish the bounded JioSaavn lookup before letting YouTube start.
                    if (directUrl == null && preferredRecordingId != null && !recovering) {
                        directUrl = AudioStreamResolver.resolveJioSaavn320(track)
                        if (directUrl != null) {
                            com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(track.id, null)
                        }
                    }
                    val recordingId = if (directUrl == null) {
                        if (preferJioSaavn) preferredRecordingId else AudioStreamResolver.resolvePlaybackVideoId(track)
                    } else null
                    if (recordingId != null) {
                        // Give authenticated audio time to resolve before starting the web player.
                        // The normal extraction can still win while the web page loads.
                        val preparation = scope.async(Dispatchers.IO) {
                            // Nothing that fails here may end the app: the web engine still plays the song.
                            try {
                                resolvePlaybackStream(
                                    track, recordingId, quality,
                                    allowLossless = !bypassLossless && !preferJioSaavn,
                                    retryFailedExtraction = recovering,
                                    allowJioSaavn = bypassLossless || !preferJioSaavn,
                                    onLosslessLookup = { active ->
                                        lookupSession.update { previous ->
                                            when {
                                                active && currentSessionId.get() == requestId -> requestId
                                                !active && previous == requestId -> null
                                                else -> previous
                                            }
                                        }
                                    }
                                )
                            } catch (e: Throwable) {
                                if (e is CancellationException) throw e
                                Log.w("AuralisPlayback", "[Resolver] Native stream failed: ${e.javaClass.simpleName} - ${e.message}")
                                null
                            }
                        }
                        nativeStreamPreparation = preparation
                        val startupWait = when {
                            losslessActive -> AudioStreamResolver.losslessHeadStartMs() + 1_000L
                            AudioStreamResolver.prefersPremium(quality) -> 3_000L
                            else -> 250L
                        }
                        directUrl = if (directUsb.target != null) preparation.await()
                            else withTimeoutOrNull(startupWait) { preparation.await() }
                    }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("AuralisPlayback", "[Resolver] Stream resolve notice: ${e.message}")
                }
            }

            if (!isActive || currentSessionId.get() != requestId) {
                Log.d("AuralisPlayback", "[Resolver] Dropping resolved stream - job cancelled or stale requestId=$requestId vs ${currentSessionId.get()}")
                return@launch
            }
            tracker.tStreamResolvedMs = System.currentTimeMillis()

            suspend fun startNativePlayback(url: String, startPositionMs: Long = initialSeekMs): Boolean {
                return try {
                    youTubeEngine.stop()
                    isUsingExoPlayer = true
                    tracker.streamEngine = "Native ExoPlayer"

                    val localArtFile = com.auralis.music.data.download.AuralisDownloadManager.getDownloadedArtworkFile(track.id)
                    val effectiveThumb = when {
                        document -> ""
                        com.auralis.music.data.download.AuralisDownloadManager.isDownloadedCoverHidden(track.id) -> ""
                        localArtFile != null && localArtFile.exists() && localArtFile.length() > 500 -> {
                            Uri.fromFile(localArtFile).toString()
                        }
                        !track.thumbnail.isNullOrBlank() -> {
                            track.thumbnail
                        }
                        else -> {
                            com.auralis.music.data.network.ArtworkResolver.getArtwork(track) ?: track.thumbnail
                        }
                    }
                    val highResThumb = getHighResArtworkUrl(effectiveThumb) ?: effectiveThumb
                    val artworkUri = if (!highResThumb.isNullOrBlank()) Uri.parse(highResThumb) else null
                    val effectiveMediaId = com.auralis.music.data.network.AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
                    val isRedundantAlbum = com.auralis.music.data.network.AlbumMetadataResolver.isRedundantOrSingle(track.album, track.title)
                    val displayAlbum = if (isRedundantAlbum) null else track.album

                    val cacheKey = if (document) track.id else withContext(Dispatchers.IO) {
                        AudioStreamResolver.completeLosslessKey(appContext, url, track.id, effectiveMediaId)
                    } ?: SongCache.keyFor(effectiveMediaId, url)
                    val mediaItem = MediaItem.Builder()
                        .setUri(url)
                        .setMediaId(effectiveMediaId)
                        .setCustomCacheKey(cacheKey)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(track.title)
                                .setArtist(track.artist)
                                .setAlbumTitle(displayAlbum)
                                .setArtworkUri(artworkUri)
                                .build()
                        )
                        .build()

                    if (!isActive || currentSessionId.get() != requestId) {
                        Log.d("AuralisPlayback", "[Resolver] Dropping ExoPlayer start - cancelled or stale requestId=$requestId vs ${currentSessionId.get()}")
                        return false
                    }

                    exoPlayer.setMediaItem(mediaItem)
                    // The saved preference can arrive before native playback begins, when
                    // setSkipSilenceEnabled has no active ExoPlayer to update yet.
                    exoPlayer.skipSilenceEnabled = runtimeSettings.skipSilence
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && _isSpeakerForced.value && preferredAudioDevice != null) {
                        exoPlayer.setPreferredAudioDevice(preferredAudioDevice)
                    }
                    exoPlayer.prepare()
                    tracker.tMediaItemPreparedMs = System.currentTimeMillis()
                    // A jump made while the song was loading wins over where it was asked to start.
                    val startAtMs = seekWhileLoadingMs ?: startPositionMs
                    seekWhileLoadingMs = null
                    if (startAtMs > 0) {
                        exoPlayer.seekTo(startAtMs)
                    }
                    if (syncWantsPlay) {
                        exoPlayer.play()
                    } else {
                        // A Listen Together host paused while this song was loading: stay paused.
                        exoPlayer.pause()
                        _isPlaying.value = false
                    }
                    true
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e("AuralisPlayback", "[Audio Engine] ExoPlayer start failed, falling back to YouTube engine: ${e.message}")
                    false
                }
            }

            if (!directUrl.isNullOrBlank() && startNativePlayback(directUrl)) return@launch

            if (document) {
                _playbackError.value = "Unable to open local audio. Select the file again."
                _isBuffering.value = false
                return@launch
            }
            // Fallback to hardened YouTube web engine
            if (!isActive || currentSessionId.get() != requestId) {
                Log.d("AuralisPlayback", "[Stale fallback dropped] reqId=$requestId vs active=${currentSessionId.get()}")
                return@launch
            }

            try {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
            } catch (_: Exception) {}

            val startAtMs = seekWhileLoadingMs ?: initialSeekMs
            seekWhileLoadingMs = null
            if (startWebPlayback(track, startAtMs, requestId)) {
                nativeStreamPreparation?.let { preparation ->
                    val readyStream = awaitNativeDuringWebStartup(preparation, youTubeEngine.isPlaying)
                    if (!readyStream.isNullOrBlank() && isActive &&
                        currentSessionId.get() == requestId && !youTubeEngine.isPlaying.value) {
                        val pendingPosition = seekWhileLoadingMs ?: youTubeEngine.playbackPositionMs.value
                        tracker.tStreamResolvedMs = System.currentTimeMillis()
                        Log.d("AuralisPlayback", "[Startup Race] Native stream ready before web audio for '${track.title}' [reqId=$requestId]")
                        if (!startNativePlayback(readyStream, pendingPosition)) {
                            startWebPlayback(track, pendingPosition, requestId)
                        }
                    }
                }
            }
        }
        if (!recovering) {
            roomActionObserver?.invoke(com.auralis.music.data.sync.GuestCommand(com.auralis.music.data.sync.GuestCommand.PLAY_TRACK, track = track))
        }
    }

    private var prefetchJob: Job? = null

    private suspend fun resolvePlaybackStream(
        track: Track,
        recordingId: String,
        quality: com.auralis.music.domain.model.AudioQuality,
        allowLossless: Boolean = true,
        retryFailedExtraction: Boolean = false,
        allowJioSaavn: Boolean = true,
        onLosslessLookup: ((Boolean) -> Unit)? = null
    ): String? = AudioStreamResolver.resolveAudioStream(
            videoId = track.id,
            title = track.title,
            artist = track.artist,
            quality = quality,
            context = appContext,
            duration = track.duration,
            retryFailedExtraction = retryFailedExtraction,
            allowLossless = allowLossless,
            premiumRecordingId = recordingId,
            allowJioSaavn = allowJioSaavn,
            onLosslessLookup = onLosslessLookup
        )

    fun prefetchTrack(track: Track?) {
        if (track == null) return
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            try {
                // Wait for the active track to finish stream resolution first
                streamResolveJob?.join()
                delay(1200)
                Log.d("AuralisPlayback", "[Prefetch] Pre-resolving stream for '${track.title}' (${track.id}) [$currentAudioQuality] in background...")
                val localFile = com.auralis.music.data.download.AuralisDownloadManager.getDownloadedFile(track.id)
                val streamUrl = if (localFile != null && localFile.exists()) {
                    Uri.fromFile(localFile).toString()
                } else {
                    // Spotify-catalog songs carry a Spotify id; match the YouTube recording first, as play() does,
                    // or the next song never preloads and crossfade/AutoMix/gapless have nothing to mix into.
                    val recordingId = AudioStreamResolver.resolvePlaybackVideoId(track) ?: return@launch
                    val quality = currentAudioQuality
                    val losslessActive = quality != AudioQuality.LOW && AudioStreamResolver.canRequestLossless(appContext, track.title)
                    val preferJioSaavn = !losslessActive && quality == AudioQuality.HIGH && JioSaavnAudio.canVerify320(track, quality)
                    val cachedLossless = if (quality != AudioQuality.LOW) {
                        AudioStreamResolver.completeLosslessStream(appContext, track.id)
                    } else null
                    if (cachedLossless != null) {
                        com.auralis.music.data.datastore.LosslessSourcesManager.recordResolvedStream(track.id, cachedLossless)
                    }
                    val saavn = if (cachedLossless == null && preferJioSaavn) {
                        AudioStreamResolver.resolveJioSaavn320(track)
                    } else null
                    cachedLossless?.url ?: saavn ?: resolvePlaybackStream(
                        track, recordingId, quality, allowJioSaavn = !preferJioSaavn
                    )
                }

                // 🚀 TRUE GAPLESS PLAYBACK PRE-BUFFERING
                if (!streamUrl.isNullOrBlank() && (isGaplessEnabled || runtimeSettings.crossfadeEnabled || runtimeSettings.automixEnabled) && isUsingExoPlayer) {
                    val effectiveMediaId = AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
                    val cacheKey = AudioStreamResolver.completeLosslessKey(appContext, streamUrl, track.id, effectiveMediaId)
                        ?: SongCache.keyFor(effectiveMediaId, streamUrl)
                    withContext(Dispatchers.Main) {
                        if (exoPlayer.mediaItemCount == 1 && _isPlaying.value && queueManager.gaplessNextTrack()?.id == track.id) {
                            val effectiveThumb = if (com.auralis.music.data.download.AuralisDownloadManager.isDownloadedCoverHidden(track.id)) {
                                ""
                            } else if (!track.thumbnail.isNullOrBlank()) {
                                track.thumbnail
                            } else {
                                com.auralis.music.data.network.ArtworkResolver.getArtwork(track) ?: track.thumbnail
                            }
                            val highResThumb = getHighResArtworkUrl(effectiveThumb) ?: effectiveThumb
                            val artworkUri = if (!highResThumb.isNullOrBlank()) Uri.parse(highResThumb) else null

                            val isRedundantNext = com.auralis.music.data.network.AlbumMetadataResolver.isRedundantOrSingle(track.album, track.title)
                            val displayNextAlbum = if (isRedundantNext) null else track.album

                            val nextMediaItem = MediaItem.Builder()
                                .setUri(streamUrl)
                                .setMediaId(effectiveMediaId)
                                .setCustomCacheKey(cacheKey)
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(track.title)
                                        .setArtist(track.artist)
                                        .setAlbumTitle(displayNextAlbum)
                                        .setArtworkUri(artworkUri)
                                        .build()
                                )
                                .build()

                            enqueuedNextTrack = track
                            exoPlayer.addMediaItem(nextMediaItem)
                            Log.d("AuralisPlayback", "[Gapless Queue] Successfully queued next track '${track.title}' into ExoPlayer for 0ms transition")
                        }
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun syncUpcomingGaplessTrack() {
        // Guests never preload the next song: they only ever play what the host plays.
        if (stopAtEndOfTrack || isGuestListenTogether.value || !(isGaplessEnabled || runtimeSettings.crossfadeEnabled || runtimeSettings.automixEnabled)) {
            transitionController?.cancel()
            prefetchJob?.cancel()
            if (isUsingExoPlayer && exoPlayer.mediaItemCount > 1) {
                try {
                    exoPlayer.removeMediaItem(1)
                } catch (_: Exception) {}
            }
            enqueuedNextTrack = null
            return
        }
        if (transitionController?.isHandoff == true) return
        val nextUpcoming = queueManager.gaplessNextTrack()
        if (nextUpcoming?.id != enqueuedNextTrack?.id) {
            transitionController?.cancel()
            prefetchJob?.cancel()
            if (isUsingExoPlayer && exoPlayer.mediaItemCount > 1) {
                try {
                    exoPlayer.removeMediaItem(1)
                } catch (_: Exception) {}
            }
            enqueuedNextTrack = null
            if (nextUpcoming != null) {
                prefetchTrack(nextUpcoming)
            }
        }
    }

    private val queueGenerationId = java.util.concurrent.atomic.AtomicLong(0L)
    private var autoQueueJob: Job? = null
    private var advanceAfterAutoLoad: Boolean
        get() = awaitingAutoAdvance.value
        set(value) { awaitingAutoAdvance.value = value }
    private val radioClient by lazy { com.auralis.music.data.network.InnerTubeClient() }

    // Queue extension belongs to the existing player so it survives Activity/task removal.
    private fun canExtendQueue(): Boolean = com.auralis.music.domain.recommendations.AutoQueuePolicy.canExtend(
        runtimeSettings, queueManager.state, isGuestListenTogether.value
    )

    private var lastAutoQueueAttemptMs = 0L

    /** A playlist or album that has played to its end carries on with songs related to its last one. */
    private fun continueAfterListEnded() {
        val state = queueManager.state
        if (!state.allowAutoplay || !state.isUserQueue || !runtimeSettings.autoLoadMore ||
            isGuestListenTogether.value || state.queue.isEmpty()
        ) return
        _queueState.value = queueManager.setQueue(state.queue, state.currentIndex, preserveOrderIfSame = true, isUserQueue = false)
    }

    fun requestAutoQueueExtension(advanceWhenLoaded: Boolean = false) {
        if (!canExtendQueue()) return
        if (queueManager.state.repeatMode == com.auralis.music.domain.model.RepeatMode.ONE ||
            queueManager.state.repeatMode == com.auralis.music.domain.model.RepeatMode.ALL && queueManager.state.queue.size > 1) return
        val seed = queueManager.state.currentTrack ?: return
        advanceAfterAutoLoad = advanceAfterAutoLoad || advanceWhenLoaded
        if (autoQueueJob?.isActive == true) return
        lastAutoQueueAttemptMs = android.os.SystemClock.elapsedRealtime()
        val genId = queueGenerationId.get()
        autoQueueJob = scope.launch {
            try {
                // Resolve playback first: imported song IDs may only then have a YouTube radio seed.
                streamResolveJob?.join()
                ensureActive()
                val batch = withContext(Dispatchers.IO) {
                    com.auralis.music.domain.recommendations.RelatedQueueLoader.load(seed, queueManager.state.queue,
                        radio = { song -> com.auralis.music.data.network.LocalizedContent.run {
                            radioClient.getRadioTracks(AudioStreamResolver.getMatchedVideoId(song.id) ?: song.id, song.artist, song.title)
                        } },
                        artistSongs = { artist -> radioClient.search("$artist songs", com.auralis.music.data.network.InnerTubeClient.FILTER_SONGS).songs },
                        // Songs actually played through, newest first: keep the queue on their sound.
                        anchors = queueManager.state.let { st ->
                            st.listenedIndices.filter { it != st.currentIndex }.sortedDescending().mapNotNull { st.queue.getOrNull(it) }
                        })
                }
                ensureActive()
                if (!canExtendQueue() || queueGenerationId.get() != genId) return@launch
                if (queueManager.state.currentTrack?.id != seed.id) {
                    lastAutoQueueAttemptMs = 0L
                    return@launch
                }
                val fresh = com.auralis.music.domain.recommendations.RelatedQueueLoader.fresh(seed, batch, queueManager.state.queue)
                if (fresh.isNotEmpty()) appendTracks(fresh)
                if (advanceAfterAutoLoad) {
                    val nextTrack = queueManager.advanceNext()
                    if (nextTrack != null) {
                        advanceAfterAutoLoad = false
                        _queueState.value = queueManager.state
                        play(nextTrack, initialSeekMs = 0L)
                        syncUpcomingGaplessTrack()
                        persistQueue()
                    } else {
                        _isBuffering.value = true
                        _playbackError.value = "No related songs available yet. Retrying…"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AuralisPlayback", "[AutoRadio] Queue extension failed; retrying: ${e.message}")
            }
        }
    }

    private var persistJob: Job? = null

    fun persistQueue() = persistQueue(positionOnly = false)

    private fun checkpointPosition() {
        if (settingsLoaded && !runtimeSettings.persistentQueue) return
        persistQueue(positionOnly = true)
    }

    private fun persistQueue(positionOnly: Boolean) {
        if (!queueRestoreComplete) return
        val qState = queueManager.state
        val pos = _playbackPositionMs.value
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) {
            try {
                // Serialize save/clear operations and re-read the preference inside the lock so
                // an older save can never resurrect a queue after persistence is disabled.
                queuePersistenceMutex.withLock {
                    // Queue changes replace the immutable QueueState. If a full save was
                    // cancelled or failed, the next checkpoint must write a full snapshot.
                    val saved = savedSnapshot
                    if (positionOnly && saved != null && saved.first === qState) {
                        queueDataStore.savePosition(saved.second, pos)
                        return@withLock
                    }
                    savedSnapshot = null
                    if (settingsDataStore.settingsFlow.first().persistentQueue) {
                        val revision = queueDataStore.saveQueue(
                            tracks = qState.queue,
                            currentIndex = qState.currentIndex,
                            positionMs = pos,
                            isUserQueue = qState.isUserQueue,
                            isShuffled = qState.isShuffled,
                            repeatMode = qState.repeatMode.name,
                            listenedIndices = qState.listenedIndices,
                            originalOrderIds = if (qState.isShuffled) queueManager.originalOrder.map { it.id } else emptyList(),
                            allowAutoplay = qState.allowAutoplay
                        )
                        savedSnapshot = qState to revision
                    } else {
                        queueDataStore.clearPersistedQueue()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("AuralisPlayback", "[Persistence] Failed to persist queue: ${e.message}")
            }
        }
    }

    fun setOnGaplessTransitionCallback(callback: (Track) -> Unit) {
        onGaplessTransitionCallback = callback
    }

    fun setAudioQuality(quality: com.auralis.music.domain.model.AudioQuality) {
        currentAudioQuality = quality
        Log.d("AuralisPlayback", "[Settings] Audio quality updated to: $quality")
    }

    fun setGaplessEnabled(enabled: Boolean) {
        val wasEnabled = isGaplessEnabled
        isGaplessEnabled = enabled
        Log.d("AuralisPlayback", "[Settings] Gapless playback set to: $enabled")
        if (!enabled && !runtimeSettings.crossfadeEnabled && !runtimeSettings.automixEnabled && isUsingExoPlayer) {
            if (exoPlayer.mediaItemCount > 1) {
                exoPlayer.removeMediaItem(1)
                enqueuedNextTrack = null
            }
        }
        if (enabled && !wasEnabled && isUsingExoPlayer) {
            syncUpcomingGaplessTrack()
        }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        if (isUsingExoPlayer) {
            exoPlayer.skipSilenceEnabled = enabled
            Log.d("AuralisPlayback", "[Settings] Skip silence set to: $enabled")
        }
    }

    fun prewarmTracks(tracks: List<Track>) {
        scope.launch(Dispatchers.IO) {
            for (t in tracks.take(3)) {
                try {
                    val isCached = com.auralis.music.data.network.AudioStreamResolver.getCachedStream(t.id) != null
                    if (!isCached) {
                        Log.d("AuralisPlayback", "[Prewarm] Pre-resolving stream for '${t.title}' (${t.id}) in background...")
                        com.auralis.music.data.network.AudioStreamResolver.resolveAudioStream(t.id, t.title, t.artist, duration = t.duration)
                    }
                } catch (_: Exception) {}
            }
        }
    }

    val isGuestListenTogether = MutableStateFlow(false)

    // ---- Auralis Connect ------------------------------------------------------------------
    /**
     * Set while signed in to an account: when another device of the account is the output, this
     * phone's controls (app, notification, headset) go there and this phone stays silent.
     */
    @Volatile var connectHook: com.auralis.music.data.connect.ConnectHook? = null
    private var applyingConnect = false
    /** Where the queue came from (album / playlist), carried along when the output moves. */
    @Volatile var connectContext: com.auralis.music.data.connect.ConnectContext? = null

    /** Runs [block] as Connect acting on this phone itself, so it isn't routed back out. */
    fun <T> fromConnect(block: () -> T): T {
        val before = applyingConnect
        applyingConnect = true
        return try { block() } finally { applyingConnect = before }
    }

    private fun connect(intent: com.auralis.music.data.connect.ConnectIntent): Boolean =
        !applyingConnect && !isGuestListenTogether.value && connectHook?.intercept(intent) == true

    /** For callers that do their own work before reaching the player (the player screen's song picks). */
    fun connectIntercept(intent: com.auralis.music.data.connect.ConnectIntent): Boolean = connect(intent)

    /**
     * Puts [tracks] in the queue at [index] and [positionMs] without making sound, like the queue
     * restored at launch: pressing play starts it from there.
     */
    fun loadSilently(tracks: List<Track>, index: Int, positionMs: Long, shuffle: Boolean, repeat: com.auralis.music.domain.model.RepeatMode, allowAutoplay: Boolean = true) {
        if (tracks.isEmpty() || index !in tracks.indices) return
        stop()
        queueGenerationId.incrementAndGet()
        // The session's order already reflects its shuffle: load it as is, then take its mode.
        queueManager.setQueue(tracks, index, preserveOrderIfSame = false, isUserQueue = true, keepShuffle = false,
            allowAutoplay = allowAutoplay)
        queueManager.setRepeatMode(repeat)
        queueManager.restoreShuffleFlag(shuffle)
        rememberShuffleMode(shuffle)
        _queueState.value = queueManager.state
        val track = tracks[index]
        _currentTrack.value = track
        _playbackPositionMs.value = positionMs.coerceAtLeast(0L)
        _durationMs.value = track.duration * 1000L
        persistQueue()
    }

    /** Shuffle and repeat as the session had them (the queue order already reflects shuffle). */
    fun applyConnectQueueFlags(shuffle: Boolean, repeat: com.auralis.music.domain.model.RepeatMode) {
        queueManager.setRepeatMode(repeat)
        queueManager.restoreShuffleFlag(shuffle)
        rememberShuffleMode(shuffle)
        _queueState.value = queueManager.state
        persistQueue()
    }

    fun setRepeatMode(mode: com.auralis.music.domain.model.RepeatMode) {
        _queueState.value = queueManager.setRepeatMode(mode)
        syncUpcomingGaplessTrack()
        persistQueue()
    }

    /**
     * Whether playback should start once the song now loading is ready. False after a Listen
     * Together host pauses mid-load, so a guest doesn't start playing on its own when it finishes.
     */
    /**
     * A jump made while the song is still being fetched. Seeking a player that hasn't loaded the
     * song yet was thrown away when loading finished (it starts at the requested start, usually
     * 0:00), so a listener played the start while the host had already jumped to the middle.
     */
    @Volatile private var seekWhileLoadingMs: Long? = null

    /** True if the song is still loading and [positionMs] was saved to apply once it's ready. */
    private fun rememberSeekWhileLoading(positionMs: Long): Boolean {
        if (streamResolveJob?.isActive != true) return false
        seekWhileLoadingMs = positionMs
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] Song still loading: will start at ${positionMs}ms")
        return true
    }

    private val _syncWantsPlay = MutableStateFlow(false)
    /** User playback intent survives a temporary audio-focus pause. */
    val playbackRequested: StateFlow<Boolean> = _syncWantsPlay.asStateFlow()
    private var syncWantsPlay: Boolean
        get() = _syncWantsPlay.value
        set(value) { _syncWantsPlay.value = value }

    /** A Listen Together host is holding this song at the start until the guests have it loaded. */
    private val _roomHoldActive = MutableStateFlow(false)
    private var roomHoldActive: Boolean
        get() = _roomHoldActive.value
        set(value) { _roomHoldActive.value = value }

    /**
     * Changes to what the user means playback to do that [isPlaying] alone doesn't show (a hold
     * released, a pause while a song loads). The Listen Together host re-broadcasts on these;
     * missing them left guests paused while the host played.
     */
    val playIntentChanges: kotlinx.coroutines.flow.Flow<Pair<Boolean, Boolean>> =
        kotlinx.coroutines.flow.combine(_syncWantsPlay, _roomHoldActive) { wants, held -> wants to held }

    /**
     * Holds the song that just started at 0:00 instead of playing it, so guests can finish loading
     * it and everyone starts from the very beginning together. [releaseHeldStart] starts it.
     */
    fun holdStartForRoom() {
        transitionController?.cancel()
        roomHoldActive = true
        syncWantsPlay = false
        if (streamResolveJob?.isActive == true) return // it will load paused
        // Loaded already (a cached song starts at once): stop it at 0:00 even if it hasn't
        // reported playing yet, or the host plays on while telling the room it's held.
        if (isUsingExoPlayer) {
            exoPlayer.pause()
            exoPlayer.seekTo(0L)
        } else {
            youTubeEngine.pause()
            youTubeEngine.seekTo(0L)
        }
        _playbackPositionMs.value = 0L
        _isPlaying.value = false
    }

    /**
     * Play/pause from the notification, lock screen or a headset. For a Listen Together guest it
     * goes to the room (when the host allows it) like the in-app button; the system's own pauses
     * (headphones unplugged, a call) don't come through here, so they stay on this phone.
     */
    fun playFromControls(play: Boolean) {
        if (!isGuestListenTogether.value) {
            if (play) resume() else pause()
            return
        }
        forwardGuestControl(if (play) com.auralis.music.data.sync.GuestCommand.PLAY else com.auralis.music.data.sync.GuestCommand.PAUSE)
    }

    /** The held song is loaded and can start the instant it's released (not still fetching or buffering). */
    fun isReadyToStart(): Boolean {
        if (streamResolveJob?.isActive == true || _isBuffering.value) return false
        return if (isUsingExoPlayer) exoPlayer.playbackState == Player.STATE_READY else canResumeWebStream()
    }

    /** Starts a song held by [holdStartForRoom]; does nothing if the host paused or moved on meanwhile. */
    fun releaseHeldStart() {
        if (!roomHoldActive) return
        roomHoldActive = false
        syncResume()
    }

    /**
     * Set while this user is a guest in a Listen Together room whose host lets guests control
     * playback: a guest's own taps (play/pause, next, previous, seek) go to the host instead of
     * being ignored. System pauses (headphones out, a call) never reach it, so they stay local.
     */
    @Volatile var guestControlForwarder: ((com.auralis.music.data.sync.GuestCommand) -> Unit)? = null

    /** A guest's "add to queue" / "play next": offered to the room instead of this phone's queue copy. */
    @Volatile var guestSongSuggester: ((Track) -> Unit)? = null

    /**
     * Whether the user means playback to be running, even while it briefly rebuffers after a seek.
     * The room is told this rather than [isPlaying], so a host's rebuffer isn't broadcast as a pause.
     */
    fun intendsToPlay(): Boolean = when {
        roomHoldActive -> false
        streamResolveJob?.isActive == true -> syncWantsPlay
        isUsingExoPlayer -> exoPlayer.playWhenReady && exoPlayer.playbackState != Player.STATE_ENDED
        else -> _isPlaying.value || (_isBuffering.value && syncWantsPlay)
    }

    private fun forwardGuestControl(type: String, positionMs: Long = 0L) {
        guestControlForwarder?.invoke(
            com.auralis.music.data.sync.GuestCommand(type = type, positionMs = positionMs, seq = System.currentTimeMillis())
        )
    }

    /** Sends user actions to Discord immediately instead of waiting for the state collector. */
    private fun publishDiscordPresenceNow() {
        com.auralis.music.data.network.discord.DiscordGatewayManager.getInstance(appContext)
            .onPlaybackStateChanged(
                track = _currentTrack.value,
                isPlaying = _isPlaying.value,
                isBuffering = _isBuffering.value,
                positionMs = _playbackPositionMs.value,
                durationMs = _durationMs.value
            )
    }

    fun setGuestListenTogether(isGuest: Boolean) {
        isGuestListenTogether.value = isGuest
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] setGuestListenTogether: $isGuest")
    }

    fun syncPlayTrack(
        track: Track,
        newQueue: List<Track> = emptyList(),
        startIndex: Int = 0,
        initialPositionMs: Long = 0L
    ) {
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] syncPlayTrack from host: '${track.title}', pos=${initialPositionMs}ms")
        val qState = if (newQueue.isNotEmpty()) {
            queueManager.setQueue(newQueue, startIndex, preserveOrderIfSame = false, isUserQueue = true, keepShuffle = false)
        } else {
            queueManager.playTrack(track, isUserQueue = true)
        }
        _queueState.value = qState
        play(track, initialSeekMs = initialPositionMs)
    }

    /**
     * The host's queue changed (a song added, played next, reordered) without a song change:
     * update this guest's queue in place, keeping the song that's playing untouched.
     */
    fun syncQueue(newQueue: List<Track>, currentIndex: Int) {
        if (newQueue.isEmpty()) {
            _queueState.value = queueManager.setQueue(emptyList(), -1, preserveOrderIfSame = false, isUserQueue = true)
            return
        }
        val cur = _currentTrack.value
        val q = newQueue.toMutableList()
        // Keep the exact copy playing here (it may be the host's matched video id).
        if (cur != null && currentIndex in q.indices) q[currentIndex] = cur
        _queueState.value = queueManager.setQueue(q, currentIndex.coerceIn(0, q.lastIndex), preserveOrderIfSame = false, isUserQueue = true, keepShuffle = false)
    }

    // A video ID and a WebView do not mean the fallback ever produced audio.
    // Until its first playing callback clears the error, Play must resolve a fresh stream.
    private fun canResumeWebStream() =
        !isUsingExoPlayer && (exoPlayer.playerError == null || _playbackError.value == null) &&
            youTubeEngine.hasActiveStream()

    fun syncResume() {
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] syncResume from host")
        syncWantsPlay = true
        // Still fetching the song: it starts by itself when ready. Calling play() here would
        // restart the fetch and put this guest further behind.
        if (streamResolveJob?.isActive == true) return
        val curTrack = _currentTrack.value ?: return
        // Playback resumption may restore a metadata-only item into ExoPlayer. It has no
        // stream URI; resolve the saved track again instead of trying to play that item.
        if (isUsingExoPlayer && exoPlayer.mediaItemCount > 0 &&
            exoPlayer.currentMediaItem?.localConfiguration?.uri != null) {
            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                exoPlayer.prepare()
            }
            exoPlayer.play()
            _isPlaying.value = true
            publishDiscordPresenceNow()
        } else if (canResumeWebStream()) {
            youTubeEngine.play()
            _isPlaying.value = true
            publishDiscordPresenceNow()
        } else {
            val durMs = (curTrack.duration * 1000L).takeIf { it > 0 } ?: _durationMs.value
            val safeSeekMs = if (durMs > 1000L && _playbackPositionMs.value >= durMs - 500L) {
                0L
            } else {
                _playbackPositionMs.value.coerceAtLeast(0L)
            }
            play(curTrack, initialSeekMs = safeSeekMs)
        }
    }

    fun syncPause() {
        transitionController?.cancel()
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] syncPause from host")
        syncWantsPlay = false
        if (isUsingExoPlayer) {
            exoPlayer.pause()
        }
        youTubeEngine.pause()
        _isPlaying.value = false
        publishDiscordPresenceNow()
    }

    fun syncSeek(positionMs: Long) {
        transitionController?.cancel()
        val bounded = positionMs.coerceAtLeast(0L)
        _playbackPositionMs.value = bounded
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] syncSeek from host: ${bounded}ms")
        if (rememberSeekWhileLoading(bounded)) return
        if (isUsingExoPlayer) {
            val dur = exoPlayer.duration
            val target = if (dur > 0 && bounded >= dur) (dur - 500L).coerceAtLeast(0L) else bounded
            exoPlayer.seekTo(target)
        } else {
            youTubeEngine.seekTo(bounded)
        }
    }

    fun playTrack(
        track: Track,
        newQueue: List<Track> = emptyList(),
        startIndex: Int = 0,
        isUserQueue: Boolean = false,
        initialPositionMs: Long = 0L,
        preserveQueueSource: Boolean = false,
        keepQueueOrder: Boolean = false,
        allowAutoplay: Boolean = !preserveQueueSource || queueManager.state.allowAutoplay
    ) {
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] playTrack blocked - user is listener in Listen Together room")
            guestControlForwarder?.invoke(
                com.auralis.music.data.sync.GuestCommand(
                    type = com.auralis.music.data.sync.GuestCommand.PLAY_TRACK,
                    seq = System.currentTimeMillis(),
                    track = track
                )
            )
            return
        }
        // Signed in while another device of the account plays: the pick plays there.
        if (connect(com.auralis.music.data.connect.ConnectIntent.Load(newQueue.ifEmpty { listOf(track) }, if (newQueue.isEmpty()) 0 else startIndex, connectContext))) return
        val isSingleSongSelection = !preserveQueueSource && !isUserQueue && (newQueue.isEmpty() || newQueue.size == 1)
        // Another song from the list already playing shuffled is not a new queue (see setQueue).
        val withinShuffle = !isSingleSongSelection && queueManager.isPlayingShuffled(newQueue)
        if (allowAutoplay != queueManager.state.allowAutoplay ||
            !preserveQueueSource && !withinShuffle && (isSingleSongSelection || newQueue.map { it.id } != queueManager.state.queue.map { it.id })
        ) {
            lastAutoQueueAttemptMs = 0L
            queueGenerationId.incrementAndGet()
            autoQueueJob?.cancel()
            advanceAfterAutoLoad = false
        }
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] playTrack: title='${track.title}', artist='${track.artist}', queueSize=${newQueue.size}, isSingleSong=$isSingleSongSelection, initialPos=${initialPositionMs}ms")
        
        val targetQueue = if (isSingleSongSelection) {
            listOf(track)
        } else if (newQueue.isNotEmpty()) {
            newQueue
        } else {
            queueManager.state.queue
        }
        val targetIndex = if (isSingleSongSelection) {
            0
        } else if (startIndex in targetQueue.indices && targetQueue[startIndex].id == track.id) {
            startIndex
        } else {
            targetQueue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: startIndex.coerceIn(0, (targetQueue.size - 1).coerceAtLeast(0))
        }

        val isSameQueue = queueManager.state.queue.isNotEmpty() &&
                          targetQueue.map { it.id } == queueManager.state.queue.map { it.id }
        val preserveOrder = isSameQueue && preserveQueueSource
        val qState = if (preserveOrder && queueManager.state.allowAutoplay == allowAutoplay) {
            queueManager.selectIndex(targetIndex)
        } else queueManager.setQueue(targetQueue, targetIndex, preserveOrderIfSame = preserveOrder,
            isUserQueue = isUserQueue, allowAutoplay = allowAutoplay)
        _queueState.value = qState

        play(track, initialSeekMs = initialPositionMs)
        syncUpcomingGaplessTrack()
        persistQueue()
        if (canExtendQueue() && com.auralis.music.domain.recommendations.AutoQueuePolicy.needsRefill(queueManager.state)) {
            requestAutoQueueExtension()
        }
    }

    fun startMediaService(action: String = AuralisMediaService.ACTION_START) {
        try {
            val intent = Intent(appContext, AuralisMediaService::class.java).apply {
                this.action = action
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                androidx.core.content.ContextCompat.startForegroundService(appContext, intent)
            } else {
                appContext.startService(intent)
            }
            Log.d("AuralisPlayback", "[MediaSession Service] Service started with action=$action")
        } catch (e: Exception) {
            Log.w("AuralisPlayback", "[MediaSession Service] Service start notice: ${e.message}")
        }
    }

    fun resume() {
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] resume() blocked - user is listener in Listen Together room")
            return
        }
        if (connect(com.auralis.music.data.connect.ConnectIntent.Play)) return
        val curTrack = _currentTrack.value ?: return
        // The user pressed play: that overrides a room hold, and a song still loading starts when ready.
        roomHoldActive = false
        syncWantsPlay = true
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] resume() called (isUsingExo=$isUsingExoPlayer, mediaItems=${exoPlayer.mediaItemCount}, track=${curTrack.title}, seek=${_playbackPositionMs.value}ms)")

        startMediaService(AuralisMediaService.ACTION_START)

        if (isUsingExoPlayer && exoPlayer.mediaItemCount > 0) {
            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                exoPlayer.prepare()
            }
            exoPlayer.play()
            _isPlaying.value = true
            publishDiscordPresenceNow()
        } else if (canResumeWebStream()) {
            youTubeEngine.play()
            _isPlaying.value = true
            publishDiscordPresenceNow()
        } else if (streamResolveJob?.isActive == true) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] resume() called while stream resolution is in-flight for '${curTrack.title}', preserving active resolution")
        } else {
            // Cold start, stream unloaded, or cleared: re-resolve stream and play from saved position
            val durMs = (curTrack.duration * 1000L).takeIf { it > 0 } ?: _durationMs.value
            val safeSeekMs = if (durMs > 1000L && _playbackPositionMs.value >= durMs - 500L) {
                0L
            } else {
                _playbackPositionMs.value.coerceAtLeast(0L)
            }
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] resume() cold-start/stream-reload for '${curTrack.title}' (seek=${safeSeekMs}ms)")
            play(curTrack, initialSeekMs = safeSeekMs)
            return
        }
        roomActionObserver?.invoke(com.auralis.music.data.sync.GuestCommand(com.auralis.music.data.sync.GuestCommand.PLAY))
    }

    fun pause() {
        advanceAfterAutoLoad = false
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] pause() blocked - user is listener in Listen Together room")
            return
        }
        if (connect(com.auralis.music.data.connect.ConnectIntent.Pause)) return
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] pause() called (isUsingExo=$isUsingExoPlayer, track=${_currentTrack.value?.title})")
        if (advanceAfterAutoLoad) _isBuffering.value = false
        advanceAfterAutoLoad = false
        roomHoldActive = false
        syncWantsPlay = false
        if (isUsingExoPlayer) {
            try {
                val currentPos = exoPlayer.currentPosition
                if (currentPos >= 0L) {
                    _playbackPositionMs.value = currentPos
                }
            } catch (_: Exception) {}
            exoPlayer.pause()
        }
        youTubeEngine.pause()
        _isPlaying.value = false
        publishDiscordPresenceNow()
        roomActionObserver?.invoke(com.auralis.music.data.sync.GuestCommand(com.auralis.music.data.sync.GuestCommand.PAUSE))
        // The running service observes isPlaying; pausing must not start a new foreground service.
        persistQueue()
    }

    fun togglePlayPause() {
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] togglePlayPause() blocked - user is listener in Listen Together room")
            forwardGuestControl(
                if (intendsToPlay()) com.auralis.music.data.sync.GuestCommand.PAUSE else com.auralis.music.data.sync.GuestCommand.PLAY
            )
            return
        }
        connectHook?.remote()?.let { remote -> if (connect(if (remote.playing) com.auralis.music.data.connect.ConnectIntent.Pause else com.auralis.music.data.connect.ConnectIntent.Play)) return }
        if (_isPlaying.value) {
            pause()
        } else {
            resume()
        }
    }

    /** Seeks the user made on this device (not ones applied from a Listen Together room). */
    private val _userSeekEvents = MutableSharedFlow<Long>(extraBufferCapacity = 8)
    val userSeekEvents: SharedFlow<Long> = _userSeekEvents.asSharedFlow()

    fun seekTo(positionMs: Long) {
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] seekTo() blocked - user is listener in Listen Together room")
            forwardGuestControl(com.auralis.music.data.sync.GuestCommand.SEEK, positionMs)
            return
        }
        if (connect(com.auralis.music.data.connect.ConnectIntent.Seek(positionMs.coerceAtLeast(0L)))) return
        transitionController?.cancel()
        val bounded = positionMs.coerceAtLeast(0L)
        _playbackPositionMs.value = bounded
        roomActionObserver?.invoke(com.auralis.music.data.sync.GuestCommand(com.auralis.music.data.sync.GuestCommand.SEEK, positionMs = bounded))
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] seekTo(${bounded}ms)")
        if (rememberSeekWhileLoading(bounded)) {
            _userSeekEvents.tryEmit(bounded)
            persistQueue()
            return
        }
        if (isUsingExoPlayer) {
            val dur = exoPlayer.duration
            val target = if (dur > 0 && bounded >= dur) (dur - 500L).coerceAtLeast(0L) else bounded
            exoPlayer.seekTo(target)
            _isBuffering.value = (exoPlayer.playbackState == Player.STATE_BUFFERING)
        } else {
            youTubeEngine.seekTo(bounded)
            _isBuffering.value = youTubeEngine.isBuffering.value
        }
        // Main.immediate collectors can run inside tryEmit. Publish the event
        // only after the native player (and its raw clock) has the new position.
        _userSeekEvents.tryEmit(bounded)
        persistQueue()
    }

    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()

    fun setIsFavorite(fav: Boolean) {
        _isFavorite.value = fav
    }

    private var onNextCallback: (() -> Unit)? = null
    private var onPreviousCallback: (() -> Unit)? = null
    private var onToggleFavoriteCallback: (() -> Unit)? = null

    // ── SLEEP TIMER ──

    fun setSleepTimer(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            cancelSleepTimer()
            return
        }
        stopAtEndOfTrack = false
        _isSleepTimerEndOfSong.value = false
        sleepTimerManager.setTimer(minutes)
        val initialSec = sleepTimerManager.getRemainingSeconds()
        _sleepTimerSeconds.value = initialSec
        Log.d("AuralisPlayback", "[SleepTimer] Set sleep timer for $minutes minutes (${initialSec}s)")
        startSleepTimerTicker()
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        stopAtEndOfTrack = true
        _isSleepTimerEndOfSong.value = true

        val dur = _durationMs.value.takeIf { it > 0L } ?: ((_currentTrack.value?.duration ?: 0L) * 1000L)
        val pos = rawPositionMs().takeIf { it > 0L } ?: _playbackPositionMs.value
        val remainingSec = maxOf(1L, (dur - pos) / 1000L)
        sleepTimerManager.setTimerSeconds(remainingSec)
        _sleepTimerSeconds.value = remainingSec
        Log.d("AuralisPlayback", "[SleepTimer] Set sleep timer for End of Track (estimated ${remainingSec}s)")
        syncUpcomingGaplessTrack()
        startSleepTimerTicker()
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerManager.cancel()
        val wasEndOfTrack = stopAtEndOfTrack
        stopAtEndOfTrack = false
        _isSleepTimerEndOfSong.value = false
        _sleepTimerSeconds.value = 0L
        Log.d("AuralisPlayback", "[SleepTimer] Cancelled sleep timer")
        if (wasEndOfTrack) {
            syncUpcomingGaplessTrack()
        }
    }

    private fun startSleepTimerTicker() {
        sleepTimerJob?.cancel()
        sleepTimerJob = scope.launch {
            Log.d("AuralisPlayback", "[SleepTimer] Ticker started (stopAtEndOfTrack=$stopAtEndOfTrack, deadline=${sleepTimerManager.deadlineEpochMs})")
            while (sleepTimerManager.isSet) {
                val remaining = if (stopAtEndOfTrack) {
                    val dur = _durationMs.value.takeIf { it > 0L } ?: ((_currentTrack.value?.duration ?: 0L) * 1000L)
                    val pos = rawPositionMs().takeIf { it > 0L } ?: _playbackPositionMs.value
                    maxOf(0L, (dur - pos) / 1000L)
                } else {
                    sleepTimerManager.getRemainingSeconds()
                }

                _sleepTimerSeconds.value = remaining

                if (stopAtEndOfTrack) {
                    if (remaining <= 0L) {
                        Log.d("AuralisPlayback", "[SleepTimer] End of track reached by countdown! Stopping playback now.")
                        cancelSleepTimer()
                        pause()
                        break
                    }
                } else {
                    if (remaining <= 0L || sleepTimerManager.isExpired()) {
                        Log.d("AuralisPlayback", "[SleepTimer] Sleep timer reached target! Stopping playback now.")
                        cancelSleepTimer()
                        pause()
                        break
                    }
                }

                delay(1000L)
            }
        }
    }
    private var onToggleRepeatCallback: (() -> Unit)? = null

    fun setNavigationCallbacks(
        onNext: () -> Unit,
        onPrevious: () -> Unit,
        onToggleFavorite: (() -> Unit)? = null,
        onToggleRepeat: (() -> Unit)? = null
    ) {
        this.onNextCallback = onNext
        this.onPreviousCallback = onPrevious
        this.onToggleFavoriteCallback = onToggleFavorite
        this.onToggleRepeatCallback = onToggleRepeat
    }

    private var lastPreviousTapMs = 0L

    fun next(): Boolean {
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] next() blocked - user is listener in Listen Together room")
            forwardGuestControl(com.auralis.music.data.sync.GuestCommand.NEXT)
            return false
        }
        if (connect(com.auralis.music.data.connect.ConnectIntent.Next)) return false
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] next() triggered (queueSize=${queueManager.state.queue.size}, currentIndex=${queueManager.state.currentIndex})")
        if (queueManager.state.queue.isNotEmpty()) {
            val nextTrack = queueManager.advanceNext(isUserSkip = true)
            if (nextTrack != null) {
                _queueState.value = queueManager.state
                play(nextTrack, initialSeekMs = 0L)
                syncUpcomingGaplessTrack()
                persistQueue()
                if (canExtendQueue() && queueManager.isNearEnd(4)) {
                    requestAutoQueueExtension()
                }
                return true
            }
        }
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] next() reached the end of the queue")
        continueAfterListEnded()
        if (canExtendQueue()) {
            requestAutoQueueExtension(advanceWhenLoaded = true)
        } else {
            pause()
        }
        return false
    }

    fun previous() {
        if (isGuestListenTogether.value) {
            Log.d("AuralisPlayback", "[AuralisAudioPlayer] previous() blocked - user is listener in Listen Together room")
            forwardGuestControl(com.auralis.music.data.sync.GuestCommand.PREVIOUS)
            return
        }
        if (connect(com.auralis.music.data.connect.ConnectIntent.Previous)) return
        val now = System.currentTimeMillis()
        val isDoubleTap = (now - lastPreviousTapMs) <= 2000L
        lastPreviousTapMs = now

        Log.d("AuralisPlayback", "[AuralisAudioPlayer] previous() triggered (pos=${_playbackPositionMs.value}ms, isDoubleTap=$isDoubleTap)")
        if (_playbackPositionMs.value > 3000L && !isDoubleTap) {
            seekTo(0L)
            return
        }
        if (queueManager.state.queue.isNotEmpty()) {
            val prevTrack = queueManager.advancePrevious(isUserSkip = true)
            if (prevTrack != null) {
                _queueState.value = queueManager.state
                play(prevTrack, initialSeekMs = 0L)
                syncUpcomingGaplessTrack()
                persistQueue()
            } else {
                seekTo(0L)
            }
        } else {
            seekTo(0L)
        }
    }

    fun toggleShuffle(): com.auralis.music.domain.model.QueueState {
        val on = connectHook?.remote()?.let { !it.shuffle } ?: !queueManager.state.isShuffled
        return setShuffle(on)
    }

    /**
     * The device-wide shuffle switch (like Spotify): reorders what's playing around the current
     * song, stays on for every list started afterwards, and survives restarts.
     */
    fun setShuffle(on: Boolean): com.auralis.music.domain.model.QueueState {
        connectHook?.remote()?.let { if (connect(com.auralis.music.data.connect.ConnectIntent.Shuffle(on))) return queueManager.state }
        val qState = queueManager.setShuffle(on)
        _queueState.value = qState
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] setShuffle -> isShuffled=${qState.isShuffled}")
        syncUpcomingGaplessTrack()
        persistQueue()
        rememberShuffleMode(qState.isShuffled)
        return qState
    }

    private fun rememberShuffleMode(on: Boolean) {
        scope.launch(Dispatchers.IO) {
            try { settingsDataStore.setShuffleMode(on) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Log.w("AuralisPlayback", "[Persistence] Failed to save shuffle mode: ${e.message}")
            }
        }
    }

    fun toggleRepeat(): com.auralis.music.domain.model.RepeatMode {
        connectHook?.remote()?.let { remote ->
            val next = com.auralis.music.domain.model.RepeatMode.entries[(remote.repeat.ordinal + 1) % com.auralis.music.domain.model.RepeatMode.entries.size]
            if (connect(com.auralis.music.data.connect.ConnectIntent.Repeat(next))) return next
        }
        val nextMode = when (queueManager.state.repeatMode) {
            com.auralis.music.domain.model.RepeatMode.OFF -> com.auralis.music.domain.model.RepeatMode.ALL
            com.auralis.music.domain.model.RepeatMode.ALL -> com.auralis.music.domain.model.RepeatMode.ONE
            com.auralis.music.domain.model.RepeatMode.ONE -> com.auralis.music.domain.model.RepeatMode.OFF
        }
        val qState = queueManager.setRepeatMode(nextMode)
        _queueState.value = qState
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] toggleRepeat -> repeatMode=$nextMode")
        syncUpcomingGaplessTrack()
        persistQueue()
        onToggleRepeatCallback?.invoke()
        return nextMode
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int): com.auralis.music.domain.model.QueueState {
        if (connect(com.auralis.music.data.connect.ConnectIntent.Move(fromIndex, toIndex))) return queueManager.state
        val qState = queueManager.moveItem(fromIndex, toIndex)
        _queueState.value = qState
        syncUpcomingGaplessTrack()
        persistQueue()
        return qState
    }

    fun removeQueueItem(removeIndex: Int): com.auralis.music.domain.model.QueueState {
        connectHook?.remote()?.queue?.getOrNull(removeIndex)?.let { song ->
            if (connect(com.auralis.music.data.connect.ConnectIntent.Remove(removeIndex, song.id))) return queueManager.state
        }
        val qState = queueManager.removeItem(removeIndex)
        _queueState.value = qState
        syncUpcomingGaplessTrack()
        persistQueue()
        return qState
    }

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (isGuestListenTogether.value) {
            tracks.forEach { guestSongSuggester?.invoke(it) }
            return
        }
        if (connect(com.auralis.music.data.connect.ConnectIntent.Add(tracks.first()))) { tracks.drop(1).forEach { connect(com.auralis.music.data.connect.ConnectIntent.Add(it)) }; return }
        val qState = queueManager.addToQueue(tracks)
        _queueState.value = qState
        syncUpcomingGaplessTrack()
        persistQueue()
        if (_currentTrack.value == null && tracks.isNotEmpty()) {
            playTrack(tracks.first(), qState.queue, 0, isUserQueue = true)
        }
    }

    fun appendTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val qState = queueManager.appendTracks(tracks)
        _queueState.value = qState
        syncUpcomingGaplessTrack()
        persistQueue()
    }

    fun playNext(track: Track) {
        playNext(listOf(track))
    }

    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (isGuestListenTogether.value) {
            tracks.forEach { guestSongSuggester?.invoke(it) }
            return
        }
        // Each "play next" lands right after the current song, so send them last to first.
        if (connect(com.auralis.music.data.connect.ConnectIntent.PlayNext(tracks.last()))) { tracks.dropLast(1).asReversed().forEach { connect(com.auralis.music.data.connect.ConnectIntent.PlayNext(it)) }; return }
        val qState = queueManager.playNext(tracks)
        _queueState.value = qState
        syncUpcomingGaplessTrack()
        persistQueue()
        if (_currentTrack.value == null) {
            playTrack(tracks.first(), tracks, 0, isUserQueue = true)
        }
    }

    fun clearQueue() {
        syncWantsPlay = false
        val qState = queueManager.clearQueue()
        _queueState.value = qState
        _currentTrack.value = null
        syncUpcomingGaplessTrack()
        persistQueue()
    }

    fun clearCurrentTrack() {
        syncWantsPlay = false
        _currentTrack.value = null
        _isPlaying.value = false
        _playbackPositionMs.value = 0L
        _durationMs.value = 0L
    }

    fun toggleFavorite(targetTrack: Track? = _currentTrack.value) {
        val track = targetTrack ?: return
        if (track.id == _currentTrack.value?.id) {
            _isFavorite.value = !_isFavorite.value
        }
        scope.launch(Dispatchers.IO) {
            val existing = trackDao.getTrackById(track.id)
            val nextFav = !(existing?.isFavorite ?: false)
            if (existing == null) trackDao.upsertTrack(track.toEntity())
            trackDao.setFavorite(track.id, nextFav, if (nextFav) System.currentTimeMillis() else null)
            withContext(Dispatchers.Main) {
                if (track.id == _currentTrack.value?.id) {
                    _isFavorite.value = nextFav
                }
                onToggleFavoriteCallback?.invoke()
            }
        }
    }

    fun seekForward(deltaMs: Long = 10000L) {
        val target = (_playbackPositionMs.value + deltaMs).coerceAtMost(_durationMs.value.coerceAtLeast(0))
        seekTo(target)
    }

    fun seekBackward(deltaMs: Long = 10000L) {
        val target = (_playbackPositionMs.value - deltaMs).coerceAtLeast(0)
        seekTo(target)
    }

    fun stop() {
        transitionController?.cancel()
        syncWantsPlay = false
        autoQueueJob?.cancel()
        advanceAfterAutoLoad = false
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] stop() called -> flushing streams")
        cancelSleepTimer()
        currentSessionId.incrementAndGet()
        streamResolveJob?.cancel()
        streamResolveJob = null
        _isPlaying.value = false
        _isBuffering.value = false
        try {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
        } catch (_: Exception) {}
        youTubeEngine.stop()
    }

    internal val checkingLossless: Flow<Boolean> = lookupSession.map { it == currentSessionId.get() }.distinctUntilChanged()

    /** Stats for nerds. Reads the player, so call it on the main thread. */
    suspend fun playbackSignal(): PlaybackSignal {
        if (!isUsingExoPlayer) {
            val signal = youTubeEngine.playbackSignal()
            if (!isUsingExoPlayer) return signal
        }
        val item = exoPlayer.currentMediaItem
        val uri = item?.localConfiguration?.uri
        val url = uri?.toString().orEmpty()
        // READY means the renderer has initialized and can play this item. During initial
        // buffering, a source URL or a previous renderer's format cannot prove the codec.
        val format = exoPlayer.audioFormat.takeIf {
            item != null && (exoPlayer.playbackState == Player.STATE_READY || exoPlayer.playbackState == Player.STATE_ENDED)
        }
        val lossless = com.auralis.music.data.datastore.LosslessSourcesManager.resolvedStreamFor(_currentTrack.value?.id.orEmpty())
            ?.takeIf { it.url == url }
        val source = if (lossless != null) SignalSource.LOSSLESS else PlaybackSignals.sourceOf(url)
        val durationMs = exoPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0 }
        val fileBytes = uri?.takeIf { it.scheme == "file" }?.path?.let { java.io.File(it).length() }
            ?: item?.localConfiguration?.customCacheKey?.let(SongCache::knownContentLength)
        val direct = directUsb.state.value
        val dsd = format?.codecs?.takeIf { it.startsWith("dsd") }
        return PlaybackSignal(
            source = source,
            sourceLabel = lossless?.sourceName?.takeIf { format?.sampleMimeType == androidx.media3.common.MimeTypes.AUDIO_FLAC },
            mediaId = item?.mediaId,
            itag = if (source == SignalSource.YOUTUBE) PlaybackSignals.itagOf(url) else null,
            codec = dsd?.uppercase() ?: PlaybackSignals.codecName(format?.sampleMimeType),
            sourceBits = if (dsd != null) 1 else format?.initializationData?.firstNotNullOfOrNull(PlaybackSignals::flacDepth)
                ?: format?.takeIf { it.sampleMimeType == androidx.media3.common.MimeTypes.AUDIO_RAW &&
                    it.pcmEncoding != C.ENCODING_PCM_FLOAT }?.let {
                    com.auralis.music.data.service.usb.BitPerfectPcm.sourceBits(it.pcmEncoding)
                },
            kbps = PlaybackSignals.bitrateOf(url, durationMs, fileBytes, format?.bitrate ?: -1),
            sampleRateHz = dsd?.drop(3)?.toIntOrNull()?.times(44100) ?: format?.sampleRate?.takeIf { it > 0 },
            channels = format?.channelCount?.takeIf { it > 0 },
            decoder = if (dsd != null) "DSD to PCM · FIR" else signalDecoder.takeIf { format != null },
            outputBits = if (direct.selected != null) direct.wire?.let { "${it.bits}-bit" } else signalOutputBits.takeIf { format != null },
            outputDevice = direct.selected?.name ?: output.state.value.device,
            bufferedMs = item?.let { exoPlayer.totalBufferedDuration.takeIf { duration -> duration >= 0L } },
            networkKbps = if (source == SignalSource.DOWNLOAD) null else signalNetworkKbps,
            underruns = if (direct.selected?.device != null) direct.underruns else signalUnderruns,
            speed = exoPlayer.playbackParameters.speed
        )
    }

    fun getOrCreateWebView(ctx: Context): View {
        _needsWebView.value = true
        return youTubeEngine.getOrCreateWebView(ctx)
    }

    fun release() {
        transitionController?.release()
        Log.d("AuralisPlayback", "[AuralisAudioPlayer] release() called")
        audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        appContext.contentResolver.unregisterContentObserver(mediaVolumeObserver)
        output.clearMixer()
        directUsb.release()
        scope.cancel()
        currentSessionId.incrementAndGet()
        streamResolveJob?.cancel()
        streamResolveJob = null
        youTubeEngine.release()
        try {
            exoPlayer.release()
        } catch (_: Exception) {}
    }

    companion object {
        @Volatile
        private var instance: AuralisAudioPlayer? = null

        /** The song playing now, for lookups that must not swap its recording mid-play. */
        fun playingTrackId(): String? = instance?.currentTrack?.value?.id

        fun getInstance(context: Context): AuralisAudioPlayer {
            return instance ?: synchronized(this) {
                instance ?: AuralisAudioPlayer(context).also { instance = it }
            }
        }
    }
}

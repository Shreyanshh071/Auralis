package com.auralis.music.data.service

import android.content.Context
import android.os.SystemClock
import com.auralis.music.data.datastore.PrivacyDataStore
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.data.local.entity.PlaybackEventEntity
import com.auralis.music.data.local.mapper.toEntity
import com.auralis.music.data.repository.HistoryRepositoryImpl
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Records how long each song was *actually* played, for Stats.
 *
 * Previously every song start was logged as a full-length listen, so a song skipped after five
 * seconds still added its whole duration, and "time listened" was just plays × length.
 *
 * This watches the app-wide [AuralisAudioPlayer] (not a screen), measures progress of the
 * playback position while audio is playing, and writes a playback event with that duration when
 * the song changes, playback shuts down, or (while still playing) every [PERIODIC_FLUSH_MS] — the
 * periodic flush is what lets Stats climb while a song is still playing instead of only once it
 * ends. One listen is one event: the first flush inserts it and later flushes add to it. (Each
 * flush used to insert its own 10s event, so no event ever reached the 30s a play needs and every
 * song showed 0 plays.) Pauses are excluded; a repeat-one loop keeps adding to the same listen.
 */
object ListeningTimeTracker {
    /** Listens shorter than this are noise (instant skips) and are not stored at all. */
    private const val MIN_RECORDED_MS = 1_000L

    /** How often an in-progress listen is banked, so Stats updates while still playing. */
    private const val PERIODIC_FLUSH_MS = 10_000L
    private const val POSITION_SAMPLE_MS = 1_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var tickerJob: Job? = null

    /** The listen being recorded. [eventId] is set once its row exists. */
    private class Listen(val startedAtWallMs: Long) {
        var eventId: Long? = null
        var recordedMs = 0L
    }

    /** Serialises the database side of flushes, so one listen can never get two rows. */
    private val dbMutex = kotlinx.coroutines.sync.Mutex()

    private var track: Track? = null
    private var listen = Listen(0L)
    private var accumulatedMs = 0L
    private var lastPositionMs: Long? = null
    private var lastSampleElapsed: Long? = null
    private var wasPlaying = false
    private var historyPaused = true

    /** Idempotent: safe to call from both the activity and the media service. */
    fun start(context: Context) {
        if (job?.isActive == true) return
        val appContext = context.applicationContext
        val player = AuralisAudioPlayer.getInstance(appContext)
        job = scope.launch {
            combine(player.currentTrack, player.isPlaying, player.isBuffering,
                PrivacyDataStore(appContext).settingsFlow) { t, playing, buffering, privacy ->
                Triple(t, playing && !buffering, privacy.pauseListenHistory)
            }.collect { (current, playing, paused) ->
                    historyPaused = paused
                    val now = SystemClock.elapsedRealtime()
                    if (current?.id != track?.id) {
                        flush(appContext)
                        track = current
                        listen = Listen(System.currentTimeMillis())
                        accumulatedMs = 0L
                        lastPositionMs = null
                        lastSampleElapsed = null
                        wasPlaying = false
                        lastFlushElapsed = now
                    }
                    // A play request or a WebView "play" event can occur before media advances.
                    // Never count that stationary time, including time spent buffering at 00:00.
                    sampleProgress(player, now, playing && current != null)
                }
        }
        // Same scope (single-threaded Main.immediate) as the collector above, so a periodic
        // flush here and a boundary flush there can never run at the same instant.
        if (tickerJob?.isActive != true) {
            tickerJob = scope.launch {
                while (true) {
                    kotlinx.coroutines.delay(POSITION_SAMPLE_MS)
                    val now = SystemClock.elapsedRealtime()
                    if (track?.id == player.currentTrack.value?.id) sampleProgress(player, now)
                    if (crossesHistoryThreshold(listen.recordedMs, accumulatedMs) ||
                        (accumulatedMs > 0L && now - lastFlushElapsed >= PERIODIC_FLUSH_MS)) {
                        flush(appContext)
                        lastFlushElapsed = now
                    }
                }
            }
        }
    }

    /** Saves the in-progress listen (e.g. when the service is being destroyed). */
    fun flushNow(context: Context) {
        val appContext = context.applicationContext
        val now = SystemClock.elapsedRealtime()
        scope.launch {
            val player = AuralisAudioPlayer.getInstance(appContext)
            if (track?.id == player.currentTrack.value?.id) sampleProgress(player, now)
            flush(appContext)
        }
    }

    private var lastFlushElapsed = 0L

    private fun sampleProgress(player: AuralisAudioPlayer, now: Long,
        playing: Boolean = player.isPlaying() && !player.isBuffering.value) {
        val position = player.rawPositionMs().coerceAtLeast(0L)
        val previous = lastPositionMs
        val elapsed = lastSampleElapsed?.let { (now - it).coerceAtLeast(0L) } ?: 0L
        if (!historyPaused && playing && wasPlaying && previous != null) {
            accumulatedMs += measuredProgressMs(previous, position, elapsed, POSITION_SAMPLE_MS)
        }
        lastPositionMs = position
        lastSampleElapsed = now
        wasPlaying = playing && !historyPaused
    }

    private suspend fun flush(context: Context) {
        val finished = track ?: return
        val current = listen
        val listenedMs = accumulatedMs
        // Reset first so a second flush can't bank the same time twice. The listen itself stays
        // until the song changes, so a periodic flush adds to its row instead of starting another.
        accumulatedMs = 0L
        if (finished.id.isBlank() || listenedMs <= 0L) return
        // A skip under a second is noise, but once a listen has a row every second counts.
        if (current.recordedMs == 0L && listenedMs < MIN_RECORDED_MS) {
            accumulatedMs += listenedMs
            return
        }

        withContext(NonCancellable + Dispatchers.IO) {
            val paused = runCatching {
                PrivacyDataStore(context).settingsFlow.first().pauseListenHistory
            }.getOrDefault(false)
            if (paused) return@withContext
            val db = AuralisDatabase.getInstance(context)
            dbMutex.lock()
            try {
                val existing = current.eventId
                if (existing == null || db.playbackEventDao().addPlayTime(existing, listenedMs) == 0) {
                    db.trackDao().upsertTrackPreservingFavorite(finished.toEntity())
                    current.eventId = db.playbackEventDao().insertEvent(
                        PlaybackEventEntity(trackId = finished.id, timestamp = current.startedAtWallMs, playTimeMs = listenedMs)
                    )
                }
                val qualified = crossesHistoryThreshold(current.recordedMs, listenedMs)
                current.recordedMs += listenedMs
                if (qualified) {
                    val history = HistoryRepositoryImpl(db.trackDao(), db.historyDao(), db.playCountDao())
                    // Match the measured event's sync key, even when history arrives later.
                    history.addToHistoryAt(finished, current.startedAtWallMs)
                    history.recordPlay(finished)
                }
            } finally {
                dbMutex.unlock()
            }
        }
    }
}

internal const val HISTORY_MIN_MS = 10_000L

internal fun crossesHistoryThreshold(recordedMs: Long, pendingMs: Long) =
    recordedMs < HISTORY_MIN_MS && recordedMs + pendingMs >= HISTORY_MIN_MS

/** Stationary playback and position jumps (seeks) contribute no listening time. */
internal fun measuredProgressMs(previousMs: Long, currentMs: Long, elapsedMs: Long, sampleSlackMs: Long): Long {
    val advance = currentMs - previousMs
    if (advance <= 0L || elapsedMs <= 0L || advance > elapsedMs + sampleSlackMs) return 0L
    return advance.coerceAtMost(elapsedMs)
}

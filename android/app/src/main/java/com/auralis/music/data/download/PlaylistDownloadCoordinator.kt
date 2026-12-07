package com.auralis.music.data.download

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.Activity
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PersistableBundle
import androidx.work.*
import com.auralis.music.data.datastore.DownloadMetadataDataStore
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

object PlaylistDownloadCoordinator {
    const val LEGACY_STORAGE_PERMISSION_REQUEST = 104
    const val BACKEND_UIDT = "UIDT"
    const val BACKEND_WORK_MANAGER = "WORK_MANAGER"
    /** Stored status of a download the user paused. Not in the shared status enum, which Windows also uses. */
    const val PAUSED = "PAUSED"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private val _jobs = MutableStateFlow<Map<String, PlaylistDownloadJobEntity>>(emptyMap())
    val jobs: StateFlow<Map<String, PlaylistDownloadJobEntity>> = _jobs.asStateFlow()
    @Volatile private var appContext: Context? = null
    private var observer: Job? = null
    @Volatile private var pendingLegacyEnqueue: PendingEnqueue? = null
    @Volatile private var pendingLegacyRetry: String? = null
    /** Jobs paused in this process: a stopping download's last write must not turn them back to downloading. */
    private val pausing = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    internal fun isPausing(jobId: String) = jobId in pausing

    private data class PendingEnqueue(val playlistId: String, val playlistName: String, val tracks: List<Track>)

    @Synchronized fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        PlaylistDownloadNotifications.createChannel(context)
        val repository = PlaylistDownloadRepository(context)
        observer = scope.launch {
            repository.observeAll().collect { rows -> _jobs.value = indexPlaylistJobs(rows) }
        }
        scope.launch {
            AuralisDownloadManager.awaitInitialized(context.applicationContext)
            reconcileAll(context.applicationContext)
        }
    }

    /**
     * [askFirst] is false for downloads the app starts by itself, which never interrupt with the popup.
     * [onStarted] runs once the download is really going, so a cancelled popup announces nothing.
     */
    fun enqueue(
        context: Context,
        playlistId: String,
        playlistName: String,
        tracks: List<Track>,
        askFirst: Boolean = true,
        onStarted: () -> Unit = {}
    ) {
        init(context)
        val existing = _jobs.value[playlistId]
        // A paused download resumes with the metadata it started with, so it asks nothing either.
        val inProgress = (existing?.status == PlaylistDownloadStatus.DOWNLOADING.name || existing?.status == PAUSED) &&
            !existing.cancelRequested
        val alreadyDone = existing?.status == PlaylistDownloadStatus.COMPLETE.name && matchesTrackSnapshot(existing, tracks.map { it.id })
        when {
            inProgress || alreadyDone -> {
                onStarted()
                startEnqueue(context, playlistId, playlistName, tracks)
            }
            askFirst -> DownloadMetadataPrompt.ask(context) { metadata ->
                PlaylistDownloadMetadata.save(context, playlistId, metadata)
                onStarted()
                startEnqueue(context, playlistId, playlistName, tracks)
            }
            else -> scope.launch {
                if (!PlaylistDownloadMetadata.contains(context, playlistId)) {
                    PlaylistDownloadMetadata.save(context, playlistId, DownloadMetadataDataStore(context).settingsFlow.first().choice)
                }
                startEnqueue(context, playlistId, playlistName, tracks)
                withContext(Dispatchers.Main) { onStarted() }
            }
        }
    }

    private fun startEnqueue(context: Context, playlistId: String, playlistName: String, tracks: List<Track>) {
        if (!hasLegacyStoragePermission(context)) {
            pendingLegacyEnqueue = PendingEnqueue(playlistId, playlistName, tracks)
            requestLegacyStoragePermission(context)
            return
        }
        enqueuePersisted(context, playlistId, playlistName, tracks)
    }

    private fun enqueuePersisted(context: Context, playlistId: String, playlistName: String, tracks: List<Track>) {
        scope.launch {
            val backend = backendForApi(Build.VERSION.SDK_INT)
            val repository = PlaylistDownloadRepository(context)
            val existing = repository.getForPlaylist(playlistId)
            existing?.let { pausing.remove(it.jobId) }
            // "Downloading" counts only while its background work is really there: work stopped from
            // Android's Task Manager, or that died, left the row downloading and a new tap did nothing.
            if (existing?.status == PlaylistDownloadStatus.DOWNLOADING.name && !existing.cancelRequested &&
                isWorkScheduled(context, existing.jobId)) return@launch
            val job = repository.createOrUpdate(playlistId, playlistName, tracks, backend)
            if (job.status == PlaylistDownloadStatus.COMPLETE.name) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        context.applicationContext,
                        "\"$playlistName\" is already downloaded and available offline!",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                scheduleOrPersistFailure(context.applicationContext, repository, job)
            }
        }
    }

    fun retry(context: Context, jobId: String) {
        init(context)
        pausing.remove(jobId)
        if (!hasLegacyStoragePermission(context)) {
            pendingLegacyRetry = jobId
            requestLegacyStoragePermission(context)
            return
        }
        scope.launch {
            val repository = PlaylistDownloadRepository(context)
            val old = repository.get(jobId) ?: return@launch
            val job = repository.createOrUpdate(old.playlistId, old.playlistName, repository.tracks(old),
                backendForApi(Build.VERSION.SDK_INT))
            scheduleOrPersistFailure(context.applicationContext, repository, job)
        }
    }

    fun onLegacyStoragePermissionResult(activity: Activity, granted: Boolean) {
        val enqueue = pendingLegacyEnqueue.also { pendingLegacyEnqueue = null }
        val retryJobId = pendingLegacyRetry.also { pendingLegacyRetry = null }
        if (!granted) {
            android.widget.Toast.makeText(activity, "Storage permission is required to save playlists to Downloads", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (enqueue != null) enqueuePersisted(activity, enqueue.playlistId, enqueue.playlistName, enqueue.tracks)
        if (retryJobId != null) retry(activity, retryJobId)
    }

    private fun hasLegacyStoragePermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestLegacyStoragePermission(context: Context) {
        val activity = context as? Activity
        if (activity == null) {
            android.widget.Toast.makeText(context, "Open Auralis to allow saving playlists to Downloads", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        androidx.core.app.ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
            LEGACY_STORAGE_PERMISSION_REQUEST
        )
    }

    fun cancel(context: Context, jobId: String) {
        init(context)
        pausing.remove(jobId)
        scope.launch {
            PlaylistDownloadRepository(context).requestCancel(jobId)
            cancelScheduledWork(context, jobId)
            // A stopped job leaves its notification behind, and a paused one has no job to clear it.
            delay(STOP_SETTLE_MS)
            context.getSystemService(android.app.NotificationManager::class.java).cancel(PlaylistDownloadNotifications.id(jobId))
        }
    }

    /**
     * For Clear all downloads: stops every playlist download and forgets them. Their background
     * jobs ran on after the files were wiped and downloaded the rest of the playlist again.
     */
    suspend fun clearAllJobs(context: Context) {
        init(context)
        val repository = PlaylistDownloadRepository(context)
        val jobs = repository.getAll()
        pausing.clear()
        jobs.forEach { repository.requestCancel(it.jobId); cancelScheduledWork(context, it.jobId) }
        if (jobs.isEmpty()) return
        delay(STOP_SETTLE_MS)
        val notifications = context.getSystemService(android.app.NotificationManager::class.java)
        jobs.forEach { job ->
            repository.delete(job.jobId)
            PlaylistDownloadMetadata.remove(context, job.playlistId)
            notifications.cancel(PlaylistDownloadNotifications.id(job.jobId))
        }
        _jobs.value = emptyMap()
    }

    /** Pauses every playlist that is downloading. */
    fun pauseAll(context: Context) {
        _jobs.value.values.filter { it.status == PlaylistDownloadStatus.DOWNLOADING.name && !it.cancelRequested }
            .forEach { pause(context, it.jobId) }
    }

    /** Resumes every paused playlist download. */
    fun resumeAll(context: Context) {
        _jobs.value.values.filter { it.status == PAUSED }.forEach { retry(context, it.jobId) }
    }

    /** Stops a running download, keeping the songs it finished; [retry] resumes it. */
    fun pause(context: Context, jobId: String) {
        init(context)
        pausing.add(jobId)
        scope.launch {
            val repository = PlaylistDownloadRepository(context)
            if (!repository.requestPause(jobId)) {
                pausing.remove(jobId)
                return@launch
            }
            cancelScheduledWork(context, jobId)
            delay(STOP_SETTLE_MS)
            val latest = repository.get(jobId) ?: return@launch
            if (jobId !in pausing || latest.cancelRequested) return@launch
            val paused = if (latest.status == PAUSED) latest else repository.markPaused(latest, repository.results(latest))
            context.getSystemService(android.app.NotificationManager::class.java).notify(
                PlaylistDownloadNotifications.id(jobId),
                PlaylistDownloadNotifications.paused(context, paused, repository.tracks(paused).size)
            )
        }
    }

    fun setOfflineEnabled(context: Context, playlistId: String, enabled: Boolean, expectedTrackIds: List<String> = emptyList()) {
        init(context)
        scope.launch {
            val repository = PlaylistDownloadRepository(context)
            val job = repository.getForPlaylist(playlistId) ?: return@launch
            if (!enabled) {
                repository.setOfflineEnabled(playlistId, false)
                return@launch
            }
            AuralisDownloadManager.awaitInitialized(context)
            val files = PlaylistDownloadFiles(context)
            val resultsByTrack = repository.results(job).associateBy { it.trackId }
            val eligible = job.status == PlaylistDownloadStatus.COMPLETE.name &&
                (expectedTrackIds.isEmpty() || matchesTrackSnapshot(job, expectedTrackIds)) &&
                repository.tracks(job).all { track ->
                    AuralisDownloadManager.isDownloaded(track.id) &&
                        resultsByTrack[track.id]?.let { files.verify(it.contentUri) } == true
                }
            repository.setOfflineEnabled(playlistId, eligible)
        }
    }

    suspend fun offlineUri(context: Context, playlistId: String?, trackId: String): String? {
        if (playlistId == null) return null
        init(context)
        return withContext(Dispatchers.IO) {
            val repository = PlaylistDownloadRepository(context)
            val job = _jobs.value[playlistId] ?: repository.getForPlaylist(playlistId) ?: return@withContext null
            if (!job.offlineEnabled || job.status != PlaylistDownloadStatus.COMPLETE.name) return@withContext null
            val result = runCatching {
                json.decodeFromString<List<TrackDownloadResult>>(job.resultsJson)
                    .firstOrNull { it.trackId == trackId }
            }.getOrNull()
            if (result == null) {
                val belongsToPlaylist = runCatching {
                    json.decodeFromString<List<Track>>(job.trackSnapshotJson).any { it.id == trackId }
                }.getOrDefault(false)
                if (belongsToPlaylist) disableOfflineForMissingFile(context, repository, playlistId)
                return@withContext null
            }
            if (result.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES &&
                AuralisDownloadManager.isDownloaded(trackId) &&
                PlaylistDownloadFiles(context).verify(result.contentUri)) return@withContext result.contentUri
            disableOfflineForMissingFile(context, repository, playlistId)
            null
        }
    }

    private suspend fun disableOfflineForMissingFile(
        context: Context,
        repository: PlaylistDownloadRepository,
        playlistId: String
    ) {
        repository.setOfflineEnabled(playlistId, false)
        withContext(Dispatchers.Main) {
            android.widget.Toast.makeText(
                context.applicationContext,
                "An offline playlist file is missing. Retry the playlist download.",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    fun reconcile(context: Context) {
        init(context)
        scope.launch {
            AuralisDownloadManager.awaitInitialized(context)
            reconcileAll(context.applicationContext)
        }
    }

    private suspend fun reconcileAll(context: Context) {
        val repository = PlaylistDownloadRepository(context)
        val files = PlaylistDownloadFiles(context)
        val jobs = repository.getAll()
        // No jobs at all can mean a wiped database, which is no reason to delete anyone's music.
        if (jobs.isNotEmpty()) files.deleteAbandonedFolders(jobs.map { it.folderName })
        jobs.forEach { job ->
            if (job.status == PlaylistDownloadStatus.COMPLETE.name || job.status == PlaylistDownloadStatus.PARTIAL_FAILURE.name) {
                files.pruneFolder(job.folderName, repository.results(job).mapNotNull { it.contentUri })
            }
            if (job.status !in setOf(
                    PlaylistDownloadStatus.COMPLETE.name,
                    PlaylistDownloadStatus.PARTIAL_FAILURE.name,
                    PlaylistDownloadStatus.FAILED.name
                )) return@forEach
            val outcome = reconcilePlaylistDownloadState(
                trackIds = repository.tracks(job).map { it.id },
                results = repository.results(job),
                offlineEnabled = job.offlineEnabled,
                isInDownloadStore = AuralisDownloadManager::isDownloaded,
                isPublicFileValid = files::verify
            )
            if (outcome.results != repository.results(job) || outcome.status.name != job.status ||
                outcome.offlineEnabled != job.offlineEnabled) {
                repository.update(job, outcome.results, outcome.status, null, outcome.offlineEnabled)
            }
        }
    }

    fun removePlaylistDownloads(context: Context, jobId: String) {
        init(context)
        scope.launch {
            val repository = PlaylistDownloadRepository(context)
            val job = repository.get(jobId) ?: return@launch
            pausing.remove(jobId)
            repository.requestCancel(jobId)
            cancelScheduledWork(context, jobId)
            delay(250)
            val files = PlaylistDownloadFiles(context)
            repository.results(job).forEach { files.delete(it.contentUri) }
            files.deleteFolder(job.folderName)
            // Also remove each track from the main DownloadStore only if no other
            // playlist job still has that track downloaded.
            val otherJobs = repository.getAll().filter { it.jobId != jobId }
            val otherTrackIds = otherJobs.flatMap { other ->
                repository.results(other)
                    .filter { it.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES }
                    .map { it.trackId }
            }.toSet()
            val trackIds = tracks(job).map { it.id }
            trackIds.forEach { trackId ->
                if (canRemovePlaylistDownload(trackId, otherTrackIds, AuralisDownloadManager.individualDownloadIds.value)) {
                    AuralisDownloadManager.removeDownload(trackId)
                }
            }
            repository.delete(jobId)
            PlaylistDownloadMetadata.remove(context, job.playlistId)
            _jobs.update { removePlaylistJobFromState(it, jobId) }
            context.getSystemService(android.app.NotificationManager::class.java)
                .cancel(PlaylistDownloadNotifications.id(jobId))
        }
    }

    fun tracks(job: PlaylistDownloadJobEntity): List<Track> = runCatching {
        json.decodeFromString<List<Track>>(job.trackSnapshotJson)
    }.getOrDefault(emptyList())

    fun results(job: PlaylistDownloadJobEntity): List<TrackDownloadResult> = runCatching {
        json.decodeFromString<List<TrackDownloadResult>>(job.resultsJson)
    }.getOrDefault(emptyList())

    fun downloadedBytes(job: PlaylistDownloadJobEntity): Long = verifiedDownloadBytes(results(job))

    fun matchesTrackSnapshot(job: PlaylistDownloadJobEntity, trackIds: List<String>): Boolean = runCatching {
        val stored = json.decodeFromString<List<Track>>(job.trackSnapshotJson)
            .map { it.id }.distinct()
        stored.size == trackIds.distinct().size && stored.toSet() == trackIds.toSet()
    }.getOrDefault(false)

    internal fun backendForApi(api: Int): String = if (api >= 34) BACKEND_UIDT else BACKEND_WORK_MANAGER

    private fun cancelScheduledWork(context: Context, jobId: String) {
        if (Build.VERSION.SDK_INT >= 34) {
            context.getSystemService(JobScheduler::class.java).cancel(PlaylistDownloadRepository.platformJobId(jobId))
        }
        WorkManager.getInstance(context).cancelUniqueWork(workName(jobId))
    }

    private suspend fun scheduleOrPersistFailure(
        context: Context,
        repository: PlaylistDownloadRepository,
        job: PlaylistDownloadJobEntity
    ) {
        try {
            schedule(context, job)
        } catch (e: Exception) {
            android.util.Log.e("AuralisDownload", "Unable to schedule playlist job ${job.jobId}", e)
            val failed = repository.update(
                job,
                repository.results(job),
                PlaylistDownloadStatus.FAILED,
                null,
                false
            )
            context.getSystemService(android.app.NotificationManager::class.java).notify(
                PlaylistDownloadNotifications.id(job.jobId),
                PlaylistDownloadNotifications.finished(context, failed, repository.tracks(failed).size)
            )
        }
    }

    private fun schedule(context: Context, job: PlaylistDownloadJobEntity) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                val extras = PersistableBundle().apply { putString("jobId", job.jobId) }
                val info = JobInfo.Builder(
                    PlaylistDownloadRepository.platformJobId(job.jobId),
                    ComponentName(context, PlaylistDownloadJobService::class.java)
                ).setUserInitiated(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setExtras(extras)
                    .build()
                val result = context.getSystemService(JobScheduler::class.java).schedule(info)
                if (result == JobScheduler.RESULT_SUCCESS) {
                    return
                }
                android.util.Log.w("AuralisDownload", "JobScheduler UIDT returned $result, falling back to WorkManager")
            } catch (e: Exception) {
                android.util.Log.w("AuralisDownload", "UIDT scheduling failed, falling back to WorkManager: ${e.message}")
            }
        }
        val request = OneTimeWorkRequestBuilder<PlaylistDownloadWorker>()
            .setInputData(workDataOf("jobId" to job.jobId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(job.jobId), ExistingWorkPolicy.REPLACE, request)
    }

    private fun workName(jobId: String) = "playlist_download_$jobId"

    /** How long a cancelled job takes to stop and drop its notification. */
    private const val STOP_SETTLE_MS = 700L

    /** Whether this playlist's download is queued or running in JobScheduler or WorkManager. */
    private fun isWorkScheduled(context: Context, jobId: String): Boolean {
        if (Build.VERSION.SDK_INT >= 34 && runCatching {
                context.getSystemService(JobScheduler::class.java).getPendingJob(PlaylistDownloadRepository.platformJobId(jobId)) != null
            }.getOrDefault(true)) return true
        return runCatching {
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(workName(jobId)).get(2, TimeUnit.SECONDS)
                .any { !it.state.isFinished }
        }.getOrDefault(true)
    }
}

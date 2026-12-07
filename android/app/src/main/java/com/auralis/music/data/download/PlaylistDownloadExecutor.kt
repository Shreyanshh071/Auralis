package com.auralis.music.data.download

import android.content.Context
import com.auralis.music.data.network.AudioStreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

class PlaylistDownloadExecutor(private val context: Context) {
    private val repository = PlaylistDownloadRepository(context)
    private val publicFiles = PlaylistDownloadFiles(context)

    suspend fun execute(jobId: String, onProgress: suspend (PlaylistDownloadJobEntity) -> Unit): PlaylistDownloadJobEntity {
        val mutex = locks.getOrPut(jobId) { Mutex() }
        return mutex.withLock {
            AuralisDownloadManager.awaitInitialized(context)
            var job = requireNotNull(repository.get(jobId)) { "Playlist download job not found: $jobId" }
            val tracks = repository.tracks(job)
            val metadata = PlaylistDownloadMetadata.choice(context, job.playlistId)
            val results = repository.results(job)
                .filter { previous ->
                    previous.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES &&
                        AuralisDownloadManager.isDownloaded(previous.trackId) &&
                        publicFiles.verify(previous.contentUri)
                }
                .associateBy { it.trackId }
                .toMutableMap()

            job = repository.update(job, tracks.mapNotNull { results[it.id] }, PlaylistDownloadStatus.DOWNLOADING, null, false)
            onProgress(job)

            // Only progress and result commits are serialized. Resolution, transfer and public
            // file publishing can overlap, using the manager's existing two global transfer slots.
            val progressLock = Mutex()
            val activeTracks = ConcurrentHashMap.newKeySet<String>()
            val folderName = job.folderName
            try {
                forEachDownload(tracks.withIndex().toList()) { (index, track) ->
                    val shouldDownload = progressLock.withLock {
                        job = requireNotNull(repository.get(jobId))
                        if (job.cancelRequested || job.status == PlaylistDownloadCoordinator.PAUSED) throw CancellationException("Playlist download stopped")
                        val previous = results[track.id]
                        if (previous != null && previous.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES &&
                            AuralisDownloadManager.isDownloaded(track.id) && publicFiles.verify(previous.contentUri)) {
                            false
                        } else {
                            activeTracks.add(track.id)
                            job = repository.update(job, tracks.mapNotNull { results[it.id] }, PlaylistDownloadStatus.DOWNLOADING, track.id, false)
                            onProgress(job)
                            true
                        }
                    }
                    if (!shouldDownload) return@forEachDownload
                    var finalResult: TrackDownloadResult = TrackDownloadResult(track.id, DownloadOutcome.FAILURE, "download", "Initial failure")
                    var attempt = 0
                    val maxAttempts = 3
                    while (attempt < maxAttempts) {
                        attempt++
                        currentCoroutineContext().ensureActive()
                        if (attempt > 1) {
                            AudioStreamResolver.invalidateStream(track.id)
                            delay(1200L * attempt)
                        }
                        val base = try {
                            AuralisDownloadManager.downloadTrackAwait(track)
                        } catch (e: CancellationException) {
                            // Only this playlist's own cancel stops it; a song transfer cancelled
                            // elsewhere (its single download removed, say) is a failed attempt.
                            currentCoroutineContext().ensureActive()
                            TrackDownloadResult(track.id, DownloadOutcome.FAILURE, "download", "Download was interrupted")
                        }
                        if (base.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES) {
                            val source = AuralisDownloadManager.getDownloadedFile(track.id)
                            if (source == null) {
                                finalResult = TrackDownloadResult(track.id, DownloadOutcome.FAILURE, "verification", "Private source download missing")
                            } else {
                                try {
                                    val published = DownloadMetadataExport.publish(
                                        context, publicFiles, source, folderName,
                                        PlaylistDownloadPaths.trackFileName(index, track), track, metadata
                                    )
                                    finalResult = TrackDownloadResult(track.id, base.outcome, contentUri = published.first, bytes = published.second)
                                    break
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    android.util.Log.w("PlaylistDownload", "Publish attempt $attempt failed for ${track.title}: ${e.message}")
                                    finalResult = TrackDownloadResult(track.id, DownloadOutcome.FAILURE, "public-storage", e.message ?: e.javaClass.simpleName)
                                }
                            }
                        } else {
                            android.util.Log.w("PlaylistDownload", "Download attempt $attempt failed for ${track.title}: ${base.error}")
                            finalResult = base
                            // The download manager has already retried this song; only publishing retries here.
                            break
                        }
                    }
                    progressLock.withLock {
                        results[track.id] = finalResult
                        activeTracks.remove(track.id)
                        job = requireNotNull(repository.get(jobId))
                        if (job.cancelRequested || job.status == PlaylistDownloadCoordinator.PAUSED) throw CancellationException("Playlist download stopped")
                        job = repository.update(job, tracks.mapNotNull { results[it.id] }, PlaylistDownloadStatus.DOWNLOADING, activeTracks.firstOrNull(), false)
                        onProgress(job)
                    }
                }
                val verified = tracks.map { track ->
                    val result = results[track.id]
                    if (result != null && result.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES &&
                        AuralisDownloadManager.isDownloaded(track.id) && publicFiles.verify(result.contentUri)) result
                    else result ?: TrackDownloadResult(track.id, DownloadOutcome.FAILURE, "verification", "Public playlist file missing")
                }
                val successful = verified.count {
                    it.outcome in PlaylistDownloadRepository.SUCCESS_OUTCOMES &&
                        AuralisDownloadManager.isDownloaded(it.trackId) && publicFiles.verify(it.contentUri)
                }
                val status = when {
                    tracks.isEmpty() -> PlaylistDownloadStatus.EMPTY
                    successful == tracks.size -> PlaylistDownloadStatus.COMPLETE
                    successful > 0 -> PlaylistDownloadStatus.PARTIAL_FAILURE
                    else -> PlaylistDownloadStatus.FAILED
                }
                val shouldEnableOffline = (job.offlineEnabled || status == PlaylistDownloadStatus.COMPLETE) && status == PlaylistDownloadStatus.COMPLETE
                job = repository.update(job, verified, status, null, shouldEnableOffline)
                if (status == PlaylistDownloadStatus.COMPLETE || status == PlaylistDownloadStatus.PARTIAL_FAILURE) {
                    publicFiles.pruneFolder(job.folderName, verified.mapNotNull { it.contentUri })
                }
                onProgress(job)
                job
            } catch (e: CancellationException) {
                // A stopped job's coroutine is already cancelled, so the database writes must not be.
                withContext(NonCancellable) {
                    val latest = repository.get(jobId) ?: job
                    if (latest.cancelRequested) {
                        job = repository.update(latest, results.values.toList(), PlaylistDownloadStatus.CANCELLED, null, false)
                    } else if (latest.status == PlaylistDownloadCoordinator.PAUSED || PlaylistDownloadCoordinator.isPausing(jobId)) {
                        job = repository.markPaused(latest, tracks.mapNotNull { results[it.id] })
                    }
                }
                throw e
            } finally {
                // Manager transfers live in its own scope, so cancelling the workers alone
                // does not stop their requests.
                activeTracks.forEach { AuralisDownloadManager.cancelActiveDownload(it) }
            }
        }
    }

    companion object { private val locks = ConcurrentHashMap<String, Mutex>() }
}

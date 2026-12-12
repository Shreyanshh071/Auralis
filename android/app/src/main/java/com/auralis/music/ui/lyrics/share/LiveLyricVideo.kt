package com.auralis.music.ui.lyrics.share

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.auralis.music.R
import com.auralis.music.data.download.AuralisDownloadManager
import com.auralis.music.data.network.AudioStreamResolver
import com.auralis.music.data.network.InnerTubePlayerResolver
import com.auralis.music.data.network.NetworkClientProvider
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.TrackSource
import com.auralis.music.ui.i18n.str
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(UnstableApi::class)
internal object LiveLyricVideo {
    private const val VIDEO_MIME = "video/mp4"
    private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")

    suspend fun export(context: Context, track: Track, card: LiveLyricCard, background: String?): File {
        val clip = card.clip
        val audio = withTimeoutOrNull(20_000L) { audioUri(context, track) }
            ?: throw IOException("Audio lookup timed out")
        val (still, output) = withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, "shared_live_lyrics").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
            File.createTempFile("lyric_base_", ".png", directory) to
                File(directory, "auralis_lyrics_${java.util.UUID.randomUUID()}.mp4")
        }
        val frame = Bitmap.createBitmap(LiveLyricCard.WIDTH, LiveLyricCard.HEIGHT, Bitmap.Config.ARGB_8888)
        var completed = false
        try {
            val frameCanvas = Canvas(frame)
            val overlay = object : BitmapOverlay() {
                override fun getBitmap(presentationTimeUs: Long): Bitmap {
                    val elapsedMs = (presentationTimeUs / 1000L).coerceIn(0L, clip.durationMs)
                    if (background != null) frame.eraseColor(android.graphics.Color.TRANSPARENT)
                    card.draw(frameCanvas, elapsedMs, frame.width.toFloat(), frame.height.toFloat(),
                        showStaticCover = background == null)
                    return frame
                }
            }
            val lyricOverlay = OverlayEffect(listOf(overlay))
            val video = if (background == null) {
                withContext(Dispatchers.IO) {
                    val firstFrame = overlay.getBitmap(0L)
                    still.outputStream().use { check(firstFrame.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                }
                EditedMediaItem.Builder(
                    MediaItem.Builder().setUri(Uri.fromFile(still)).setMimeType(MimeTypes.IMAGE_PNG)
                        .setImageDurationMs(clip.durationMs).build()
                ).setDurationUs(clip.durationMs * 1000)
                    .setFrameRate(60)
                    .setEffects(Effects(emptyList(), listOf(lyricOverlay)))
                    .build()
            } else {
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(background)))
                    .setRemoveAudio(true)
                    .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(
                        frame.width, frame.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    ))))
                    .build()
            }
            val audioItem = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(audio).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(clip.startMs)
                        .setEndPositionMs(clip.endMs).build()
                ).build()
            ).setRemoveVideo(true).build()
            val composition = Composition.Builder(
                EditedMediaItemSequence.Builder(video).setIsLooping(background != null).build(),
                EditedMediaItemSequence.Builder(audioItem).build()
            ).apply {
                // Apply over the whole timeline so restarting the background never restarts lyrics.
                if (background != null) setEffects(Effects(emptyList(), listOf(lyricOverlay)))
            }.build()
            encode(context, composition, output)
            completed = true
            return output
        } finally {
            still.delete()
            if (!completed) output.delete()
        }
    }

    private suspend fun audioUri(context: Context, track: Track): Uri {
        AuralisDownloadManager.getDownloadedFile(track.id)?.takeIf(File::isFile)?.let { return Uri.fromFile(it) }
        val current = withContext(Dispatchers.Main.immediate) {
            val player = AuralisAudioPlayer.getInstance(context)
            val mediaId = AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
            val item = if (player.isUsingExoPlayer && player.currentTrack.value?.id == track.id) {
                player.exoPlayer.currentMediaItem?.takeIf { it.mediaId == mediaId || it.mediaId == track.id }
            } else null
            item?.localConfiguration?.uri
        }
        if (current != null) return current
        if (track.source == TrackSource.LOCAL) {
            val uri = Uri.parse(track.id)
            if (uri.scheme == "file" || uri.scheme == "content") return uri
            throw IOException("No local audio source")
        }

        val videoId = AudioStreamResolver.resolvePlaybackVideoId(track)?.takeIf(videoIdPattern::matches)
            ?: throw IOException("No audio source")
        val url = AudioStreamResolver.resolveAudioStream(track.id, track.title, track.artist, duration = track.duration)
            ?: InnerTubePlayerResolver.resolveStream(videoId)
            ?: throw IOException("No audio source")
        return Uri.parse(url)
    }

    private suspend fun encode(context: Context, composition: Composition, output: File) =
        withContext(Dispatchers.Main.immediate) {
            val http = OkHttpDataSource.Factory(NetworkClientProvider.okHttpClient)
                .setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36")
            val transformer = Transformer.Builder(context)
                .setAssetLoaderFactory(DefaultAssetLoaderFactory(
                    context, DefaultDecoderFactory.Builder(context).build(), Clock.DEFAULT,
                    DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)),
                    DataSourceBitmapLoader(context)
                ))
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .build()
            try {
                suspendCancellableCoroutine { continuation ->
                    transformer.addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (!continuation.isActive) return
                            if (exportResult.audioMimeType == null) {
                                continuation.resumeWithException(IOException("No audio in exported video"))
                            } else continuation.resume(Unit)
                        }

                        override fun onError(composition: Composition, exportResult: ExportResult, error: ExportException) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    })
                    transformer.start(composition, output.absolutePath)
                }
            } finally {
                transformer.cancel()
            }
        }

    fun saveToGallery(context: Context, file: File) {
        val resolver = context.contentResolver
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
            put(MediaStore.Video.Media.MIME_TYPE, VIDEO_MIME)
            if (modern) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Auralis")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create gallery entry")
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("Could not open gallery entry")
            stream.use { out -> file.inputStream().use { it.copyTo(out) } }
            if (modern) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    fun share(context: Context, file: File, track: Track) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = VIDEO_MIME
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}")
            clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, str(R.string.share_lyric_card))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

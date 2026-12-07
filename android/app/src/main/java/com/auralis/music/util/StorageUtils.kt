package com.auralis.music.util

import android.content.Context
import coil.Coil
import com.auralis.music.data.download.AuralisDownloadManager
import com.auralis.music.data.network.AudioStreamResolver
import java.io.File
import java.text.DecimalFormat

object StorageUtils {

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.size - 1)
        val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
        val df = if (digitGroups == 0) DecimalFormat("#") else DecimalFormat("#.#")
        return "${df.format(value)} ${units[digitGroups]}"
    }

    fun getFolderSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        try {
            dir.walkTopDown().forEach { file ->
                if (file.isFile) total += file.length()
            }
        } catch (_: Exception) {}
        return total
    }

    fun clearDirectory(dir: File): Long {
        if (!dir.exists()) return 0L
        val initialSize = getFolderSizeBytes(dir)
        try {
            dir.listFiles()?.forEach { file ->
                file.deleteRecursively()
            }
        } catch (_: Exception) {}
        return initialSize
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun getSongCacheSizeBytes(context: Context): Long {
        val cacheDirs = listOf(
            File(context.cacheDir, "exoplayer"),
            File(context.cacheDir, "media"),
            File(context.cacheDir, "newpipe"),
            File(context.cacheDir, "youtube_cache"),
            File(context.cacheDir, "http_cache"),
            File(context.cacheDir, "audio_cache")
        )
        // The live cache reports its own size; the other folders are leftovers from older builds.
        return com.auralis.music.data.service.SongCache.sizeBytes(context) +
            cacheDirs.drop(1).sumOf { getFolderSizeBytes(it) }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun clearSongCache(context: Context): Long {
        val cacheDirs = listOf(
            File(context.cacheDir, "exoplayer"),
            File(context.cacheDir, "media"),
            File(context.cacheDir, "newpipe"),
            File(context.cacheDir, "youtube_cache"),
            File(context.cacheDir, "http_cache"),
            File(context.cacheDir, "audio_cache")
        )
        // Never delete the live cache's files from under it; ask it to drop its entries instead.
        val freed = com.auralis.music.data.service.SongCache.clear(context) +
            cacheDirs.drop(1).sumOf { clearDirectory(it) }
        AudioStreamResolver.clearCache()
        AudioStreamResolver.clearLosslessCache(context)
        return freed
    }

    private fun motionCacheFiles(context: Context): List<File> = listOf(
        File(context.cacheDir, "spotify-canvas"),
        File(context.filesDir, "spotify-canvas-index.properties")
    )

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun getMotionCacheSizeBytes(context: Context): Long =
        com.auralis.music.ui.player.AnimatedCoverVideoCache.sizeBytes(context) +
            motionCacheFiles(context).sumOf { file ->
                if (file.isDirectory) getFolderSizeBytes(file) else if (file.isFile) file.length() else 0L
            }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun clearMotionCache(context: Context): Long {
        val freed = com.auralis.music.ui.player.AnimatedCoverVideoCache.clear(context) +
            motionCacheFiles(context).sumOf { file ->
                when {
                    file.isDirectory -> clearDirectory(file)
                    file.isFile -> file.length().also { runCatching { file.delete() } }
                    else -> 0L
                }
            }
        runCatching {
            context.getSharedPreferences("animated_cover_cache", Context.MODE_PRIVATE).edit().clear().apply()
        }
        return freed
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun applyMotionCacheLimit(context: Context, totalMb: Int) {
        val halfBytes = totalMb.toLong().coerceAtLeast(64L) * 512L * 1024L
        com.auralis.music.ui.player.SpotifyCanvasClient.maxCanvasBytes = halfBytes
        com.auralis.music.ui.player.SpotifyCanvasClient.trimFolderToLimit(
            File(context.cacheDir, "spotify-canvas"),
            halfBytes
        )
        com.auralis.music.ui.player.AnimatedCoverVideoCache.setMaxBytes(context, halfBytes)
    }

    fun applyImageCacheLimit(context: Context, sizeMb: Int) {
        runCatching {
            Coil.setImageLoader(com.auralis.music.AuralisApplication.buildImageLoader(context, sizeMb))
        }
    }

    suspend fun getLyricsCacheCount(context: Context): Int = runCatching {
        com.auralis.music.data.local.AuralisDatabase.getInstance(context.applicationContext)
            .lyricsDao()
            .countLyrics()
    }.getOrDefault(0)

    suspend fun clearLyricsCache(context: Context): Int = runCatching {
        val db = com.auralis.music.data.local.AuralisDatabase.getInstance(context.applicationContext)
        val count = db.lyricsDao().countLyrics()
        db.lyricsDao().clearAllLyrics()
        db.negativeLyricsDao().clearAllNegative()
        count
    }.getOrDefault(0)

    private fun tempCacheDirs(context: Context): List<File> = listOf(
        File(context.cacheDir, "updates"),
        File(context.cacheDir, "shared_lyrics"),
        File(context.cacheDir, "settings_backup"),
        File(context.cacheDir, "artwork")
    )

    fun getTempCacheSizeBytes(context: Context): Long =
        tempCacheDirs(context).sumOf { getFolderSizeBytes(it) }

    fun clearTempCache(context: Context): Long =
        tempCacheDirs(context).sumOf { clearDirectory(it) }

    fun getImageCacheSizeBytes(context: Context): Long {
        var total = 0L
        val imageDirs = listOf(
            File(context.cacheDir, "coil_image_cache"),
            File(context.cacheDir, "image_cache"),
            File(context.cacheDir, "coil"),
            File(context.cacheDir, "image_manager_disk_cache")
        )
        total += imageDirs.sumOf { getFolderSizeBytes(it) }
        try {
            val diskCacheSize = Coil.imageLoader(context).diskCache?.size ?: 0L
            if (diskCacheSize > total) total = diskCacheSize
        } catch (_: Throwable) {}
        return total
    }

    fun clearImageCache(context: Context): Long {
        val imageDirs = listOf(
            File(context.cacheDir, "coil_image_cache"),
            File(context.cacheDir, "image_cache"),
            File(context.cacheDir, "coil"),
            File(context.cacheDir, "image_manager_disk_cache")
        )
        val freed = imageDirs.sumOf { clearDirectory(it) }
        try {
            Coil.imageLoader(context).diskCache?.clear()
            Coil.imageLoader(context).memoryCache?.clear()
        } catch (_: Throwable) {}
        return freed
    }

    fun getDownloadedSongsSizeBytes(): Long {
        return AuralisDownloadManager.getTotalDownloadSizeBytes()
    }
}

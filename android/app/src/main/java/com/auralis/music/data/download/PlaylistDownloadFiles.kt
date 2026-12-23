package com.auralis.music.data.download

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.system.Os
import com.auralis.music.domain.model.Track
import java.io.File
import java.security.MessageDigest

object PlaylistDownloadPaths {
    fun sanitize(value: String, fallback: String = "Playlist"): String {
        val cleaned = value
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .replace(Regex("\\.{2,}"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.', ' ')
        return cleaned.ifBlank { fallback }.take(80)
    }

    fun stableFolder(playlistName: String): String = sanitize(playlistName)

    fun collisionFolder(playlistName: String, playlistId: String): String =
        "${sanitize(playlistName)} (${shortHash(playlistId)})"

    fun trackFileName(index: Int, track: Track): String =
        "%02d - %s.m4a".format(index + 1, sanitize(track.title, "Track"))

    /** Compared by the last part of the address: MediaStore hands out two prefixes for one file. */
    fun staleFiles(files: List<String>, keepFiles: Collection<String>): List<String> {
        val keep = keepFiles.mapTo(HashSet()) { it.substringAfterLast('/') }
        return files.filter { it.substringAfterLast('/') !in keep }
    }

    const val INDIVIDUAL_SONGS = "Individual Songs"

    internal fun taggedRoot(filesDir: File): File = File(filesDir, "tagged_downloads")

    internal fun taggedFolder(filesDir: File, folderName: String): File = File(taggedRoot(filesDir), sanitize(folderName))

    /** With the artist: two songs downloaded on their own can share a title. */
    fun individualFileName(track: Track): String =
        "${sanitize(track.title, "Track")} - ${sanitize(track.artist, "Unknown Artist")}.m4a"

    /** The same name with another extension, kept short enough that sanitizing can't cut the extension off. */
    fun withExtension(fileName: String, extension: String): String =
        "${sanitize(fileName.substringBeforeLast('.'), "Track").take(75).trimEnd('.', ' ')}.$extension"

    /** Every name [fileName] can have been saved under, depending on what the stream turned out to be. */
    fun exportedNames(fileName: String): List<String> =
        AudioContainer.values().map { withExtension(fileName, it.extension) } + fileName

    fun relativePath(folderName: String): String {
        val base = Environment.DIRECTORY_DOWNLOADS ?: "Download"
        return "$base/Auralis/${sanitize(folderName)}/"
    }

    fun legacyFolder(root: File, folderName: String): File =
        File(root, "Auralis/${sanitize(folderName)}")

    fun legacyFile(root: File, folderName: String, fileName: String): File =
        File(legacyFolder(root, folderName), sanitize(fileName, "Track.m4a"))

    private fun shortHash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray()).take(4).joinToString("") { "%02x".format(it) }
}

class PlaylistDownloadFiles(private val context: Context) {
    private val taggedRoot = PlaylistDownloadPaths.taggedRoot(context.filesDir)

    private fun taggedFolder(folderName: String): File =
        PlaylistDownloadPaths.taggedFolder(context.filesDir, folderName)

    fun saveTaggedCopy(source: File, folderName: String, fileName: String): Pair<String, Long> {
        val bytes = source.length()
        require(source.isFile && bytes > 1024) { "Source download is missing or incomplete" }
        val dir = taggedFolder(folderName)
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory) { "Cannot create offline download folder" }
        val target = File(dir, PlaylistDownloadPaths.sanitize(fileName, "Track.m4a"))
        // The caller owns this temporary tagged file. Publish it directly on the same volume.
        try {
            Os.rename(source.path, target.path)
        } catch (error: android.system.ErrnoException) {
            if (error.errno != android.system.OsConstants.EXDEV) throw error
            val partial = File.createTempFile("tagged-", ".partial", dir)
            try {
                source.copyTo(partial, overwrite = true)
                check(partial.length() == bytes) { "Offline download copy is incomplete" }
                Os.rename(partial.path, target.path)
            } finally {
                partial.delete()
            }
        }
        return target.toURI().toString() to bytes
    }

    private fun findPublished(relativePath: String, displayName: String): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val normalizedPath = if (relativePath.endsWith("/")) relativePath else "$relativePath/"
        val altPath = normalizedPath.removeSuffix("/")
        val selection = "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?) AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        return context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            arrayOf(normalizedPath, altPath, displayName),
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) null
            else ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0))
        }
    }

    fun verify(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") File(requireNotNull(uri.path)).let { it.isFile && it.length() > 1024 }
            else context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize > 1024 } == true
        }.getOrDefault(false)
    }

    fun delete(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") File(requireNotNull(uri.path)).delete()
            else context.contentResolver.delete(uri, null, null)
        }
    }

    /** Removes the tagged copy and any legacy shared copy of this download. */
    fun deleteCopies(folderName: String, fileName: String) {
        val names = PlaylistDownloadPaths.exportedNames(fileName).distinct()
        val dir = taggedFolder(folderName)
        names.forEach { File(dir, PlaylistDownloadPaths.sanitize(it, "Track.m4a")).delete() }
        dir.delete()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val path = PlaylistDownloadPaths.relativePath(folderName)
                names.forEach { name ->
                    findPublished(path, PlaylistDownloadPaths.sanitize(name, "Track.m4a"))?.let { uri ->
                        context.contentResolver.delete(uri, null, null)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                names.forEach { PlaylistDownloadPaths.legacyFile(root, folderName, it).delete() }
                deleteFolderIfEmpty(folderName)
            }
        }
    }

    fun deleteFolderIfEmpty(folderName: String) {
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        // File.delete() refuses a folder that still holds anything, so this can't lose a file.
        runCatching { File(root, "Auralis/${PlaylistDownloadPaths.sanitize(folderName)}").delete() }
    }

    /** Every file Auralis saved in Downloads, as (uri or file, folder path ending in "/"). */
    private fun publishedFiles(folderName: String? = null): List<Pair<String, String>> {
        val base = "${Environment.DIRECTORY_DOWNLOADS ?: "Download"}/Auralis/"
        val wanted = folderName?.let(PlaylistDownloadPaths::relativePath)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH)
            val files = mutableListOf<Pair<String, String>>()
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection,
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("$base%"), null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val path = cursor.getString(1).orEmpty().let { if (it.endsWith("/")) it else "$it/" }
                    val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0))
                    if (wanted == null || path == wanted) files.add(uri.toString() to path)
                }
            }
            files
        } else {
            @Suppress("DEPRECATION")
            val root = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Auralis")
            root.listFiles().orEmpty().filter { it.isDirectory }.flatMap { folder ->
                val path = "$base${folder.name}/"
                if (wanted != null && path != wanted) emptyList()
                else folder.listFiles().orEmpty().map { it.toURI().toString() to path }
            }
        }
    }

    private fun deleteFiles(files: List<Pair<String, String>>) {
        files.forEach { (file, _) -> delete(file) }
        files.map { it.second.trimEnd('/').substringAfterLast('/') }.distinct().forEach(::deleteFolderIfEmpty)
    }

    /** The whole folder, including copies left by earlier downloads the job no longer tracks. */
    fun deletePlaylistCopies(jobId: String, legacyFolder: String) {
        taggedFolder(jobId).deleteRecursively()
        runCatching { deleteFiles(publishedFiles(legacyFolder)) }
        deleteFolderIfEmpty(legacyFolder)
    }

    /** Extra copies of a playlist's songs: a song saved again at a new position got a new file name. */
    fun pruneFolder(folderName: String, keepFiles: Collection<String>) {
        if (keepFiles.isEmpty()) return
        val files = taggedFolder(folderName).listFiles().orEmpty()
            .filter { it.isFile && !it.name.endsWith(".partial") }
            .map { it.toURI().toString() }
        PlaylistDownloadPaths.staleFiles(files, keepFiles).forEach(::delete)
    }

    /** Folders of playlists whose download no longer exists, which nothing in the app can reach. */
    fun deleteAbandonedFolders(activeJobIds: Collection<String>) {
        val keep = (activeJobIds + PlaylistDownloadPaths.INDIVIDUAL_SONGS).mapTo(HashSet()) {
            taggedFolder(it).name
        }
        taggedRoot.listFiles().orEmpty().filter { it.isDirectory && it.name !in keep }
            .forEach { it.deleteRecursively() }
    }

    fun deleteAll() {
        taggedRoot.deleteRecursively()
        runCatching { deleteFiles(publishedFiles()) }
    }

    fun taggedSizeBytes(): Long = taggedRoot.walkTopDown().filter(File::isFile).sumOf(File::length)
}

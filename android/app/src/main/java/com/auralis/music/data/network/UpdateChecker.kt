package com.auralis.music.data.network

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import com.auralis.music.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val hasUpdate: Boolean,
    val currentVersion: String,
    val latestVersion: String,
    val releaseTitle: String? = null,
    val releaseNotes: String? = null,
    val downloadUrl: String? = null,
    val htmlUrl: String? = null,
    /** Size of the release's APK asset, when GitHub reports it. */
    val downloadSizeBytes: Long? = null,
    val isChecking: Boolean = false,
    val error: String? = null
)

/** One published version, for the changelog. */
data class AppRelease(val version: String, val publishedAt: String, val notes: String)

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val GITHUB_REPO = "Shreyanshh071/Auralis"
    // The list, not /releases/latest: the repository also publishes desktop releases, and the one
    // marked Latest may be one of those.
    private const val RELEASES_API = "https://api.github.com/repos/$GITHUB_REPO/releases?per_page=30"

    private val client = OkHttpClient.Builder().proxyAuthenticator(com.auralis.music.data.network.ContentProxy.authenticator)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun getCurrentVersion(context: Context): String {
        return try {
            val pInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            pInfo.versionName ?: "1.0.0"
        } catch (_: Exception) {
            "1.0.0"
        }
    }

    suspend fun checkForUpdates(context: Context): UpdateInfo = withContext(Dispatchers.IO) {
        val currentVer = getCurrentVersion(context)
        try {
            val request = Request.Builder()
                .url(RELEASES_API)
                .header("Accept", "application/vnd.github.v3+json")
                .header("User-Agent", "Auralis-Android-App")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 404) {
                        return@withContext UpdateInfo(
                            hasUpdate = false,
                            currentVersion = currentVer,
                            latestVersion = currentVer,
                            releaseTitle = "Up to date",
                            releaseNotes = "You are currently running the latest version of Auralis."
                        )
                    }
                    return@withContext UpdateInfo(
                        hasUpdate = false,
                        currentVersion = currentVer,
                        latestVersion = currentVer,
                        error = "Server response: ${response.code}"
                    )
                }

                val body = response.body?.string() ?: return@withContext UpdateInfo(
                    hasUpdate = false,
                    currentVersion = currentVer,
                    latestVersion = currentVer,
                    error = "Empty response"
                )

                val latest = latestPhoneRelease(body) ?: return@withContext UpdateInfo(
                    hasUpdate = false,
                    currentVersion = currentVer,
                    latestVersion = currentVer,
                    releaseTitle = "Up to date",
                    releaseNotes = "You are currently running the latest version of Auralis."
                )

                UpdateInfo(
                    hasUpdate = isVersionNewer(latest = latest.version, current = currentVer),
                    currentVersion = currentVer,
                    latestVersion = latest.version,
                    releaseTitle = latest.title,
                    releaseNotes = latest.notes,
                    downloadUrl = latest.apkUrl,
                    htmlUrl = latest.htmlUrl,
                    downloadSizeBytes = latest.apkSize
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Update check failed: ${e.message}", e)
            UpdateInfo(
                hasUpdate = false,
                currentVersion = currentVer,
                latestVersion = currentVer,
                error = e.localizedMessage ?: "Network connection failed"
            )
        }
    }

    /** Published Android releases, newest first. Keeps the last answer for offline and rate limits. */
    suspend fun fetchReleases(context: Context): List<AppRelease> = withContext(Dispatchers.IO) {
        val cache = File(context.filesDir, "changelog_releases.json")
        val fresh = runCatching {
            val request = Request.Builder()
                .url("https://api.github.com/repos/$GITHUB_REPO/releases?per_page=30")
                .header("Accept", "application/vnd.github.v3+json")
                .header("User-Agent", "Auralis-Android-App")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }.getOrNull()
        val parsed = fresh?.let { runCatching { parseReleases(it) }.getOrNull() }.orEmpty()
        if (parsed.isNotEmpty()) {
            runCatching { cache.writeText(fresh!!) }
            parsed
        } else {
            runCatching { parseReleases(cache.readText()) }.getOrDefault(emptyList())
        }
    }

    internal fun parseReleases(json: String): List<AppRelease> {
        val releases = org.json.JSONArray(json)
        return (0 until releases.length()).mapNotNull { i ->
            val release = releases.optJSONObject(i) ?: return@mapNotNull null
            val tag = release.optString("tag_name")
            if (release.optBoolean("draft") || release.optBoolean("prerelease") || !isPhoneTag(tag)) {
                return@mapNotNull null
            }
            // "v1.1.1-rebuilt" is version 1.1.1.
            val version = tag.removePrefix("v").takeWhile { it.isDigit() || it == '.' }.trimEnd('.')
            if (version.isEmpty()) return@mapNotNull null
            AppRelease(
                version = version,
                publishedAt = release.optString("published_at").take(10),
                // The download line only makes sense on the GitHub page.
                notes = release.optString("body").lines()
                    .filterNot { it.trimStart().startsWith("Download **") }
                    .joinToString("\n").trim()
            )
        }.distinctBy { it.version }
    }

    /**
     * Phone releases are tagged "v1.2.3" (sometimes with a suffix, "v1.1.1-rebuilt"). Desktop
     * releases share the feed as "windows-v1.2.3" and "v1.0.0-macos"; their numbers aren't phone
     * versions.
     */
    private fun isPhoneTag(tag: String): Boolean =
        tag.startsWith("v") && tag.getOrNull(1)?.isDigit() == true &&
            !tag.contains("macos", ignoreCase = true) && !tag.contains("windows", ignoreCase = true)

    internal data class PhoneRelease(
        val version: String,
        val title: String,
        val notes: String,
        val htmlUrl: String,
        val apkUrl: String,
        val apkSize: Long?
    )

    /**
     * The highest published phone release with an uploaded APK, from a GitHub release list.
     * A release whose APK isn't attached yet is passed over until it is.
     */
    internal fun latestPhoneRelease(json: String): PhoneRelease? {
        val releases = org.json.JSONArray(json)
        return (0 until releases.length()).mapNotNull { i ->
            val release = releases.optJSONObject(i) ?: return@mapNotNull null
            val tag = release.optString("tag_name")
            if (release.optBoolean("draft") || release.optBoolean("prerelease") || !isPhoneTag(tag)) {
                return@mapNotNull null
            }
            val assets = release.optJSONArray("assets") ?: return@mapNotNull null
            val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }.firstOrNull { asset ->
                asset.optString("name").endsWith(".apk", ignoreCase = true) &&
                    asset.optString("state", "uploaded") == "uploaded" &&
                    asset.optString("browser_download_url").startsWith("https://")
            } ?: return@mapNotNull null
            val version = tag.removePrefix("v").trim()
            PhoneRelease(
                version = version,
                title = release.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: tag,
                notes = release.optString("body"),
                htmlUrl = release.optString("html_url").takeIf { it.startsWith("https://") }
                    ?: "https://github.com/$GITHUB_REPO/releases",
                apkUrl = apk.optString("browser_download_url"),
                apkSize = apk.optLong("size", 0L).takeIf { it > 0L }
            )
        }.reduceOrNull { best, next -> if (isVersionNewer(latest = next.version, current = best.version)) next else best }
    }

    private fun isVersionNewer(latest: String, current: String): Boolean {
        if (latest.isBlank()) return false
        try {
            val latestParts = latest.split(".").mapNotNull { it.filter { c -> c.isDigit() }.toIntOrNull() }
            val currentParts = current.split(".").mapNotNull { it.filter { c -> c.isDigit() }.toIntOrNull() }

            val maxLen = maxOf(latestParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
            return false
        } catch (_: Exception) {
            return latest != current
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        downloadUrl: String,
        versionName: String,
        onProgress: (Float) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "Auralis-Android-App")
                .build()

            val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updateDir, "Auralis-v$versionName.apk")
            if (apkFile.exists()) apkFile.delete()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("Failed to download APK: HTTP ${response.code}")
                val body = response.body ?: throw Exception("Empty APK response")
                val totalBytes = body.contentLength()

                body.byteStream().use { input ->
                    apkFile.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        var downloadedBytes = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            if (totalBytes > 0) {
                                val prog = downloadedBytes.toFloat() / totalBytes.toFloat()
                                onProgress(prog.coerceIn(0f, 1f))
                            }
                        }
                        output.flush()
                    }
                }
            }

            // Trigger Android Package Installer
            withContext(Dispatchers.Main) {
                installApk(context, apkFile)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download and install update", e)
            Result.failure(e)
        }
    }

    /**
     * Downloads the APK into the app cache, continuing a paused or interrupted download from
     * where it stopped (HTTP Range). Cancelling the calling coroutine pauses it: the partial
     * file is kept for the next call. Returns the finished APK.
     */
    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        versionName: String,
        expectedBytes: Long? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updateDir, "Auralis-v$versionName.apk")
        val partFile = File(updateDir, "Auralis-v$versionName.apk.part")
        // Older versions' leftovers are never resumed into this one.
        updateDir.listFiles()?.forEach { if (it != apkFile && it != partFile) it.delete() }
        if (apkFile.exists()) {
            // Only a file of the size GitHub reports is a finished download: older builds wrote
            // straight to this name, so an interrupted one can leave a truncated APK behind.
            if (expectedBytes != null && apkFile.length() == expectedBytes) {
                onProgress(apkFile.length(), apkFile.length())
                return@withContext apkFile
            }
            apkFile.delete()
        }

        val already = if (partFile.exists()) partFile.length() else 0L
        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "Auralis-Android-App")
            .apply { if (already > 0L) header("Range", "bytes=$already-") }
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416 && already > 0L) {
                // The partial file already holds the whole APK.
                partFile.renameTo(apkFile)
                return@withContext apkFile
            }
            if (!response.isSuccessful) throw Exception("HTTP ${response.code}")
            val body = response.body ?: throw Exception("Empty APK response")
            val resumed = response.code == 206 && already > 0L
            var downloaded = if (resumed) already else 0L
            val total = if (body.contentLength() > 0) downloaded + body.contentLength() else -1L
            onProgress(downloaded, total)
            body.byteStream().use { input ->
                java.io.FileOutputStream(partFile, resumed).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var lastReport = 0L
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReport >= 64 * 1024) {
                            lastReport = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            if (total > 0 && downloaded != total) throw Exception("Download incomplete")
            onProgress(downloaded, if (total > 0) total else downloaded)
        }
        if (!partFile.renameTo(apkFile)) throw Exception("Could not save the update")
        apkFile
    }

    /** True when the user still has to allow Auralis to install apps before [installApk] works. */
    fun needsInstallPermission(context: Context): Boolean =
        android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()

    /** Opens the system "Install unknown apps" page for Auralis. */
    fun openInstallPermissionSettings(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        val manageIntent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = android.net.Uri.parse("package:${context.packageName}")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(manageIntent)
    }

    fun installApk(context: Context, apkFile: File) {
        try {
            if (needsInstallPermission(context)) {
                Toast.makeText(context, "Please allow Auralis to install unknown apps", Toast.LENGTH_LONG).show()
                openInstallPermissionSettings(context)
                return
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch package installer", e)
            Toast.makeText(context, "Failed to launch installer: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    const val UPDATE_CHANNEL_ID = "auralis_app_updates"

    private val _updateOffer = kotlinx.coroutines.flow.MutableStateFlow<UpdateInfo?>(null)
    /** The update to offer inside the app. Needs no permission, so it reaches everyone who opens it. */
    val updateOffer: kotlinx.coroutines.flow.StateFlow<UpdateInfo?> = _updateOffer

    internal fun shouldOffer(latestVersion: String, skippedVersion: String?): Boolean = latestVersion != skippedVersion

    fun offerUpdate(context: Context, updateInfo: UpdateInfo) {
        val prefs = context.getSharedPreferences("auralis_update_notice", Context.MODE_PRIVATE)
        if (shouldOffer(updateInfo.latestVersion, prefs.getString("skipped_version", null))) _updateOffer.value = updateInfo
    }

    /** "Skip this version": this version isn't offered again, and the next one is. */
    fun skipOffer(context: Context, updateInfo: UpdateInfo) {
        context.getSharedPreferences("auralis_update_notice", Context.MODE_PRIVATE).edit()
            .putString("skipped_version", updateInfo.latestVersion).apply()
        _updateOffer.value = null
    }

    fun clearOffer() {
        _updateOffer.value = null
    }

    /**
     * One notification per version, however often the check runs. Nothing is recorded while
     * notifications are off, so turning them on later still announces the waiting update.
     */
    fun notifyOnce(context: Context, updateInfo: UpdateInfo) {
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val prefs = context.getSharedPreferences("auralis_update_notice", Context.MODE_PRIVATE)
        if (prefs.getString("notified_version", null) == updateInfo.latestVersion) return
        showUpdateNotification(context, updateInfo)
        prefs.edit().putString("notified_version", updateInfo.latestVersion).apply()
    }

    fun showUpdateNotification(context: Context, updateInfo: UpdateInfo) {
        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val channel = android.app.NotificationChannel(
                    UPDATE_CHANNEL_ID,
                    "App Updates",
                    android.app.NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifications when a new version of Auralis is available"
                }
                notificationManager.createNotificationChannel(channel)
            }

            val intent = Intent(context, com.auralis.music.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("NAV_DESTINATION", "updater")
            }

            val pendingIntent = android.app.PendingIntent.getActivity(
                context,
                1001,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or (if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) android.app.PendingIntent.FLAG_IMMUTABLE else 0)
            )

            val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_auralis)
                .setContentTitle("New Update Available: v${updateInfo.latestVersion}")
                .setContentText("Auralis v${updateInfo.latestVersion} is ready to download.")
                .setStyle(NotificationCompat.BigTextStyle().bigText("Auralis v${updateInfo.latestVersion} is now available!\n${updateInfo.releaseTitle ?: ""}\nTap to download and install."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .build()

            notificationManager.notify(9001, notification)
        } catch (e: Exception) {
            Log.e(TAG, "Error showing update notification: ${e.message}", e)
        }
    }
}

package com.auralis.music.windows.update

import com.auralis.music.util.Log
import com.auralis.music.windows.settings.DesktopReleaseCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Checks the desktop release channel at startup and every hour. Where this copy can
 * update itself (the per-user MSI install on Windows, an Auralis.app this user can replace on macOS)
 * it downloads and verifies the newer installer and offers "Restart to update"; other copies get a
 * link to the release instead. See [UpdateInstaller].
 */
internal object DesktopUpdater {
    private const val TAG = "AuralisUpdate"
    // Hourly, so a release published while Auralis is open shows its prompt the same hour (a daily
    // check left a running app silent until the next day). GitHub allows 60 unsigned calls an hour.
    private const val CHECK_INTERVAL_MS = 60 * 60_000L
    /** A failed background check (offline, GitHub rate limit) is retried this soon, not a full interval later. */
    private const val RETRY_AFTER_FAILURE_MS = 15 * 60_000L
    /** Coming back to the window checks again once this long has passed since the last check. */
    private const val FOCUS_CHECK_GAP_MS = 15 * 60_000L
    private const val TICK_MS = 5 * 60_000L

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val installed: String) : State
        /** Newer, but this copy can't install it itself: a link to the release. */
        data class Available(val release: DesktopRelease) : State
        data class Downloading(val release: DesktopRelease, val bytes: Long, val total: Long) : State
        data class Ready(val release: DesktopRelease, val file: File?, val sha256: String) : State
        data class Failed(val message: String) : State
    }

    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState.asStateFlow()
    private val mutableLatestRelease = MutableStateFlow<DesktopRelease?>(null)
    val latestRelease: StateFlow<DesktopRelease?> = mutableLatestRelease.asStateFlow()
    private val mutableReport = MutableStateFlow<WindowsUpdateInstall.Outcome?>(null)
    /** What the previous start's "Restart to update" did. */
    val report: StateFlow<WindowsUpdateInstall.Outcome?> = mutableReport.asStateFlow()
    private val mutablePromptHidden = MutableStateFlow(false)
    /** "Later": no prompt again until the next start. */
    val promptHidden: StateFlow<Boolean> = mutablePromptHidden.asStateFlow()
    private val mutableRestarting = MutableStateFlow(false)
    val restarting: StateFlow<Boolean> = mutableRestarting.asStateFlow()

    /** Main.kt's orderly shutdown (saves the session, releases playback, exits). */
    @Volatile var closeApp: (() -> Unit)? = null

    val platform = ReleasePlatform.current()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var started = false
    private val installed: String get() = DesktopReleaseCheck.version
    private val installer: UpdateInstaller? by lazy { UpdateInstaller.current(platform) }
    private val updatesDirectory: File by lazy {
        installer?.updatesDirectory ?: if (platform == ReleasePlatform.MACOS) MacUpdateInstall.updatesDirectory() else WindowsUpdateInstall.updatesDirectory()
    }
    val canInstall: Boolean get() = installer != null
    /** A Mac copy run from its disk image (or translocated) could update itself once moved to Applications. */
    val suggestMoveToApplications: Boolean by lazy { platform == ReleasePlatform.MACOS && installer == null && MacUpdateInstall.runsFromReadOnlyCopy() }
    /** macOS updates run exclusively via Homebrew cask; true when Homebrew isn't installed on this Mac. */
    val homebrewMissing: Boolean get() = platform == ReleasePlatform.MACOS && !suggestMoveToApplications && MacCaskUpdate.findBrew() == null
    /** An install the helper may still be running; the next start reads them. */
    private val pendingInstallFiles = setOf(WindowsUpdateInstall.RECORD, WindowsUpdateInstall.RESULT)

    /** Once the window is up. A development run checks only against an overridden feed. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            if (installer != null) runCatching { reconcileInstall() }.onFailure { Log.w(TAG, "Couldn't read the last update: ${it.message}") }
            val packaged = System.getProperty("jpackage.app-version") != null
            if (!packaged && System.getProperty(UpdateFeed.PROPERTY).isNullOrBlank()) return@launch
            checksEnabled = true
            while (isActive) {
                if (System.currentTimeMillis() >= nextCheckAt) backgroundCheck()
                delay(TICK_MS)
            }
        }
    }

    @Volatile private var checksEnabled = false
    @Volatile private var lastCheckAt = 0L
    @Volatile private var nextCheckAt = 0L

    /** The Auralis window came to the front: check again if the last check is a while ago. */
    fun onWindowFocused() {
        if (!checksEnabled || System.currentTimeMillis() - lastCheckAt < FOCUS_CHECK_GAP_MS) return
        scope.launch { backgroundCheck() }
    }

    private suspend fun backgroundCheck() {
        // Settings → Updates → "Automatically check for updates".
        if (!com.auralis.music.windows.settings.UpdatePreferences.autoCheck) {
            nextCheckAt = System.currentTimeMillis() + CHECK_INTERVAL_MS
            return
        }
        // Nothing left to look for once a newer release is downloaded or offered.
        if (state.value is State.Ready || state.value is State.Downloading) return
        lastCheckAt = System.currentTimeMillis()
        nextCheckAt = lastCheckAt + CHECK_INTERVAL_MS
        if (check(manual = false) is State.Failed) nextCheckAt = System.currentTimeMillis() + RETRY_AFTER_FAILURE_MS
    }

    private fun reconcileInstall() {
        val outcome = installer?.reconcile(installed) ?: return
        Log.i(TAG, "Last update to ${outcome.version}: ${if (outcome.succeeded) "installed" else "not installed"}. ${outcome.message}")
        if (outcome.succeeded) UpdateDownloader(com.auralis.music.data.network.NetworkClientProvider.okHttpClient, UpdateHostPolicy(), updatesDirectory).cleanup()
        mutableReport.value = outcome
    }

    /**
     * Reads the feed and, where this copy can install, downloads the newer installer. A background check
     * never replaces a ready download or available release with an error.
     */
    suspend fun check(manual: Boolean): State = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext state.value
        try {
            val previous = state.value
            // A background check stays quiet: the prompt and Settings keep what they show until it ends.
            if (manual) mutableState.value = State.Checking
            val next = try {
                runCheck()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed: ${e.javaClass.simpleName}: ${e.message}")
                val failed = State.Failed(e.message?.takeIf { it.isNotBlank() } ?: "The update check failed. Try again.")
                if (!manual && (previous is State.Ready || previous is State.Available) && e !is UpdateVerificationException) previous else failed
            }
            mutableState.value = next
            next
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun runCheck(): State {
        val feed = UpdateFeed.fromSystem()
        if (feed.overridden) Log.i(TAG, "Reading the overridden update feed ${feed.url}")
        val client = com.auralis.music.data.network.NetworkClientProvider.okHttpClient
        val downloader = UpdateDownloader(client, feed.policy, updatesDirectory)
        if (platform == ReleasePlatform.MACOS) return runMacCaskCheck(client, feed, downloader)
        val latest = DesktopReleases.latest(downloader.fetchFeed(feed.url), platform, false)
        mutableLatestRelease.value = latest
        val release = DesktopReleases.newerThan(latest, installed)
        if (release == null) {
            Log.i(TAG, "No newer ${platform.label} release than $installed (latest: ${latest?.displayVersion ?: "none"})")
            if (installer != null) downloader.cleanup(keep = pendingInstallFiles)
            return State.UpToDate(installed)
        }
        if (installer == null) {
            Log.i(TAG, "${platform.label} ${release.displayVersion} is available")
            return State.Available(release)
        }
        mutableState.value = State.Downloading(release, 0, release.installer.size)
        val sha256 = downloader.expectedSha256(release)
        downloader.cleanup(keep = downloader.filesFor(release) + pendingInstallFiles)
        downloader.verified(release, sha256)?.let { return State.Ready(release, it, sha256) }
        val context = coroutineContext
        val file = downloader.download(release, sha256, checkCancelled = { context.ensureActive() }) { bytes, total ->
            mutableState.value = State.Downloading(release, bytes, total)
        }
        Log.i(TAG, "Downloaded and verified ${file.name} (${file.length()} bytes, SHA-256 $sha256)")
        return State.Ready(release, file, sha256)
    }

    private suspend fun runMacCaskCheck(
        client: okhttp3.OkHttpClient,
        feed: UpdateFeed,
        downloader: UpdateDownloader,
    ): State {
        val cask = MacCaskUpdate.fetchCask(client, feed)
        val latest = runCatching {
            val releases = downloader.fetchFeed(feed.url)
            MacCaskUpdate.enrichFromReleases(releases, cask)
        }.getOrElse {
            Log.w(TAG, "Couldn't load macOS release notes (continuing with cask metadata): ${it.message}")
            MacCaskUpdate.toDesktopRelease(cask)
        }
        mutableLatestRelease.value = latest
        val release = DesktopReleases.newerThan(latest, installed)
        if (release == null) {
            Log.i(TAG, "No newer macOS Homebrew cask release than $installed (cask: ${cask.displayVersion})")
            downloader.cleanup(keep = pendingInstallFiles)
            return State.UpToDate(installed)
        }
        val caskInstaller = installer as? MacCaskInstaller
        if (caskInstaller == null) {
            Log.i(TAG, "macOS Homebrew cask ${release.displayVersion} is available (auto-install unavailable)")
            return State.Available(release)
        }
        mutableState.value = State.Downloading(release, 0, 0)
        val keep = pendingInstallFiles + MacCaskUpdate.brewLogFile(updatesDirectory, release.displayVersion).name
        downloader.cleanup(keep = keep)
        MacCaskUpdate.syncTapAndFetch(caskInstaller.brew, release.displayVersion).getOrThrow()
        Log.i(TAG, "Prepared Homebrew cask ${MacCaskUpdate.CASK_TOKEN} ${release.displayVersion}")
        return State.Ready(release, file = null, sha256 = cask.sha256)
    }

    fun hidePrompt() {
        mutablePromptHidden.value = true
        mutableReport.value = null
    }

    fun dismissReport() { mutableReport.value = null }

    /**
     * Verifies the download again, starts the helper and closes Auralis through its usual shutdown.
     * Returns why it couldn't, or null once Auralis is closing.
     */
    suspend fun restartToUpdate(): String? = withContext(Dispatchers.IO) {
        val ready = state.value as? State.Ready ?: return@withContext "No update is ready to install."
        val installer = installer ?: return@withContext "This copy of Auralis can't update itself."
        val close = closeApp ?: return@withContext "Auralis isn't ready to restart yet."
        if (mutableRestarting.value) return@withContext null
        mutableRestarting.value = true
        try {
            val file = ready.file
            if (installer !is MacCaskInstaller) {
                if (file == null || !UpdateDownloader.matches(file, ready.release.installer.size, ready.sha256)) {
                    file?.delete()
                    val name = file?.name ?: ready.release.installer.name
                    val message = "$name changed after it was verified, so Auralis won't install it."
                    Log.w(TAG, message)
                    mutableState.value = State.Failed(message)
                    return@withContext message
                }
            }
            installer.start(file, ready.release.displayVersion, installed)
            val label = file?.name ?: "${MacCaskUpdate.CASK_TOKEN} ${ready.release.displayVersion}"
            Log.i(TAG, "Restarting to install $label over $installed")
            withContext(Dispatchers.Main) { close() }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't start the update", e)
            File(updatesDirectory, WindowsUpdateInstall.RECORD).delete()
            "Auralis couldn't start the update: ${e.message}"
        } finally {
            mutableRestarting.value = false
        }
    }
}

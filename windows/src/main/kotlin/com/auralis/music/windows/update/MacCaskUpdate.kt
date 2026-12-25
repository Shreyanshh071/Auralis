package com.auralis.music.windows.update

import com.auralis.music.util.Log
import com.auralis.music.windows.settings.DesktopReleaseCheck
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Updating Auralis on macOS exclusively through the Homebrew cask (`sharthak-sev/auralis/auralis`).
 *
 * Whether the user originally installed from a manual `.dmg` or via Homebrew, every update goes
 * through the cask so Homebrew verifies the DMG's SHA-256 and runs its `postflight_steps`
 * quarantine cleanup for `Auralis.app`—avoiding repeated Gatekeeper prompts after updates.
 *
 * While Auralis is still running, [syncTapAndFetch] refreshes the tap and runs `brew fetch --cask`
 * into Homebrew's cache. On "Restart to update", a detached `/bin/sh` helper waits for Auralis to
 * exit, upgrades an existing cask install (`brew upgrade --cask`) or adopts a `.dmg` install
 * (`brew install --cask --force`), verifies `Info.plist`, records the exit code for the next start,
 * and reopens `Auralis.app`.
 */
internal object MacCaskUpdate {
    private const val TAG = "AuralisUpdate"

    const val TAP_NAME = "sharthak-sev/auralis"
    const val CASK_NAME = "auralis"
    const val CASK_TOKEN = "$TAP_NAME/$CASK_NAME"
    const val CASK_HOST = "raw.githubusercontent.com"
    const val CASK_PATH = "/sharthak-sev/homebrew-auralis/main/Casks/auralis.rb"
    const val CASK_URL = "https://$CASK_HOST$CASK_PATH"
    const val TAP_PAGE_URL = "https://github.com/sharthak-sev/homebrew-auralis"
    const val HOMEBREW_URL = "https://brew.sh"
    val DEFAULT_APP_DIR = File("/Applications")

    const val OK = 0
    const val BREW_MISSING = 20
    const val TAP_UPDATE_FAILED = 21
    const val VERSION_MISMATCH = 22
    const val INSTALL_FAILED = 23
    const val APP_MISSING = 24

    private const val MAX_CASK_BYTES = 64L * 1024
    private const val MAX_REDIRECTS = 3
    private const val COMMAND_TIMEOUT_SECONDS = 60L
    private const val FETCH_TIMEOUT_SECONDS = 600L

    private val versionRegex = Regex("""^\s*version\s+"([^"]+)"\s*$""", RegexOption.MULTILINE)
    private val sha256Regex = Regex("""^\s*sha256\s+"([0-9a-fA-F]{64})"\s*$""", RegexOption.MULTILINE)
    private val urlRegex = Regex("""^\s*url\s+"([^"]+)"\s*$""", RegexOption.MULTILINE)
    private val vMacosTagRegex = Regex("""^v([0-9].*)-macos$""", RegexOption.IGNORE_CASE)

    data class CaskInfo(
        val version: Version,
        val displayVersion: String,
        val sha256: String,
        val downloadUrl: String?,
        val pageUrl: String,
    )

    data class HelperPlan(
        val waitForPid: Long,
        val brew: File,
        val target: File,
        val version: String,
        val caskToken: String = CASK_TOKEN,
        val tapName: String = TAP_NAME,
        val caskName: String = CASK_NAME,
        val brewLog: File,
        val appLog: File,
        val resultFile: File,
        val relaunch: List<String> = listOf("/usr/bin/open", target.absolutePath),
    )

    data class CommandResult(val exitCode: Int, val output: String)

    fun defaultBrewCandidates(): List<File> = listOf(
        File("/opt/homebrew/bin/brew"),
        File("/usr/local/bin/brew"),
    )

    /** Locates the Homebrew executable even when launched from Finder/Dock with a minimal PATH. */
    fun findBrew(
        candidates: List<File> = defaultBrewCandidates(),
        pathEnv: String? = System.getenv("PATH"),
        isExecutable: (File) -> Boolean = { it.isFile && it.canExecute() },
    ): File? {
        candidates.firstOrNull(isExecutable)?.let { return it }
        pathEnv?.split(File.pathSeparatorChar)
            ?.filter { it.isNotBlank() }
            ?.map { File(it, "brew") }
            ?.firstOrNull(isExecutable)
            ?.let { return it }
        return null
    }

    /** The installed writable bundle AND a usable Homebrew binary, or null if cask auto-update can't run. */
    fun installedTarget(
        appPath: String? = System.getProperty("jpackage.app-path"),
        brew: File? = findBrew(),
        writable: (File) -> Boolean = { java.nio.file.Files.isWritable(it.toPath()) },
    ): Pair<File, File>? {
        val executableBrew = brew ?: return null
        val bundle = MacUpdateInstall.installedBundle(appPath, writable) ?: return null
        return bundle to executableBrew
    }

    /** Parses `version`, `sha256` and optional `url` from `Casks/auralis.rb`. */
    fun parseCask(ruby: String, repository: String = DesktopReleaseCheck.REPOSITORY): CaskInfo? {
        val versionText = versionRegex.find(ruby)?.groupValues?.get(1)?.trim() ?: return null
        val version = Version.parse(versionText) ?: return null
        val sha256 = sha256Regex.find(ruby)?.groupValues?.get(1)?.lowercase() ?: return null
        val rawUrl = urlRegex.find(ruby)?.groupValues?.get(1)?.trim()
        val downloadUrl = rawUrl?.replace("#{version}", versionText)
        val pageUrl = "$repository/releases/tag/v$versionText-macos"
        return CaskInfo(version, versionText, sha256, downloadUrl, pageUrl)
    }

    /** Restricts cask metadata fetches to the exact `homebrew-auralis` raw URL (or the test override origin). */
    fun allowsCaskUrl(url: HttpUrl, policy: UpdateHostPolicy): Boolean {
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (url.scheme == "https" && url.port == 443 && url.host == CASK_HOST && url.encodedPath == CASK_PATH) return true
        return policy.allows(url)
    }

    fun caskUrlFor(feed: UpdateFeed): String =
        if (!feed.overridden) CASK_URL
        else if (feed.url.endsWith(".rb")) feed.url
        else feed.url.trimEnd('/') + "/Casks/auralis.rb"

    fun fetchCask(client: OkHttpClient, feed: UpdateFeed, caskUrl: String = caskUrlFor(feed)): CaskInfo {
        val http = client.newBuilder().followRedirects(false).followSslRedirects(false)
            .readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()
        var current = caskUrl.toHttpUrlOrNull() ?: throw IOException("Invalid Homebrew cask address.")
        repeat(MAX_REDIRECTS + 1) {
            if (!allowsCaskUrl(current, feed.policy)) {
                throw IOException("Refusing to read the Homebrew cask from ${current.scheme}://${current.host}${current.encodedPath}.")
            }
            val request = Request.Builder().url(current).header("Accept", "text/plain").build()
            http.newCall(request).execute().use { response ->
                if (response.isRedirect) {
                    val location = response.header("Location") ?: throw IOException("A redirect had no destination.")
                    current = current.resolve(location) ?: throw IOException("A redirect destination was invalid.")
                    return@use
                }
                if (!response.isSuccessful) {
                    throw IOException("Couldn't check the Homebrew cask (HTTP ${response.code}). Try again.")
                }
                val source = response.body?.source() ?: throw IOException("The Homebrew cask response was empty.")
                if (source.request(MAX_CASK_BYTES + 1)) throw IOException("The Homebrew cask file was unexpectedly large.")
                val ruby = source.buffer.readUtf8()
                return parseCask(ruby) ?: throw UpdateVerificationException("The Homebrew cask couldn't be parsed safely.")
            }
        }
        throw IOException("Too many redirects while reading the Homebrew cask.")
    }

    /** Recognises both `v<version>-macos` (current cask tag format) and `macos-v<version>`. */
    fun extractMacReleaseVersion(tag: String): String? {
        val trimmed = tag.trim()
        vMacosTagRegex.matchEntire(trimmed)?.groupValues?.get(1)?.let { return it }
        if (trimmed.startsWith(ReleasePlatform.MACOS.tagPrefix, ignoreCase = true)) {
            return trimmed.substring(ReleasePlatform.MACOS.tagPrefix.length)
        }
        return null
    }

    /** Best-effort lookup of release notes, page URL and DMG size from GitHub Releases matching [displayVersion]. */
    fun enrichFromReleases(releases: JSONArray, cask: CaskInfo, repository: String = DesktopReleaseCheck.REPOSITORY): DesktopRelease {
        for (i in 0 until releases.length()) {
            val obj = releases.optJSONObject(i) ?: continue
            if (obj.optBoolean("draft")) continue
            val tagVersion = extractMacReleaseVersion(obj.optString("tag_name")) ?: continue
            val parsed = Version.parse(tagVersion) ?: continue
            if (parsed != cask.version) continue
            val htmlUrl = obj.optString("html_url").takeIf { it.startsWith("$repository/releases/tag/") } ?: cask.pageUrl
            val notes = obj.optString("body").take(20_000)
            val assets = obj.optJSONArray("assets")
            var dmgName = "Auralis-${cask.displayVersion}.dmg"
            var dmgSize = 0L
            if (assets != null) {
                for (j in 0 until assets.length()) {
                    val asset = assets.optJSONObject(j) ?: continue
                    if (asset.optString("state") != "uploaded") continue
                    val name = asset.optString("name")
                    if (ReleasePlatform.MACOS.installerRank(name) == 0) {
                        dmgName = name
                        dmgSize = asset.optLong("size").coerceAtLeast(0L)
                        break
                    }
                }
            }
            return DesktopRelease(
                platform = ReleasePlatform.MACOS,
                version = cask.version,
                displayVersion = cask.displayVersion,
                pageUrl = htmlUrl,
                notes = notes,
                installer = ReleaseAsset(dmgName, cask.downloadUrl ?: htmlUrl, dmgSize, cask.sha256),
                checksum = null,
            )
        }
        return toDesktopRelease(cask)
    }

    fun toDesktopRelease(cask: CaskInfo): DesktopRelease = DesktopRelease(
        platform = ReleasePlatform.MACOS,
        version = cask.version,
        displayVersion = cask.displayVersion,
        pageUrl = cask.pageUrl,
        notes = "",
        installer = ReleaseAsset("Auralis-${cask.displayVersion}.dmg", cask.downloadUrl ?: cask.pageUrl, 0L, cask.sha256),
        checksum = null,
    )

    fun brewEnvironment(brew: File, base: Map<String, String> = System.getenv()): Map<String, String> {
        val env = LinkedHashMap<String, String>(base)
        val brewDir = brew.parentFile?.absolutePath
        val existingPath = base["PATH"].orEmpty()
        val pathParts = buildList {
            if (!brewDir.isNullOrBlank()) add(brewDir)
            existingPath.split(File.pathSeparatorChar).filter { it.isNotBlank() && it != brewDir }.forEach(::add)
            for (sys in listOf("/usr/bin", "/bin", "/usr/sbin", "/sbin")) {
                if (sys !in this) add(sys)
            }
        }
        env["PATH"] = pathParts.joinToString(File.pathSeparator)
        env["HOMEBREW_NO_AUTO_UPDATE"] = "1"
        env["HOMEBREW_NO_INSTALL_CLEANUP"] = "1"
        env["HOMEBREW_NO_ANALYTICS"] = "1"
        env["NONINTERACTIVE"] = "1"
        return env
    }

    /** Parses the cask version from `brew info --cask --json=v2 <token>` output. */
    fun parseBrewInfoVersion(json: String): String? = runCatching {
        val casks = JSONObject(json).optJSONArray("casks") ?: return null
        casks.optJSONObject(0)?.optString("version")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun runCommand(
        command: List<String>,
        env: Map<String, String>,
        timeoutSeconds: Long = COMMAND_TIMEOUT_SECONDS,
    ): CommandResult {
        val process = ProcessBuilder(command).apply {
            redirectErrorStream(true)
            environment().clear()
            environment().putAll(env)
        }.start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return CommandResult(-1, output + "\nTimed out after ${timeoutSeconds}s.")
        }
        return CommandResult(process.exitValue(), output)
    }

    /**
     * Ensures `sharthak-sev/auralis` is tapped and updated to [expectedVersion], then runs
     * `brew fetch --cask` into Homebrew's cache while Auralis is still running.
     */
    fun syncTapAndFetch(
        brew: File,
        expectedVersion: String,
        runner: (List<String>, Map<String, String>, Long) -> CommandResult = ::runCommand,
    ): Result<Unit> {
        val env = brewEnvironment(brew)
        val brewPath = brew.absolutePath

        val repoResult = runner(listOf(brewPath, "--repository", TAP_NAME), env, COMMAND_TIMEOUT_SECONDS)
        val tapDir = repoResult.output.trim().lineSequence().lastOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)

        if (tapDir == null || !tapDir.isDirectory) {
            val tapResult = runner(listOf(brewPath, "tap", TAP_NAME), env, COMMAND_TIMEOUT_SECONDS)
            if (tapResult.exitCode != 0) {
                Log.w(TAG, "brew tap failed (${tapResult.exitCode}): ${tapResult.output.takeLast(500)}")
                return Result.failure(IOException("Couldn't add the Auralis Homebrew tap. ${tailLine(tapResult.output)}"))
            }
        }

        val currentInfo = runner(listOf(brewPath, "info", "--cask", "--json=v2", CASK_TOKEN), env, COMMAND_TIMEOUT_SECONDS)
        var localVersion = if (currentInfo.exitCode == 0) parseBrewInfoVersion(currentInfo.output) else null

        if (localVersion != expectedVersion) {
            val refreshedTapDir = tapDir?.takeIf { it.isDirectory }
                ?: runner(listOf(brewPath, "--repository", TAP_NAME), env, COMMAND_TIMEOUT_SECONDS)
                    .output.trim().lineSequence().lastOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(::File)
            if (refreshedTapDir != null && File(refreshedTapDir, ".git").exists()) {
                val pull = runner(listOf("git", "-C", refreshedTapDir.absolutePath, "pull", "--ff-only", "--quiet"), env, COMMAND_TIMEOUT_SECONDS)
                if (pull.exitCode != 0) {
                    Log.w(TAG, "git pull for tap failed (${pull.exitCode}): ${pull.output.takeLast(500)}")
                }
            } else {
                val tapRefresh = runner(listOf(brewPath, "update", "--quiet"), env, 120L)
                if (tapRefresh.exitCode != 0) {
                    Log.w(TAG, "brew update failed (${tapRefresh.exitCode}): ${tapRefresh.output.takeLast(500)}")
                }
            }
            val updatedInfo = runner(listOf(brewPath, "info", "--cask", "--json=v2", CASK_TOKEN), env, COMMAND_TIMEOUT_SECONDS)
            localVersion = if (updatedInfo.exitCode == 0) parseBrewInfoVersion(updatedInfo.output) else null
        }

        if (localVersion != expectedVersion) {
            val found = localVersion ?: "unknown"
            return Result.failure(IOException("Homebrew still sees Auralis $found instead of $expectedVersion. Try `brew update` and check again."))
        }

        val fetchResult = runner(listOf(brewPath, "fetch", "--cask", CASK_TOKEN), env, FETCH_TIMEOUT_SECONDS)
        if (fetchResult.exitCode != 0) {
            Log.w(TAG, "brew fetch failed (${fetchResult.exitCode}): ${fetchResult.output.takeLast(800)}")
            return Result.failure(IOException("Homebrew couldn't download Auralis $expectedVersion. ${tailLine(fetchResult.output)}"))
        }
        return Result.success(Unit)
    }

    private fun tailLine(output: String): String =
        output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.lastOrNull().orEmpty().take(160)

    fun brewLogFile(directory: File, version: String): File = File(directory, "brew-update-$version.log")

    fun customAppDir(target: File): File? {
        val parent = target.absoluteFile.parentFile ?: return null
        return parent.takeUnless {
            runCatching { it.canonicalFile == DEFAULT_APP_DIR.canonicalFile }.getOrDefault(it.path == DEFAULT_APP_DIR.path)
        }
    }

    /** `nohup` keeps the helper running after Auralis exits. */
    fun helperCommand(plan: HelperPlan): List<String> = listOf("/usr/bin/nohup", "/bin/sh", "-c", helperScript(plan))

    fun helperScript(plan: HelperPlan): String {
        val brewDir = plan.brew.parentFile?.absolutePath ?: "/opt/homebrew/bin"
        val customAppDir = customAppDir(plan.target)
        val q = MacUpdateInstall::shQuote
        val appDirAssignment = if (customAppDir != null) q(customAppDir.absolutePath) else "''"
        val reopen = plan.relaunch.joinToString(" ", transform = q)
        return """
            log=${q(plan.appLog.absolutePath)}
            brewLog=${q(plan.brewLog.absolutePath)}
            result=${q(plan.resultFile.absolutePath)}
            brew=${q(plan.brew.absolutePath)}
            brewDir=${q(brewDir)}
            target=${q(plan.target.absolutePath)}
            appdir=$appDirAssignment
            version=${q(plan.version)}
            cask=${q(plan.caskToken)}
            caskName=${q(plan.caskName)}
            tap=${q(plan.tapName)}
            export PATH="${'$'}brewDir:/usr/bin:/bin:/usr/sbin:/sbin"
            export HOMEBREW_NO_AUTO_UPDATE=1
            export HOMEBREW_NO_INSTALL_CLEANUP=1
            export HOMEBREW_NO_ANALYTICS=1
            export NONINTERACTIVE=1
            note() { printf '%s %s/AuralisUpdate: %s\n' "${'$'}(date +%H:%M:%S).000" "${'$'}1" "${'$'}2" >> "${'$'}log" 2>/dev/null; }
            blog() { printf '%s %s\n' "${'$'}(date '+%Y-%m-%d %H:%M:%S')" "${'$'}1" >> "${'$'}brewLog" 2>/dev/null; }
            mkdir -p "${'$'}(dirname "${'$'}brewLog")" 2>/dev/null
            : > "${'$'}brewLog" 2>/dev/null
            i=0
            while kill -0 ${plan.waitForPid} 2>/dev/null && [ ${'$'}i -lt 180 ]; do sleep 0.5; i=${'$'}((i + 1)); done
            kill -0 ${plan.waitForPid} 2>/dev/null && note W "Process ${plan.waitForPid} is still running"
            code=$OK
            read_version() { /usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "${'$'}target/Contents/Info.plist" 2>/dev/null; }
            run_install_force() {
                if [ -n "${'$'}appdir" ]; then
                    "${'$'}brew" install --cask --force --appdir="${'$'}appdir" "${'$'}cask" >> "${'$'}brewLog" 2>&1
                else
                    "${'$'}brew" install --cask --force "${'$'}cask" >> "${'$'}brewLog" 2>&1
                fi
            }
            run_reinstall_force() {
                if [ -n "${'$'}appdir" ]; then
                    "${'$'}brew" reinstall --cask --force --appdir="${'$'}appdir" "${'$'}cask" >> "${'$'}brewLog" 2>&1
                else
                    "${'$'}brew" reinstall --cask --force "${'$'}cask" >> "${'$'}brewLog" 2>&1
                fi
            }
            if [ ! -x "${'$'}brew" ]; then
                blog "Homebrew executable not found at ${'$'}brew"
                code=$BREW_MISSING
            fi
            if [ ${'$'}code -eq $OK ]; then
                tap_dir=${'$'}("${'$'}brew" --repository "${'$'}tap" 2>/dev/null)
                if [ -z "${'$'}tap_dir" ] || [ ! -d "${'$'}tap_dir" ]; then
                    blog "Tapping ${'$'}tap"
                    "${'$'}brew" tap "${'$'}tap" >> "${'$'}brewLog" 2>&1 || code=$TAP_UPDATE_FAILED
                fi
            fi
            if [ ${'$'}code -eq $OK ]; then
                if "${'$'}brew" list --cask "${'$'}cask" >/dev/null 2>&1 || "${'$'}brew" list --cask "${'$'}caskName" >/dev/null 2>&1; then
                    blog "Upgrading existing Homebrew cask ${'$'}cask to ${'$'}version"
                    "${'$'}brew" upgrade --cask "${'$'}cask" >> "${'$'}brewLog" 2>&1
                    brew_rc=${'$'}?
                    found=${'$'}(read_version)
                    if [ ${'$'}brew_rc -ne 0 ] || [ "${'$'}found" != "${'$'}version" ]; then
                        blog "Upgrade left version '${'$'}found' (rc=${'$'}brew_rc); reinstalling with --force"
                        run_reinstall_force || code=$INSTALL_FAILED
                    fi
                else
                    blog "Adopting DMG install via brew install --cask --force ${'$'}cask"
                    run_install_force || code=$INSTALL_FAILED
                fi
            fi
            if [ ${'$'}code -eq $OK ]; then
                if [ ! -d "${'$'}target" ]; then
                    blog "Expected app bundle missing at ${'$'}target"
                    code=$APP_MISSING
                else
                    found=${'$'}(read_version)
                    if [ "${'$'}found" != "${'$'}version" ]; then
                        blog "Expected version ${'$'}version, found '${'$'}found'"
                        code=$VERSION_MISMATCH
                    fi
                fi
            fi
            note I "Homebrew cask update exited with ${'$'}code for ${'$'}version"
            blog "Finished with exit code ${'$'}code"
            printf '%s' "${'$'}code" > "${'$'}result"
            if [ -d "${'$'}target" ]; then
                $reopen >/dev/null 2>&1 || note E "Couldn't reopen Auralis"
            else
                note E "Auralis.app is missing after update; not reopening"
            fi
        """.trimIndent() + "\n"
    }

    fun start(plan: HelperPlan) {
        val process = ProcessBuilder(helperCommand(plan))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        process.outputStream.close()
    }

    fun reconcile(directory: File, installed: String, now: Long = System.currentTimeMillis()): UpdateOutcome? {
        val (target, code) = WindowsUpdateInstall.takeRecord(directory, now) ?: return null
        val installedVersion = Version.parse(installed)
        val targetVersion = Version.parse(target)
        val upgraded = installedVersion != null && targetVersion != null && installedVersion >= targetVersion
        val logName = brewLogFile(directory, target).name
        return when {
            upgraded && (code == null || code == OK) -> UpdateOutcome(target, true, "Auralis was updated to $target via Homebrew.")
            code == OK -> UpdateOutcome(target, false, "The Homebrew update finished, but Auralis is still $installed. Details: $logName in ~/Library/Caches/Auralis Updates.")
            else -> UpdateOutcome(target, false, "${describe(code)} Auralis $installed is still installed. Details: $logName in ~/Library/Caches/Auralis Updates.")
        }
    }

    fun describe(code: Int?): String = when (code) {
        null -> "The Homebrew update didn't finish."
        BREW_MISSING -> "Homebrew couldn't be found."
        TAP_UPDATE_FAILED -> "Couldn't add or refresh the Auralis Homebrew tap."
        VERSION_MISMATCH -> "Homebrew installed a different version than expected."
        APP_MISSING -> "Auralis.app couldn't be found after updating."
        INSTALL_FAILED -> "Homebrew couldn't finish updating Auralis."
        else -> "The Homebrew update stopped with error $code."
    }

    fun installCommand(): String = "brew install --cask $CASK_TOKEN"
    fun upgradeCommand(): String = "brew upgrade --cask $CASK_TOKEN"
}

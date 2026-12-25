package com.auralis.music.windows.update

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.*

class MacCaskUpdateTest {
    private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
    private val hash = "2a0f191e9fe9ae307d1e33659c3ef05f7913a06406cdfdd4acf9f137e86348d2"
    private val sampleCask = """
        cask "auralis" do
          version "1.0.5"
          sha256 "$hash"

          url "https://github.com/Shreyanshh071/Auralis/releases/download/v#{version}-macos/Auralis-#{version}.dmg"
          name "Auralis"
          desc "Music player with synced lyrics and Listen Together"
          homepage "https://github.com/Shreyanshh071/Auralis"

          app "Auralis.app"
        end
    """.trimIndent()

    @Test fun parsesValidCaskAndRejectsInvalidOnes() {
        val parsed = assertNotNull(MacCaskUpdate.parseCask(sampleCask))
        assertEquals(Version(1, 0, 5), parsed.version)
        assertEquals("1.0.5", parsed.displayVersion)
        assertEquals(hash, parsed.sha256)
        assertEquals("https://github.com/Shreyanshh071/Auralis/releases/download/v1.0.5-macos/Auralis-1.0.5.dmg", parsed.downloadUrl)
        assertEquals("https://github.com/Shreyanshh071/Auralis/releases/tag/v1.0.5-macos", parsed.pageUrl)

        assertNull(MacCaskUpdate.parseCask(sampleCask.replace(hash, "not-a-hash")))
        assertNull(MacCaskUpdate.parseCask(sampleCask.replace("1.0.5", "bad-version")))
        assertNull(MacCaskUpdate.parseCask("cask \"auralis\" do\nend"))
    }

    @Test fun caskUrlPolicyAllowsOnlyExactRawCaskPathAndTestOrigin() {
        val policy = UpdateHostPolicy()
        assertTrue(MacCaskUpdate.allowsCaskUrl(MacCaskUpdate.CASK_URL.toHttpUrl(), policy))
        assertFalse(MacCaskUpdate.allowsCaskUrl("https://raw.githubusercontent.com/other/repo/main/Casks/auralis.rb".toHttpUrl(), policy))
        assertFalse(MacCaskUpdate.allowsCaskUrl("http://raw.githubusercontent.com/sharthak-sev/homebrew-auralis/main/Casks/auralis.rb".toHttpUrl(), policy))
        assertFalse(MacCaskUpdate.allowsCaskUrl("https://user:pass@raw.githubusercontent.com/sharthak-sev/homebrew-auralis/main/Casks/auralis.rb".toHttpUrl(), policy))
        val override = UpdateFeed.fromSystem("http://127.0.0.1:8765/Casks/auralis.rb")
        assertTrue(MacCaskUpdate.allowsCaskUrl("http://127.0.0.1:8765/Casks/auralis.rb".toHttpUrl(), override.policy))
        assertEquals("http://127.0.0.1:8765/Casks/auralis.rb", MacCaskUpdate.caskUrlFor(override))
    }

    @Test fun findsBrewFromKnownLocationsOrPath() {
        val dir = kotlin.io.path.createTempDirectory("auralis-brew-find").toFile()
        try {
            val brew = File(dir, "brew").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
            assertEquals(brew, MacCaskUpdate.findBrew(candidates = listOf(File(dir, "missing"), brew), pathEnv = null) { it.isFile })
            assertEquals(brew, MacCaskUpdate.findBrew(candidates = emptyList(), pathEnv = "/nope:${dir.absolutePath}") { it.isFile })
            assertNull(MacCaskUpdate.findBrew(candidates = listOf(File(dir, "missing")), pathEnv = "/nope") { it.isFile })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun enrichesCaskFromBothMacReleaseTagFormats() {
        val cask = assertNotNull(MacCaskUpdate.parseCask(sampleCask))
        val releases = JSONArray().put(
            JSONObject()
                .put("tag_name", "v1.0.5-macos")
                .put("draft", false)
                .put("html_url", "https://github.com/Shreyanshh071/Auralis/releases/tag/v1.0.5-macos")
                .put("body", "## What's new\n- Auto updater via Homebrew")
                .put("assets", JSONArray().put(JSONObject().put("state", "uploaded").put("name", "Auralis-1.0.5.dmg").put("size", 123456L)))
        )
        val enriched = MacCaskUpdate.enrichFromReleases(releases, cask)
        assertEquals("1.0.5", enriched.displayVersion)
        assertEquals(123456L, enriched.installer.size)
        assertTrue(enriched.notes.contains("Auto updater"))
        assertEquals("1.0.5", MacCaskUpdate.extractMacReleaseVersion("v1.0.5-macos"))
        assertEquals("1.0.5", MacCaskUpdate.extractMacReleaseVersion("macos-v1.0.5"))
        assertNull(MacCaskUpdate.extractMacReleaseVersion("windows-v1.0.5"))
        assertNull(MacCaskUpdate.extractMacReleaseVersion("v1.1.4.6"))
    }

    @Test fun syncTapAndFetchTapsUpdatesAndFetchesWhenStale() {
        val dir = kotlin.io.path.createTempDirectory("auralis-tap-sync").toFile()
        try {
            val tapDir = File(dir, "homebrew-auralis").apply { File(this, ".git").mkdirs() }
            val brew = File(dir, "brew")
            val calls = mutableListOf<List<String>>()
            var infoCalls = 0
            val result = MacCaskUpdate.syncTapAndFetch(brew, "1.0.5") { cmd, env, _ ->
                calls += cmd
                assertEquals("1", env["HOMEBREW_NO_AUTO_UPDATE"])
                assertEquals("1", env["NONINTERACTIVE"])
                when {
                    cmd.contains("--repository") -> MacCaskUpdate.CommandResult(0, tapDir.absolutePath)
                    cmd.contains("info") -> {
                        val ver = if (infoCalls++ == 0) "1.0.1" else "1.0.5"
                        MacCaskUpdate.CommandResult(0, """{"casks":[{"version":"$ver"}]}""")
                    }
                    cmd.firstOrNull() == "git" -> MacCaskUpdate.CommandResult(0, "")
                    cmd.contains("fetch") -> MacCaskUpdate.CommandResult(0, "Downloaded")
                    else -> MacCaskUpdate.CommandResult(1, "unexpected $cmd")
                }
            }
            assertTrue(result.isSuccess)
            assertTrue(calls.any { it.firstOrNull() == "git" && it.contains("pull") })
            assertTrue(calls.any { it.contains("fetch") && it.contains("--cask") && it.contains(MacCaskUpdate.CASK_TOKEN) })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun syncTapAndFetchFailsCleanlyIfTapStillOutdated() {
        val dir = kotlin.io.path.createTempDirectory("auralis-tap-stale").toFile()
        try {
            val brew = File(dir, "brew")
            val result = MacCaskUpdate.syncTapAndFetch(brew, "1.0.5") { cmd, _, _ ->
                when {
                    cmd.contains("--repository") -> MacCaskUpdate.CommandResult(0, dir.absolutePath)
                    cmd.contains("info") -> MacCaskUpdate.CommandResult(0, """{"casks":[{"version":"1.0.1"}]}""")
                    else -> MacCaskUpdate.CommandResult(0, "")
                }
            }
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()!!.message!!.contains("1.0.1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun customAppDirIsSetOnlyOutsideApplications() {
        assertNull(MacCaskUpdate.customAppDir(File("/Applications/Auralis.app")))
        assertEquals(File("/Users/demo/Applications"), MacCaskUpdate.customAppDir(File("/Users/demo/Applications/Auralis.app")))
    }

    @Test fun reconcilesCaskOutcomesOnce() {
        val dir = kotlin.io.path.createTempDirectory("auralis-cask-record").toFile()
        fun record(code: Int?) {
            WindowsUpdateInstall.writeRecord(dir, "1.0.5", "1.0.1", File(dir, "homebrew-cask-1.0.5"))
            val json = JSONObject(File(dir, WindowsUpdateInstall.RECORD).readText()).put("started", 0L)
            File(dir, WindowsUpdateInstall.RECORD).writeText(json.toString())
            if (code != null) File(dir, WindowsUpdateInstall.RESULT).writeText("$code")
        }
        try {
            assertNull(MacCaskUpdate.reconcile(dir, "1.0.1"))
            record(MacCaskUpdate.OK)
            val ok = assertNotNull(MacCaskUpdate.reconcile(dir, "1.0.5"))
            assertTrue(ok.succeeded)
            assertTrue(ok.message.contains("Homebrew"))
            assertNull(MacCaskUpdate.reconcile(dir, "1.0.5"))

            record(MacCaskUpdate.INSTALL_FAILED)
            val fail = assertNotNull(MacCaskUpdate.reconcile(dir, "1.0.1"))
            assertFalse(fail.succeeded)
            assertTrue(fail.message.contains("brew-update-1.0.5.log"))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Runs the real detached shell script against a fake `brew` covering DMG adoption, cask upgrade, and stale reinstall. */
    @Test fun helperAdoptsDmgUpgradesCaskAndReinstallsWhenVersionStaysOld() {
        if (!isMac) return
        fun writePlist(app: File, version: String) {
            File(app, "Contents").mkdirs()
            File(app, "Contents/Info.plist").writeText(
                """<?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0"><dict>
                <key>CFBundleIdentifier</key><string>com.auralis.music</string>
                <key>CFBundleShortVersionString</key><string>$version</string>
                </dict></plist>""".trimIndent()
            )
        }
        fun runScenario(name: String, brewScriptBody: String, expectedLogPart: String, expectedCode: String) {
            val dir = kotlin.io.path.createTempDirectory("auralis-cask-$name").toFile()
            val waiter = ProcessBuilder("/bin/sleep", "0.5").start()
            try {
                val app = File(dir, "Apps/Auralis.app").also { writePlist(it, "1.0.1") }
                val tapDir = File(dir, "tap").apply { mkdirs() }
                val brewCalls = File(dir, "brew-calls.log")
                val reopened = File(dir, "reopened")
                val plist = File(app, "Contents/Info.plist")
                val brew = File(dir, "brew").apply {
                    writeText(
                        """#!/bin/sh
                        echo "${'$'}*" >> ${MacUpdateInstall.shQuote(brewCalls.absolutePath)}
                        if [ "${'$'}1" = "--repository" ]; then echo ${MacUpdateInstall.shQuote(tapDir.absolutePath)}; exit 0; fi
                        PLIST=${MacUpdateInstall.shQuote(plist.absolutePath)}
                        $brewScriptBody
                        """.trimIndent() + "\n"
                    )
                    setExecutable(true)
                }
                val result = File(dir, WindowsUpdateInstall.RESULT)
                val plan = MacCaskUpdate.HelperPlan(
                    waitForPid = waiter.pid(),
                    brew = brew,
                    target = app,
                    version = "1.0.5",
                    brewLog = File(dir, "brew-update-1.0.5.log"),
                    appLog = File(dir, "auralis.log"),
                    resultFile = result,
                    relaunch = listOf("/usr/bin/touch", reopened.absolutePath),
                )
                val proc = ProcessBuilder(MacCaskUpdate.helperCommand(plan).drop(1)).start()
                assertTrue(proc.waitFor(30, TimeUnit.SECONDS))
                assertEquals(expectedCode, result.readText().trim(), "Scenario $name brew log: ${plan.brewLog.readText()}")
                assertTrue(reopened.isFile, "Scenario $name should reopen Auralis")
                assertTrue(brewCalls.readText().contains(expectedLogPart), "Scenario $name calls: ${brewCalls.readText()}")
            } finally {
                waiter.destroyForcibly()
                dir.deleteRecursively()
            }
        }

        // 1. User installed via .dmg (not in Homebrew Caskroom): adopts via install --cask --force --appdir=...
        runScenario(
            name = "dmg-adopt",
            brewScriptBody = """
                if [ "${'$'}1" = "list" ]; then exit 1; fi
                if [ "${'$'}1" = "install" ]; then /usr/libexec/PlistBuddy -c 'Set :CFBundleShortVersionString 1.0.5' "${'$'}PLIST"; exit 0; fi
                exit 1
            """.trimIndent(),
            expectedLogPart = "install --cask --force --appdir=",
            expectedCode = MacCaskUpdate.OK.toString(),
        )

        // 2. User installed via Homebrew cask: upgrades in place.
        runScenario(
            name = "cask-upgrade",
            brewScriptBody = """
                if [ "${'$'}1" = "list" ]; then exit 0; fi
                if [ "${'$'}1" = "upgrade" ]; then /usr/libexec/PlistBuddy -c 'Set :CFBundleShortVersionString 1.0.5' "${'$'}PLIST"; exit 0; fi
                exit 1
            """.trimIndent(),
            expectedLogPart = "upgrade --cask ${MacCaskUpdate.CASK_TOKEN}",
            expectedCode = MacCaskUpdate.OK.toString(),
        )

        // 3. Caskroom thought it was already updated, so upgrade didn't bump Info.plist: falls back to reinstall --force.
        runScenario(
            name = "cask-reinstall",
            brewScriptBody = """
                if [ "${'$'}1" = "list" ]; then exit 0; fi
                if [ "${'$'}1" = "upgrade" ]; then exit 0; fi
                if [ "${'$'}1" = "reinstall" ]; then /usr/libexec/PlistBuddy -c 'Set :CFBundleShortVersionString 1.0.5' "${'$'}PLIST"; exit 0; fi
                exit 1
            """.trimIndent(),
            expectedLogPart = "reinstall --cask --force --appdir=",
            expectedCode = MacCaskUpdate.OK.toString(),
        )

        // 4. Homebrew fails: records INSTALL_FAILED and still reopens existing app.
        runScenario(
            name = "brew-fail",
            brewScriptBody = """
                if [ "${'$'}1" = "list" ]; then exit 1; fi
                exit 1
            """.trimIndent(),
            expectedLogPart = "install --cask --force --appdir=",
            expectedCode = MacCaskUpdate.INSTALL_FAILED.toString(),
        )
    }
}

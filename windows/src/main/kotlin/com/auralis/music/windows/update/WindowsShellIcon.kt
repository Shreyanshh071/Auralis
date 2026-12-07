package com.auralis.music.windows.update

import com.auralis.music.util.Log
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import java.util.HexFormat
import java.util.concurrent.TimeUnit

internal object WindowsShellIcon {
    fun refreshInstalled() {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return
        val executable = WindowsUpdateInstall.installedExecutable() ?: return
        runCatching {
            val icon = checkNotNull(javaClass.getResourceAsStream("/app-icon/auralis.ico")).use { it.readBytes() }
            val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(icon))
            val directory = File(WindowsUpdateInstall.updatesDirectory(), "shell-icons")
            val iconFile = File(directory, "Auralis-$hash.ico")
            val applied = File(directory, "applied-icon")
            if (iconFile.isFile && applied.isFile && applied.readText() == hash) return
            directory.mkdirs()
            iconFile.writeBytes(icon)

            val script = checkNotNull(javaClass.getResource("/app-icon/refresh-shortcuts.ps1")).readText()
            val command = "& {\n$script\n} -Executable ${WindowsUpdateInstall.psQuote(executable.absolutePath)}" +
                " -Icon ${WindowsUpdateInstall.psQuote(iconFile.absolutePath)}"
            val encoded = Base64.getEncoder().encodeToString(command.toByteArray(Charsets.UTF_16LE))
            val process = ProcessBuilder(
                WindowsUpdateInstall.powershell(), "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-EncodedCommand", encoded
            ).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            if (!process.waitFor(45, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("Windows shortcut refresh timed out")
            }
            check(process.exitValue() == 0) { "Windows shortcut refresh exited with code ${process.exitValue()}" }
            applied.writeText(hash)
        }.onFailure { Log.w("WindowsShellIcon", "Could not refresh Auralis shortcuts: ${it.message}") }
    }
}

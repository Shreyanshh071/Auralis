package com.auralis.music.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

@Composable
internal fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copying by remember { mutableStateOf(false) }
    SettingsPage(title = "Diagnostics", onBack = onBack) {
        item {
            SettingsGroup("Bug reports") {
                SettingsNavRow(Icons.Default.ContentCopy, if (copying) "Reading logs…" else "Copy Logcat",
                    "Auralis filters credentials. Review the text before sharing.") {
                    if (copying) return@SettingsNavRow
                    copying = true
                    scope.launch {
                        try {
                            val logs = withContext(Dispatchers.IO) { readAppLogs() }
                            val message = if (logs.isBlank()) "No recent Auralis logs" else {
                                val clip = ClipData.newPlainText("Auralis Logcat", logs)
                                if (android.os.Build.VERSION.SDK_INT >= 24) {
                                    clip.description.extras = PersistableBundle().apply {
                                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                                    }
                                }
                                context.getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(clip)
                                "Auralis logs copied"
                            }
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Toast.makeText(context, "Couldn’t copy Auralis logs", Toast.LENGTH_SHORT).show()
                        } finally {
                            copying = false
                        }
                    }
                }
            }
        }
    }
}

private fun readAppLogs(): String {
    val process = ProcessBuilder("logcat", "-d", "-b", "main", "-v", "time",
        "--pid=${android.os.Process.myPid()}", "-t", "400").start()
    try {
        val lines = process.inputStream.bufferedReader().useLines { input ->
            input.filter { it.isNotBlank() && !it.startsWith("---------") }
                .map(::redactLogLine).toList()
        }
        check(process.waitFor() == 0)
        var remaining = 64_000
        return lines.asReversed().takeWhile { line ->
            remaining -= line.length + 1
            remaining >= 0
        }.asReversed().joinToString("\n")
    } finally {
        process.destroy()
    }
}

// Drop the entire message so quoted values, cookies and nested objects stay private.
private val credential = Regex(
    """(?i)authorization|cookie|api[-_ ]?key|access[-_ ]?key|token|password|passwd|secret|credential|session[-_ ]?id|bearer\s|basic\s|sk-[\w-]+|AIza[\w-]+|eyJ[\w-]+\.|https?://[^/\s]+@|[?&](key|sig|signature|auth|code|pass)="""
)

internal fun redactLogLine(line: String): String =
    if (credential.containsMatchIn(line)) "[credentials redacted]" else line

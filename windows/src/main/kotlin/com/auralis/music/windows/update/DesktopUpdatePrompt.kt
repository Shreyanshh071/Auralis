package com.auralis.music.windows.update

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.components.DesktopAlertDialog
import com.auralis.music.ui.i18n.desktopText
import com.auralis.music.windows.settings.DesktopReleaseCheck
import kotlinx.coroutines.launch

/** One line for Settings → About → Updates. */
internal fun updateStatusText(state: DesktopUpdater.State, platform: ReleasePlatform = DesktopUpdater.platform): String = when (state) {
    DesktopUpdater.State.Idle -> ""
    DesktopUpdater.State.Checking -> desktopText("Checking for updates…")
    is DesktopUpdater.State.UpToDate -> desktopText("You are running the latest release (%1\$s).", "${platform.label} ${state.installed}")
    is DesktopUpdater.State.Available -> desktopText("Published release: %1\$s · Installed: %2\$s",
        "${platform.label} ${state.release.displayVersion}", "${platform.label} ${com.auralis.music.windows.settings.DesktopReleaseCheck.version}")
    is DesktopUpdater.State.Downloading -> desktopText("Downloading Auralis %1\$s… %2\$s",
        state.release.displayVersion, "${if (state.total > 0) state.bytes * 100 / state.total else 0}%")
    is DesktopUpdater.State.Ready -> desktopText("Auralis %1\$s is ready. Restart Auralis to update.", state.release.displayVersion)
    // Carries versions, file names and installer codes: not catalog copy.
    is DesktopUpdater.State.Failed -> state.message
}

@Composable
internal fun DesktopUpdatePrompt() {
    val state by DesktopUpdater.state.collectAsState()
    val latest by DesktopUpdater.latestRelease.collectAsState()
    val hidden by DesktopUpdater.promptHidden.collectAsState()
    val report by DesktopUpdater.report.collectAsState()
    val restarting by DesktopUpdater.restarting.collectAsState()
    val scope = rememberCoroutineScope()
    val revision by com.auralis.music.windows.settings.DesktopPreferences.store.changes.collectAsState()
    val prompts = remember(revision) { com.auralis.music.windows.settings.UpdatePreferences.prompts }
    val promptState = state.takeIf { prompts }
    val ready = promptState as? DesktopUpdater.State.Ready
    val downloading = promptState as? DesktopUpdater.State.Downloading
    val failed = promptState as? DesktopUpdater.State.Failed
    val available = (promptState as? DesktopUpdater.State.Available)?.release
        ?: failed?.let { DesktopReleases.newerThan(latest, DesktopReleaseCheck.version) }
    val release = ready?.release ?: downloading?.release ?: available
    var error by remember(release?.displayVersion) { mutableStateOf<String?>(null) }
    val failedReport = report?.takeIf { !it.succeeded }
    if (hidden || (failedReport == null && (!prompts || (release == null && report == null)))) return
    val dismiss: () -> Unit = {
        if (!restarting) {
            if (release != null) DesktopUpdater.hidePrompt() else DesktopUpdater.dismissReport()
        }
    }
    DesktopAlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(when {
                ready != null -> desktopText("Auralis %1\$s is ready", ready.release.displayVersion)
                release != null -> desktopText("Auralis %1\$s is available", release.displayVersion)
                failedReport != null -> desktopText("Auralis couldn't update to %1\$s", failedReport.version)
                else -> desktopText("Auralis was updated to %1\$s", report?.version.orEmpty())
            })
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val detail = when {
                    ready != null -> updateStatusText(ready)
                    downloading != null -> updateStatusText(downloading)
                    available != null && failed != null -> failed.message
                    available != null -> desktopText(if (DesktopUpdater.platform == ReleasePlatform.MACOS)
                        "Download the new version from its release page." else "Download the installer from its release page.")
                    else -> failedReport?.message.orEmpty()
                }
                if (detail.isNotEmpty()) Text(detail)
                if (available != null && DesktopUpdater.suggestMoveToApplications) {
                    Text(desktopText("Move Auralis to Applications to update automatically."))
                }
                val notes = remember(release) { DesktopReleases.plainNotes(release?.notes.orEmpty()) }
                if (notes.isNotEmpty()) {
                    Text(notes, Modifier.heightIn(max = 150.dp).fillMaxWidth().verticalScroll(rememberScrollState()))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        dismissButton = if (release != null && downloading == null) {
            { TextButton(dismiss, enabled = !restarting) { Text(desktopText("Later")) } }
        } else null,
        confirmButton = {
            when {
                ready != null -> Button({ scope.launch { error = DesktopUpdater.restartToUpdate() } }, enabled = !restarting) {
                    Text(desktopText(if (restarting) "Restarting…" else "Restart to update"))
                }
                available != null -> Button({
                    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(available.pageUrl)) }
                        .onSuccess { dismiss() }
                        .onFailure { error = it.localizedMessage }
                }) { Text(desktopText("View release")) }
                downloading != null -> TextButton(dismiss) { Text(desktopText("Later")) }
                else -> TextButton(dismiss) { Text(desktopText("OK")) }
            }
        }
    )
}

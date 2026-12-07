package com.auralis.music.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.datastore.SettingsBackupManager
import com.auralis.music.domain.model.SettingsBackupCodec
import com.auralis.music.domain.model.SettingsBackupPayload
import com.auralis.music.ui.components.AuralisConfirmDialog
import com.auralis.music.ui.theme.dynamicPrimary
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupRestoreScreen(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryColor = MaterialTheme.dynamicPrimary
    val onBackground = MaterialTheme.colorScheme.onBackground
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var includeSecrets by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<SettingsBackupPayload?>(null) }

    BackHandler { onDismiss() }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = SettingsBackupManager.writeToUri(context, uri, includeSecrets)
            busy = false
            result.onSuccess { summary ->
                val msg = "Backed up ${summary.totalEntries} settings across ${summary.sectionLabels.size} sections."
                statusBanner = msg
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Failed to save settings backup", Toast.LENGTH_LONG).show()
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val result = SettingsBackupManager.readFromUri(context, uri)
            busy = false
            result.onSuccess { payload ->
                pendingRestore = payload
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "Could not read backup file", Toast.LENGTH_LONG).show()
            }
        }
    }

    SettingsPage(
        title = "Backup & restore",
        onBack = onDismiss,
        modifier = modifier
    ) {
        statusBanner?.let { message ->
            item(key = "status_banner") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = primaryColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, null, tint = primaryColor, modifier = Modifier.size(20.dp))
                        Text(message, color = onBackground, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
        }

        item(key = "group_export") {
            SettingsGroup("Backup") {
                SettingsSwitchRow(
                    icon = Icons.Default.Key,
                    title = "Include API keys & sources",
                    subtitle = if (includeSecrets) {
                        "Includes AI keys, Spicy Lyrics key, proxy logins, and Lossless sources. Keep the file private."
                    } else {
                        "Secrets omitted — safe to share your layout and audio setup publicly."
                    },
                    checked = includeSecrets,
                    onCheckedChange = { includeSecrets = it }
                )
                SettingsRow(
                    icon = Icons.Default.Download,
                    title = "Save backup file",
                    subtitle = "Export every Auralis setting as a .json file",
                    onClick = {
                        if (!busy) saveLauncher.launch(SettingsBackupManager.defaultBackupFilename())
                    }
                )
                SettingsRow(
                    icon = Icons.Default.Share,
                    title = "Share backup file",
                    subtitle = "Send your settings backup to another device or cloud drive",
                    onClick = {
                        if (busy) return@SettingsRow
                        busy = true
                        scope.launch {
                            val result = SettingsBackupManager.shareBackup(context, includeSecrets)
                            busy = false
                            result.onSuccess { summary ->
                                statusBanner = "Prepared backup (${summary.totalEntries} settings across ${summary.sectionLabels.size} sections)."
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "Failed to share backup", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                )
            }
        }

        item(key = "group_restore") {
            SettingsGroup("Restore") {
                SettingsRow(
                    icon = Icons.Default.FileOpen,
                    title = "Restore from backup file",
                    subtitle = "Choose an Auralis .json backup from Android or Desktop",
                    onClick = {
                        if (!busy) {
                            openLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    }
                )
            }
        }

        item(key = "group_scope_note") {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Default.Info, null, tint = onSurfaceVariant, modifier = Modifier.size(20.dp).padding(top = 2.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("What gets backed up", color = onBackground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            "Appearance, player & audio, lyrics preferences, content & region, privacy, storage, download metadata, AI translation, Discord Rich Presence layout, app language, and (when enabled) API keys & Lossless sources.\n\nAccount logins, Discord tokens, cached streams, downloaded music, and listening history are never included.",
                            color = onSurfaceVariant,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }

    pendingRestore?.let { payload ->
        val summary = remember(payload) { SettingsBackupCodec.summarize(payload) }
        val exportedDate = remember(summary.exportedAtMillis) {
            if (summary.exportedAtMillis > 0L) {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(summary.exportedAtMillis))
            } else {
                "Unknown date"
            }
        }
        val sourcePlatform = summary.platform.replaceFirstChar { it.uppercase() }.ifBlank { "Unknown device" }
        val versionSuffix = if (summary.appVersion.isNotBlank()) " v${summary.appVersion}" else ""
        val message = buildString {
            append("Source: $sourcePlatform$versionSuffix\n")
            append("Exported: $exportedDate\n")
            append("Total: ${summary.totalEntries} settings")
            if (!summary.includesSecrets) {
                append("\n\nAPI keys and Lossless sources are not in this file; existing keys on this device will stay untouched.")
            }
            if (summary.platform.equals("desktop", ignoreCase = true)) {
                append("\n\nCross-platform restore: shared Auralis settings will be applied cleanly.")
            }
        }

        AuralisConfirmDialog(
            title = "Restore settings?",
            message = message,
            confirmLabel = "Restore",
            icon = Icons.Default.Restore,
            enabled = !busy,
            onDismiss = { pendingRestore = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val result = SettingsBackupManager.restorePayload(context, payload)
                    busy = false
                    pendingRestore = null
                    result.onSuccess { restored ->
                        val msg = "Restored ${restored.totalEntries} settings across ${restored.sectionLabels.size} sections."
                        statusBanner = msg
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "Restore failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                summary.sectionLabels.forEach { label ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = primaryColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = label,
                            color = primaryColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

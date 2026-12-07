package com.auralis.music.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.data.network.AudioStreamResolver
import com.auralis.music.data.network.LosslessSourceResolver
import com.auralis.music.domain.model.*
import com.auralis.music.ui.components.AuralisSheetDialog
import com.auralis.music.ui.theme.dynamicPrimary
import kotlinx.coroutines.launch

@Composable
fun LosslessSourcesScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by LosslessSourcesManager.settings.collectAsState()
    val primaryColor = MaterialTheme.dynamicPrimary
    val onBackground = MaterialTheme.colorScheme.onBackground
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var editingSource by remember { mutableStateOf<LosslessSourceConfig?>(null) }
    var defaultDialogKind by remember { mutableStateOf(LosslessSourceKind.MUZO_DIRECT) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showHowItWorks by remember(settings.sources.isEmpty()) { mutableStateOf(settings.sources.isEmpty()) }

    BackHandler { onDismiss() }

    fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
        }
    }

    val openAddSheet: (LosslessSourceConfig?, LosslessSourceKind) -> Unit = { existing, fallbackKind ->
        editingSource = existing
        defaultDialogKind = existing?.kind ?: fallbackKind
        showAddDialog = true
    }

    Box(Modifier.fillMaxSize()) {
        val activeCount = settings.sources.count { it.enabled }
        CompositionLocalProvider(
            LocalSettingsSection provides SettingsSection(
                Icons.Default.GraphicEq,
                "Stream FLAC from your own server or personal source link"
            )
        ) {
            SettingsPage(title = "Lossless Audio (FLAC)", onBack = onDismiss) {
                item(key = "status_card") {
                    val isActive = settings.enabled && activeCount > 0
                    val statusColor = if (isActive) Color(0xFF22C55E) else primaryColor
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = statusColor.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.30f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = statusColor.copy(alpha = 0.18f),
                                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.40f))
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                                        Text(
                                            text = if (isActive) "Lossless Active • $activeCount connected"
                                            else if (settings.sources.isEmpty()) "Ready for FLAC"
                                            else "Lossless Paused",
                                            color = statusColor,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (settings.sources.isEmpty()) {
                                    "Auralis plays up to 320 kbps out of the box. Connect your Muzo key, music server, or custom source below to stream FLAC."
                                } else {
                                    "Songs matched in FLAC stream in Lossless first and fall back to 320 kbps / YouTube."
                                },
                                color = onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                            Text(
                                text = "Streaming only — you cannot download lossless FLAC files offline from here (offline downloads stay up to 320 kbps).",
                                color = onSurfaceVariant.copy(alpha = 0.85f),
                                fontSize = 12.sp,
                                lineHeight = 16.5.sp
                            )
                        }
                    }
                }

                item(key = "quick_muzo_cta") {
                    val muzoAccent = Color(0xFF22C55E)
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color.Transparent,
                        border = BorderStroke(1.2.dp, muzoAccent.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        muzoAccent.copy(alpha = 0.22f),
                                        muzoAccent.copy(alpha = 0.08f)
                                    )
                                )
                            )
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .background(muzoAccent.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Bolt, null, tint = muzoAccent, modifier = Modifier.size(22.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Fastest: Direct Muzo Key (10s)", color = onBackground, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Sign in once with Google, copy your personal key, and paste it directly.",
                                        color = onSurfaceVariant,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = { openUrl(LosslessSourceGuide.MUZO_PORTAL_URL) },
                                    border = BorderStroke(1.dp, muzoAccent.copy(alpha = 0.55f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = muzoAccent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Get Free Key", color = muzoAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Button(
                                    onClick = { openAddSheet(null, LosslessSourceKind.MUZO_DIRECT) },
                                    colors = ButtonDefaults.buttonColors(containerColor = muzoAccent),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Icon(Icons.Default.VpnKey, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Paste Key", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                item(key = "how_it_works") {
                    SettingsGroup("Quick Overview") {
                        SettingsRow(
                            icon = Icons.Default.HelpOutline,
                            title = "How it works in 3 easy steps",
                            subtitle = if (showHowItWorks) "Tap to hide" else "Tap to expand",
                            onClick = { showHowItWorks = !showHowItWorks }
                        ) {
                            Icon(
                                if (showHowItWorks) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                null,
                                tint = onSurfaceVariant
                            )
                        }
                        AnimatedVisibility(visible = showHowItWorks) {
                            Column(
                                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                StepBulletRow("1", "Get a free key or connect server", "Sign in on data.kouzu.in for a free Muzo key — or use your own Jellyfin / Navidrome server.")
                                StepBulletRow("2", "Paste & Test", "Tap Paste Key (or + Add Source below), paste your key or server URL, and hit Test & Save.")
                                StepBulletRow("3", "Just press Play", "FLAC plays automatically when found; everything else falls back to 320 kbps / YouTube.")
                            }
                        }
                    }
                }

                item(key = "preferences") {
                    SettingsGroup("Preferences") {
                        SettingsSwitchRow(
                            icon = Icons.Default.HighQuality,
                            title = "Enable Lossless sources",
                            subtitle = "Try your connected sources before JioSaavn and YouTube",
                            checked = settings.enabled,
                            onCheckedChange = {
                                LosslessSourcesManager.setEnabled(it)
                                AudioStreamResolver.clearCache()
                            }
                        )
                        SettingsSwitchRow(
                            icon = Icons.Default.Wifi,
                            title = "Stream FLAC on Wi-Fi only",
                            subtitle = "Save mobile data when away from Wi-Fi (FLAC uses ~25–50 MB per song)",
                            checked = settings.wifiOnly,
                            onCheckedChange = {
                                LosslessSourcesManager.setWifiOnly(it)
                                AudioStreamResolver.clearCache()
                            }
                        )
                    }
                }

                item(key = "connected_sources") {
                    SettingsGroup("Your Sources") {
                        if (settings.sources.isEmpty()) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("No lossless sources added yet", color = onBackground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "Paste a Muzo API key above, or connect your own Jellyfin / Navidrome server or custom source URL.",
                                    color = onSurfaceVariant,
                                    fontSize = 12.5.sp
                                )
                            }
                        } else {
                            settings.sources.forEachIndexed { index, source ->
                                val inCooldown = LosslessSourceResolver.default.isInCooldown(source.id)
                                val kindLabel = when (source.kind) {
                                    LosslessSourceKind.MUZO_DIRECT -> "Muzo Key"
                                    LosslessSourceKind.OPENSUBSONIC -> "Music Server"
                                    LosslessSourceKind.CUSTOM_HTTP -> "Custom URL"
                                }
                                val stateLabel = when {
                                    !source.enabled -> "Paused"
                                    inCooldown -> "Cooldown (retrying soon)"
                                    else -> "Priority #${index + 1}"
                                }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Box(
                                            Modifier
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(primaryColor.copy(alpha = 0.14f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                when (source.kind) {
                                                    LosslessSourceKind.MUZO_DIRECT -> Icons.Default.VpnKey
                                                    LosslessSourceKind.OPENSUBSONIC -> Icons.Default.Dns
                                                    LosslessSourceKind.CUSTOM_HTTP -> Icons.Default.Link
                                                },
                                                null,
                                                tint = primaryColor,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    source.name,
                                                    color = onBackground,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 14.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(50),
                                                    color = if (inCooldown) MaterialTheme.colorScheme.error.copy(alpha = 0.15f) else primaryColor.copy(alpha = 0.14f)
                                                ) {
                                                    Text(
                                                        text = stateLabel,
                                                        color = if (inCooldown) MaterialTheme.colorScheme.error else primaryColor,
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                if (source.kind == LosslessSourceKind.MUZO_DIRECT) "Direct Muzo Data • $kindLabel" else source.baseUrl,
                                                color = onSurfaceVariant.copy(alpha = 0.75f),
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Switch(
                                            checked = source.enabled,
                                            onCheckedChange = {
                                                LosslessSourcesManager.toggleSource(source.id, it)
                                                AudioStreamResolver.clearCache()
                                            }
                                        )
                                    }

                                    // Compact action bar with sleek pill chips and tight spacing
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (index > 0) {
                                            IconButton(
                                                onClick = { LosslessSourcesManager.moveSource(source.id, -1) },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(Icons.Default.ArrowUpward, "Move up", tint = onSurfaceVariant, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        if (index < settings.sources.lastIndex) {
                                            IconButton(
                                                onClick = { LosslessSourcesManager.moveSource(source.id, 1) },
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Icon(Icons.Default.ArrowDownward, "Move down", tint = onSurfaceVariant, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        Surface(
                                            onClick = { openAddSheet(source, source.kind) },
                                            shape = RoundedCornerShape(8.dp),
                                            color = primaryColor.copy(alpha = 0.12f),
                                            modifier = Modifier.padding(start = 6.dp)
                                        ) {
                                            Row(
                                                Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Default.Edit, null, tint = primaryColor, modifier = Modifier.size(13.dp))
                                                Text("Edit", color = primaryColor, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        Surface(
                                            onClick = {
                                                LosslessSourcesManager.removeSource(source.id)
                                                AudioStreamResolver.clearCache()
                                            },
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                            modifier = Modifier.padding(start = 6.dp)
                                        ) {
                                            Row(
                                                Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(13.dp))
                                                Text("Remove", color = MaterialTheme.colorScheme.error, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                                if (index < settings.sources.lastIndex) {
                                    HorizontalDivider(color = onSurfaceVariant.copy(alpha = 0.12f))
                                }
                            }
                        }

                        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Button(
                                onClick = { openAddSheet(null, LosslessSourceKind.MUZO_DIRECT) },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryColor),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Icon(Icons.Default.Add, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add Source", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }

                item(key = "fallback_info") {
                    SettingsGroup("Safety Fallback (Always On)") {
                        SettingsRow(
                            icon = Icons.Default.VerifiedUser,
                            title = "Built-in Fallback",
                            subtitle = "JioSaavn 320 kbps → YouTube Music • Plays automatically if a source misses or goes offline",
                            onClick = {}
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddOrEditLosslessSourceDialog(
            initial = editingSource,
            defaultKind = defaultDialogKind,
            onOpenUrl = ::openUrl,
            onDismiss = { showAddDialog = false },
            onSaved = {
                showAddDialog = false
                AudioStreamResolver.clearCache()
                Toast.makeText(context, "Source saved", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun StepBulletRow(number: String, title: String, body: String) {
    val primaryColor = MaterialTheme.dynamicPrimary
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(primaryColor.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(number, color = primaryColor, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun AddOrEditLosslessSourceDialog(
    initial: LosslessSourceConfig?,
    defaultKind: LosslessSourceKind = LosslessSourceKind.MUZO_DIRECT,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val primaryColor = MaterialTheme.dynamicPrimary
    val onBackground = MaterialTheme.colorScheme.onBackground
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var kind by remember(initial, defaultKind) { mutableStateOf(initial?.kind ?: defaultKind) }
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var apiKey by remember(initial) { mutableStateOf(initial?.apiKey ?: "") }
    var needsKey by remember(initial) { mutableStateOf(initial?.apiKey?.isNotBlank() == true) }
    var showSecret by remember { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<SourceTestResult?>(null) }

    AuralisSheetDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initial == null) "Add Lossless Source" else "Edit Source",
                fontWeight = FontWeight.Bold,
                color = onBackground
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        LosslessSourceKind.MUZO_DIRECT to "Muzo Key",
                        LosslessSourceKind.CUSTOM_HTTP to "Custom URL",
                        LosslessSourceKind.OPENSUBSONIC to "Music Server"
                    ).forEach { (tabKind, label) ->
                        val selected = kind == tabKind
                        Box(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) primaryColor else Color.Transparent)
                                .clickable {
                                    kind = tabKind
                                    testStatus = null
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (selected) Color.Black else onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name (Optional)") },
                    placeholder = {
                        Text(
                            when (kind) {
                                LosslessSourceKind.MUZO_DIRECT -> "Muzo Data FLAC"
                                LosslessSourceKind.OPENSUBSONIC -> "My Navidrome"
                                LosslessSourceKind.CUSTOM_HTTP -> "My Custom Source"
                            }
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                if (kind == LosslessSourceKind.MUZO_DIRECT) {
                    Surface(
                        onClick = { onOpenUrl(LosslessSourceGuide.MUZO_PORTAL_URL) },
                        shape = RoundedCornerShape(12.dp),
                        color = primaryColor.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Bolt, null, tint = primaryColor, modifier = Modifier.size(18.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Get Free Key on data.kouzu.in", color = onBackground, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("Sign in with Google → copy your personal key", color = onSurfaceVariant, fontSize = 11.5.sp)
                            }
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = primaryColor, modifier = Modifier.size(16.dp))
                        }
                    }
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            testStatus = null
                        },
                        label = { Text("Muzo API Key") },
                        placeholder = { Text("Paste your key here") },
                        singleLine = true,
                        visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showSecret = !showSecret }) {
                                Icon(if (showSecret) Icons.Default.Visibility else Icons.Default.VisibilityOff, null)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = {
                            baseUrl = it
                            testStatus = null
                        },
                        label = { Text(if (kind == LosslessSourceKind.OPENSUBSONIC) "Server URL" else "Source URL") },
                        placeholder = {
                            Text(
                                if (kind == LosslessSourceKind.OPENSUBSONIC) "https://music.yourdomain.com"
                                else "https://lossless.yourdomain.com"
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (kind == LosslessSourceKind.OPENSUBSONIC) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = {
                                username = it
                                testStatus = null
                            },
                            label = { Text("Username") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = {
                                apiKey = it
                                testStatus = null
                            },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showSecret = !showSecret }) {
                                    Icon(if (showSecret) Icons.Default.Visibility else Icons.Default.VisibilityOff, null)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { needsKey = !needsKey }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("This link requires an API key / token", color = onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Switch(checked = needsKey, onCheckedChange = { needsKey = it })
                        }
                        AnimatedVisibility(visible = needsKey) {
                            OutlinedTextField(
                                value = apiKey,
                                onValueChange = {
                                    apiKey = it
                                    testStatus = null
                                },
                                label = { Text("API Key / Token (Optional)") },
                                singleLine = true,
                                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showSecret = !showSecret }) {
                                        Icon(if (showSecret) Icons.Default.Visibility else Icons.Default.VisibilityOff, null)
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                when (val result = testStatus) {
                    is SourceTestResult.Success -> Text(result.message, color = Color(0xFF22C55E), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    is SourceTestResult.Failure -> Text(result.reason, color = MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
                    null -> Unit
                }
            }
        },
        confirmButton = {
            val canSubmit = if (kind == LosslessSourceKind.MUZO_DIRECT) apiKey.isNotBlank() else baseUrl.isNotBlank()
            Button(
                enabled = !isTesting && canSubmit,
                onClick = {
                    val candidate = LosslessSourceConfig(
                        id = initial?.id ?: "",
                        name = name.trim().ifBlank {
                            when (kind) {
                                LosslessSourceKind.MUZO_DIRECT -> "Muzo Data FLAC"
                                LosslessSourceKind.OPENSUBSONIC -> "My Music Server"
                                LosslessSourceKind.CUSTOM_HTTP -> "Lossless Source"
                            }
                        },
                        kind = kind,
                        baseUrl = if (kind == LosslessSourceKind.MUZO_DIRECT) LosslessSourceGuide.MUZO_PORTAL_URL else baseUrl,
                        apiKey = if (kind == LosslessSourceKind.MUZO_DIRECT || kind == LosslessSourceKind.OPENSUBSONIC || needsKey) apiKey else "",
                        username = if (kind == LosslessSourceKind.OPENSUBSONIC) username else "",
                        enabled = initial?.enabled ?: true
                    )
                    scope.launch {
                        isTesting = true
                        val result = LosslessSourceResolver.default.testConnection(candidate)
                        testStatus = result
                        isTesting = false
                        if (result is SourceTestResult.Success) {
                            LosslessSourcesManager.upsertSource(candidate)
                            onSaved()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = primaryColor)
            ) {
                if (isTesting) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.Black)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (isTesting) "Testing..." else "Test & Save", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = onSurfaceVariant) }
        }
    )
}

package com.auralis.music.windows.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.data.network.LosslessSourceResolver
import com.auralis.music.desktop.playback.DesktopStreamResolver
import com.auralis.music.domain.model.*
import com.auralis.music.ui.components.LocalPlatformActions
import com.auralis.music.ui.components.Switch
import com.auralis.music.ui.components.clickable
import com.auralis.music.ui.components.reportTypingFocus
import com.auralis.music.ui.i18n.desktopText
import com.auralis.music.ui.theme.dynamicPrimary
import kotlinx.coroutines.launch

@Composable
fun DesktopLosslessSourcesPage(onDismiss: () -> Unit) {
    val platformActions = LocalPlatformActions.current
    val settings by LosslessSourcesManager.settings.collectAsState()
    val primaryColor = MaterialTheme.dynamicPrimary
    val onBackground = MaterialTheme.colorScheme.onBackground
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var editingSource by remember { mutableStateOf<LosslessSourceConfig?>(null) }
    var defaultDialogKind by remember { mutableStateOf(LosslessSourceKind.MUZO_DIRECT) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showHowItWorks by remember(settings.sources.isEmpty()) { mutableStateOf(settings.sources.isEmpty()) }

    val openAddDialog: (LosslessSourceConfig?, LosslessSourceKind) -> Unit = { existing, fallbackKind ->
        editingSource = existing
        defaultDialogKind = existing?.kind ?: fallbackKind
        showAddDialog = true
    }

    val activeCount = settings.sources.count { it.enabled }
    val isActive = settings.enabled && activeCount > 0
    val statusColor = if (isActive) Color(0xFF22C55E) else primaryColor

    SettingsPage("Lossless Audio (FLAC)", onDismiss) {
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = statusColor.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.30f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusColor.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.40f))
                    ) {
                        Row(
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                            Text(
                                text = desktopText(
                                    if (isActive) "Lossless Active • $activeCount connected"
                                    else if (settings.sources.isEmpty()) "Ready for FLAC"
                                    else "Lossless Paused"
                                ),
                                modifier = Modifier.offset(y = (-3).dp),
                                color = statusColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        text = desktopText(
                            if (settings.sources.isEmpty()) {
                                "Auralis plays up to 320 kbps out of the box. Connect your Muzo key, music server, or custom source below to stream FLAC."
                            } else {
                                "Songs matched in FLAC stream in Lossless first and fall back to 320 kbps / YouTube."
                            }
                        ),
                        color = onSurfaceVariant,
                        fontSize = 13.sp
                    )
                    Text(
                        text = desktopText("Streaming only — you cannot download lossless FLAC files offline from here."),
                        color = onSurfaceVariant.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                }
            }
        }

        item {
            val muzoAccent = Color(0xFF22C55E)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Transparent,
                border = BorderStroke(1.2.dp, muzoAccent.copy(alpha = 0.50f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(muzoAccent.copy(alpha = 0.22f), muzoAccent.copy(alpha = 0.08f))
                        )
                    )
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(muzoAccent.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Bolt, null, tint = muzoAccent, modifier = Modifier.size(21.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(desktopText("Fastest: Direct Muzo Key (10s)"), color = onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                desktopText("Sign in with Google, copy your personal key, and paste it directly."),
                                color = onSurfaceVariant,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                if (!platformActions.openUrl(LosslessSourceGuide.MUZO_PORTAL_URL)) {
                                    platformActions.showMessage("Could not open browser")
                                }
                            },
                            border = BorderStroke(1.dp, muzoAccent.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = muzoAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(desktopText("Get Free Key"), color = muzoAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Button(
                            onClick = { openAddDialog(null, LosslessSourceKind.MUZO_DIRECT) },
                            colors = ButtonDefaults.buttonColors(containerColor = muzoAccent),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.Default.VpnKey, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(desktopText("Paste Key"), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        item {
            SettingsHoverSurface(
                onClick = { showHowItWorks = !showHowItWorks },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            desktopText("How it works in 3 easy steps"),
                            color = onBackground,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.5.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(if (showHowItWorks) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = onSurfaceVariant)
                    }
                    AnimatedVisibility(visible = showHowItWorks) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            DesktopStepBullet("1", "Get a free key or connect server", "Sign in on data.kouzu.in for a free Muzo key — or use your own Jellyfin / Navidrome server.")
                            DesktopStepBullet("2", "Paste & Test", "Click Paste Key (or Add Source below), paste your key or server URL, and hit Test & Save.")
                            DesktopStepBullet("3", "Just press Play", "FLAC plays automatically when found; everything else falls back to 320 kbps / YouTube.")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(desktopText("Enable Lossless sources"), color = onBackground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(desktopText("Try your connected sources before JioSaavn and YouTube"), color = onSurfaceVariant, fontSize = 12.sp)
                    }
                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = {
                            LosslessSourcesManager.setEnabled(it)
                            DesktopStreamResolver.clearCache()
                        }
                    )
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(desktopText("Your Sources"), color = onBackground, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    if (settings.sources.isEmpty()) {
                        Text(
                            desktopText("No lossless sources added yet. Paste a Muzo key above, or connect your own Jellyfin / Navidrome server or custom source URL."),
                            color = onSurfaceVariant,
                            fontSize = 13.sp
                        )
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
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(primaryColor.copy(alpha = 0.14f)),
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
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(source.name, color = onBackground, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("$kindLabel • $stateLabel", color = if (inCooldown) MaterialTheme.colorScheme.error else onSurfaceVariant, fontSize = 12.sp)
                                        Text(
                                            if (source.kind == LosslessSourceKind.MUZO_DIRECT) "Direct Muzo Data • $kindLabel" else source.baseUrl,
                                            color = onSurfaceVariant.copy(alpha = 0.75f),
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Switch(
                                        checked = source.enabled,
                                        onCheckedChange = {
                                            LosslessSourcesManager.toggleSource(source.id, it)
                                            DesktopStreamResolver.clearCache()
                                        }
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    if (index > 0) {
                                        IconButton(onClick = { LosslessSourcesManager.moveSource(source.id, -1) }) {
                                            Icon(Icons.Default.ArrowUpward, "Move up", tint = onSurfaceVariant, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (index < settings.sources.lastIndex) {
                                        IconButton(onClick = { LosslessSourcesManager.moveSource(source.id, 1) }) {
                                            Icon(Icons.Default.ArrowDownward, "Move down", tint = onSurfaceVariant, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    TextButton(onClick = { openAddDialog(source, source.kind) }) {
                                        Text(desktopText("Edit"), color = primaryColor)
                                    }
                                    TextButton(onClick = {
                                        LosslessSourcesManager.removeSource(source.id)
                                        DesktopStreamResolver.clearCache()
                                    }) {
                                        Text(desktopText("Remove"), color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            if (index < settings.sources.lastIndex) HorizontalDivider(color = onSurfaceVariant.copy(alpha = 0.14f))
                        }
                    }

                    Button(
                        onClick = { openAddDialog(null, LosslessSourceKind.MUZO_DIRECT) },
                        colors = ButtonDefaults.buttonColors(containerColor = primaryColor),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Default.Add, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(desktopText("Add Source"), color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.VerifiedUser, null, tint = onSurfaceVariant)
                    Column {
                        Text(desktopText("Built-in Fallback (Always On)"), color = onBackground, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                        Text(desktopText("JioSaavn 320 kbps → YouTube Music • Plays automatically if a source misses or goes offline"), color = onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        DesktopAddOrEditLosslessSourceDialog(
            initial = editingSource,
            defaultKind = defaultDialogKind,
            onOpenUrl = { url ->
                if (!platformActions.openUrl(url)) {
                    platformActions.showMessage("Could not open browser")
                }
            },
            onDismiss = { showAddDialog = false },
            onSaved = {
                showAddDialog = false
                DesktopStreamResolver.clearCache()
                platformActions.showMessage("Lossless source saved")
            }
        )
    }
}

@Composable
private fun DesktopStepBullet(number: String, title: String, body: String) {
    val primaryColor = MaterialTheme.dynamicPrimary
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(primaryColor.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                color = primaryColor,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                maxLines = 1,
                style = LocalTextStyle.current.copy(
                    lineHeight = 11.5.sp,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
                )
            )
        }
        Column {
            Text(desktopText(title), color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(desktopText(body), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}

@Composable
private fun DesktopAddOrEditLosslessSourceDialog(
    initial: LosslessSourceConfig?,
    defaultKind: LosslessSourceKind = LosslessSourceKind.MUZO_DIRECT,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val secondaryText = Color.White.copy(alpha = .72f)

    var kind by remember(initial, defaultKind) { mutableStateOf(initial?.kind ?: defaultKind) }
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var apiKey by remember(initial) { mutableStateOf(initial?.apiKey ?: "") }
    var needsKey by remember(initial) { mutableStateOf(initial?.apiKey?.isNotBlank() == true) }
    var showSecret by remember(kind) { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<SourceTestResult?>(null) }

    SettingsPickerSheet(
        title = desktopText(if (initial == null) "Add Lossless Source" else "Edit Source"),
        onDismiss = onDismiss,
        sheetWidth = 488.dp
    ) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val tabShape = RoundedCornerShape(10.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = .20f), RoundedCornerShape(14.dp))
                    .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(14.dp))
                    .selectableGroup()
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
                            .clip(tabShape)
                            .background(Color.White.copy(alpha = if (selected) .14f else 0f))
                            .border(1.dp, Color.White.copy(alpha = if (selected) .10f else 0f), tabShape)
                            .selectable(selected = selected, enabled = !isTesting, role = Role.Tab) {
                                kind = tabKind
                                testStatus = null
                            }
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            desktopText(label),
                            color = if (selected) Color.White else secondaryText,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            LosslessGlassField(
                label = desktopText("Name (Optional)"),
                value = name,
                onValueChange = { name = it },
                placeholder = when (kind) {
                    LosslessSourceKind.MUZO_DIRECT -> "Muzo Data FLAC"
                    LosslessSourceKind.OPENSUBSONIC -> "My Navidrome"
                    LosslessSourceKind.CUSTOM_HTTP -> "My Custom Source"
                },
                enabled = !isTesting
            )

            if (kind == LosslessSourceKind.MUZO_DIRECT) {
                Surface(
                    onClick = { onOpenUrl(LosslessSourceGuide.MUZO_PORTAL_URL) },
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White.copy(alpha = .08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = .12f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Bolt, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(desktopText("Get Free Key on data.kouzu.in"), color = Color.White, style = MaterialTheme.typography.labelLarge)
                            Text(desktopText("Sign in with Google → copy your personal key"), color = secondaryText, style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = secondaryText, modifier = Modifier.size(16.dp))
                    }
                }
                val keyFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { keyFocus.requestFocus() }
                LosslessGlassField(
                    label = desktopText("Muzo API Key"),
                    value = apiKey,
                    onValueChange = { apiKey = it; testStatus = null },
                    placeholder = desktopText("Paste your key here"),
                    modifier = Modifier.focusRequester(keyFocus),
                    enabled = !isTesting,
                    secretVisible = showSecret,
                    onToggleSecret = { showSecret = !showSecret }
                )
            } else {
                LosslessGlassField(
                    label = desktopText(if (kind == LosslessSourceKind.OPENSUBSONIC) "Server URL" else "Source URL"),
                    value = baseUrl,
                    onValueChange = { baseUrl = it; testStatus = null },
                    placeholder = if (kind == LosslessSourceKind.OPENSUBSONIC) "https://music.yourdomain.com" else "https://lossless.yourdomain.com",
                    enabled = !isTesting
                )

                if (kind == LosslessSourceKind.OPENSUBSONIC) {
                    LosslessGlassField(
                        label = desktopText("Username"),
                        value = username,
                        onValueChange = { username = it; testStatus = null },
                        enabled = !isTesting
                    )
                    LosslessGlassField(
                        label = desktopText("Password"),
                        value = apiKey,
                        onValueChange = { apiKey = it; testStatus = null },
                        enabled = !isTesting,
                        secretVisible = showSecret,
                        onToggleSecret = { showSecret = !showSecret }
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !isTesting) { needsKey = !needsKey }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(desktopText("This link requires an API key / token"), color = secondaryText, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                        Switch(checked = needsKey, onCheckedChange = { needsKey = it }, enabled = !isTesting)
                    }
                    AnimatedVisibility(visible = needsKey) {
                        LosslessGlassField(
                            label = desktopText("API Key / Token (Optional)"),
                            value = apiKey,
                            onValueChange = { apiKey = it; testStatus = null },
                            enabled = !isTesting,
                            secretVisible = showSecret,
                            onToggleSecret = { showSecret = !showSecret }
                        )
                    }
                }
            }

            when (val result = testStatus) {
                is SourceTestResult.Success -> Text(result.message, color = Color(0xFF22C55E), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                is SourceTestResult.Failure -> Text(result.reason, color = Color(0xFFFFB4AB), fontSize = 12.5.sp)
                null -> Unit
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(contentColor = secondaryText)) {
                Text(desktopText("Cancel"))
            }
            val canSubmit = if (kind == LosslessSourceKind.MUZO_DIRECT) apiKey.isNotBlank() else baseUrl.isNotBlank()
            Button(
                enabled = !isTesting && canSubmit,
                onClick = {
                    isTesting = true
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
                        try {
                            val result = LosslessSourceResolver.default.testConnection(candidate)
                            testStatus = result
                            if (result is SourceTestResult.Success) {
                                LosslessSourcesManager.upsertSource(candidate)
                                onSaved()
                            }
                        } finally {
                            isTesting = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White.copy(alpha = .18f),
                    contentColor = Color.White,
                    disabledContainerColor = Color.White.copy(alpha = .07f),
                    disabledContentColor = Color.White.copy(alpha = .42f)
                ),
                border = BorderStroke(1.dp, Color.White.copy(alpha = if (canSubmit && !isTesting) .18f else .08f))
            ) {
                Text(desktopText(if (isTesting) "Testing..." else "Test & Save"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LosslessGlassField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    secretVisible: Boolean = true,
    onToggleSecret: (() -> Unit)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    val textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Color.White.copy(alpha = .78f), style = MaterialTheme.typography.labelMedium)
        BasicTextField(
            value, onValueChange,
            modifier.fillMaxWidth().reportTypingFocus().semantics { contentDescription = label },
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(Color.White),
            visualTransformation = if (secretVisible) VisualTransformation.None else PasswordVisualTransformation(),
            interactionSource = interaction,
            decorationBox = { innerField ->
                Row(
                    Modifier.heightIn(min = 42.dp)
                        .background(Color.White.copy(alpha = .08f), shape)
                        .border(1.dp, Color.White.copy(alpha = if (focused) .38f else .12f), shape)
                        .padding(start = 12.dp, end = if (onToggleSecret == null) 12.dp else 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = textStyle, color = Color.White.copy(alpha = .52f), maxLines = 1)
                        }
                        innerField()
                    }
                    if (onToggleSecret != null) {
                        IconButton(onClick = onToggleSecret, enabled = enabled, modifier = Modifier.size(40.dp)) {
                            Icon(
                                if (secretVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                desktopText(if (secretVisible) "Hide secret" else "Show secret"),
                                Modifier.size(18.dp), tint = Color.White.copy(alpha = .72f)
                            )
                        }
                    }
                }
            }
        )
    }
}

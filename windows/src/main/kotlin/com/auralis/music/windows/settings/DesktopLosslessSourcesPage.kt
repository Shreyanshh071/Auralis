package com.auralis.music.windows.settings

import com.auralis.music.windows.player.desktopListScroll

import com.auralis.music.windows.player.desktopVerticalScroll

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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

    val openAddDialog: (LosslessSourceConfig?, LosslessSourceKind) -> Unit = { existing, fallbackKind ->
        editingSource = existing
        defaultDialogKind = existing?.kind ?: fallbackKind
        showAddDialog = true
    }

    var showTutorial by remember(settings.sources.isEmpty()) { mutableStateOf(settings.sources.isEmpty()) }
    val openSourceUrl: (String) -> Unit = { url ->
        if (!platformActions.openUrl(url)) platformActions.showMessage("Could not open browser")
    }
    val activeCount = settings.sources.count { it.enabled }
    val isActive = settings.enabled && activeCount > 0
    val colors = MaterialTheme.colorScheme
    val status = when {
        !settings.enabled -> "Off"
        settings.sources.isEmpty() -> "No sources"
        !isActive -> "All sources paused"
        else -> "$activeCount of ${settings.sources.size} enabled"
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp).background(colors.surfaceContainer, CircleShape)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, desktopText("Back"), Modifier.size(19.dp))
            }
            Text(desktopText("Lossless audio (FLAC)"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
        }
        val wheelList = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(Modifier.then(desktopListScroll(wheelList)).weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp), state = wheelList) {
            item {
                Row(Modifier.fillMaxWidth().background(colors.surfaceContainer, RoundedCornerShape(16.dp))
                    .padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Default.GraphicEq, null, Modifier.size(30.dp), tint = primaryColor)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(desktopText("Prefer lossless audio"), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(desktopText("Try FLAC first when streaming. Downloads stay unchanged."),
                            style = MaterialTheme.typography.bodySmall, color = onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(7.dp).background(if (isActive) Color(0xFF38BF83) else onSurfaceVariant, CircleShape))
                            Text(desktopText(status), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    Switch(checked = settings.enabled, onCheckedChange = {
                        LosslessSourcesManager.setEnabled(it)
                        DesktopStreamResolver.clearCache()
                    })
                }
            }
            if (settings.sources.isNotEmpty()) item {
                Text(desktopText("Your sources"), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                if (settings.sources.size > 1) {
                    Text(desktopText("Use the arrows to change which source plays first."),
                        color = onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            items(settings.sources.size, key = { settings.sources[it].id }) { index ->
                val source = settings.sources[index]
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
                            if (source.kind != LosslessSourceKind.MUZO_DIRECT) {
                                Text(source.baseUrl, color = onSurfaceVariant, fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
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
            item {
                Text(desktopText("Add a source"), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = maxWidth < 570.dp
                    val choices: @Composable (Modifier) -> Unit = { tile ->
                        sourceOptions.forEach { option ->
                            SettingsHoverSurface(
                                onClick = { openAddDialog(null, option.kind) },
                                modifier = tile, shape = RoundedCornerShape(14.dp), color = colors.surfaceContainer,
                                contentColor = colors.onSurface
                            ) {
                                Column(Modifier.fillMaxWidth().padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(option.icon, null, Modifier.size(19.dp))
                                        Text(desktopText(option.title), Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp), tint = onSurfaceVariant)
                                    }
                                    Text(desktopText(option.hint), style = MaterialTheme.typography.bodySmall,
                                        color = onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices(Modifier.fillMaxWidth())
                    } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        choices(Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(12.dp))
                LosslessTutorial(
                    expanded = showTutorial,
                    onToggle = { showTutorial = !showTutorial },
                    onGetKey = { openSourceUrl(LosslessSourceGuide.MUZO_PORTAL_URL) },
                    onPasteKey = { openAddDialog(null, LosslessSourceKind.MUZO_DIRECT) }
                )
                HorizontalDivider(Modifier.padding(vertical = 20.dp), color = colors.onSurface.copy(alpha = .12f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.VerifiedUser, null, Modifier.size(18.dp), tint = onSurfaceVariant)
                    Text(desktopText("If FLAC is unavailable, Auralis tries JioSaavn at 320 kbps, then YouTube Music."),
                        color = onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (showAddDialog) {
        DesktopAddOrEditLosslessSourceDialog(
            initial = editingSource,
            defaultKind = defaultDialogKind,
            onOpenUrl = openSourceUrl,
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
internal fun LosslessTutorial(
    expanded: Boolean,
    onToggle: () -> Unit,
    onGetKey: () -> Unit,
    onPasteKey: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(220), label = "Tutorial arrow")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 14.dp).heightIn(min = 50.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.MenuBook, null, Modifier.size(19.dp))
            Text(desktopText("FLAC setup tutorial"), Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(desktopText("3 steps"), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Icon(Icons.Default.ExpandMore, desktopText(if (expanded) "Collapse" else "Expand"),
                Modifier.size(20.dp).graphicsLayer { rotationZ = rotation })
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HorizontalDivider(color = colors.onSurface.copy(alpha = .1f))
                TutorialStep("1", "Choose a source",
                    "For Muzo, sign in at data.kouzu.in with Google and copy your key. You can also use a custom URL or your own music server.")
                TutorialStep("2", "Test the connection",
                    "Choose the matching card above, enter your details, then select Test & Save.")
                TutorialStep("3", "Play a song",
                    "Turn on Prefer lossless audio. Auralis tries enabled sources in order. Use the arrows to change their priority.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onGetKey, contentPadding = PaddingValues(horizontal = 14.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.onSurface.copy(alpha = .12f),
                            contentColor = colors.onSurface)) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(desktopText("Get Muzo key"))
                    }
                    TextButton(onClick = onPasteKey) { Text(desktopText("Paste key"), color = colors.onSurface) }
                }
            }
        }
    }
}

@Composable
private fun TutorialStep(number: String, title: String, detail: String) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(24.dp).background(colors.onSurface.copy(alpha = .12f), CircleShape),
            contentAlignment = Alignment.Center) {
            Text(number, style = MaterialTheme.typography.labelMedium)
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(desktopText(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(desktopText(detail), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

private data class SourceOption(val kind: LosslessSourceKind, val title: String, val icon: ImageVector, val hint: String)

private val sourceOptions = listOf(
    SourceOption(LosslessSourceKind.MUZO_DIRECT, "Muzo key", Icons.Default.VpnKey, "Get a key or use your own"),
    SourceOption(LosslessSourceKind.CUSTOM_HTTP, "Custom URL", Icons.Default.Link, "Connect a streaming link"),
    SourceOption(LosslessSourceKind.OPENSUBSONIC, "Music server", Icons.Default.Dns, "Jellyfin or Navidrome")
)

private class SourceDraft(source: LosslessSourceConfig?) {
    var name by mutableStateOf(source?.name.orEmpty())
    var baseUrl by mutableStateOf(source?.baseUrl.orEmpty())
    var username by mutableStateOf(source?.username.orEmpty())
    var apiKey by mutableStateOf(source?.apiKey.orEmpty())
    var needsKey by mutableStateOf(!source?.apiKey.isNullOrBlank())
}

@Composable
internal fun SourceTabs(kind: LosslessSourceKind, enabled: Boolean, onSelect: (LosslessSourceKind) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val position by animateFloatAsState(sourceOptions.indexOfFirst { it.kind == kind }.toFloat(),
        tween(280), label = "Source tab position")
    val shape = RoundedCornerShape(11.dp)
    Box(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .24f), RoundedCornerShape(15.dp))
        .padding(4.dp).selectableGroup()) {
        Box(Modifier.fillMaxWidth(1f / sourceOptions.size).height(40.dp)
            .graphicsLayer { translationX = position * size.width }
            .background(ink.copy(alpha = .22f), shape))
        Row(Modifier.fillMaxWidth()) {
            sourceOptions.forEach { option ->
                val selected = option.kind == kind
                val color by animateColorAsState(if (selected) ink else ink.copy(alpha = .68f),
                    tween(180), label = "Source label")
                Row(Modifier.weight(1f).height(40.dp).clip(shape)
                    .selectable(selected, enabled = enabled, role = Role.Tab) { if (!selected) onSelect(option.kind) },
                    horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(option.icon, null, Modifier.size(16.dp), tint = color)
                    Text(desktopText(option.title), color = color, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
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
    val secondaryText = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f)

    var kind by remember(initial, defaultKind) { mutableStateOf(initial?.kind ?: defaultKind) }
    val drafts = remember(initial) {
        sourceOptions.associate { option -> option.kind to SourceDraft(initial?.takeIf { it.kind == option.kind }) }
    }
    val draft = drafts.getValue(kind)
    val ink = MaterialTheme.colorScheme.onSurface
    var direction by remember { mutableStateOf(1f) }
    var showSecret by remember(kind) { mutableStateOf(false) }
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<SourceTestResult?>(null) }

    SettingsPickerSheet(
        title = desktopText(if (initial == null) "Add a lossless source" else "Edit lossless source"),
        onDismiss = onDismiss,
        sheetWidth = 524.dp
    ) {
        Column(Modifier.padding(horizontal = 8.dp)) {
            SourceTabs(kind, !isTesting) { next ->
                direction = if (sourceOptions.indexOfFirst { it.kind == next } >
                    sourceOptions.indexOfFirst { it.kind == kind }) 1f else -1f
                kind = next
                testStatus = null
            }
        }
        Column(
            Modifier.weight(1f, fill = false).padding(horizontal = 8.dp)
                .animateContentSize(tween(250)).desktopVerticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            key(kind) {
                val progress = remember { Animatable(0f) }
                LaunchedEffect(Unit) { progress.animateTo(1f, tween(260)) }
                Column(Modifier.fillMaxWidth().graphicsLayer {
                    alpha = progress.value
                    translationX = direction * 22.dp.toPx() * (1f - progress.value)
                }.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    LosslessGlassField(
                        label = desktopText("Source name (optional)"),
                        icon = Icons.AutoMirrored.Filled.Label,
                        value = draft.name,
                        onValueChange = { draft.name = it },
                        placeholder = when (kind) {
                            LosslessSourceKind.MUZO_DIRECT -> "Muzo Data FLAC"
                            LosslessSourceKind.OPENSUBSONIC -> "My music server"
                            LosslessSourceKind.CUSTOM_HTTP -> "My custom source"
                        },
                        enabled = !isTesting
                    )
                    if (kind != LosslessSourceKind.MUZO_DIRECT) {
                        val server = kind == LosslessSourceKind.OPENSUBSONIC
                        LosslessGlassField(
                            label = desktopText(if (server) "Server URL" else "Source URL"),
                            icon = if (server) Icons.Default.Dns else Icons.Default.Link,
                            value = draft.baseUrl,
                            onValueChange = { draft.baseUrl = it; testStatus = null },
                            placeholder = if (server) "https://music.example.com" else "https://stream.example.com",
                            enabled = !isTesting
                        )
                    }
                    if (kind == LosslessSourceKind.CUSTOM_HTTP) {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !isTesting) { draft.needsKey = !draft.needsKey; testStatus = null }
                            .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(desktopText("Use an API key or token"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = draft.needsKey, onCheckedChange = { draft.needsKey = it; testStatus = null },
                                enabled = !isTesting)
                        }
                    }
                    if (kind != LosslessSourceKind.CUSTOM_HTTP || draft.needsKey) {
                        val server = kind == LosslessSourceKind.OPENSUBSONIC
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (server) LosslessGlassField(
                                label = desktopText("Username"), icon = Icons.Default.Person,
                                value = draft.username, onValueChange = { draft.username = it; testStatus = null },
                                placeholder = desktopText("Username"), enabled = !isTesting, modifier = Modifier.weight(1f)
                            )
                            LosslessGlassField(
                                label = desktopText(when (kind) {
                                    LosslessSourceKind.MUZO_DIRECT -> "Muzo API key"
                                    LosslessSourceKind.OPENSUBSONIC -> "Password"
                                    LosslessSourceKind.CUSTOM_HTTP -> "API key or token"
                                }),
                                icon = if (server) Icons.Default.Lock else Icons.Default.VpnKey,
                                value = draft.apiKey, onValueChange = { draft.apiKey = it; testStatus = null },
                                placeholder = desktopText(if (server) "Password" else "Paste your key"),
                                enabled = !isTesting, secretVisible = showSecret,
                                onToggleSecret = { showSecret = !showSecret }, modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    if (kind == LosslessSourceKind.MUZO_DIRECT) {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenUrl(LosslessSourceGuide.MUZO_PORTAL_URL) }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(desktopText("Get a free key from data.kouzu.in"), color = ink,
                                style = MaterialTheme.typography.labelLarge)
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(16.dp), tint = secondaryText)
                        }
                    }
                }
            }
            when (val result = testStatus) {
                is SourceTestResult.Success -> Text(result.message, color = Color(0xFF22C55E), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                is SourceTestResult.Failure -> Text(result.reason, color = MaterialTheme.colorScheme.error, fontSize = 12.5.sp)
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
            val canSubmit = if (kind == LosslessSourceKind.MUZO_DIRECT) draft.apiKey.isNotBlank() else draft.baseUrl.isNotBlank()
            Button(
                enabled = !isTesting && canSubmit,
                onClick = {
                    isTesting = true
                    val candidate = LosslessSourceConfig(
                        id = initial?.id ?: "",
                        name = draft.name.trim().ifBlank {
                            when (kind) {
                                LosslessSourceKind.MUZO_DIRECT -> "Muzo Data FLAC"
                                LosslessSourceKind.OPENSUBSONIC -> "My Music Server"
                                LosslessSourceKind.CUSTOM_HTTP -> "Lossless Source"
                            }
                        },
                        kind = kind,
                        baseUrl = if (kind == LosslessSourceKind.MUZO_DIRECT) LosslessSourceGuide.MUZO_PORTAL_URL else draft.baseUrl,
                        apiKey = if (kind == LosslessSourceKind.MUZO_DIRECT || kind == LosslessSourceKind.OPENSUBSONIC || draft.needsKey) draft.apiKey else "",
                        username = if (kind == LosslessSourceKind.OPENSUBSONIC) draft.username else "",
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
                    containerColor = ink,
                    contentColor = MaterialTheme.colorScheme.surface,
                    disabledContainerColor = ink.copy(alpha = .12f),
                    disabledContentColor = ink.copy(alpha = .54f)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(44.dp).widthIn(min = 142.dp)
            ) {
                Text(desktopText(if (isTesting) "Testing..." else "Test & Save"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LosslessGlassField(
    label: String,
    icon: ImageVector,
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
    val textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .78f), style = MaterialTheme.typography.labelMedium)
        BasicTextField(
            value, onValueChange,
            Modifier.fillMaxWidth().reportTypingFocus().semantics { contentDescription = label },
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
            visualTransformation = if (secretVisible) VisualTransformation.None else PasswordVisualTransformation(),
            interactionSource = interaction,
            decorationBox = { innerField ->
                Row(
                    Modifier.heightIn(min = 46.dp)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (focused) .16f else .095f), shape)
                        .then(if (focused) Modifier.border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .5f), shape) else Modifier)
                        .padding(start = 14.dp, end = if (onToggleSecret == null) 12.dp else 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .70f))
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(placeholder, style = textStyle, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .52f), maxLines = 1)
                        }
                        innerField()
                    }
                    if (onToggleSecret != null) {
                        IconButton(onClick = onToggleSecret, enabled = enabled, modifier = Modifier.size(40.dp)) {
                            Icon(
                                if (secretVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                desktopText(if (secretVisible) "Hide secret" else "Show secret"),
                                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f)
                            )
                        }
                    }
                }
            }
        )
    }
}

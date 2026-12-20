package com.auralis.music.ui.screens

import com.auralis.music.ui.theme.DesktopDialogColors
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.auralis.music.ui.theme.LocalReducedMotion
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.ui.components.DesktopDialogField
import com.auralis.music.ui.components.dialogTabIndicator
import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.components.LocalPlatformActions
import com.auralis.music.ui.components.clickable
import com.auralis.music.ui.components.toggleable
import com.auralis.music.ui.library.LocalImportSyncChoice
import com.auralis.music.ui.profile.SpotifyLogoIcon

private val ImportAccent = DesktopDialogColors.scheme.primary
private val ImportMuted = DesktopDialogColors.scheme.onSurfaceVariant
private val Ink = DesktopDialogColors.scheme.onPrimary
private val Hairline = Color.White.copy(alpha = .10f)

internal enum class ImportService(val title: String, val brand: Color) {
    YouTube("YouTube Music", Color(0xFFFF334B)),
    Spotify("Spotify", Color(0xFF1ED760))
}

@Composable
internal fun ServiceLogo(service: ImportService, modifier: Modifier) {
    if (service == ImportService.Spotify) SpotifyLogoIcon(modifier)
    else Box(modifier.background(Color(0xFFFF0033), CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize(.72f)) {
            drawCircle(Color.White, radius = size.minDimension * .46f, style = Stroke(size.minDimension * .055f))
        }
        Icon(Icons.Default.PlayArrow, null, Modifier.fillMaxSize(.50f), tint = Color.White)
    }
}

@Composable
internal fun ImportHeaderTabs(byLink: Boolean, onChange: (Boolean) -> Unit, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Import playlists", Modifier.weight(1f), fontSize = 23.sp, lineHeight = 30.sp,
            fontWeight = FontWeight.Bold, letterSpacing = (-.45).sp)
        IconButton(onDismiss, Modifier.size(32.dp).background(Color.White.copy(alpha = .08f), CircleShape)) {
            Icon(Icons.Default.Close, "Close", Modifier.size(18.dp))
        }
    }
    Row(Modifier.fillMaxWidth().selectableGroup().clip(RoundedCornerShape(14.dp))
        .background(Color.Black.copy(alpha = .27f)).border(1.dp, Hairline, RoundedCornerShape(14.dp)).padding(4.dp).dialogTabIndicator(byLink)) {
        listOf("Accounts", "By link").forEachIndexed { index, label ->
            val link = index == 1
            val active = link == byLink
            val color by animateColorAsState(if (active) Color.White else ImportMuted,
                tween(if (LocalReducedMotion.current) 0 else 180), label = "importTabColor")
            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                .semantics { selected = active }.clickable(role = Role.Tab) { onChange(link) }
                .heightIn(min = 38.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(if (link) Icons.Default.Link else Icons.Default.AccountCircle, null, Modifier.size(18.dp), tint = color)
                Spacer(Modifier.width(7.dp))
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = color)
            }
        }
    }
}

@Composable
internal fun ImportServiceCard(
    service: ImportService, connected: Boolean, label: String, count: Int?, loading: Boolean,
    busy: Boolean, message: String?, onOpen: () -> Unit, onRetry: () -> Unit,
    onDisconnect: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(17.dp)
    val failed = connected && !loading && count == null
    val enabled = !busy && !loading
    val action = when {
        busy -> "Importing…"
        loading -> "Loading…"
        !connected -> "Connect"
        failed || count == 0 -> "Refresh"
        else -> "Choose playlists"
    }
    val status = when {
        !connected -> "Not connected"
        service == ImportService.Spotify && label.startsWith("Spotify · ") ->
            label.removePrefix("Spotify · ").substringBefore(" · ").substringBefore(":").trim()
        else -> label
    }
    var confirming by remember(connected) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(shape)
        .background(Brush.horizontalGradient(listOf(service.brand.copy(alpha = .13f), Color.White.copy(alpha = .045f))))
        .border(1.dp, Hairline, shape).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ServiceLogo(service, Modifier.size(38.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                Text(service.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (connected) {
                        Box(Modifier.size(6.dp).background(Color(0xFF6EE4AB), CircleShape))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (connected) "Connected" + if (status.isBlank()) "" else " · $status" else status,
                        fontSize = 12.sp, lineHeight = 18.sp, color = ImportMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (connected && onDisconnect != null && !busy) {
                IconButton({ confirming = !confirming }, Modifier.size(32.dp)) {
                    Icon(Icons.Default.LinkOff, "Disconnect Spotify", Modifier.size(18.dp), tint = ImportMuted)
                }
            }
        }
        if (confirming && onDisconnect != null && !busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Disconnect Spotify?", Modifier.weight(1f), fontSize = 13.sp)
                TextButton({ confirming = false }) { Text("Cancel", color = ImportMuted) }
                TextButton(onDisconnect) { Text("Disconnect", color = Color(0xFFFFA2AA)) }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val detail = when {
                    !connected -> if (service == ImportService.Spotify) "Playlists and Liked Songs" else "Playlists and Liked Music"
                    loading -> "Finding playlists…"
                    failed -> "Couldn't load playlists"
                    count == 0 -> "No playlists found"
                    count == 1 -> "1 playlist available"
                    else -> "$count playlists available"
                }
                Text(detail, Modifier.weight(1f).padding(end = 8.dp), fontSize = 13.sp, lineHeight = 18.sp, color = ImportMuted)
                Row(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = if (enabled) .13f else .05f))
                    .clickable(enabled, onClickLabel = "$action · ${service.title}", role = Role.Button,
                        onClick = if (failed || count == 0 && connected) onRetry else onOpen)
                    .padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(action, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
                    Spacer(Modifier.width(6.dp))
                    if (!enabled) CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                    else Icon(if (failed || count == 0 && connected) Icons.Default.Refresh else Icons.Default.ChevronRight,
                        null, Modifier.size(16.dp))
                }
            }
        }
        message?.let { Text(it, color = ImportMuted, fontSize = 13.sp, lineHeight = 18.sp) }
    }
}

@Composable
internal fun ImportSyncFooter() {
    val choice = LocalImportSyncChoice.current ?: return
    HorizontalDivider(color = Hairline)
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .toggleable(choice.enabled, role = Role.Switch) {
                choice.enabled = it
                choice.changed(it)
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Sync, null, Modifier.size(21.dp), tint = ImportAccent)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text("Keep playlists in sync", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("Update both Auralis and the original playlist.", color = ImportMuted, fontSize = 12.sp, lineHeight = 18.sp)
        }
        Switch(choice.enabled, null, colors = SwitchDefaults.colors(checkedTrackColor = ImportAccent,
            checkedThumbColor = Ink, uncheckedTrackColor = Color.White.copy(alpha = .10f),
            uncheckedThumbColor = ImportMuted, uncheckedBorderColor = Color.White.copy(alpha = .20f)))
    }
}

@Composable
internal fun ImportLinkPanel(
    service: ImportService, onService: (ImportService) -> Unit, text: String, onText: (String) -> Unit,
    busy: Boolean, message: String?, onImport: (String) -> Unit
) {
    val platform = LocalPlatformActions.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.selectableGroup().dialogTabIndicator(service == ImportService.Spotify, gap = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImportService.entries.forEach { item ->
                val active = service == item
                val shape = RoundedCornerShape(12.dp)
                Row(Modifier.weight(1f).clip(shape).border(1.dp, Hairline, shape)
                    .semantics { selected = active }.clickable(role = Role.RadioButton) { onService(item) }
                    .padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    ServiceLogo(item, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
        DesktopDialogField(
            label = "Playlist link", value = text, onChange = onText, icon = Icons.Default.Link,
            enabled = !busy, centerPlaceholder = true, placeholder = if (service == ImportService.Spotify)
                "open.spotify.com/playlist/..." else "music.youtube.com/playlist?list=..."
        ) {
            if (text.isNotEmpty()) IconButton({ onText("") }, Modifier.size(32.dp), enabled = !busy) {
                Icon(Icons.Default.Close, "Clear", Modifier.size(17.dp), tint = ImportMuted)
            }
            IconButton({ platform.readClipboardText()?.let { onText(it.trim()) } }, Modifier.size(38.dp), enabled = !busy) {
                Icon(Icons.Default.ContentPaste, "Paste", Modifier.size(18.dp), tint = ImportAccent)
            }
        }
        Text("Use a public playlist link. For private playlists, choose Accounts.", color = ImportMuted, fontSize = 13.sp, lineHeight = 18.sp)
        Button({ onImport(text.trim()) }, Modifier.fillMaxWidth().height(44.dp), enabled = !busy && text.isNotBlank(),
            shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = ImportAccent,
                contentColor = Ink, disabledContainerColor = Color.White.copy(alpha = .10f), disabledContentColor = ImportMuted)) {
            Text(if (busy) "Importing…" else "Import playlist", fontWeight = FontWeight.SemiBold)
        }
        message?.let { Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = ImportMuted) }
    }
}

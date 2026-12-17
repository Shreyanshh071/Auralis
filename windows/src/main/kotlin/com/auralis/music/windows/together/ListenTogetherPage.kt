package com.auralis.music.windows.together

import com.auralis.music.ui.theme.DesktopDialogColors
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import com.auralis.music.ui.theme.LocalReducedMotion
import com.auralis.music.ui.i18n.desktopText

import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.components.Button
import com.auralis.music.ui.components.TextButton
import com.auralis.music.ui.components.OutlinedButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.outlined.PersonOutline
import com.auralis.music.ui.components.DialogTabBody
import com.auralis.music.ui.components.DesktopDialogField
import com.auralis.music.ui.components.dialogTabIndicator
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Headphones
import com.auralis.music.ui.components.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VerifiedUser
import com.auralis.music.ui.components.clickable
import com.auralis.music.windows.home.HomeArtwork
import com.auralis.music.windows.LocalBackgroundGlassSource
import com.auralis.music.windows.notificationPillGlass
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.auralis.music.data.sync.RoomSettings
import com.auralis.music.domain.model.Track

private val RoomAccent = DesktopDialogColors.scheme.primary
private val RoomInk = DesktopDialogColors.scheme.onPrimary
private val RoomMuted = DesktopDialogColors.scheme.onSurfaceVariant
private val RoomBorder = Color.White.copy(alpha = .10f)

@Composable
internal fun ListenTogetherDialog(
    controller: DesktopTogether,
    defaultName: String? = null,
    visible: Boolean = true,
    onExitComplete: () -> Unit = {},
    onDismiss: () -> Unit
) {
    com.auralis.music.windows.GlassDialog(onDismiss, visible = visible, onExitComplete = onExitComplete) {
        ListenTogetherPage(controller, onDismiss, defaultName)
    }
}

/** Compact content is also used by the development screen renderer. */
@Composable
fun ListenTogetherPage(controller: DesktopTogether, onBack: () -> Unit, defaultName: String? = null) {
    val state by controller.state.collectAsState()
    ListenTogetherContent(state, onBack, controller::create, controller::join,
        onDecide = controller::decide, onLeave = controller::leave, defaultName = defaultName,
        onSettings = controller::updateHostSettings, onRequest = controller::decideRequest)
}

@Composable
internal fun ListenTogetherContent(
    state: DesktopTogether.State, onDismiss: () -> Unit,
    onCreate: (String) -> Unit = {}, onJoin: (String, String) -> Unit = { _, _ -> },
    onDecide: (DesktopTogether.Recommendation, Boolean) -> Unit = { _, _ -> }, onLeave: () -> Unit = {},
    defaultName: String? = null,
    onSettings: (RoomSettings) -> Unit = {},
    onRequest: (DesktopTogether.SongRequest, Boolean) -> Unit = { _, _ -> }
) {
    var host by rememberSaveable { mutableStateOf(false) }
    val suggestedName = defaultName?.trim()?.takeIf { it.isNotEmpty() }?.take(80) ?: "Listener"
    var name by rememberSaveable { mutableStateOf(suggestedName) }
    var nameEdited by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(suggestedName) { if (!nameEdited) name = suggestedName }
    var code by rememberSaveable { mutableStateOf("") }
    val ready = !state.busy && (host || code.length == 6)
    val submit = { if (ready) { if (host) onCreate(name) else onJoin(code, name) } }
    MaterialTheme(colorScheme = DesktopDialogColors.scheme) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(
                Modifier.fillMaxWidth().background(DesktopDialogColors.backdrop).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TogetherHeader(onDismiss)
                if (state.code.isEmpty()) {
                    val tabsShape = RoundedCornerShape(14.dp)
                    Row(Modifier.fillMaxWidth().selectableGroup().clip(tabsShape)
                        .background(Color.Black.copy(alpha = .27f)).border(1.dp, RoomBorder, tabsShape).padding(4.dp).dialogTabIndicator(host)) {
                        TogetherTab("Join", Icons.Outlined.Key, !host, !state.busy, Modifier.weight(1f)) { host = false }
                        TogetherTab("Host", Icons.Outlined.Radio, host, !state.busy, Modifier.weight(1f)) { host = true }
                    }
                    DesktopDialogField(desktopText("Your name"), name, {
                        name = it.take(80)
                        nameEdited = true
                    }, Icons.Outlined.PersonOutline, enabled = !state.busy,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
                    DialogTabBody(host) {
                        if (host) {
                            RoomRuleControls(state.settings, !state.busy, onSettings)
                        } else {
                            val clipboard = LocalClipboardManager.current
                            val updateCode = { value: String ->
                                code = value.uppercase(java.util.Locale.ROOT).filter(Char::isLetterOrDigit).take(6)
                            }
                            DesktopDialogField(
                                desktopText("Room code"), code, updateCode, Icons.Outlined.Key,
                                enabled = !state.busy, placeholder = desktopText("Enter the six-character code"),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = FontFamily.Monospace, letterSpacing = 4.sp, fontWeight = FontWeight.SemiBold
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { submit() })
                            ) {
                                IconButton({ clipboard.getText()?.text?.let(updateCode) }, Modifier.size(38.dp), enabled = !state.busy) {
                                    Icon(Icons.Outlined.ContentPaste, desktopText("Paste"), Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    state.message?.let { RoomMessage(it) }
                    Button(onClick = submit, enabled = ready, modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(
                            disabledContainerColor = Color.White.copy(alpha = .09f), disabledContentColor = RoomMuted)) {
                        if (state.busy) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = RoomAccent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(desktopText(if (host) "Create room" else "Join room"), fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    state.message?.let { RoomMessage(it) }
                    RoomStatusCard(state)
                    if (state.waitingForGuests) Text(desktopText("Waiting for listeners to load the song…"), style = MaterialTheme.typography.bodySmall)
                    if (state.poorConnection) Text(desktopText("Your connection is slow. Playback may take longer to catch up."), style = MaterialTheme.typography.bodySmall)
                    if (state.closingAtMs != null) Text(desktopText("This room will close soon because ") +
                        if (state.closingReason == "empty") "no guests are connected." else "playback has been idle.", style = MaterialTheme.typography.bodySmall)
                    if (state.host) RoomRuleControls(state.settings, !state.busy, onSettings)
                    else GuestPermissionsCard(state.settings)
                    if (state.host && state.settings.requireApproval) {
                        val recommendations = state.recommendations.filter { it.status == "pending" }
                        val requests = state.requests.filter { it.command != null }
                        if (recommendations.isNotEmpty() || requests.isNotEmpty()) RoomSection("Song requests") {
                            recommendations.forEach { rec ->
                                RoomRequestRow(rec.track, rec.name, { onDecide(rec, true) }, { onDecide(rec, false) })
                            }
                            requests.forEach { request ->
                                RoomRequestRow(request.track, request.name, { onRequest(request, true) }, { onRequest(request, false) })
                            }
                        }
                    }
                    ConnectedListenersCard(state)
                    Text(desktopText("Use Search, Library and song menus to choose music for the room."),
                        style = MaterialTheme.typography.bodySmall, color = RoomMuted)
                    OutlinedButton(onLeave, Modifier.fillMaxWidth().height(48.dp), enabled = !state.busy,
                        shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF8A91).copy(alpha = .6f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFF8A91))) {
                        Text(desktopText(if (state.host) "End broadcast session" else "Leave room"), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TogetherHeader(onDismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(
            Brush.linearGradient(listOf(RoomAccent.copy(alpha = .16f), RoomAccent.copy(alpha = .05f)))),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Headphones, null, Modifier.size(24.dp), tint = RoomAccent)
        }
        Column(Modifier.weight(1f)) {
            Text(desktopText("Listen Together"), fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
            Text(desktopText("Play the same music, at the same time, with friends."),
                style = MaterialTheme.typography.bodySmall, color = RoomMuted)
        }
        IconButton(onDismiss, Modifier.size(32.dp).background(Color.White.copy(alpha = .08f), CircleShape)) {
            Icon(Icons.Outlined.Close, desktopText("Close Listen Together"), Modifier.size(18.dp))
        }
    }
}

@Composable
private fun TogetherTab(label: String, icon: ImageVector, selectedTab: Boolean, enabled: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    val color by animateColorAsState(if (selectedTab) Color.White else RoomMuted,
        tween(if (LocalReducedMotion.current) 0 else 180), label = "togetherTabColor")
    Row(modifier.clip(RoundedCornerShape(10.dp))
        .semantics { selected = selectedTab }.clickable(enabled, role = Role.Tab, onClick = onClick)
        .heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(17.dp), tint = color)
        Spacer(Modifier.width(7.dp))
        Text(desktopText(label), color = color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun RoomMessage(message: String) {
    Text(message, Modifier.fillMaxWidth()
        .notificationPillGlass(source = LocalBackgroundGlassSource.current)
        .padding(horizontal = 14.dp, vertical = 9.dp), color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun RoomSection(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val foreground = LocalContentColor.current
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xFF202020).copy(alpha = .50f))
        .border(1.dp, foreground.copy(alpha = .12f), shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (title != null) Text(desktopText(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun RoomStatusCard(state: DesktopTogether.State) {
    val primary = MaterialTheme.colorScheme.primary
    val foreground = LocalContentColor.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    RoomSection {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.Radio, null, Modifier.size(16.dp), tint = primary)
                Text(desktopText(if (state.host) "BROADCASTING AS HOST" else "SYNCED WITH HOST"),
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = primary)
            }
            Row(Modifier.clip(RoundedCornerShape(14.dp)).background(primary.copy(alpha = .12f))
                .border(1.dp, primary.copy(alpha = .55f), RoundedCornerShape(14.dp))
                .clickable { clipboard.setText(androidx.compose.ui.text.AnnotatedString(state.code)) }
                .padding(horizontal = 22.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.code, fontSize = 28.sp, letterSpacing = 4.sp, fontWeight = FontWeight.Black, color = primary)
                Icon(Icons.Outlined.ContentCopy, desktopText("Copy room code"), Modifier.size(20.dp), tint = primary)
            }
            Text(desktopText("Click the code to copy and invite friends"), style = MaterialTheme.typography.labelSmall,
                color = foreground.copy(alpha = .65f))
        }
        val track = state.currentTrack ?: state.track.takeIf { it.isNotBlank() }?.let { Track("room-current", it, "") }
        if (track != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(primary.copy(alpha = .08f)).padding(10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeArtwork(track.thumbnail, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)), track.id, track.title)
            Column(Modifier.weight(1f)) {
                Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.artist.isNotBlank()) Text(track.artist, style = MaterialTheme.typography.bodySmall,
                    color = foreground.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            com.auralis.music.ui.components.EqualizerBars(state.isPlaying, Modifier.size(18.dp), primary)
        } else Text(desktopText("Play a song to share it with everyone."), style = MaterialTheme.typography.bodySmall,
            color = foreground.copy(alpha = .65f))
    }
}

@Composable
private fun RoomRuleControls(settings: RoomSettings, enabled: Boolean, onChange: (RoomSettings) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(desktopText("Room rules"), color = RoomMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = .045f))) {
            RoomRule(Icons.AutoMirrored.Outlined.PlaylistAdd, "Guests can add songs",
                settings.guestsCanAddSongs, enabled) { onChange(settings.copy(guestsCanAddSongs = it)) }
            RoomRule(Icons.Outlined.TouchApp, "Guests can control playback",
                settings.guestsCanControlPlayback, enabled, "Play, pause and seek for everyone") {
                onChange(settings.copy(guestsCanControlPlayback = it))
            }
            RoomRule(Icons.Outlined.PlayArrow, "Guests can play songs",
                settings.guestsCanPlaySongs, enabled, "Choose songs and skip next/previous") {
                onChange(settings.copy(guestsCanPlaySongs = it))
            }
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = RoomBorder)
            RoomRule(Icons.Outlined.VerifiedUser, "Require approval",
                settings.requireApproval, enabled, "The host approves song requests") {
                onChange(settings.copy(requireApproval = it))
            }
        }
    }
}

@Composable
private fun RoomRule(icon: ImageVector, title: String, checked: Boolean, enabled: Boolean,
    detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (checked) Color.White else RoomMuted)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(desktopText(title), fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
            if (detail != null) Text(desktopText(detail), fontSize = 12.sp, lineHeight = 16.sp, color = RoomMuted)
        }
        Switch(checked, null, enabled = enabled, colors = SwitchDefaults.colors(
            checkedTrackColor = RoomAccent, checkedThumbColor = RoomInk,
            uncheckedTrackColor = Color.White.copy(alpha = .14f), uncheckedThumbColor = RoomMuted,
            uncheckedBorderColor = Color.Transparent))
    }
}

@Composable
private fun GuestPermissionsCard(settings: RoomSettings) {
    RoomSection("Room permissions") {
        Text(when {
            settings.requireApproval -> "You can request songs to add or play. The host approves each request."
            settings.guestsCanAddSongs -> "You can add songs and manage the room queue."
            else -> "Only the host can add songs and manage the room queue."
        }, style = MaterialTheme.typography.bodySmall)
        if (settings.guestsCanControlPlayback) Text(desktopText("You can play, pause and seek for everyone."), style = MaterialTheme.typography.bodySmall)
        if (settings.guestsCanPlaySongs && !settings.requireApproval) Text(desktopText("You can choose songs and skip for everyone."), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ConnectedListenersCard(state: DesktopTogether.State) {
    val primary = MaterialTheme.colorScheme.primary
    val foreground = LocalContentColor.current
    val members = state.memberDetails.ifEmpty { state.members.mapIndexed { index, name ->
        com.auralis.music.data.sync.RoomMember("preview-$index", name,
            name == state.hostName || (state.hostName.isBlank() && state.host && index == 0), 0L)
    } }
    RoomSection("Connected listeners (${members.size})") {
        Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            members.forEach { member ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(primary.copy(alpha = .08f))
                    .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(primary.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                        Text(member.name.take(1).uppercase(), color = primary, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(member.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (member.hasSlowConnection) Text(desktopText("Slow connection"), style = MaterialTheme.typography.bodySmall,
                            color = foreground.copy(alpha = .65f))
                    }
                    if (member.isHost) Text(desktopText("HOST"), color = primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun RoomRequestRow(track: Track, name: String, onApprove: () -> Unit, onDecline: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HomeArtwork(track.thumbnail, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)), track.id)
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text("${track.artist} · $name", style = MaterialTheme.typography.bodySmall,
                color = LocalContentColor.current.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onApprove) { Text(desktopText("Approve")) }
        TextButton(onDecline) { Text(desktopText("Decline")) }
    }
}

package com.auralis.music.windows.settings

import androidx.compose.foundation.clickable as foundationClickable
import com.auralis.music.ui.components.clickable

import com.auralis.music.windows.player.desktopVerticalScroll

import com.auralis.music.ui.components.GlassAlertDialog
import com.auralis.music.ui.components.reportTypingFocus

import androidx.compose.animation.animateColorAsState

import com.auralis.music.ui.i18n.desktopText

import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import com.auralis.music.windows.PageHost
import com.auralis.music.windows.PageMotion
import com.auralis.music.windows.notifyFirstOverlayDraw
import com.auralis.music.windows.rememberOverlayMotion
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.auralis.music.data.datastore.SettingsStores
import com.auralis.music.domain.model.*
import com.auralis.music.domain.repository.HistoryRepository
import com.auralis.music.domain.repository.SearchRepository
import com.auralis.music.windows.discord.*
import com.auralis.music.windows.recordPopupGlass
import com.auralis.music.windows.LocalBackgroundGlassSource
import com.auralis.music.windows.player.LocalArtworkBackdrop
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.*

private val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

internal enum class SettingsTab(val englishLabel: String, private val englishHint: String, val icon: ImageVector, val keywords: String) {
    GENERAL("General", if (isMac) "Language, activity and macOS integration" else "Language, activity and Windows integration", Icons.Outlined.Tune, "tray song notifications startup login title bar"),
    APPEARANCE("Appearance", "Theme, typography and player presentation", Icons.Outlined.Palette, "zoom font accent colour color artwork animation covers roundness"),
    PLAYBACK("Playback", "Audio, queue behaviour and lyrics", Icons.Outlined.Headphones, "quality normalize volume crossfade speed autoplay shuffle video"),
    HOTKEYS("Global hotkeys", "Control Auralis while another app is in front", Icons.Outlined.Keyboard, "keyboard shortcuts bindings"),
    DISCORD("Discord", "Your Rich Presence card and live preview", Icons.Outlined.ChatBubbleOutline, "activity status clickable progress"),
    DATA("Data & storage", "Network, downloads, backups and caches", Icons.Outlined.Storage, "proxy folder cache downloads backup restore export import"),
    UPDATES("Updates", "Check for updates", Icons.Outlined.SystemUpdateAlt, "version release patch notes"),
    ABOUT("About", "Version, updates and diagnostics", Icons.Outlined.Info, "credits support logs export"),
    CONTENT("Content & region", "Regional catalogue and lyrics providers", Icons.Outlined.Language, "country language explicit"),
    PRIVACY("Privacy & history", "Control and clear recorded activity", Icons.Outlined.Shield, "clear delete search listening");

    val label: String get() = desktopText(englishLabel)
    val hint: String get() = desktopText(englishHint)
}

/** Tabs whose name or keywords match [query], or that hold a setting matching it. */
internal fun matchingSettingsTabs(query: String): List<SettingsTab> {
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotBlank)
    val holding = searchSettings(query).map { it.tab }.toSet()
    return SettingsTab.entries.filter { tab ->
        val text = "${tab.label} ${tab.hint} ${tab.englishLabel} ${tab.keywords} ${desktopText(tab.keywords)}"
        tab in holding || terms.all { text.contains(it, ignoreCase = true) }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun DesktopSettingsDialog(stores: SettingsStores, history: HistoryRepository? = null, search: SearchRepository? = null,
    hasActiveTrack: Boolean = false, discordControl: Any? = null,
    visible: Boolean = true, onExitComplete: () -> Unit = {}, onDismiss: () -> Unit) {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val position = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset.Zero
        }
    }
    Popup(popupPositionProvider = position, onDismissRequest = { if (visible) onDismiss() },
        properties = PopupProperties(focusable = true)) {
        SettingsPopupOverlay(
            Modifier.size(with(density) { size.width.toDp() }, with(density) { size.height.toDp() }),
            onDismiss = { if (visible) onDismiss() },
            visible = visible,
            onExitComplete = onExitComplete
        ) {
            SettingsWindowContent(stores, history, search, discordControl, onDismiss)
        }
    }
}

/** Wait for a rendered popup frame before starting the entrance transition, and fade/scale smoothly out on close. */
@Composable
internal fun SettingsPopupOverlay(
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    visible: Boolean = true,
    onExitComplete: () -> Unit = {},
    content: @Composable () -> Unit
) {
    com.auralis.music.windows.MacWindowChrome.ModalOverlayEffect()
    val focus = remember { FocusRequester() }
    val opening = rememberOverlayMotion(
        visible = visible,
        enterDurationMs = 260,
        exitDurationMs = 150,
        waitForFirstDraw = true,
        onExitComplete = onExitComplete
    )
    val settingsGlass = com.auralis.music.windows.rememberPopupGlassSource()
    val appGlass = com.auralis.music.windows.LocalPopupGlassSource.current
    val successSnackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showSuccess: (String) -> Unit = remember(scope, successSnackbar) {
        { message -> scope.launch {
            successSnackbar.currentSnackbarData?.dismiss()
            successSnackbar.showSnackbar(com.auralis.music.windows.SuccessSnackbar(message))
        } }
    }
    LaunchedEffect(visible) { if (visible) runCatching { focus.requestFocus() } }
    BoxWithConstraints(modifier.onPreviewKeyEvent {
        if (it.key == Key.Escape) {
            if (visible && it.type == KeyEventType.KeyUp) onDismiss()
            true
        } else false
    }.focusRequester(focus).focusable().notifyFirstOverlayDraw(opening), contentAlignment = Alignment.Center) {
        val scheme = MaterialTheme.colorScheme
        val dark = scheme.surface.luminance() < .5f
        val artwork = LocalArtworkBackdrop.current
        val source = LocalBackgroundGlassSource.current?.takeIf { artwork != null }
        val wash = if (dark) Color.Black.copy(alpha = .37f) else Color.White.copy(alpha = .76f)
        val sidebar = if (dark) Color.Black.copy(alpha = .18f) else Color.White.copy(alpha = .32f)
        DisposableEffect(source) {
            source?.users?.let { it.intValue++ }
            onDispose { source?.users?.let { it.intValue-- } }
        }
        val popupScheme = scheme.copy(
            surface = if (dark) Color(0xFF232528) else Color(0xFFF5F6F7),
            surfaceContainerLow = if (artwork != null) sidebar else if (dark) Color(0xFF1C1E21) else Color(0xFFECEEF1),
            surfaceContainer = scheme.onSurface.copy(alpha = .09f),
            surfaceContainerHigh = if (dark) Color(0xFF34373C) else Color(0xFFE9EBEE),
            surfaceContainerHighest = if (dark) Color(0xFF3D4045) else Color(0xFFE0E3E7),
            onSurface = if (dark) Color(0xFFF1F2F4) else Color(0xFF25282D),
            onSurfaceVariant = if (dark) Color(0xFFBCC0C6) else Color(0xFF555C66),
            outlineVariant = if (dark) Color(0xFF50555D) else Color(0xFFBFC5CD)
        )
        val panelWidth = minOf(1080.dp, (maxWidth - 48.dp).coerceAtLeast(1.dp))
        val panelHeight = minOf(760.dp, (maxHeight - 48.dp).coerceAtLeast(1.dp))
        MaterialTheme(colorScheme = popupScheme) {
        CompositionLocalProvider(
            com.auralis.music.ui.components.LocalActionSuccess provides showSuccess,
            com.auralis.music.ui.components.LocalGlassDialogHost provides { dismiss, dialog -> SettingsOptionPopup(dismiss, content = dialog) },
            com.auralis.music.windows.LocalPopupGlassSource provides settingsGlass,
            LocalScrollbarStyle provides LocalScrollbarStyle.current.copy(
            thickness = 4.dp,
            unhoverColor = popupScheme.onSurface.copy(alpha = .20f),
            hoverColor = popupScheme.onSurface.copy(alpha = .40f)
        )) {
        Box(Modifier.fillMaxSize().recordPopupGlass(settingsGlass), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().drawBehind { drawRect(Color.Black, alpha = .58f * opening.value) }
            .foundationClickable(remember { MutableInteractionSource() }, indication = null) { if (visible) onDismiss() })
        Surface(
            Modifier.size(panelWidth, panelHeight)
                .graphicsLayer {
                    alpha = opening.value
                    scaleX = .90f + .10f * opening.value
                    scaleY = scaleX
                    translationY = 24.dp.toPx() * (1f - opening.value)
                }
                .foundationClickable(remember { MutableInteractionSource() }, indication = null, onClick = {}),
            shape = MaterialTheme.shapes.large,
            color = popupScheme.surface,
            contentColor = popupScheme.onSurface,
            border = BorderStroke(1.dp, popupScheme.outlineVariant.copy(alpha = .55f)),
            shadowElevation = 24.dp
        ) {
            if (artwork == null) content() else {
                var origin by remember { mutableStateOf(Offset.Zero) }
                // Sample only the app background at the panel's window coordinates.
                Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }
                    .drawBehind {
                        if (source != null && source.ready.value && source.frame.longValue > 0L) {
                            val offset = source.origin - origin
                            translate(offset.x, offset.y) { drawLayer(source.layer) }
                        } else {
                            val palette = artwork.palette
                            drawRect(androidx.compose.ui.graphics.Brush.linearGradient(
                                listOf(palette.primary, palette.secondary, palette.tertiary)))
                        }
                        drawRect(wash)
                    }) { content() }
            }
        }
        }
        com.auralis.music.windows.DesktopNotificationPillHost(successSnackbar,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp), underlay = appGlass)
        }
        }
    }
}

@Composable
internal fun SettingsWindowContent(stores: SettingsStores, history: HistoryRepository?, search: SearchRepository?, discordControl: Any?, onDismiss: () -> Unit, initialTab: SettingsTab = SettingsTab.GENERAL) {
    var selected by remember { mutableStateOf(initialTab) }
    var displayed by remember { mutableStateOf(initialTab) }
    LaunchedEffect(selected) {
        // Paint the selected navigation row/header before composing a new pane.
        withFrameNanos { }
        displayed = selected
    }
    var filter by remember { mutableStateOf("") }
    var jump by remember { mutableStateOf<SettingJump?>(null) }
    val languageRevision = com.auralis.music.ui.i18n.StringLookup.revision.intValue
    val matches = remember(filter, languageRevision) { matchingSettingsTabs(filter) }
    val results = remember(filter, languageRevision) { searchSettings(filter) }
    val searching = filter.isNotBlank()
    fun open(entry: SettingEntry) {
        selected = entry.tab
        jump = SettingJump(entry.title, entry.group)
        filter = ""
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val navigationWidth = if (maxWidth < 760.dp) 200.dp else 228.dp
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(navigationWidth).fillMaxHeight()
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 14.dp, vertical = 20.dp)) {
            Text(desktopText("Settings"), Modifier.padding(horizontal = 10.dp).padding(bottom = 18.dp),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            SettingsSearchField(filter, onSubmit = { results.firstOrNull()?.let(::open) }) { value ->
                filter = value
                val tabs = matchingSettingsTabs(value)
                if (selected !in tabs && tabs.isNotEmpty()) selected = tabs.first()
            }
            Spacer(Modifier.height(14.dp))
            val navScroll = rememberScrollState()
            Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().desktopVerticalScroll(navScroll), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                matches.forEach { tab ->
                    val active = selected == tab
                    val rowBg by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.primary.copy(alpha = .13f) else Color.Transparent,
                        tween(160),
                        label = "settingsTabBg"
                    )
                    val rowTint by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        tween(160),
                        label = "settingsTabIcon"
                    )
                    val rowLabel by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        tween(160),
                        label = "settingsTabLabel"
                    )
                    SettingsHoverSurface(onClick = { selected = tab; jump = null; filter = "" }, shape = RoundedCornerShape(10.dp),
                        color = rowBg,
                        contentColor = rowLabel) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(tab.icon, null, Modifier.size(18.dp), tint = rowTint)
                            Text(tab.label, style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (matches.isEmpty()) Text(desktopText("No matching sections"), Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            VerticalScrollbar(rememberScrollbarAdapter(navScroll), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            Text("Auralis · ${DesktopReleaseCheck.version}", Modifier.padding(horizontal = 10.dp).padding(top = 14.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (searching) desktopText("Search results") else selected.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(if (searching) desktopText(if (results.size == 1) "1 setting" else "%1\$s settings", results.size.toString()) else selected.hint,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                // Clipped before clickable so the hover and press glow fill the whole rounded square,
                // not IconButton's circle.
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onDismiss), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Close, desktopText("Close settings"), Modifier.size(18.dp))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
            val reducedSettingsMotion = com.auralis.music.ui.theme.LocalReducedMotion.current
            PageHost(
                target = if (searching) "search" else "tab:${displayed.name}",
                motion = { _, _ -> PageMotion.Switch },
                reduced = reducedSettingsMotion,
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) { pane ->
                if (pane == "search") {
                    Column(Modifier.fillMaxSize()) { SettingsSearchResults(results, ::open) }
                } else {
                    val tab = SettingsTab.valueOf(pane.removePrefix("tab:"))
                    CompositionLocalProvider(LocalSettingJump provides jump) {
                        if (tab == SettingsTab.DISCORD) {
                            val config by DiscordCardPreferences.store.settings.collectAsState()
                            val presence = discordControl as? WindowsDiscordPresence
                            val now = presence?.now?.collectAsState()?.value ?: DiscordNow()
                            val status = presence?.status?.collectAsState()?.value ?: "Open Discord desktop to connect."
                            Column(Modifier.fillMaxSize()) {
                                DiscordSettingsContent(config, now, status, DiscordCardPreferences.store::update, DiscordCardPreferences.store::reset, onDismiss, embedded = true)
                            }
                        } else {
                            val scroll = rememberScrollState()
                            var showLossless by remember { mutableStateOf(false) }
                            if (tab == SettingsTab.PLAYBACK && showLossless) {
                                DesktopLosslessSourcesPage(onDismiss = { showLossless = false })
                            } else Box(Modifier.fillMaxSize()) {
                                Column(Modifier.fillMaxSize().desktopVerticalScroll(scroll).padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                                    when (tab) {
                                        SettingsTab.GENERAL -> GeneralPane(stores)
                                        SettingsTab.APPEARANCE -> { DesktopAppearanceExtras(); AppearanceSettingsPane(stores.appearance) }
                                        SettingsTab.PLAYBACK -> PlaybackPane(stores, onOpenLossless = { showLossless = true })
                                        SettingsTab.HOTKEYS -> HotkeysPane()
                                        SettingsTab.DATA -> DataPane(stores)
                                        SettingsTab.UPDATES -> UpdatesPane()
                                        SettingsTab.ABOUT -> AboutPane(onCheckForUpdates = { selected = SettingsTab.UPDATES; jump = null })
                                        SettingsTab.CONTENT -> ContentSettingsPane(stores.content)
                                        SettingsTab.PRIVACY -> PrivacySettingsPane(stores.privacy, history, search)
                                        else -> Unit
                                    }
                                }
                                VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).padding(vertical = 8.dp).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** Matching settings from every tab, each labelled with where it lives; choosing one opens it there. */
@Composable
private fun ColumnScope.SettingsSearchResults(results: List<SettingEntry>, onOpen: (SettingEntry) -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize().desktopVerticalScroll(scroll).padding(horizontal = 24.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (results.isEmpty()) Text(desktopText("No settings match your search."), Modifier.padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            results.forEach { entry ->
                SettingsHoverSurface(onClick = { onOpen(entry) }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Icon(entry.tab.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(desktopText(entry.title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            if (entry.description.isNotBlank()) Text(desktopText(entry.description), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${entry.tab.label} › ${desktopText(entry.group)}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = .85f))
                        }
                        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.align(Alignment.CenterEnd).padding(vertical = 8.dp).fillMaxHeight())
    }
}

@Composable
internal fun SettingsSearchField(value: String, onSubmit: () -> Unit = {}, onValueChange: (String) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val scheme = MaterialTheme.colorScheme
    Box {
        if (com.auralis.music.ui.glass.Vitro.enabled) {
            com.auralis.music.windows.TitleGlass(Modifier.matchParentSize(), 10.dp, focused)
        }
        BasicTextField(value, onValueChange, singleLine = true, interactionSource = interactions,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            modifier = Modifier.fillMaxWidth().height(40.dp)
                .reportTypingFocus()
                // Enter opens the first result.
                .onPreviewKeyEvent { if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) { onSubmit(); true } else false }
                .background(if (com.auralis.music.ui.glass.Vitro.enabled) scheme.surfaceContainer.copy(alpha = .23f) else scheme.surfaceContainer, RoundedCornerShape(10.dp))
                .border(1.dp, if (focused) scheme.primary.copy(alpha = .65f) else scheme.outlineVariant.copy(alpha = .5f), RoundedCornerShape(10.dp)),
            decorationBox = { input ->
                Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) Text(desktopText("Search settings"), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                    if (value.isNotEmpty()) Box(Modifier.size(24.dp).clickable { onValueChange("") }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, desktopText("Clear search"), Modifier.size(14.dp))
                    }
                }
            })
    }
}

@Composable private fun GeneralPane(stores: SettingsStores) {
    val scope = rememberCoroutineScope()
    val privacy by stores.privacy.settingsFlow.collectAsState(PrivacySettings())
    val language = DesktopAppLanguage.currentTag()
    val system by DesktopSystemPreferences.store.settings.collectAsState()
    val prefs = DesktopPreferences.store
    val revision by prefs.changes.collectAsState()
    val isMac = remember { System.getProperty("os.name").orEmpty().lowercase().contains("mac") }
    var autostart by remember { mutableStateOf(if (!isMac) runCatching { WindowsAutostart.enabled() }.getOrDefault(false) else false) }
    var error by remember { mutableStateOf("") }
    var testingNotification by remember { mutableStateOf(false) }
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        if (focused && !isMac) runCatching { WindowsAutostart.enabled() }.onSuccess { autostart = it }
    }
    val languages = remember { listOf("" to "System default") + DesktopAppLanguage.available().map {
        it to java.util.Locale.forLanguageTag(it).getDisplayName(java.util.Locale.forLanguageTag(it))
    } }
    SettingsGroup("Language", Icons.Outlined.Translate) {
        SettingSearchableChoice("App language", "Applies to translated app text", language, DesktopAppLanguage.currentLabel(),
            languages) {
            DesktopAppLanguage.apply(it)
        }
    }
    SettingsGroup("Activity", Icons.Outlined.History) {
        com.auralis.music.windows.connect.DesktopConnect.current?.takeIf { it.deviceSyncAvailable }?.let { connect ->
            val enabled = connect.deviceSyncEnabled.collectAsState().value
            SettingToggle("Device Sync", "Control playback across your devices", checked = enabled, onChecked = connect::setDeviceSyncEnabled)
        }
        SettingToggle("Play history", if (isMac) "Record songs played on this Mac" else "Record songs played on this PC", !privacy.pauseListenHistory) { scope.launch { stores.privacy.setPauseListenHistory(!it) } }
    }
    SettingsGroup("System", Icons.Outlined.DesktopWindows) {
        SettingToggle("Close to system tray", "Keep playing when the window is closed", system.closeToTray) { DesktopSystemPreferences.store.update { s -> s.copy(closeToTray = it) } }
        SettingToggle("Song notifications", "Show the next song while Auralis is in the background", system.songNotifications) { DesktopSystemPreferences.store.update { s -> s.copy(songNotifications = it) } }
        if (system.songNotifications) TextButton(modifier = Modifier.padding(start = 6.dp), enabled = !testingNotification, onClick = {
            testingNotification = true
            scope.launch {
                try {
                    com.auralis.music.windows.media.DesktopSongNotifications.test()
                    error = ""
                } catch (failure: Exception) {
                    error = failure.message.orEmpty()
                } finally { testingNotification = false }
            }
        }) { Text(desktopText("Test notification")) }
        if (!isMac) {
            SettingToggle("Start at login", "Launch Auralis with your Windows account", autostart) { value ->
                runCatching { WindowsAutostart.set(value); WindowsAutostart.enabled() }
                    .onSuccess { autostart = it; error = "" }.onFailure { error = it.message.orEmpty() }
            }
            if (autostart) SettingToggle("Start minimized", "Only for automatic startup; opening Auralis normally shows its window", prefs.bool("startMinimized")) { prefs.set("startMinimized", it) }
            SettingToggle("System title bar", "Use Windows window decorations", prefs.bool("systemTitlebar")) { prefs.set("systemTitlebar", it) }
        }
        if (error.isNotEmpty()) Text(desktopText(error), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
    }
}

@Composable private fun DesktopAppearanceExtras() {
    val pickerScope = rememberCoroutineScope()
    val prefs = DesktopPreferences.store; val revision by prefs.changes.collectAsState()
    SettingsGroup("Interface", Icons.Outlined.Tune) {
        SettingSlider("Interface zoom", prefs.number("zoom", 1.0).toFloat(), .75f..1.5f, { "${(it*100).toInt()}%" }) { prefs.set("zoom", it.toDouble()) }
        SettingSlider("Corner roundness", prefs.number("roundness",12.0).toFloat(), 0f..28f, { "${it.toInt()} dp" }) { prefs.set("roundness",it.toDouble()) }
        SettingSlider("Background tint",prefs.number("backgroundTint",0.0).toFloat(),0f..0.4f,{"${(it*100).toInt()}%"}) {prefs.set("backgroundTint",it.toDouble())}
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f))
        SettingToggle("Open player on play", "Expand the main player when a new playback session starts", prefs.bool("openPlayer")) { prefs.set("openPlayer", it) }
        SettingToggle("Stage player", "Show cover and lyrics side by side in the main player",prefs.bool("stagePlayer",true)) {prefs.set("stagePlayer",it)}
        SettingToggle("Tabbed player", "Switch between lyrics and queue; turn off to show both",prefs.bool("tabbedPlayer",true)) {prefs.set("tabbedPlayer",it)}
    }
    SettingsGroup("Immersive mode", Icons.Outlined.Fullscreen) {
        com.auralis.music.windows.immersive.ImmersiveSettings()
    }
    SettingsGroup("Typography", Icons.Outlined.TextFields) {
        val fonts by produceState(listOf("Default"), revision.optInt("fontRevision")) {
            value = withContext(Dispatchers.IO) {
                listOf("Default") + java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toList()
            }
        }
        val fontSubtitle = if (isMac) "Installed macOS fonts" else "Installed Windows fonts"
        for ((key, label) in listOf("bodyFont" to "Body font", "headingFont" to "Heading font")) {
            SettingSearchableChoice(label, fontSubtitle, prefs.text(key,"Default"), prefs.text(key,"Default"), fonts.map { it to it }) { prefs.set(key,it) }
        }
        var message by remember {mutableStateOf("")}
        SettingAction("Load font file", message.ifBlank { "Add a TTF or OTF font to the font lists" }, "Choose file") {pickerScope.launch {runCatching {
            val file=com.auralis.music.ui.components.WindowsFilePicker.choose("Choose a font", filterName = "Fonts (TTF, OTF)", pattern = "*.ttf;*.otf")
            if(file!=null) {
                val font=java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT,file)
                val target=java.io.File(com.auralis.music.util.desktopAppDataDir(),"fonts/${file.name}");target.parentFile.mkdirs();file.copyTo(target,overwrite=true)
                java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font)
                prefs.set("fontRevision",revision.optInt("fontRevision")+1);message="Loaded ${font.family}. Choose it from Body or Heading font."
            }
        }.onFailure {message=it.message.orEmpty()}}}
    }
}

@Composable private fun PlaybackPane(stores: SettingsStores, onOpenLossless: () -> Unit) {
    val settings by stores.settings.settingsFlow.collectAsState(PlayerSettings()); val scope = rememberCoroutineScope()
    val prefs = DesktopPreferences.store; val revision by prefs.changes.collectAsState()
    val lossless by com.auralis.music.data.datastore.LosslessSourcesManager.settings.collectAsState()
    SettingsGroup("Audio", Icons.Outlined.Headphones) {
        SettingChoice("Audio quality", "Applies to the next stream", settings.audioQuality.name, AudioQuality.entries.map { it.name }) { scope.launch { stores.settings.setAudioQuality(AudioQuality.valueOf(it)) } }
        SettingToggle("YouTube Premium audio", "High or Auto • Checks for Premium streams using a hidden browser",
            prefs.bool("youtubePremiumAudio")) { prefs.set("youtubePremiumAudio", it) }
        val activeCount = lossless.sources.count { it.enabled }
        SettingAction(
            "Lossless Audio (FLAC)",
            if (lossless.enabled && activeCount > 0) "Active • $activeCount source${if (activeCount == 1) "" else "s"} connected"
            else "Connect your own source or server • Setup Guide",
            if (lossless.enabled && activeCount > 0) "Manage" else "Setup"
        ) { onOpenLossless() }
        SettingToggle("Normalize volume", "VLC volume normalization, applied when the next song starts", prefs.bool("normalize")) { prefs.set("normalize", it) }
        SettingToggle("Autoplay", "Continue with recommendations when the queue ends", settings.autoLoadMore) { scope.launch { stores.settings.setAutoLoadMore(it) } }
        SettingToggle("Preload next song", "Resolve the upcoming audio stream in advance", settings.gaplessPlayback) { scope.launch { stores.settings.setGaplessPlayback(it) } }
        SettingSlider("Crossfade (experimental)",prefs.number("crossfadeSeconds",0.0).toFloat(),0f..12f,{if(it<.1f) desktopText("Off") else "%.1f".format(it) + " " + desktopText("Seconds")}) {prefs.set("crossfadeSeconds",it.toDouble())}
        SettingsNote("Crossfade is suspended in Listen Together rooms. Preloading helps the next stream start before the outgoing song ends.")
        SettingSlider("Playback speed", settings.playbackRate, .5f..2f, { "%.2f×".format(it) }) { scope.launch { stores.settings.setPlaybackRate(it) } }
    }
    SettingsGroup("Queue", Icons.AutoMirrored.Outlined.QueueMusic) {
        SettingToggle("Prevent duplicates", "Do not add the same song twice to the upcoming queue", prefs.bool("preventDuplicates",true)) { prefs.set("preventDuplicates",it) }
        SettingToggle("Shuffle whole queue", "When shuffling, include earlier songs while retaining the current track", prefs.bool("shuffleWholeQueue")) { prefs.set("shuffleWholeQueue",it) }
    }
    SettingsGroup("Search", Icons.Outlined.Search) {
        SettingToggle("Hide music videos in search", "Show audio recordings instead of video results on your next search",prefs.bool("hideVideos")) {prefs.set("hideVideos",it)}
    }
    SettingsBlockedArtistsSection()

    LyricsProviderOrder()
    ContentSettingsPane(stores.content)
}

@Composable private fun HotkeysPane() {
    val prefs = DesktopPreferences.store; val revision by prefs.changes.collectAsState()
    val errors by DesktopGlobalHotkeys.errors.collectAsState()
    val enabled = remember(revision) { prefs.bool("hotkeysEnabled") }
    SettingsGroup("Global hotkeys", Icons.Outlined.Keyboard) {
        SettingToggle("Enable global hotkeys", "Works outside Auralis. Conflicts are reported beside each binding.", enabled) {
            prefs.set("hotkeysEnabled", it)
        }
        if (enabled) SettingsNote(if (isMac) "Examples: ⌥+⌘+P, ⇧+⌘+F9. Clear a field and Apply to remove a binding."
            else "Examples: Ctrl+Alt+P, Ctrl+Shift+F9. Clear a field and Apply to remove a binding.")
    }
    SettingsGroup("Shortcuts", Icons.Outlined.KeyboardCommandKey) {
        hotkeyActions.forEach { action ->
            val saved = remember(revision, action.id) { prefs.text("hotkey.${action.id}", action.default) }
            if (!enabled) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(desktopText(action.title), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    com.auralis.music.windows.DesktopBadge(
                        saved.ifBlank { desktopText("Off") },
                        color = MaterialTheme.colorScheme.onSurface,
                        background = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                return@forEach
            }
            var draft by remember(action.id, saved) { mutableStateOf(saved) }
            var error by remember(action.id, saved) { mutableStateOf("") }
            val issue = error.ifBlank { errors[action.id].orEmpty() }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                val label: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier) {
                        Text(desktopText(action.title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        if (issue.isNotBlank()) Text(desktopText(issue), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                val controls: @Composable (Modifier) -> Unit = { modifier ->
                    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SettingsInput(draft, { draft = it; error = "" }, Modifier.weight(1f))
                        SettingPillButton(desktopText("Apply"), enabled = draft != saved) {
                            runCatching {
                                if (draft.isNotBlank()) {
                                    val parsed = parseHotkey(draft)
                                    require(hotkeyActions.none { other ->
                                        other.id != action.id && runCatching {
                                            parseHotkey(prefs.text("hotkey.${other.id}", other.default)) == parsed
                                        }.getOrDefault(false)
                                    }) { "Binding already assigned." }
                                }
                                prefs.set("hotkey.${action.id}", draft)
                                error = ""
                            }.onFailure { error = it.message.orEmpty() }
                        }
                    }
                }
                if (maxWidth < 500.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        label(Modifier.fillMaxWidth())
                        controls(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        label(Modifier.weight(1f))
                        controls(Modifier.width(320.dp))
                    }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().settingJumpTarget("Reset bindings"), horizontalArrangement = Arrangement.End) {
        SettingPillButton(desktopText("Reset bindings")) {
            hotkeyActions.forEach { prefs.set("hotkey.${it.id}", it.default) }
        }
    }
}

@Composable
private fun SettingsInput(value: String, onChange: (String) -> Unit, modifier: Modifier, placeholder: String = "") {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val ink = MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(value, onChange, modifier.reportTypingFocus(), singleLine = true,
        interactionSource = interactions, textStyle = MaterialTheme.typography.bodyMedium.copy(color = ink),
        cursorBrush = SolidColor(ink), decorationBox = { input ->
            Box(Modifier.fillMaxWidth().background(ink.copy(alpha = .07f), shape)
                .border(1.dp, ink.copy(alpha = if (focused) .55f else .09f), shape)
                .padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = ink.copy(alpha = .65f))
                input()
            }
        })
}

@Composable private fun DataPane(stores:SettingsStores) {
    val content by stores.content.settingsFlow.collectAsState(ContentSettings()); val scope=rememberCoroutineScope()
    val success = com.auralis.music.ui.components.LocalActionSuccess.current
    var proxy by remember(content.proxyUrl) { mutableStateOf(content.proxyUrl) }
    var proxyMessage by remember { mutableStateOf<String?>(null) }
    SettingsGroup("Network", Icons.Outlined.Public) {
        SettingToggle("Use proxy", "New connections use this proxy", content.proxyEnabled) { scope.launch { stores.content.update { s -> s.copy(proxyEnabled = it) } } }
        SettingChoice("Proxy type", selected = content.proxyType.name, options = ProxyType.entries.map { it.name }) { scope.launch { stores.content.update { s -> s.copy(proxyType = ProxyType.valueOf(it)) } } }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(desktopText("Proxy address"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsInput(proxy, { proxy = it; proxyMessage = null }, Modifier.weight(1f), "host:port")
                SettingPillButton(desktopText("Save")) {
                    if (com.auralis.music.data.network.ContentProxy.parseHostPort(proxy) != null) {
                        scope.launch {
                            stores.content.update { it.copy(proxyUrl = proxy) }
                            proxyMessage = "Proxy saved."
                            success?.invoke(desktopText("Proxy saved."))
                        }
                    } else proxyMessage = "Enter a valid host and port."
                }
            }
            proxyMessage?.let { Text(desktopText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
    val downloads=com.auralis.music.desktop.library.DesktopDownloads.instance; val root by downloads.rootDirectory.collectAsState()
    var folderMessage by remember { mutableStateOf<String?>(null) }
    SettingsGroup("Downloads", Icons.Outlined.FolderOpen) {
        DataCard {
            DataIcon(Icons.Outlined.FolderOpen)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText("Download folder"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(root.absolutePath, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                folderMessage?.let { Text(desktopText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ runCatching { java.awt.Desktop.getDesktop().open(root) } }) { Text(desktopText("Open")) }
                OutlinedButton({ scope.launch { runCatching {
                    com.auralis.music.windows.library.NativeFolderPicker.chooseFolder(root)?.let {
                        withContext(Dispatchers.IO) { downloads.changeDirectory(it, false) }
                        folderMessage = "Download location saved. Existing files stay available at their current locations."
                    }
                }.onFailure { folderMessage = it.message.orEmpty() } } }) { Text(desktopText("Change")) }
            }
        }
    }
    SettingsGroup("Caches", Icons.Outlined.Storage) {
        var refresh by remember { mutableStateOf(0) }; var cacheMessage by remember { mutableStateOf<String?>(null) }
        val bytes by produceState<Long?>(null, refresh) {
            value = withContext(Dispatchers.IO) { DesktopCaches.imageBytes() + DesktopCaches.lyricsBytes() }
        }
        DataCard {
            DataIcon(Icons.Outlined.Storage)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (bytes == null) desktopText("Calculating cache size…") else com.auralis.music.util.formatBytes(bytes!!),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(desktopText(cacheMessage ?: "Artwork and lyrics; downloads and accounts are kept"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (cacheMessage != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton({ scope.launch {
                withContext(Dispatchers.IO) { DesktopCaches.clearImages(); DesktopCaches.clearLyrics(); com.auralis.music.desktop.playback.DesktopStreamResolver.clearCache() }
                refresh++; cacheMessage = "Caches cleared. Downloads and accounts are preserved."
            } }, enabled = (bytes ?: 0L) > 0L) { Text(desktopText("Clear caches")) }
        }
    }
    DesktopSettingsBackupSection(stores)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopSettingsBackupSection(stores: SettingsStores) {
    val scope = rememberCoroutineScope()
    var includeSecrets by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<com.auralis.music.domain.model.SettingsBackupPayload?>(null) }

    SettingsGroup("Settings backup & restore", Icons.Outlined.SaveAlt) {
        SettingToggle(
            "Include API keys & sources",
            if (includeSecrets) "Includes AI keys, Spicy Lyrics key, proxy logins, and Lossless sources. Keep the file private."
            else "Secrets omitted — safe to share your setup publicly.",
            includeSecrets
        ) { includeSecrets = it }
        DataCard {
            DataIcon(Icons.Outlined.SaveAlt)
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText("Back up or restore all settings"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    desktopText(statusMessage ?: "Exports theme, playback, hotkeys, Discord layout, and preferences as portable JSON."),
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        statusError -> MaterialTheme.colorScheme.error
                        statusMessage != null -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching {
                            val file = com.auralis.music.ui.components.WindowsFilePicker.choose(
                                title = "Export Auralis settings backup",
                                save = true,
                                filterName = "Auralis Settings Backup (*.json)",
                                pattern = "*.json",
                                defaultName = DesktopSettingsBackupManager.defaultBackupFilename(),
                                defaultExtension = "json"
                            ) ?: return@runCatching null
                            DesktopSettingsBackupManager.writeToFile(stores, file, includeSecrets).getOrThrow() to file.name
                        }.onSuccess { result ->
                            if (result != null) {
                                val (summary, name) = result
                                statusError = false
                                statusMessage = "Backed up ${summary.totalEntries} settings across ${summary.sectionLabels.size} sections to $name."
                            }
                        }.onFailure { err ->
                            statusError = true
                            statusMessage = err.message ?: "Export failed."
                        }
                        busy = false
                    }
                }
            ) { Text(desktopText("Export backup")) }

            Button(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        runCatching {
                            val file = com.auralis.music.ui.components.WindowsFilePicker.choose(
                                title = "Restore Auralis settings backup",
                                save = false,
                                filterName = "Auralis Settings Backup (*.json)",
                                pattern = "*.json"
                            ) ?: return@runCatching null
                            DesktopSettingsBackupManager.readFromFile(file).getOrThrow()
                        }.onSuccess { payload ->
                            if (payload != null) pendingRestore = payload
                        }.onFailure { err ->
                            statusError = true
                            statusMessage = err.message ?: "Could not read backup file."
                        }
                        busy = false
                    }
                }
            ) { Text(desktopText("Restore backup")) }
        }
    }

    pendingRestore?.let { payload ->
        val summary = remember(payload) { com.auralis.music.domain.model.SettingsBackupCodec.summarize(payload) }
        val exportedDate = remember(summary.exportedAtMillis) {
            if (summary.exportedAtMillis > 0L) {
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                    .format(java.util.Date(summary.exportedAtMillis))
            } else {
                "Unknown date"
            }
        }
        val sourcePlatform = summary.platform.replaceFirstChar { it.uppercase() }.ifBlank { "Unknown device" }
        val versionSuffix = if (summary.appVersion.isNotBlank()) " v${summary.appVersion}" else ""
        GlassAlertDialog(
            onDismissRequest = { if (!busy) pendingRestore = null },
            title = { Text(desktopText("Restore settings?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(desktopText("Source: $sourcePlatform$versionSuffix"))
                    Text(desktopText("Exported: $exportedDate"))
                    Text(desktopText("Total: ${summary.totalEntries} settings across ${summary.sectionLabels.size} sections"))
                    Text(
                        desktopText(summary.sectionLabels.joinToString(" • ")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!summary.includesSecrets) {
                        Text(
                            desktopText("API keys and Lossless sources are not included in this file; your existing keys on this computer will stay untouched."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (summary.platform.equals("android", ignoreCase = true)) {
                        Text(
                            desktopText("Cross-platform restore: shared Auralis settings will be applied cleanly."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            DesktopSettingsBackupManager.restorePayload(stores, payload).onSuccess { restored ->
                                statusError = false
                                statusMessage = "Restored ${restored.totalEntries} settings across ${restored.sectionLabels.size} sections."
                            }.onFailure { err ->
                                statusError = true
                                statusMessage = err.message ?: "Restore failed."
                            }
                            pendingRestore = null
                            busy = false
                        }
                    }
                ) { Text(desktopText("Restore")) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingRestore = null }) { Text(desktopText("Cancel")) }
            }
        )
    }
}

/** One settings card holding a row of content, the same surface as the toggle and choice rows. */
@Composable private fun DataCard(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable private fun DataIcon(icon: ImageVector) {
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = .14f)),
        contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

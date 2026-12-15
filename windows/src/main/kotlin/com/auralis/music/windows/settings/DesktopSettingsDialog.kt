package com.auralis.music.windows.settings

import com.auralis.music.ui.components.reportTypingFocus

import com.auralis.music.ui.i18n.desktopText

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.foundation.layout.*
import com.auralis.music.ui.components.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.auralis.music.ui.components.GlassAlertDialog as AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.input.key.*
import com.auralis.music.data.datastore.*
import com.auralis.music.data.network.YouTubeLocales
import com.auralis.music.domain.model.*
import com.auralis.music.domain.repository.HistoryRepository
import com.auralis.music.domain.repository.SearchRepository
import com.auralis.music.ui.components.IconButton
import com.auralis.music.ui.components.OutlinedButton
import com.auralis.music.ui.components.Switch
import com.auralis.music.ui.components.TextButton
import com.auralis.music.ui.components.Button
import com.auralis.music.ui.components.clickable
import com.auralis.music.util.desktopAppDataDir
import com.auralis.music.desktop.playback.DesktopStreamResolver
import com.auralis.music.windows.discord.DiscordCardPreferences
import com.auralis.music.windows.discord.WindowsDiscordPresence
import com.auralis.music.windows.player.CanvasSettings
import com.auralis.music.windows.player.CanvasSource
import com.auralis.music.windows.player.StageVisual
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

import kotlinx.coroutines.withContext
import java.io.File

internal val desktopSeekBarStyles = listOf("Default", "Wavy", "Slim", "Squiggly")

@Composable
internal fun AppearanceSettingsPane(store: AppearanceSettingsDataStore) {
    val settings by store.settingsFlow.collectAsState(store.getInitialSettings())
    val scope = rememberCoroutineScope()
    fun update(transform: AppearanceSettings.() -> AppearanceSettings) {
        scope.launch { store.update { it.transform() } }
    }

    val displayHz by produceState<Int?>(null) {
        val window = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        while (true) {
            val device = window?.graphicsConfiguration?.device
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { device?.displayMode?.refreshRate?.takeIf { it > 0 } }.getOrNull()
            }
            kotlinx.coroutines.delay(1500)
        }
    }
    SettingsGroup("Motion", Icons.Outlined.Speed) {
        val rate = displayHz?.let { " ($it Hz)" }.orEmpty()
        SettingToggle(
            title = "High refresh rate",
            description = "Match the display$rate for page, sidebar, player and settings transitions. Turn off to limit these animations to 60 FPS.",
            checked = settings.highRefreshRate,
            onChecked = { update { copy(highRefreshRate = it) } }
        )
    }

    SettingsGroup("Player & seek bar", Icons.Outlined.PlayCircleOutline) {
        BackgroundCards(settings.playerBackgroundStyle) { update { copy(playerBackgroundStyle = it) } }
        SettingChoice(
            title = "Seek bar style",
            selected = settings.playerSliderStyle,
            options = desktopSeekBarStyles
        ) { update { copy(playerSliderStyle = it) } }
    }

    SettingsGroup("Animated covers", Icons.Outlined.Album) {
        val prefs by CanvasSettings.prefs.collectAsState()
        SettingToggle(
            title = "Show animated covers",
            description = "Play short video loops in Now Playing sidebar when available",
            checked = prefs.enabled,
            onChecked = { CanvasSettings.update(prefs.copy(enabled = it)) }
        )
        if (prefs.enabled) {
            SettingChoice(
                title = "Animated cover source",
                    selected = prefs.source.label,
                options = CanvasSource.entries.map { it.label }
            ) { label ->
                CanvasSource.entries.firstOrNull { it.label == label }?.let {
                    CanvasSettings.update(prefs.copy(source = it))
                }
            }
        }
    }

    SettingsGroup("Canvas", Icons.Outlined.Movie) {
        val prefs by CanvasSettings.prefs.collectAsState()
        SettingToggle(
            title = "Show Canvas in Lyrics",
            description = "Allow Spotify Canvas on the lyrics stage.",
            checked = prefs.spotifyCanvas,
            onChecked = { CanvasSettings.update(prefs.copy(spotifyCanvas = it)) }
        )
        if (prefs.spotifyCanvas && prefs.enabled) {
            SettingChoice("Stage visual", "Auto checks for a matching release. Set a different visual for a song in the full player.",
                prefs.stageVisual.label, StageVisual.entries.map { it.label }) { label ->
                CanvasSettings.update(prefs.copy(stageVisual = StageVisual.entries.first { it.label == label }))
            }
        }
        val spotifySignedIn by com.auralis.music.data.network.SpotifySession.signedIn.collectAsState()
        SettingToggle(
            title = "Fetch Canvas with your Spotify account",
            description = if (spotifySignedIn) "When SpicyLyrics has no Canvas for a song, ask Spotify with your signed-in account." else "Sign in to Spotify from your profile to use this.",
            checked = prefs.spotifyAccount && spotifySignedIn,
            enabled = spotifySignedIn && prefs.spotifyCanvas,
            onChecked = { CanvasSettings.update(prefs.copy(spotifyAccount = it)) }
        )
    }

    SettingsGroup("Lyrics appearance", Icons.Outlined.Lyrics) {
        val styles = listOf(
            LyricsAnimationMode.SPICY_LYRICS,
            LyricsAnimationMode.METRO_LYRICS,
            LyricsAnimationMode.FLUID,
            LyricsAnimationMode.APPLE_MUSIC_V2
        )
        val current = LyricsAnimationMode.fromDisplayName(settings.lyricsAnimation).takeIf { it in styles } ?: LyricsAnimationMode.SPICY_LYRICS
        SettingChoice("Lyrics animation style", null, current.displayName, styles.map { it.displayName }) {
            update { copy(lyricsAnimation = it) }
        }
        SettingChoice("Text alignment", null, settings.lyricsTextPosition, listOf("Left", "Centre", "Right")) {
            update { copy(lyricsTextPosition = it) }
        }
        SettingSlider("Lyrics font size", settings.lyricsTextSize, 14f..36f, { "${it.toInt()} sp" }) {
            update { copy(lyricsTextSize = it) }
        }
        SettingSlider("Line spacing", settings.lyricsLineSpacing, 1.1f..1.6f, { "%.1f×".format(it) }) {
            update { copy(lyricsLineSpacing = it) }
        }
        SettingToggle("Blur surrounding lyrics", "Apply depth blur to non-active lyric lines", settings.standardLyricsBlur) {
            update { copy(standardLyricsBlur = it) }
        }
        SettingToggle("Tap lyrics to seek", "Clicking any lyric jumps directly to that timestamp", settings.changeLyricsOnTap) {
            update { copy(changeLyricsOnTap = it) }
        }
        SettingToggle("Auto-scroll lyrics", "Keep active lyric line smoothly centered", settings.autoScrollLyrics) {
            update { copy(autoScrollLyrics = it) }
        }
    }

    SettingsGroup("Desktop interface & density", Icons.Outlined.DesktopWindows) {
        SettingChoice("Open on startup", "Default tab when opening Auralis", settings.defaultOpenTab, listOf("Home", "Search", "Library")) {
            update { copy(defaultOpenTab = it) }
        }
        SettingChoice("Display density", "UI scaling factor", settings.displayDensity, listOf("Compact (85%)", "Native (100%)", "Large (115%)")) {
            update { copy(displayDensity = it) }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// 2. PLAYER & AUDIO SETTINGS PANE
// ═══════════════════════════════════════════════════════════════════════

@Composable
internal fun ContentSettingsPane(store: ContentSettingsDataStore) {
    val settings by store.settingsFlow.collectAsState(ContentSettings())
    val scope = rememberCoroutineScope()
    fun update(transform: ContentSettings.() -> ContentSettings) {
        scope.launch { store.update { current -> current.transform() } }
    }

    SettingsGroup("Content country & language", Icons.Outlined.Language) {
        val locale = com.auralis.music.ui.i18n.StringLookup.formatLocale()
        fun countryName(code: String, fallback: String): String = runCatching {
            java.util.Locale.Builder().setRegion(code).build().getDisplayCountry(locale).ifBlank { fallback }
        }.getOrDefault(fallback)
        val countries = (listOf("US", "GB", "IN", "CA", "AU", "DE", "FR", "JP", "KR", "BR") + YouTubeLocales.countries.keys)
            .distinct().map { it to countryName(it, YouTubeLocales.countries[it] ?: it) }
        val currentCountryName = countryName(settings.contentCountry, YouTubeLocales.countries[settings.contentCountry] ?: settings.contentCountry)
        SettingSearchableChoice(
            title = "Content country",
            description = "Sets YouTube Music regional charts and new releases",
            selectedKey = settings.contentCountry,
            selectedDisplay = currentCountryName,
            options = countries
        ) { code -> update { copy(contentCountry = code) } }

        val currentLanguageName = YouTubeLocales.languages[settings.contentLanguage] ?: settings.contentLanguage
        SettingSearchableChoice(
            title = "Content language",
            description = "Preferred language for music metadata and descriptions",
            selectedKey = settings.contentLanguage,
            selectedDisplay = currentLanguageName,
            options = listOf("en" to "English (US)", "en-GB" to "English (UK)", "es" to "Español", "hi" to "हिन्दी", "ja" to "日本語", "ko" to "한국어", "fr" to "Français", "de" to "Deutsch") + YouTubeLocales.languages.toList()
        ) { code -> update { copy(contentLanguage = code) } }

    }
    SettingsGroup("Artist pages", Icons.Outlined.Person) {
        SettingToggle(
            title = "Show artist subscriber count",
            description = "Displays channel subscribers on artist pages",
            checked = settings.showArtistSubscriberCount,
            onChecked = { update { copy(showArtistSubscriberCount = it) } }
        )

        SettingToggle(
            title = "Show monthly listeners",
            description = "Displays estimated monthly listeners on artist pages",
            checked = settings.showMonthlyListeners,
            onChecked = { update { copy(showMonthlyListeners = it) } }
        )

        SettingToggle(
            title = "Show artist description",
            description = "Displays Wikipedia and bio descriptions on artist pages",
            checked = settings.showArtistDescription,
            onChecked = { update { copy(showArtistDescription = it) } }
        )
    }


    SettingsGroup("Lyrics romanization", Icons.Outlined.Translate) {
        SettingToggle("Romanize lyrics", "Show pronunciation below supported lyrics", settings.romanizationEnabled) {
            update { copy(romanizationEnabled = it) }
        }
        SettingsNote("Displays phonetic Latin pronunciation under East Asian scripts.")
        RomanizationScript.entries.forEach { script ->
            val enabled = script in settings.romanizedScripts
            SettingToggle(
                title = script.displayName,
                checked = enabled,
                onChecked = { isChecked ->
                    val updated = if (isChecked) settings.romanizedScripts + script else settings.romanizedScripts - script
                    update { copy(romanizedScripts = updated) }
                }
            )
        }
    }

    SettingsGroup("Playlists", Icons.Outlined.LibraryMusic) {
        SettingChoice(
            title = "Add songs to playlist",
            description = "Position where newly saved tracks appear",
            selected = settings.addToPlaylistPosition.displayName,
            options = AddToPlaylistPosition.entries.map { it.displayName }
        ) { choice ->
            AddToPlaylistPosition.entries.firstOrNull { it.displayName == choice }?.let {
                update { copy(addToPlaylistPosition = it) }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// 5. PRIVACY & HISTORY SETTINGS PANE
// ═══════════════════════════════════════════════════════════════════════

@Composable
internal fun PrivacySettingsPane(store: PrivacyDataStore, history: HistoryRepository?, search: SearchRepository?) {
    val platformHistory = com.auralis.music.ui.settings.LocalSettingsPlatform.current.history
    val settings by store.settingsFlow.collectAsState(PrivacySettings())
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }

    SettingsGroup("Listening & search history", Icons.Outlined.History) {
        SettingToggle(
            title = "Pause listening history",
            description = "Stops recording songs to your Recents shelf and stats",
            checked = settings.pauseListenHistory,
            onChecked = { scope.launch { store.setPauseListenHistory(it) } }
        )

        SettingToggle(
            title = "Pause search history",
            description = "Stops saving search queries in the search drop-down",
            checked = settings.pauseSearchHistory,
            onChecked = { scope.launch { store.setPauseSearchHistory(it) } }
        )
    }

    SettingsGroup("History data cleanup", Icons.Outlined.DeleteOutline) {
        SettingButtonRow("Clear listening history", "Deletes all recorded songs from your listening history", "Clear history") {
            scope.launch {
                if (history != null) history.clearHistory() else platformHistory.clearListenHistory()
                message = "Listening history cleared."
            }
        }
        SettingButtonRow("Clear search queries", "Deletes all recent search history queries", "Clear queries") {
            scope.launch {
                if (search != null) search.clearSearchHistory() else platformHistory.clearSearchHistory()
                message = "Search history cleared."
            }
        }

        if (message != null) {
            SettingsNote(message!!)
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════
// 6. STORAGE & CACHE SETTINGS PANE
// ═══════════════════════════════════════════════════════════════════════

@Composable
internal fun SettingsNote(text: String) {
    Text(desktopText(text), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private val LocalSettingsGroup = staticCompositionLocalOf { false }

private val settingsRowColor: Color
    @Composable get() = if (LocalSettingsGroup.current) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer

@Composable
internal fun SettingsGroup(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().settingJumpTarget(title, group = true),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(icon, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
            Text(desktopText(title), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        }
        CompositionLocalProvider(LocalSettingsGroup provides true) {
            Column(Modifier.fillMaxWidth(), content = content)
            HorizontalDivider(color = colors.onSurface.copy(alpha = .14f))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onValue: (Float) -> Unit
) {
    var draft by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) draft = value }
    val current = draft.coerceIn(range)
    val colors = MaterialTheme.colorScheme
    val fraction = (current - range.start) / (range.endInclusive - range.start)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val thumbSize by androidx.compose.animation.core.animateDpAsState(
        if (dragging || hovered) 17.dp else 13.dp, tween(120), label = "Appearance slider thumb"
    )
    val control: @Composable (Modifier) -> Unit = { modifier ->
        Slider(
            value = current, valueRange = range, interactionSource = interaction,
            onValueChange = {
                dragging = true
                draft = it
            },
            onValueChangeFinished = {
                dragging = false
                onValue(draft)
            },
            modifier = modifier.hoverable(interaction).pointerHoverIcon(PointerIcon.Hand),
            thumb = {
                Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(thumbSize).background(colors.onSurface, CircleShape))
                }
            },
            track = {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = .17f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(colors.onSurface))
                }
            }
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth().settingJumpTarget(title).padding(horizontal = 16.dp, vertical = 4.dp)) {
        val compact = maxWidth < 460.dp
        val controlWidth = maxWidth * .48f
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 32.dp else 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(desktopText(title), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium)
                if (!compact) control(Modifier.width(controlWidth))
                com.auralis.music.windows.DesktopBadge(
                    format(current), Modifier.widthIn(min = 66.dp),
                    color = colors.onSurface, background = colors.onSurface.copy(alpha = .08f),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (compact) control(Modifier.fillMaxWidth().height(40.dp))
        }
    }
}

@Composable
internal fun SettingToggle(title: String, description: String? = null, checked: Boolean, enabled: Boolean = true, onChecked: (Boolean) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = settingsRowColor,
        modifier = Modifier.fillMaxWidth().settingJumpTarget(title)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = if (LocalSettingsGroup.current) 60.dp else 68.dp)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChecked)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (!description.isNullOrBlank()) {
                    Text(desktopText(description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (LocalSettingsGroup.current) {
                val foreground = MaterialTheme.colorScheme.onSurface
                androidx.compose.material3.Switch(checked, null, enabled = enabled, colors = SwitchDefaults.colors(
                    checkedTrackColor = foreground,
                    checkedThumbColor = MaterialTheme.colorScheme.surface.copy(alpha = 1f),
                    uncheckedTrackColor = foreground.copy(alpha = .15f),
                    uncheckedBorderColor = Color.Transparent,
                    uncheckedThumbColor = foreground.copy(alpha = .75f)
                ))
            } else Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

/** A setting row with a button on the right, in the same card as [SettingToggle]. */
@Composable
internal fun SettingButtonRow(title: String, description: String? = null, button: String, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = settingsRowColor,
        modifier = Modifier.fillMaxWidth().settingJumpTarget(title)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (!description.isNullOrBlank()) {
                    Text(desktopText(description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SettingPillButton(desktopText(button), destructive = button.startsWith("Clear") || button.startsWith("Delete"), onClick = onClick)
        }
    }
}

/**
 * The action on the right of a settings row: a soft filled pill that brightens on hover and dips on
 * press. [destructive] (clearing or deleting) tints it red so it reads as the one to think about.
 */
@Composable
internal fun SettingPillButton(text: String, destructive: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val danger = Color(0xFFFF6B6B)
    val base = if (destructive) danger else MaterialTheme.colorScheme.onSurface
    val fill by animateColorAsState(base.copy(alpha = if (!enabled) .05f else if (hovered) .20f else .12f), tween(120), label = "pillFill")
    val scale by animateFloatAsState(if (pressed) .95f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "pillScale")
    Box(
        Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(50)).background(fill)
            .hoverable(interaction, enabled)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
            color = (if (destructive) danger else MaterialTheme.colorScheme.onSurface).copy(alpha = if (enabled) 1f else .4f))
    }
}

private val SettingChoiceMinHeight = 52.dp

@Composable
internal fun SettingChoice(title: String, description: String? = null, selected: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }

    SettingsHoverSurface(
        onClick = { expanded = true },
        shape = MaterialTheme.shapes.medium,
        color = settingsRowColor,
        modifier = Modifier.fillMaxWidth().settingJumpTarget(title)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = SettingChoiceMinHeight)
                .padding(horizontal = 16.dp, vertical = if (LocalSettingsGroup.current) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (!description.isNullOrBlank()) {
                    Text(desktopText(description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(desktopText(selected), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }

    com.auralis.music.windows.AnimatedModalSlot(visible = expanded) { targetVisible, onExitComplete ->
        GlassPickerDialog(
            desktopText(title),
            options.map { it to desktopText(it) },
            selected,
            visible = targetVisible,
            onExitComplete = onExitComplete,
            onDismiss = { expanded = false },
            onSelect = onSelect
        )
    }
}

@Composable
internal fun SettingAction(title: String, description: String? = null, action: String, onClick: () -> Unit) {
    // The same card as the choices around it, with the action as a pill on the right.
    SettingsHoverSurface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = settingsRowColor,
        modifier = Modifier.fillMaxWidth().settingJumpTarget(title)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (LocalSettingsGroup.current) 11.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (!description.isNullOrBlank()) Text(desktopText(description), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Outlined.FolderOpen, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Text(desktopText(action), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

@Composable
internal fun SettingSearchableChoice(
    title: String,
    description: String? = null,
    selectedKey: String,
    selectedDisplay: String,
    options: List<Pair<String, String>>,
    searchable: Boolean = true,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var filterText by remember { mutableStateOf("") }

    SettingsHoverSurface(
        onClick = { expanded = true; filterText = "" },
        shape = MaterialTheme.shapes.medium,
        color = settingsRowColor,
        modifier = Modifier.fillMaxWidth().settingJumpTarget(title)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = SettingChoiceMinHeight)
                .padding(horizontal = 16.dp, vertical = if (LocalSettingsGroup.current) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(desktopText(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                if (!description.isNullOrBlank()) {
                    Text(desktopText(description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(desktopText(selectedDisplay), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }

    com.auralis.music.windows.AnimatedModalSlot(visible = expanded) { targetVisible, onExitComplete ->
        GlassPickerDialog(
            desktopText(title),
            options.map { (key, display) -> key to (if (key.isBlank() || display == "System default" || display == "Default") desktopText(display) else display) },
            selectedKey,
            searchable = searchable,
            visible = targetVisible,
            onExitComplete = onExitComplete,
            onDismiss = { expanded = false },
            onSelect = onSelect
        )
    }
}

@Composable
internal fun SettingTextField(
    title: String,
    description: String? = null,
    value: String,
    onValue: (String) -> Unit,
    isPassword: Boolean = false,
    trailing: @Composable (() -> Unit)? = null
) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().settingJumpTarget(title)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(desktopText(title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (!description.isNullOrBlank()) {
                Text(desktopText(description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = value,
                onValueChange = onValue,
                singleLine = true,
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = trailing,
                modifier = Modifier.fillMaxWidth().reportTypingFocus()
            )
        }
    }
}

@Composable
internal fun SettingsBlockedArtistsSection() {
    val blocked by com.auralis.music.desktop.library.DesktopBlockedArtists.artists.collectAsState()
    val clipboard=LocalClipboardManager.current
    SettingsGroup("Blocked artists", Icons.Outlined.Block) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(desktopText("Blocked artists are excluded from radio and auto-recommendations."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if(blocked.isNotEmpty()) TextButton({clipboard.setText(AnnotatedString(org.json.JSONArray(blocked.map {it.name}).toString(2)))}) {Text(desktopText("Copy blocked artists"))}
            if (blocked.isEmpty()) {
                Text(desktopText("No artists are currently blocked. You can block any artist via their ⋮ menu."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                blocked.forEach { artist ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(artist.name, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        TextButton(onClick = { com.auralis.music.desktop.library.DesktopBlockedArtists.unblock(artist.key) }) {
                            Text(desktopText("Unblock"))
                        }
                    }
                }
            }
        }
    }
}

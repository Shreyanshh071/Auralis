package com.auralis.music.windows.settings

import com.auralis.music.windows.player.desktopListScroll

import com.auralis.music.windows.player.desktopVerticalScroll

import com.auralis.music.ui.i18n.desktopText

import com.auralis.music.ui.components.TextButton
import com.auralis.music.ui.components.OutlinedButton
import com.auralis.music.ui.components.Switch

import com.auralis.music.windows.PageHost
import com.auralis.music.windows.PageMotion
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auralis.music.data.datastore.LocalSettingsStores
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.PlayerSettings
import com.auralis.music.ui.theme.dynamicPrimary
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Desktop pages expose controls with Windows implementations; unsupported phone controls are named. */
@Composable
fun DesktopAudioSettings(onDismiss: () -> Unit) {
    val stores = LocalSettingsStores.current
    val settings by stores.settings.settingsFlow.collectAsState(PlayerSettings())
    val lossless by com.auralis.music.data.datastore.LosslessSourcesManager.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var showLossless by remember { mutableStateOf(false) }
    PageHost(
        target = showLossless,
        motion = { _, to -> if (to) PageMotion.Forward else PageMotion.Back },
        reduced = com.auralis.music.ui.theme.LocalReducedMotion.current,
        modifier = Modifier.fillMaxWidth()
    ) { inLossless ->
        if (inLossless) {
            DesktopLosslessSourcesPage(onDismiss = { showLossless = false })
        } else {
            SettingsPage("Player & audio", onDismiss) {
        item { Choice("Streaming quality (next song)", settings.audioQuality.name, AudioQuality.entries.map { it.name }) { choice -> scope.launch { stores.settings.setAudioQuality(AudioQuality.valueOf(choice)) } } }
        item {
            val prefs = DesktopPreferences.store
            Toggle("YouTube Premium audio (High or Auto, uses a hidden browser)", prefs.bool("youtubePremiumAudio")) {
                prefs.set("youtubePremiumAudio", it)
            }
        }
        item {
            val activeCount = lossless.sources.count { it.enabled }
            val primaryColor = MaterialTheme.dynamicPrimary
            SettingsHoverSurface(
                onClick = { showLossless = true },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(desktopText("Lossless Audio (FLAC)"), style = MaterialTheme.typography.titleMedium)
                        Text(
                            desktopText(
                                if (lossless.enabled && activeCount > 0) "Active • $activeCount source${if (activeCount == 1) "" else "s"} connected"
                                else "Connect your own source or server • Setup Guide"
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                        color = primaryColor.copy(alpha = 0.16f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, primaryColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            desktopText(if (lossless.enabled && activeCount > 0) "FLAC" else "Setup ›"),
                            color = primaryColor,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
        item { Text(desktopText("Playback speed: %1\$s×", settings.playbackRate)); Slider(settings.playbackRate, { value -> scope.launch { stores.settings.setPlaybackRate(value) } }, valueRange = 0.5f..2f, steps = 5) }
        item { Toggle("Preload the next song's stream", settings.gaplessPlayback) { scope.launch { stores.settings.setGaplessPlayback(it) } } }
        item { Text(desktopText("Preloading reduces lookup time between tracks; VLC stream changes are not guaranteed to be gapless."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { HorizontalDivider() }
        item { BlockedArtistsSection() }
        item { HorizontalDivider() }
        val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        item { Text(desktopText(if (isMac) "Not implemented on macOS yet" else "Not implemented on Windows yet"), style = MaterialTheme.typography.titleMedium) }
        item { Text(desktopText("Skip silence, Android spatial audio, Bluetooth reconnection, system-mute detection and keeping the screen awake are not connected.")) }
            }
        }
    }
}

@Composable
fun DesktopAppearanceSettings(onDismiss: () -> Unit) {
    val store = LocalSettingsStores.current.appearance
    val settings by store.settingsFlow.collectAsState(store.getInitialSettings())
    val scope = rememberCoroutineScope()
    val updates = remember { Mutex() }
    fun update(transform: AppearanceSettings.() -> AppearanceSettings) {
        scope.launch { updates.withLock { store.updateSettings(store.settingsFlow.first().transform()) } }
    }
    var showThemes by remember { mutableStateOf(false) }
    var showSliderStyles by remember { mutableStateOf(false) }
    if (showSliderStyles) SettingsOptionPopup(onDismiss = { showSliderStyles = false }) {
        Column(Modifier.desktopVerticalScroll(rememberScrollState())) {
            com.auralis.music.ui.screens.PlayerSliderStyleChoices(
                settings.playerSliderStyle, { update { copy(playerSliderStyle = it) } },
                { showSliderStyles = false }, androidx.compose.ui.graphics.Color.Transparent)
        }
    }
    if (showThemes) {
        DesktopThemesAndColours { showThemes = false }
        return
    }
    SettingsPage("Appearance", onDismiss) {
        item {
            SettingsHoverSurface(onClick = { showThemes = true }, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(desktopText("Themes and colours"), style = MaterialTheme.typography.titleLarge)
                        Text(settings.colorPalette, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›", style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
        item { BackgroundCards(settings.playerBackgroundStyle) { update { copy(playerBackgroundStyle = it) } } }
        item {
            SettingsHoverSurface(onClick = { showSliderStyles = true }, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column { Text(desktopText("Seek bar"), style = MaterialTheme.typography.titleMedium); Text(settings.playerSliderStyle) }
                    Text(desktopText("Choose ›"))
                }
            }
        }
        item { AnimatedCoversSettings() }
        item { CanvasSettingsSection() }
        item { Text(desktopText("Lyrics"), style = MaterialTheme.typography.titleLarge) }
        item {
            val styles = listOf(com.auralis.music.domain.model.LyricsAnimationMode.SPICY_LYRICS,
                com.auralis.music.domain.model.LyricsAnimationMode.METRO_LYRICS,
                com.auralis.music.domain.model.LyricsAnimationMode.FLUID, com.auralis.music.domain.model.LyricsAnimationMode.APPLE_MUSIC_V2)
            val current = com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(settings.lyricsAnimation)
                .takeIf { it in styles } ?: com.auralis.music.domain.model.LyricsAnimationMode.SPICY_LYRICS
            Choice("Lyrics style", current.displayName, styles.map { it.displayName }) { update { copy(lyricsAnimation = it) } }
        }
        item { Choice("Text position", settings.lyricsTextPosition, listOf("Left", "Centre", "Right")) { update { copy(lyricsTextPosition = it) } } }
        item { ResponsiveSettingsSlider("Text size", settings.lyricsTextSize, 14f..36f, { it.toInt().toString() }) { value -> update { copy(lyricsTextSize = value) } } }
        item { ResponsiveSettingsSlider("Line spacing", settings.lyricsLineSpacing, 1.1f..1.6f, { "%.1f".format(it) }) { value -> update { copy(lyricsLineSpacing = value) } } }
        item { Toggle("Blur surrounding lyrics", settings.standardLyricsBlur) { update { copy(standardLyricsBlur = it) } } }
        item { Toggle("Tap lyrics to seek", settings.changeLyricsOnTap) { update { copy(changeLyricsOnTap = it) } } }
        item { Toggle("Automatically scroll lyrics", settings.autoScrollLyrics) { update { copy(autoScrollLyrics = it) } } }
        item { Choice("Open on launch", settings.defaultOpenTab, listOf("Home", "Search", "Library")) { update { copy(defaultOpenTab = it) } } }
        item { Choice("Display density", settings.displayDensity, listOf("Compact (85%)", "Native (100%)", "Large (115%)")) { update { copy(displayDensity = it) } } }
        val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        val wallpaperNote = if (isMac) "Phone player/mini-player designs, alternative lyric renderers and glass refraction are not ported yet. The desktop player uses MetroLyrics. Wallpaper-based Material You colours are not available on macOS."
            else "Phone player/mini-player designs, alternative lyric renderers and glass refraction are not ported yet. The desktop player uses MetroLyrics. Wallpaper-based Material You colours are not available on Windows."
        item { Text(desktopText(wallpaperNote), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun DesktopStorageSettings(onDismiss: () -> Unit) {
    val stores = LocalSettingsStores.current
    val settings by stores.storage.settingsFlow.collectAsState(com.auralis.music.data.datastore.StorageSettings())
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("") }
    val imageBytes = remember(refresh) { DesktopCaches.imageBytes() }
    val lyricsBytes = remember(refresh) { DesktopCaches.lyricsBytes() }
    var busy by remember { mutableStateOf(false) }
    fun clear(action: () -> Unit) {
        busy = true
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val result = runCatching { action() }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                message = if (result.isSuccess) "Cache cleared. Your library and settings are kept." else "Couldn't clear cache: ${result.exceptionOrNull()?.message}"
                refresh++; busy = false
            }
        }
    }
    SettingsPage("Storage", onDismiss) {
        item { Text(desktopText("Artwork cache: %1\$s", com.auralis.music.util.formatBytes(imageBytes))) }
        item { OutlinedButton(onClick = { clear { DesktopCaches.clearImages() } }, enabled = !busy) { Text(desktopText("Clear artwork cache")) } }
        item { Choice("Artwork cache limit (after restart)", settings.maxImageCacheSizeMb.toString(), listOf("128", "256", "537", "1024", "2048")) { scope.launch { stores.storage.setMaxImageCacheSizeMb(it.toInt()) } } }
        item { Text(desktopText("Lyrics cache: %1\$s", com.auralis.music.util.formatBytes(lyricsBytes))) }
        item { OutlinedButton(onClick = { clear { DesktopCaches.clearLyrics() } }, enabled = !busy) { Text(desktopText("Clear saved lyrics")) } }
        item { OutlinedButton(onClick = { com.auralis.music.desktop.playback.DesktopStreamResolver.clearCache(); message = "Stream lookup cache cleared" }) { Text(desktopText("Clear stream lookups")) } }
        item { Text(desktopText("Downloads save complete audio files on this computer, grouped as individual songs or by playlist. Streaming audio is relayed in memory."), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (message.isNotBlank()) item { Text(desktopText(message)) }
    }
}

/** The block list (Li Music's): who is left out of radio and recommendations, with Unblock. */
@Composable
private fun BlockedArtistsSection() {
    val blocked by com.auralis.music.desktop.library.DesktopBlockedArtists.artists.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(desktopText("Blocked artists"), style = MaterialTheme.typography.titleMedium)
        Text(desktopText("Blocked artists are left out of radio and recommendations. Albums and playlists you open still play everything in them."),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (blocked.isEmpty()) Text(desktopText("Nobody blocked yet. Use \"Block artist\" from an artist's ⋮ menu."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        blocked.forEach { artist ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(artist.name, modifier = Modifier.weight(1f))
                TextButton(onClick = { com.auralis.music.desktop.library.DesktopBlockedArtists.unblock(artist.key) }) { Text(desktopText("Unblock")) }
            }
        }
    }
}

/** Animated covers: on or off, and where they come from. */
@Composable
private fun AnimatedCoversSettings() {
    val prefs by com.auralis.music.windows.player.CanvasSettings.prefs.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(desktopText("Animated covers"), style = MaterialTheme.typography.titleLarge)
        Text(desktopText("Show animated album artwork in the Now Playing sidebar when available."),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Toggle("Show animated covers", prefs.enabled) {
            com.auralis.music.windows.player.CanvasSettings.update(prefs.copy(enabled = it))
        }
        if (prefs.enabled) Choice("Find them on", prefs.source.label, com.auralis.music.windows.player.CanvasSource.entries.map { it.label }) { label ->
            com.auralis.music.windows.player.CanvasSource.entries.firstOrNull { it.label == label }?.let {
                com.auralis.music.windows.player.CanvasSettings.update(prefs.copy(source = it))
            }
        }
        if (prefs.enabled && prefs.source == com.auralis.music.windows.player.CanvasSource.AUTO) Text(
            desktopText("Auto looks on Apple Music first, then Tidal, then the curated library."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CanvasSettingsSection() {
    val prefs by com.auralis.music.windows.player.CanvasSettings.prefs.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(desktopText("Canvas"), style = MaterialTheme.typography.titleLarge)
        Toggle("Show Canvas in Lyrics", prefs.spotifyCanvas) {
            com.auralis.music.windows.player.CanvasSettings.update(prefs.copy(spotifyCanvas = it))
        }
        Text(desktopText("Allow Spotify Canvas on the lyrics stage."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (prefs.spotifyCanvas && prefs.enabled) {
            val options = com.auralis.music.windows.player.StageVisual.entries
            Choice("Stage visual", prefs.stageVisual.label, options.map { it.label }) { label ->
                com.auralis.music.windows.player.CanvasSettings.update(prefs.copy(stageVisual = options.first { it.label == label }))
            }
            Text(desktopText("Auto checks for a matching release. Set a different visual for a song in the full player."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val spotifySignedIn by com.auralis.music.data.network.SpotifySession.signedIn.collectAsState()
        Toggle("Fetch Canvas with your Spotify account", prefs.spotifyAccount && spotifySignedIn) {
            if (spotifySignedIn) com.auralis.music.windows.player.CanvasSettings.update(prefs.copy(spotifyAccount = it))
        }
        Text(desktopText(if (spotifySignedIn) "When SpicyLyrics has no Canvas for a song, ask Spotify with your signed-in account." else "Sign in to Spotify from your profile to use this."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SettingsPage(title: String, back: () -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        com.auralis.music.ui.components.PageHeader(desktopText(title), back, Modifier.padding(bottom = 8.dp))
        val wheelList = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(
            state = wheelList,
            modifier = Modifier.then(desktopListScroll(wheelList)).weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content
        )
    }
}
@Composable
private fun Toggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(desktopText(title), modifier = Modifier.weight(1f)); Switch(checked, change) }
}
@Composable
private fun Choice(title: String, selected: String, options: List<String>, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SettingsHoverSurface(onClick = { expanded = true }, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text(desktopText(title), style = MaterialTheme.typography.titleMedium); Text(desktopText(selected), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(desktopText("Choose ›"))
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
            onSelect = { select(it) }
        )
    }
}

/** Pointer movement updates only this control; persist one value when the gesture ends. */
@Composable
internal fun ResponsiveSettingsSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String, onCommit: (Float) -> Unit) {
    var draft by remember { mutableFloatStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!dragging) draft = value }
    Column {
        Text("${desktopText(label)}: ${format(draft)}")
        Slider(value = draft, onValueChange = { dragging = true; draft = it },
            onValueChangeFinished = { dragging = false; onCommit(draft) }, valueRange = range)
    }
}

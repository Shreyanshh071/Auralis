package com.auralis.music.ui.screens

import com.auralis.music.R
import com.auralis.music.ui.i18n.str

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.ui.platform.LocalView
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LinearScale
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Swipe
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auralis.music.data.datastore.AppearanceSettingsDataStore
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.auralis.music.domain.model.MiniPlayerDesign
import com.auralis.music.domain.model.ImmersiveBlendTarget
import com.auralis.music.domain.model.PlayerDesign
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.ui.player.PlayerBackgroundStyle
import com.auralis.music.ui.theme.AuralisPushedPage
import com.auralis.music.ui.theme.auralisPushParent
import com.auralis.music.ui.theme.dynamicBackground
import com.auralis.music.ui.theme.rememberPushProgress
import com.auralis.music.ui.theme.dynamicPrimary
import com.auralis.music.ui.theme.dynamicSurface
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val APPEARANCE_BG = Color(0xFF13110E)
private val CARD_BG = Color(0xFF201B17)
private val ICON_BOX_BG = Color(0xFF2C251F)
private val ACCENT_TAN = Color(0xFFEBA671)
private val TEXT_SUBTITLE = Color(0xFFA59B90)

@Composable
fun AppearanceScreen(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var launcherIcon by remember(context) { mutableStateOf(LauncherIcon.current(context)) }
    val scope = rememberCoroutineScope()
    val activityScope = LocalLifecycleOwner.current.lifecycleScope
    val dataStore = remember { AppearanceSettingsDataStore(context.applicationContext) }
    val initialSettings = com.auralis.music.ui.theme.LocalAppearanceSettings.current
    val settings by dataStore.settingsFlow.collectAsState(initial = initialSettings)
    val expandedMiniPlayer = settings.miniPlayerDesign == MiniPlayerDesign.EXPANDED.displayName
    val isImmersivePlayer = PlayerDesign.fromDisplayName(settings.playerDesign) == PlayerDesign.IMMERSIVE

    fun update(transform: AppearanceSettings.() -> AppearanceSettings) {
        scope.launch {
            val newSettings = settings.transform()
            dataStore.updateSettings(newSettings, preserveAppStyle = true)
        }
    }

    var activeDialog by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<AppearanceDialogType?>(null) }
    var showMotion by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showThemeAndColors by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var showLyricsSettings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val spotifySignedIn by com.auralis.music.data.network.SpotifySession.signedIn.collectAsState()
    var showSpotifySignInPrompt by remember { mutableStateOf(false) }
    var showSpotifySignIn by remember { mutableStateOf(false) }

    androidx.activity.compose.BackHandler(enabled = true) {
        if (showMotion) {
            showMotion = false
        } else if (showSpotifySignIn) {
            showSpotifySignIn = false
        } else if (activeDialog != null) {
            activeDialog = null
        } else if (showThemeAndColors) {
            showThemeAndColors = false
        } else if (showLyricsSettings) {
            showLyricsSettings = false
        } else if (activeDialog != null) {
            activeDialog = null
        } else {
            onDismiss()
        }
    }

    LaunchedEffect(settings.playerBackgroundStyle) {
        if (PlayerBackgroundStyle.fromKey(settings.playerBackgroundStyle) == PlayerBackgroundStyle.APPLE_MUSIC) {
            update { copy(playerBackgroundStyle = PlayerBackgroundStyle.GRADIENT.displayName) }
        }
    }

    LaunchedEffect(settings.experimentalLyrics) {
        if (settings.experimentalLyrics) {
            update {
                copy(
                    experimentalLyrics = false,
                    lyricsAnimation = com.auralis.music.domain.model.LyricsAnimationMode.METRO_LYRICS.displayName
                )
            }
        }
    }

    val primaryColor = MaterialTheme.dynamicPrimary
    val backgroundColor = MaterialTheme.dynamicBackground
    val surfaceColor = MaterialTheme.dynamicSurface
    val onBackground = MaterialTheme.colorScheme.onBackground
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val outline = MaterialTheme.colorScheme.outline
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    // Theme & colours pushes over this page instead of replacing it on one frame.
    val themePush = rememberPushProgress(showMotion || showThemeAndColors || showLyricsSettings || showSpotifySignIn)

    SettingsPage(
        progressiveBlur = true,
        title = str(R.string.appearance),
        predictiveBack = !showThemeAndColors && !showLyricsSettings && !showSpotifySignIn && !showMotion && activeDialog == null,
        onBack = onDismiss,
        modifier = modifier.auralisPushParent(themePush)
    ) {
        item(key = "hdr_theme") {
            SettingsGroup(str(R.string.theme)) {
                SettingsNavRow(
                    icon = Icons.Default.Palette,
                    title = str(R.string.theme_colors),
                    subtitle = "${com.auralis.music.ui.i18n.UiLabels.of(settings.appTheme)} • ${com.auralis.music.ui.i18n.UiLabels.of(settings.colorPalette)}",
                    destination = themePush,
                    onClick = { showThemeAndColors = true }
                )
                AppearanceClickableItem(
                    icon = Icons.Default.GridView,
                    title = str(R.string.appearance_app_icon),
                    subtitle = str(launcherIcon.label),
                    onClick = { activeDialog = AppearanceDialogType.APP_ICON }
                )
                SettingsNavRow(
                    Icons.Default.Animation,
                    "Motion & animations",
                    if (settings.motion.reduced) "Reduced motion" else "${settings.motion.style.label} · ${speedLabel(settings.motion.speed)}",
                    destination = themePush
                ) { showMotion = true }
                if (com.auralis.music.ui.glass.supportsProgressiveHeaderBlur(settings)) {
                    AppearanceSwitchItem(
                        icon = Icons.Default.VisibilityOff,
                        title = str(R.string.progressive_header_blur),
                        subtitle = str(R.string.progressive_header_blur_summary),
                        isChecked = settings.progressiveHeaderBlur,
                        onCheckedChange = { update { copy(progressiveHeaderBlur = it) } }
                    )
                }
                AppearanceSwitchItem(
                    icon = Icons.Default.Speed,
                    title = str(R.string.enable_high_refresh_rate),
                    subtitle = str(R.string.forces_the_display_to_run_at_its_highest),
                    isChecked = settings.highRefreshRate,
                    onCheckedChange = { update { copy(highRefreshRate = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.AspectRatio,
                    title = str(R.string.landscape_scaling),
                    subtitle = str(R.string.scale_ui_in_landscape_mode_for_larger_sc),
                    isChecked = settings.landscapeScaling,
                    onCheckedChange = { update { copy(landscapeScaling = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.AcUnit,
                    title = str(R.string.snowfall_animation),
                    subtitle = str(R.string.snowfall_animation_description),
                    isChecked = settings.snowfallAnimation,
                    onCheckedChange = { update { copy(snowfallAnimation = it) } }
                )
            }
        }

        item(key = "hdr_performance") {
            SettingsGroup(str(R.string.performance_battery)) {
                AppearanceSwitchItem(
                    icon = Icons.Default.Speed,
                    title = str(R.string.reduce_effects),
                    subtitle = str(R.string.reduce_effects_description),
                    isChecked = settings.reduceEffects,
                    onCheckedChange = { update { copy(reduceEffects = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.BatterySaver,
                    title = str(R.string.reduce_effects_battery_saver),
                    subtitle = str(R.string.reduce_effects_battery_saver_description),
                    isChecked = settings.reduceEffectsOnBatterySaver,
                    onCheckedChange = { update { copy(reduceEffectsOnBatterySaver = it) } }
                )
            }
        }

        item(key = "hdr_mini_player") {
            SettingsGroup(str(R.string.mini_player)) {
                AppearanceClickableItem(
                    icon = Icons.Default.PictureInPictureAlt,
                    title = str(R.string.mini_player_design),
                    subtitle = com.auralis.music.ui.i18n.UiLabels.of(settings.miniPlayerDesign),
                    onClick = { activeDialog = AppearanceDialogType.MINI_PLAYER_DESIGN }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.DarkMode,
                    title = str(R.string.pure_black_mini_player),
                    subtitle = str(R.string.force_deep_amoled_black_background_on_mi),
                    isChecked = settings.pureBlackMiniPlayer,
                    onCheckedChange = { update { copy(pureBlackMiniPlayer = it) } }
                )
                SettingsReveal(!expandedMiniPlayer) {
                    AppearanceClickableItem(
                        icon = Icons.Default.GridView,
                        title = str(R.string.mini_player_background_style),
                        subtitle = if (settings.pureBlackMiniPlayer) str(R.string.unavailable_when_pure_black_is_enabled) else com.auralis.music.ui.player.MiniPlayerBackgrounds.label(settings.miniPlayerBackgroundStyle),
                        onClick = {
                            if (!settings.pureBlackMiniPlayer) {
                                activeDialog = AppearanceDialogType.MINI_PLAYER_BG
                            }
                        }
                    )
                }
            }
        }

        item(key = "hdr_player") {
            SettingsGroup(str(R.string.player)) {
                AppearanceClickableItem(
                    icon = Icons.Default.ColorLens,
                    title = str(R.string.player_design),
                    subtitle = com.auralis.music.ui.i18n.UiLabels.of(settings.playerDesign),
                    onClick = { activeDialog = AppearanceDialogType.PLAYER_DESIGN }
                )
                val resolvedPlayerBg = PlayerBackgroundStyle.fromKey(settings.playerBackgroundStyle).let {
                    if (it == PlayerBackgroundStyle.APPLE_MUSIC) PlayerBackgroundStyle.GRADIENT else it
                }
                // The immersive player draws its own backdrop from the cover, so the style has no effect there.
                AppearanceClickableItem(
                    icon = Icons.Default.GridView,
                    title = str(R.string.player_background_style),
                    subtitle = if (isImmersivePlayer) str(R.string.unavailable_with_immersive_player)
                        else com.auralis.music.ui.i18n.UiLabels.of(resolvedPlayerBg.displayName),
                    onClick = {
                        if (!isImmersivePlayer) {
                            activeDialog = AppearanceDialogType.PLAYER_BG
                        }
                    }
                )
                AppearanceClickableItem(
                    icon = Icons.Default.LinearScale,
                    title = str(R.string.player_slider_style),
                    subtitle = com.auralis.music.ui.i18n.UiLabels.of(settings.playerSliderStyle),
                    onClick = { activeDialog = AppearanceDialogType.PLAYER_SLIDER_STYLE }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.Swipe,
                    title = str(R.string.enable_swipe_to_change_song),
                    subtitle = str(R.string.swipe_horizontally_across_player_to_skip),
                    isChecked = settings.enableSwipeToChangeSong,
                    onCheckedChange = { update { copy(enableSwipeToChangeSong = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.GraphicEq,
                    title = str(R.string.stats_for_nerds),
                    subtitle = str(R.string.show_player_audio_stats_description),
                    isChecked = settings.showPlayerAudioStats,
                    onCheckedChange = { update { copy(showPlayerAudioStats = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.VisibilityOff,
                    title = str(R.string.hide_status_bar_in_player),
                    subtitle = str(R.string.hide_status_bar_in_player_description),
                    isChecked = settings.hideStatusBarOnFullscreen,
                    onCheckedChange = { hidden -> scope.launch { dataStore.setHideStatusBarInPlayer(hidden) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.VisibilityOff,
                    title = str(R.string.hide_navigation_bar_in_player),
                    subtitle = str(R.string.hide_navigation_bar_in_player_description),
                    isChecked = settings.hideNavigationBarInPlayer,
                    onCheckedChange = { hidden -> scope.launch { dataStore.setHideNavigationBarInPlayer(hidden) } }
                )
            }
        }

        if (isImmersivePlayer) {
            item(key = "hdr_immersive_blend") {
                SettingsGroup(str(R.string.immersive_player_blend)) {
                    for (target in ImmersiveBlendTarget.entries) {
                        val (icon, label) = when (target) {
                            ImmersiveBlendTarget.PLAY_PAUSE -> Icons.Default.PlayArrow to R.string.immersive_blend_play_pause
                            ImmersiveBlendTarget.SKIP -> Icons.Default.SkipNext to R.string.immersive_blend_skip
                            ImmersiveBlendTarget.PROGRESS -> Icons.Default.LinearScale to R.string.immersive_blend_progress
                            ImmersiveBlendTarget.VOLUME -> Icons.AutoMirrored.Filled.VolumeUp to R.string.immersive_blend_volume
                            ImmersiveBlendTarget.UTILITIES -> Icons.Default.MoreHoriz to R.string.immersive_blend_utilities
                            ImmersiveBlendTarget.ARTIST -> Icons.Default.Person to R.string.artist_name
                        }
                        AppearanceSwitchItem(
                            icon = icon,
                            title = str(label),
                            subtitle = if (target == ImmersiveBlendTarget.UTILITIES) str(R.string.immersive_blend_utilities_description) else null,
                            isChecked = target in settings.immersiveBlendTargets,
                            onCheckedChange = { enabled -> scope.launch { dataStore.setImmersiveBlendTarget(target, enabled) } }
                        )
                    }
                }
            }
        }

        // Same order as the PC's Appearance: Animated covers, then Canvas.
        item(key = "hdr_animated_covers") {
            SettingsGroup("Animated covers") {
                AppearanceSwitchItem(
                    icon = Icons.Default.Image,
                    title = "Show animated covers",
                    subtitle = "Show animated album artwork on the cover when available.",
                    isChecked = settings.animatedCovers,
                    onCheckedChange = { update { copy(animatedCovers = it) } }
                )
                SettingsReveal(settings.animatedCovers) {
                    val source = com.auralis.music.ui.player.CanvasSource.from(settings.animatedCoverSource)
                    AppearanceClickableItem(
                        icon = Icons.Default.Image,
                        title = "Find them on",
                        subtitle = if (source == com.auralis.music.ui.player.CanvasSource.AUTO)
                            "Auto looks on Apple Music first, then Tidal, then the curated library."
                        else source.label,
                        onClick = { activeDialog = AppearanceDialogType.ANIMATED_COVER_SOURCE }
                    )
                }
            }
        }

        item(key = "hdr_canvas") {
            SettingsGroup("Canvas") {
                AppearanceSwitchItem(
                    icon = Icons.Default.Image,
                    title = "Show Canvas",
                    subtitle = "Allow Spotify Canvas behind the player.",
                    isChecked = settings.spotifyCanvas,
                    onCheckedChange = { update { copy(spotifyCanvas = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.Image,
                    title = "Fetch Canvas with your Spotify account",
                    subtitle = if (spotifySignedIn) "When SpicyLyrics has no Canvas for a song, ask Spotify with your signed-in account."
                        else "Sign in to Spotify to use this.",
                    isChecked = settings.spotifyAccountCanvas && spotifySignedIn,
                    onCheckedChange = { on ->
                        if (!spotifySignedIn) showSpotifySignInPrompt = true
                        else update { copy(spotifyAccountCanvas = on) }
                    }
                )
                SettingsReveal(settings.animatedCovers || settings.spotifyCanvas) {
                    AppearanceSwitchItem(
                        icon = Icons.Default.Image,
                        title = "Load Canvas and animated covers on Wi-Fi only",
                        subtitle = "Keep still artwork when using mobile data",
                        isChecked = settings.animatedCoversWifiOnly,
                        onCheckedChange = { update { copy(animatedCoversWifiOnly = it) } }
                    )
                }
            }
        }

        item(key = "hdr_lyrics") {
            SettingsGroup(str(R.string.lyrics)) {
                SettingsNavRow(
                    icon = Icons.Default.GraphicEq,
                    title = str(R.string.lyrics),
                    subtitle = "${com.auralis.music.ui.i18n.UiLabels.of(com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(settings.lyricsAnimation).displayName)} • ${str(R.string.x_sp, settings.lyricsTextSize.roundToInt())}",
                    destination = themePush,
                    onClick = { showLyricsSettings = true }
                )
            }
        }

        item(key = "hdr_misc") {
            SettingsGroup(str(R.string.misc)) {
                AppearanceSwitchItem(
                    icon = Icons.Default.Swipe,
                    title = str(R.string.swipe_left_to_add_the_song_to_the_queue),
                    subtitle = null,
                    isChecked = settings.swipeLeftQueueRightPlayNext,
                    onCheckedChange = { enabled ->
                        update {
                            copy(
                                swipeLeftQueueRightPlayNext = enabled,
                                swipeToRemoveSongFromPlaylist = if (enabled) false else swipeToRemoveSongFromPlaylist
                            )
                        }
                    }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.Swipe,
                    title = str(R.string.swipe_to_remove_the_song_from_the_playli),
                    subtitle = null,
                    isChecked = settings.swipeToRemoveSongFromPlaylist,
                    onCheckedChange = { enabled ->
                        update {
                            copy(
                                swipeToRemoveSongFromPlaylist = enabled,
                                swipeLeftQueueRightPlayNext = if (enabled) false else swipeLeftQueueRightPlayNext
                            )
                        }
                    }
                )
                AppearanceClickableItem(
                    icon = Icons.Default.ViewModule,
                    title = str(R.string.display_density),
                    subtitle = com.auralis.music.ui.i18n.UiLabels.of(settings.displayDensity),
                    onClick = { activeDialog = AppearanceDialogType.DISPLAY_DENSITY }
                )
            }
        }

        item(key = "hdr_auto_playlists") {
            SettingsGroup(str(R.string.auto_playlists)) {
                AppearanceSwitchItem(
                    icon = Icons.Default.Favorite,
                    title = str(R.string.show_liked_playlist),
                    subtitle = null,
                    isChecked = settings.showLikedPlaylist,
                    onCheckedChange = { update { copy(showLikedPlaylist = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.CheckCircle,
                    title = str(R.string.show_downloaded_playlist),
                    subtitle = null,
                    isChecked = settings.showDownloadedPlaylist,
                    onCheckedChange = { update { copy(showDownloadedPlaylist = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.TrendingUp,
                    title = str(R.string.show_top_most_played_playlist),
                    subtitle = null,
                    isChecked = settings.showTopPlaylist,
                    onCheckedChange = { update { copy(showTopPlaylist = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.TrendingUp,
                    title = str(R.string.show_weekly_most_played_playlist),
                    subtitle = null,
                    isChecked = settings.showWeeklyMostPlaylist,
                    onCheckedChange = { update { copy(showWeeklyMostPlaylist = it) } }
                )
                AppearanceSwitchItem(
                    icon = Icons.Default.TrendingUp,
                    title = str(R.string.show_monthly_most_played_playlist),
                    subtitle = null,
                    isChecked = settings.showMonthlyMostPlaylist,
                    onCheckedChange = { update { copy(showMonthlyMostPlaylist = it) } }
                )
            }
        }
    }

    AuralisPushedPage(page = if (showMotion) Unit else null, parent = themePush) {
        MotionSettingsScreen(settings.motion, onBack = { showMotion = false }) { transform ->
            activityScope.launch { dataStore.editMotion(transform) }
        }
    }

    AuralisPushedPage(page = if (showLyricsSettings) Unit else null, parent = themePush) {
        LyricsSettingsScreen(
            settings = settings,
            onUpdate = { transform -> update(transform) },
            onPickPosition = { activeDialog = AppearanceDialogType.LYRICS_TEXT_POSITION },
            onPickAnimation = { activeDialog = AppearanceDialogType.LYRICS_ANIMATION },
            onBack = { showLyricsSettings = false },
            paused = activeDialog != null
        )
    }

    AuralisPushedPage(page = if (showThemeAndColors) Unit else null, parent = themePush) {
        ThemeAndColorsScreen(
            settings = settings,
            onUpdateSettings = { newS -> update { newS } },
            onAppStyleChange = { style ->
                activityScope.launch { dataStore.setAppSurfaceStyle(style) }
            },
            onBack = { showThemeAndColors = false }
        )
    }

    // "Fetch Canvas with your Spotify account" needs a Spotify session: offer to sign in first.
    if (showSpotifySignInPrompt) com.auralis.music.ui.components.AuralisConfirmDialog(
        title = "Sign in to Spotify",
        message = "Fetching Canvas with your account needs you signed in to Spotify. Sign in now?",
        confirmLabel = "Sign in",
        icon = Icons.AutoMirrored.Filled.Login,
        onConfirm = { showSpotifySignInPrompt = false; showSpotifySignIn = true },
        onDismiss = { showSpotifySignInPrompt = false }
    )

    AuralisPushedPage(page = if (showSpotifySignIn) Unit else null) {
        SpotifySignInScreen(
            onSignedIn = {
                // They signed in to use this, so it is switched on.
                update { copy(spotifyAccountCanvas = true) }
                showSpotifySignIn = false
            },
            onDismiss = { showSpotifySignIn = false }
        )
    }

    // ── OPTION SELECTION DIALOGS ──
    when (activeDialog) {
        AppearanceDialogType.APP_ICON -> {
            val changeFailed = str(R.string.app_icon_change_failed)
            val preferences = remember(context) {
                context.getSharedPreferences("launcher_icon", android.content.Context.MODE_PRIVATE)
            }
            var showNotice by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
            LauncherIconPicker(
                selected = launcherIcon,
                onSelect = { icon ->
                    if (icon == launcherIcon) return@LauncherIconPicker
                    try {
                        icon.enable(context)
                        launcherIcon = icon
                        showNotice = !preferences.getBoolean("hide_refresh_notice", false)
                    } catch (error: IllegalArgumentException) {
                        Toast.makeText(context, changeFailed, Toast.LENGTH_SHORT).show()
                    } catch (error: SecurityException) {
                        Toast.makeText(context, changeFailed, Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { activeDialog = null }
            )
            if (showNotice) {
                com.auralis.music.ui.components.AuralisAlertDialog(
                    onDismissRequest = { showNotice = false },
                    title = { Text(str(R.string.app_icon_refresh_title)) },
                    text = { Text(str(R.string.app_icon_refresh_message)) },
                    confirmButton = {
                        TextButton(onClick = { showNotice = false }) {
                            Text(str(R.string.got_it))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            preferences.edit().putBoolean("hide_refresh_notice", true).apply()
                            showNotice = false
                        }) {
                            Text(str(R.string.app_icon_hide_notice))
                        }
                    }
                )
            }
        }
        AppearanceDialogType.THEME -> {
            AppearanceOptionsDialog(
                title = str(R.string.theme),
                options = listOf("Follow system", "Pure AMOLED Black", "Midnight Velvet Dark", "Light Mode", "Dynamic Material You"),
                selectedOption = settings.appTheme,
                onSelect = {
                    update { copy(appTheme = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.MINI_PLAYER_DESIGN -> {
            AppearanceOptionsDialog(
                title = str(R.string.mini_player_design),
                options = listOf("Expanded mini player", "New mini player", "Classic mini player", "Material3"),
                selectedOption = settings.miniPlayerDesign,
                onSelect = {
                    update { copy(miniPlayerDesign = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.MINI_PLAYER_BG -> if (!expandedMiniPlayer) {
            val bgOptions = com.auralis.music.ui.player.MiniPlayerBackgrounds.options
            AppearanceOptionsDialog(
                title = str(R.string.mini_player_background_style),
                options = bgOptions,
                selectedOption = com.auralis.music.ui.player.MiniPlayerBackgrounds.label(settings.miniPlayerBackgroundStyle),
                onSelect = {
                    update { copy(miniPlayerBackgroundStyle = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.PLAYER_DESIGN -> {
            AppearanceOptionsDialog(
                title = str(R.string.player_design),
                options = listOf("New player", "Old player", "Immersive player"),
                selectedOption = settings.playerDesign,
                onSelect = {
                    update { copy(playerDesign = it, newPlayerDesign = it != "Old player") }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.PLAYER_BG -> {
            val bgOptions = PlayerBackgroundStyle.entries
                .filter { it != PlayerBackgroundStyle.APPLE_MUSIC }
                .map { it.displayName }
            val currentStyle = PlayerBackgroundStyle.fromKey(settings.playerBackgroundStyle).let {
                if (it == PlayerBackgroundStyle.APPLE_MUSIC) PlayerBackgroundStyle.GRADIENT else it
            }
            AppearanceOptionsDialog(
                title = str(R.string.player_background_style),
                options = bgOptions,
                scrollable = true,
                selectedOption = currentStyle.displayName,
                onSelect = {
                    update { copy(playerBackgroundStyle = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.PLAYER_BUTTON_COLORS -> {
            AppearanceOptionsDialog(
                title = str(R.string.player_button_colors),
                options = listOf("Default", "Accent Color", "Dynamic Artwork Vibrant", "Monochrome"),
                selectedOption = settings.playerButtonColors,
                onSelect = {
                    update { copy(playerButtonColors = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.ANIMATED_COVER_SOURCE -> {
            val sources = com.auralis.music.ui.player.CanvasSource.entries
            AppearanceOptionsDialog(
                title = "Find them on",
                options = sources.map { it.label },
                selectedOption = com.auralis.music.ui.player.CanvasSource.from(settings.animatedCoverSource).label,
                onSelect = { label ->
                    update { copy(animatedCoverSource = sources.first { it.label == label }.name) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.PLAYER_SLIDER_STYLE -> {
            PlayerSliderStyleChooserDialog(
                selectedStyle = settings.playerSliderStyle,
                onSelect = {
                    update { copy(playerSliderStyle = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.MINI_PLAYER_SENSITIVITY -> {
            var tempSensitivity by remember { mutableStateOf(settings.miniPlayerSwipeSensitivity.toFloat()) }
            com.auralis.music.ui.components.AuralisSheetDialog(
                onDismissRequest = { activeDialog = null },
                title = { Text(str(R.string.mini_player_swipe_sensitivity), fontWeight = FontWeight.Bold, color = onBackground) },
                text = {
                    Column {
                        Text("${tempSensitivity.roundToInt()}%", color = primaryColor, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Slider(
                            value = tempSensitivity,
                            onValueChange = { tempSensitivity = it },
                            valueRange = 10f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = primaryColor,
                                activeTrackColor = primaryColor,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        update { copy(miniPlayerSwipeSensitivity = tempSensitivity.roundToInt()) }
                        activeDialog = null
                    }) {
                        Text(str(R.string.save), color = primaryColor, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeDialog = null }) {
                        Text(str(R.string.cancel), color = onBackground.copy(alpha = 0.7f))
                    }
                }
            )
        }
        AppearanceDialogType.LYRICS_TEXT_POSITION -> {
            AppearanceOptionsDialog(
                title = str(R.string.lyrics_text_position),
                options = listOf("Left", "Center", "Right"),
                selectedOption = when (settings.lyricsTextPosition.lowercase()) {
                    "left", "start" -> "Left"
                    "right", "end" -> "Right"
                    else -> "Center"
                },
                onSelect = {
                    update { copy(lyricsTextPosition = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.LYRICS_ANIMATION -> {
            AppearanceOptionsDialog(
                title = str(R.string.lyrics_animation),
                options = com.auralis.music.domain.model.LyricsAnimationMode.entries.map { it.displayName },
                selectedOption = com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(settings.lyricsAnimation).displayName,
                onSelect = {
                    update { copy(lyricsAnimation = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.LYRICS_TEXT_SIZE -> {
            var tempSize by remember { mutableFloatStateOf(settings.lyricsTextSize) }
            com.auralis.music.ui.components.AuralisSheetDialog(
                onDismissRequest = { activeDialog = null },
                title = { Text(str(R.string.lyrics_text_size), fontWeight = FontWeight.Bold, color = onBackground) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text(str(R.string.x_sp, tempSize.roundToInt()), color = primaryColor, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Slider(
                            value = tempSize,
                            onValueChange = { tempSize = it },
                            valueRange = 16f..36f,
                            steps = 19,
                            colors = SliderDefaults.colors(
                                thumbColor = primaryColor,
                                activeTrackColor = primaryColor,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        update { copy(lyricsTextSize = tempSize) }
                        activeDialog = null
                    }) {
                        Text(str(R.string.save), color = primaryColor, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { tempSize = 22f }) {
                            Text(str(R.string.reset), color = onBackground.copy(alpha = 0.7f))
                        }
                        TextButton(onClick = { activeDialog = null }) {
                            Text(str(R.string.cancel), color = onBackground.copy(alpha = 0.7f))
                        }
                    }
                }
            )
        }
        AppearanceDialogType.LYRICS_LINE_SPACING -> {
            var tempSpacing by remember { mutableFloatStateOf(settings.lyricsLineSpacing) }
            com.auralis.music.ui.components.AuralisSheetDialog(
                onDismissRequest = { activeDialog = null },
                title = { Text(str(R.string.lyrics_line_spacing), fontWeight = FontWeight.Bold, color = onBackground) },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Text("${String.format(java.util.Locale.US, "%.1f", tempSpacing)}x", color = primaryColor, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        Spacer(modifier = Modifier.height(12.dp))
                        Slider(
                            value = tempSpacing,
                            onValueChange = { tempSpacing = it },
                            valueRange = 1.0f..4.0f,
                            steps = 29,
                            colors = SliderDefaults.colors(
                                thumbColor = primaryColor,
                                activeTrackColor = primaryColor,
                                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        update { copy(lyricsLineSpacing = tempSpacing) }
                        activeDialog = null
                    }) {
                        Text(str(R.string.save), color = primaryColor, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { tempSpacing = 1.3f }) {
                            Text(str(R.string.reset), color = onBackground.copy(alpha = 0.7f))
                        }
                        TextButton(onClick = { activeDialog = null }) {
                            Text(str(R.string.cancel), color = onBackground.copy(alpha = 0.7f))
                        }
                    }
                }
            )
        }
        AppearanceDialogType.DEFAULT_OPEN_TAB -> {
            AppearanceOptionsDialog(
                title = str(R.string.default_open_tab),
                options = listOf("Home", "Explore", "Library"),
                selectedOption = settings.defaultOpenTab,
                onSelect = {
                    update { copy(defaultOpenTab = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.DEFAULT_LIBRARY_CHIP -> {
            AppearanceOptionsDialog(
                title = str(R.string.change_default_library_chip),
                options = listOf("Library", "Playlists", "Songs", "Artists", "Albums"),
                selectedOption = settings.defaultLibraryChip,
                onSelect = {
                    update { copy(defaultLibraryChip = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.GRID_CELL_SIZE -> {
            AppearanceOptionsDialog(
                title = str(R.string.grid_cell_size),
                options = listOf("Small", "Medium", "Large"),
                selectedOption = settings.gridCellSize,
                onSelect = {
                    update { copy(gridCellSize = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        AppearanceDialogType.DISPLAY_DENSITY -> {
            AppearanceOptionsDialog(
                title = str(R.string.display_density),
                options = listOf("Compact (85%)", "Native (100%)", "Large (115%)"),
                selectedOption = settings.displayDensity,
                onSelect = {
                    update { copy(displayDensity = it) }
                    activeDialog = null
                },
                onDismiss = { activeDialog = null }
            )
        }
        null -> {}
    }
}

private enum class AppearanceDialogType {
    APP_ICON,
    THEME,
    MINI_PLAYER_DESIGN,
    MINI_PLAYER_BG,
    PLAYER_DESIGN,
    PLAYER_BG,
    PLAYER_BUTTON_COLORS,
    PLAYER_SLIDER_STYLE,
    ANIMATED_COVER_SOURCE,
    MINI_PLAYER_SENSITIVITY,
    LYRICS_TEXT_POSITION,
    LYRICS_ANIMATION,
    LYRICS_TEXT_SIZE,
    LYRICS_LINE_SPACING,
    DEFAULT_OPEN_TAB,
    DEFAULT_LIBRARY_CHIP,
    GRID_CELL_SIZE,
    DISPLAY_DENSITY
}

@Composable
private fun AppearanceSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) = SettingsSwitchRow(icon, title, subtitle, isChecked, onCheckedChange)

@Composable
private fun AppearanceClickableItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) = SettingsNavRow(icon, title, subtitle, onClick = onClick)

@Composable
private fun AppearanceOptionsDialog(
    title: String,
    options: List<String>,
    selectedOption: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    scrollable: Boolean = false
) {
    com.auralis.music.ui.components.AuralisOptionSheet(
        onDismiss = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp) }
    ) { close ->
        Column(
            modifier = if (scrollable) Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()) else Modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEach { option ->
                com.auralis.music.ui.components.AuralisOptionRow(
                    label = com.auralis.music.ui.i18n.UiLabels.of(option),
                    selected = option.equals(selectedOption, ignoreCase = true),
                    onClick = { close { onSelect(option) } }
                )
            }
        }
    }
}

@Composable
private fun PlayerSliderStyleChooserDialog(
    selectedStyle: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val view = LocalView.current
    val normalizedSelected = when (selectedStyle) {
        "Squiggly Waveform", "Squiggly" -> "Squiggly"
        "Thin Line", "Slim" -> "Slim"
        "Wavy", "Neon Glow" -> "Wavy"
        else -> "Default"
    }

    val styles = listOf(
        listOf("Default", "Wavy"),
        listOf("Slim", "Squiggly")
    )

    // Keep the visual chooser centred, with the real animated slider in each tile.
    com.auralis.music.ui.components.AuralisAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        title = { Text(str(R.string.player_slider_style), fontWeight = FontWeight.Bold, fontSize = 20.sp) },
        text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            styles.forEach { rowStyles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowStyles.forEach { style ->
                        SliderStylePreviewCard(
                            style = style,
                            isSelected = style.equals(normalizedSelected, ignoreCase = true),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSelect(style)
                                onDismiss()
                            }
                        )
                    }
                }
            }
        }
        }
    )
}

@Composable
private fun SliderStylePreviewCard(
    style: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val primaryColor = MaterialTheme.dynamicPrimary
    val borderColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (isSelected) primaryColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f),
        label = "sliderStyleBorder"
    )
    val shape = RoundedCornerShape(20.dp)

    Column(
        modifier = modifier
            .aspectRatio(1f)
            .clip(shape)
            .border(BorderStroke(1.dp, borderColor), shape)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            // The real slider, playing, at a fixed position. Touch is blocked so tapping the
            // preview selects the style instead of seeking.
            Box(modifier = Modifier.fillMaxWidth()) {
                com.auralis.music.ui.components.AuralisPlayerSlider(
                    value = 0.45f,
                    onValueChange = {},
                    onValueChangeFinished = {},
                    isPlaying = true,
                    currentPosMs = 0L,
                    totalDurationMs = 1L,
                    sliderStyle = style,
                    activeTrackColor = primaryColor,
                    inactiveTrackColor = primaryColor.copy(alpha = 0.28f),
                    thumbColor = primaryColor,
                    showTimestamps = false,
                    modifier = Modifier.fillMaxWidth()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                            onClick = onClick
                        )
                )
            }
        }
        Text(
            text = com.auralis.music.ui.i18n.UiLabels.of(style),
            fontSize = 12.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isSelected) 1f else 0.8f)
        )
    }
}

package com.auralis.music.data.datastore

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.preferencesDataStore
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.domain.model.MotionPreferences
import com.auralis.music.domain.model.MotionStyle
import com.auralis.music.domain.model.ImmersiveBlendTarget
import com.auralis.music.domain.model.LyricsAnimationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

internal val APPEARANCE_DEFAULTS_1146 = booleanPreferencesKey("appearance_defaults_1146_applied")

internal object AppearanceDefaults1146Migration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        currentData[APPEARANCE_DEFAULTS_1146] != true

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply {
            this[AppearanceSettingsDataStore.LYRICS_TEXT_POSITION] = "Left"
            this[AppearanceSettingsDataStore.PLAYER_SLIDER_STYLE] = "Slim"
            this[APPEARANCE_DEFAULTS_1146] = true
        }

    override suspend fun cleanUp() = Unit
}

val Context.appearanceSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "auralis_appearance_settings",
    produceMigrations = { listOf(AppearanceDefaults1146Migration) },
    corruptionHandler = ReplaceFileCorruptionHandler {
        emptyPreferences()
    }
)

internal enum class AppSurfaceStyle {
    SOLID, GLASS, FROSTED_LIQUID, FROST, LIGHT
}

internal val AppearanceSettings.appSurfaceStyle: AppSurfaceStyle
    get() = when {
        !liquidGlass -> AppSurfaceStyle.SOLID
        lightGlass -> AppSurfaceStyle.LIGHT
        frostGlass -> AppSurfaceStyle.FROST
        frostedLiquidGlass -> AppSurfaceStyle.FROSTED_LIQUID
        else -> AppSurfaceStyle.GLASS
    }

class AppearanceSettingsDataStore(
    private val context: Context
) {
    private val dataStore = context.appearanceSettingsDataStore

    /**
     * Instantly returns default AppearanceSettings for Frame 0 to guarantee non-blocking startup.
     * Asynchronous updates flow through settingsFlow via StateFlow / collectAsState.
     */
    fun getInitialSettings(): AppearanceSettings {
        return AppearanceSettings()
    }

    companion object {
        /** Shared by startup and persisted preferences so fresh installs use one default profile. */
        internal fun fromPreferences(preferences: Preferences): AppearanceSettings {
            val defaults = AppearanceSettings()
            val legacyExpLyrics = preferences[EXPERIMENTAL_LYRICS] ?: defaults.experimentalLyrics
            val storedAnimation = preferences[LYRICS_ANIMATION]
            val resolvedAnimation = if (legacyExpLyrics && (storedAnimation == null || storedAnimation == "Auralis (Default)")) {
                LyricsAnimationMode.METRO_LYRICS.displayName
            } else {
                storedAnimation ?: defaults.lyricsAnimation
            }

            return AppearanceSettings(
                motion = MotionPreferences(
                    style = MotionStyle.entries.find { it.name == preferences[MOTION_STYLE] } ?: defaults.motion.style,
                    speed = preferences[MOTION_SPEED]?.takeIf { it.isFinite() }?.coerceIn(.5f, 2f) ?: 1f,
                    touchFeedback = preferences[MOTION_TOUCH] ?: defaults.motion.touchFeedback,
                    elementBlur = preferences[MOTION_BLUR] ?: defaults.motion.elementBlur,
                    reduced = preferences[MOTION_REDUCED] ?: defaults.motion.reduced
                ),
                highRefreshRate = preferences[HIGH_REFRESH_RATE] ?: defaults.highRefreshRate,
                landscapeScaling = preferences[LANDSCAPE_SCALING] ?: defaults.landscapeScaling,
                dynamicTheme = preferences[DYNAMIC_THEME] ?: defaults.dynamicTheme,
                dynamicIconColors = preferences[DYNAMIC_ICON_COLORS] ?: defaults.dynamicIconColors,
                liquidGlass = preferences[LIQUID_GLASS] ?: defaults.liquidGlass,
                frostedLiquidGlass = preferences[FROSTED_LIQUID_GLASS] ?: defaults.frostedLiquidGlass,
                frostGlass = preferences[FROST_GLASS] ?: defaults.frostGlass,
                lightGlass = preferences[LIGHT_GLASS] ?: defaults.lightGlass,
                progressiveHeaderBlur = preferences[PROGRESSIVE_HEADER_BLUR] ?: defaults.progressiveHeaderBlur,
                appTheme = preferences[APP_THEME] ?: defaults.appTheme,
                colorPalette = preferences[COLOR_PALETTE] ?: defaults.colorPalette,

                miniPlayerDesign = preferences[MINI_PLAYER_DESIGN] ?: run {
                    when (preferences[NEW_MINI_PLAYER_DESIGN]) {
                        false -> "Classic mini player"
                        true -> "New mini player"
                        null -> defaults.miniPlayerDesign
                    }
                },
                pureBlackMiniPlayer = preferences[PURE_BLACK_MINI_PLAYER] ?: defaults.pureBlackMiniPlayer,
                newMiniPlayerDesign = preferences[NEW_MINI_PLAYER_DESIGN] ?: defaults.newMiniPlayerDesign,
                miniPlayerBackgroundStyle = preferences[MINI_PLAYER_BG_STYLE] ?: defaults.miniPlayerBackgroundStyle,

                playerDesign = preferences[PLAYER_DESIGN] ?: run {
                    when (preferences[NEW_PLAYER_DESIGN]) {
                        false -> "Old player"
                        true -> "New player"
                        null -> defaults.playerDesign
                    }
                },
                newPlayerDesign = (preferences[PLAYER_DESIGN] ?: run {
                    when (preferences[NEW_PLAYER_DESIGN]) {
                        false -> "Old player"
                        true -> "New player"
                        null -> defaults.playerDesign
                    }
                }) != "Old player",
                playerBackgroundStyle = preferences[PLAYER_BG_STYLE] ?: defaults.playerBackgroundStyle,
                hidePlayerThumbnail = preferences[HIDE_PLAYER_THUMBNAIL] ?: defaults.hidePlayerThumbnail,
                cropAlbumArt = preferences[CROP_ALBUM_ART] ?: defaults.cropAlbumArt,
                animatedCovers = preferences[ANIMATED_COVERS] ?: defaults.animatedCovers,
                inlineLyricsNewPlayer = preferences[INLINE_LYRICS_NEW_PLAYER] ?: defaults.inlineLyricsNewPlayer,
                inlineLyricsOldPlayer = preferences[INLINE_LYRICS_OLD_PLAYER] ?: defaults.inlineLyricsOldPlayer,
                inlineLyricsImmersive = preferences[INLINE_LYRICS_IMMERSIVE] ?: defaults.inlineLyricsImmersive,
                animatedCoverSource = preferences[ANIMATED_COVER_SOURCE] ?: defaults.animatedCoverSource,
                animatedCoversWifiOnly = preferences[ANIMATED_COVERS_WIFI_ONLY] ?: defaults.animatedCoversWifiOnly,
                spotifyAccountCanvas = preferences[SPOTIFY_ACCOUNT_CANVAS] ?: defaults.spotifyAccountCanvas,
                // Before Canvas had its own switch it followed "Canvas and animated covers".
                spotifyCanvas = preferences[SPOTIFY_CANVAS] ?: preferences[ANIMATED_COVERS] ?: defaults.spotifyCanvas,
                playerButtonColors = preferences[PLAYER_BUTTON_COLORS] ?: defaults.playerButtonColors,
                immersiveBlendTargets = preferences[IMMERSIVE_BLEND_TARGETS]?.let { enabled ->
                    ImmersiveBlendTarget.entries.filterTo(mutableSetOf()) { it.name in enabled }
                } ?: defaults.immersiveBlendTargets,
                playerSliderStyle = when (preferences[PLAYER_SLIDER_STYLE] ?: defaults.playerSliderStyle) {
                    "Squiggly Waveform", "Squiggly" -> "Squiggly"
                    "Thin Line", "Slim" -> "Slim"
                    "Default" -> "Default"
                    "Wavy", "Neon Glow" -> "Wavy"
                    else -> defaults.playerSliderStyle
                },
                showDownloadButton = preferences[SHOW_DOWNLOAD_BUTTON] ?: defaults.showDownloadButton,
                enableSwipeToChangeSong = preferences[ENABLE_SWIPE_TO_CHANGE_SONG] ?: defaults.enableSwipeToChangeSong,
                showPlayerAudioStats = preferences[SHOW_PLAYER_AUDIO_STATS] ?: defaults.showPlayerAudioStats,
                miniPlayerSwipeSensitivity = preferences[MINI_PLAYER_SWIPE_SENSITIVITY] ?: defaults.miniPlayerSwipeSensitivity,

                experimentalLyrics = legacyExpLyrics,
                lyricsTextPosition = preferences[LYRICS_TEXT_POSITION] ?: defaults.lyricsTextPosition,
                respectAgentPositioning = preferences[RESPECT_AGENT_POSITIONING] ?: defaults.respectAgentPositioning,
                changeLyricsOnTap = preferences[CHANGE_LYRICS_ON_TAP] ?: defaults.changeLyricsOnTap,
                autoScrollLyrics = preferences[AUTO_SCROLL_LYRICS] ?: defaults.autoScrollLyrics,
                hideStatusBarOnFullscreen = preferences[HIDE_STATUS_BAR_ON_FULLSCREEN] ?: defaults.hideStatusBarOnFullscreen,
                hideNavigationBarInPlayer = preferences[HIDE_NAVIGATION_BAR_IN_PLAYER] ?: defaults.hideNavigationBarInPlayer,
                lyricsAnimation = resolvedAnimation,
                enableGlowingLyricsEffect = preferences[ENABLE_GLOWING_LYRICS] ?: defaults.enableGlowingLyricsEffect,
                standardLyricsBlur = preferences[STANDARD_LYRICS_BLUR] ?: defaults.standardLyricsBlur,
                snowfallAnimation = preferences[SNOWFALL_ANIMATION] ?: defaults.snowfallAnimation,
                reduceEffects = preferences[REDUCE_EFFECTS] ?: defaults.reduceEffects,
                reduceEffectsOnBatterySaver = preferences[REDUCE_EFFECTS_ON_BATTERY_SAVER] ?: defaults.reduceEffectsOnBatterySaver,
                lyricsTextSize = preferences[LYRICS_TEXT_SIZE] ?: defaults.lyricsTextSize,
                lyricsLineSpacing = preferences[LYRICS_LINE_SPACING] ?: defaults.lyricsLineSpacing,

                defaultOpenTab = preferences[DEFAULT_OPEN_TAB] ?: defaults.defaultOpenTab,
                defaultLibraryChip = preferences[DEFAULT_LIBRARY_CHIP] ?: defaults.defaultLibraryChip,
                swipeLeftQueueRightPlayNext = preferences[SWIPE_LEFT_QUEUE_RIGHT_PLAY_NEXT] ?: defaults.swipeLeftQueueRightPlayNext,
                swipeToRemoveSongFromPlaylist = preferences[SWIPE_TO_REMOVE_SONG_FROM_PLAYLIST] ?: defaults.swipeToRemoveSongFromPlaylist,
                slimBottomNavigationBar = preferences[SLIM_BOTTOM_NAV_BAR] ?: defaults.slimBottomNavigationBar,
                listenTogetherInTopBar = preferences[LISTEN_TOGETHER_IN_TOP_BAR] ?: defaults.listenTogetherInTopBar,
                gridCellSize = preferences[GRID_CELL_SIZE] ?: defaults.gridCellSize,
                displayDensity = preferences[DISPLAY_DENSITY] ?: defaults.displayDensity,

                showLikedPlaylist = preferences[SHOW_LIKED_PLAYLIST] ?: defaults.showLikedPlaylist,
                showDownloadedPlaylist = preferences[SHOW_DOWNLOADED_PLAYLIST] ?: defaults.showDownloadedPlaylist,
                showTopPlaylist = preferences[SHOW_TOP_PLAYLIST] ?: defaults.showTopPlaylist,
                showWeeklyMostPlaylist = preferences[SHOW_WEEKLY_MOST_PLAYLIST] ?: defaults.showWeeklyMostPlaylist,
                showMonthlyMostPlaylist = preferences[SHOW_MONTHLY_MOST_PLAYLIST] ?: defaults.showMonthlyMostPlaylist,
                showCachedPlaylist = preferences[SHOW_CACHED_PLAYLIST] ?: defaults.showCachedPlaylist,
                showUploadedPlaylist = preferences[SHOW_UPLOADED_PLAYLIST] ?: defaults.showUploadedPlaylist
            )
        }

        private val MOTION_STYLE = stringPreferencesKey("motion_style")
        private val MOTION_SPEED = floatPreferencesKey("motion_speed")
        private val MOTION_TOUCH = booleanPreferencesKey("motion_touch")
        private val MOTION_BLUR = booleanPreferencesKey("motion_blur")
        private val MOTION_REDUCED = booleanPreferencesKey("motion_reduced")

        // Theme
        val HIGH_REFRESH_RATE = booleanPreferencesKey("high_refresh_rate")
        val LANDSCAPE_SCALING = booleanPreferencesKey("landscape_scaling")
        val DYNAMIC_THEME = booleanPreferencesKey("dynamic_theme")
        val DYNAMIC_ICON_COLORS = booleanPreferencesKey("dynamic_icon_colors")
        val LIQUID_GLASS = booleanPreferencesKey("liquid_glass")
        val FROSTED_LIQUID_GLASS = booleanPreferencesKey("frosted_liquid_glass")
        val FROST_GLASS = booleanPreferencesKey("frost_glass")
        val LIGHT_GLASS = booleanPreferencesKey("light_glass")
        val PROGRESSIVE_HEADER_BLUR = booleanPreferencesKey("progressive_header_blur")
        val APP_THEME = stringPreferencesKey("app_theme")
        val COLOR_PALETTE = stringPreferencesKey("color_palette")

        // Mini-player
        val MINI_PLAYER_DESIGN = stringPreferencesKey("mini_player_design")
        val PURE_BLACK_MINI_PLAYER = booleanPreferencesKey("pure_black_mini_player")
        val NEW_MINI_PLAYER_DESIGN = booleanPreferencesKey("new_mini_player_design")
        val MINI_PLAYER_BG_STYLE = stringPreferencesKey("mini_player_bg_style")

        // Player
        val PLAYER_DESIGN = stringPreferencesKey("player_design")
        val NEW_PLAYER_DESIGN = booleanPreferencesKey("new_player_design")
        val PLAYER_BG_STYLE = stringPreferencesKey("player_bg_style")
        val HIDE_PLAYER_THUMBNAIL = booleanPreferencesKey("hide_player_thumbnail")
        val CROP_ALBUM_ART = booleanPreferencesKey("crop_album_art")
        val ANIMATED_COVERS = booleanPreferencesKey("animated_covers")
        val INLINE_LYRICS_NEW_PLAYER = booleanPreferencesKey("inline_lyrics_new_player")
        val INLINE_LYRICS_OLD_PLAYER = booleanPreferencesKey("inline_lyrics_old_player")
        val INLINE_LYRICS_IMMERSIVE = booleanPreferencesKey("inline_lyrics_immersive")
        val ANIMATED_COVER_SOURCE = stringPreferencesKey("animated_cover_source")
        val ANIMATED_COVERS_WIFI_ONLY = booleanPreferencesKey("animated_covers_wifi_only")
        val SPOTIFY_ACCOUNT_CANVAS = booleanPreferencesKey("spotify_account_canvas")
        val SPOTIFY_CANVAS = booleanPreferencesKey("spotify_canvas")
        val PLAYER_BUTTON_COLORS = stringPreferencesKey("player_button_colors")
        val PLAYER_SLIDER_STYLE = stringPreferencesKey("player_slider_style")
        val IMMERSIVE_BLEND_TARGETS = stringSetPreferencesKey("immersive_blend_targets")
        val SHOW_DOWNLOAD_BUTTON = booleanPreferencesKey("show_download_button")
        val ENABLE_SWIPE_TO_CHANGE_SONG = booleanPreferencesKey("enable_swipe_to_change_song")
        val SHOW_PLAYER_AUDIO_STATS = booleanPreferencesKey("show_player_audio_stats")
        val MINI_PLAYER_SWIPE_SENSITIVITY = intPreferencesKey("mini_player_swipe_sensitivity")

        // Lyrics
        val EXPERIMENTAL_LYRICS = booleanPreferencesKey("experimental_lyrics")
        val LYRICS_TEXT_POSITION = stringPreferencesKey("lyrics_text_position")
        val RESPECT_AGENT_POSITIONING = booleanPreferencesKey("respect_agent_positioning")
        val CHANGE_LYRICS_ON_TAP = booleanPreferencesKey("change_lyrics_on_tap")
        val AUTO_SCROLL_LYRICS = booleanPreferencesKey("auto_scroll_lyrics")
        val HIDE_STATUS_BAR_ON_FULLSCREEN = booleanPreferencesKey("hide_status_bar_on_fullscreen")
        val HIDE_NAVIGATION_BAR_IN_PLAYER = booleanPreferencesKey("hide_navigation_bar_in_player")
        val LYRICS_ANIMATION = stringPreferencesKey("lyrics_animation")
        val ENABLE_GLOWING_LYRICS = booleanPreferencesKey("enable_glowing_lyrics")
        val STANDARD_LYRICS_BLUR = booleanPreferencesKey("standard_lyrics_blur")
        val SNOWFALL_ANIMATION = booleanPreferencesKey("snowfall_animation")
        val REDUCE_EFFECTS = booleanPreferencesKey("reduce_effects")
        val REDUCE_EFFECTS_ON_BATTERY_SAVER = booleanPreferencesKey("reduce_effects_on_battery_saver")
        val LYRICS_TEXT_SIZE = floatPreferencesKey("lyrics_text_size")
        val LYRICS_LINE_SPACING = floatPreferencesKey("lyrics_line_spacing")

        // Misc
        val DEFAULT_OPEN_TAB = stringPreferencesKey("default_open_tab")
        val DEFAULT_LIBRARY_CHIP = stringPreferencesKey("default_library_chip")
        val SWIPE_LEFT_QUEUE_RIGHT_PLAY_NEXT = booleanPreferencesKey("swipe_left_queue_right_play_next")
        val SWIPE_TO_REMOVE_SONG_FROM_PLAYLIST = booleanPreferencesKey("swipe_to_remove_song_from_playlist")
        val SLIM_BOTTOM_NAV_BAR = booleanPreferencesKey("slim_bottom_nav_bar")
        val LISTEN_TOGETHER_IN_TOP_BAR = booleanPreferencesKey("listen_together_in_top_bar")
        val GRID_CELL_SIZE = stringPreferencesKey("grid_cell_size")
        val DISPLAY_DENSITY = stringPreferencesKey("display_density")

        // Auto playlists
        val SHOW_LIKED_PLAYLIST = booleanPreferencesKey("show_liked_playlist")
        val SHOW_DOWNLOADED_PLAYLIST = booleanPreferencesKey("show_downloaded_playlist")
        val SHOW_TOP_PLAYLIST = booleanPreferencesKey("show_top_playlist")
        val SHOW_WEEKLY_MOST_PLAYLIST = booleanPreferencesKey("show_weekly_most_playlist")
        val SHOW_MONTHLY_MOST_PLAYLIST = booleanPreferencesKey("show_monthly_most_playlist")
        val SHOW_CACHED_PLAYLIST = booleanPreferencesKey("show_cached_playlist")
        val SHOW_UPLOADED_PLAYLIST = booleanPreferencesKey("show_uploaded_playlist")
    }

    // Update only motion keys, so a simultaneous style or speed change cannot overwrite its neighbour.
    suspend fun editMotion(transform: MotionPreferences.() -> MotionPreferences) {
        try {
            dataStore.edit { preferences ->
                val motion = fromPreferences(preferences).motion.transform()
                preferences[MOTION_STYLE] = motion.style.name
                preferences[MOTION_SPEED] = motion.speed
                preferences[MOTION_TOUCH] = motion.touchFeedback
                preferences[MOTION_BLUR] = motion.elementBlur
                preferences[MOTION_REDUCED] = motion.reduced
            }
        } catch (error: IOException) {
            android.util.Log.e("AppearanceSettings", "Failed to save motion preferences", error)
        }
    }

    val settingsFlow: Flow<AppearanceSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException || exception is androidx.datastore.core.CorruptionException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences -> fromPreferences(preferences) }

    suspend fun updateSettings(settings: AppearanceSettings, preserveAppStyle: Boolean = false) {
        try {
            dataStore.edit { preferences ->
                preferences[HIGH_REFRESH_RATE] = settings.highRefreshRate
                preferences[LANDSCAPE_SCALING] = settings.landscapeScaling
                preferences[DYNAMIC_THEME] = settings.dynamicTheme
                preferences[DYNAMIC_ICON_COLORS] = settings.dynamicIconColors
                if (!preserveAppStyle) {
                    preferences[LIQUID_GLASS] = settings.liquidGlass
                    preferences[FROSTED_LIQUID_GLASS] = settings.frostedLiquidGlass
                    preferences[FROST_GLASS] = settings.frostGlass
                    preferences[LIGHT_GLASS] = settings.lightGlass
                }
                preferences[PROGRESSIVE_HEADER_BLUR] = settings.progressiveHeaderBlur
                preferences[APP_THEME] = settings.appTheme
                preferences[COLOR_PALETTE] = settings.colorPalette

                preferences[MINI_PLAYER_DESIGN] = settings.miniPlayerDesign
                preferences[PURE_BLACK_MINI_PLAYER] = settings.pureBlackMiniPlayer
                preferences[NEW_MINI_PLAYER_DESIGN] = (settings.miniPlayerDesign != "Classic mini player")
                preferences[MINI_PLAYER_BG_STYLE] = settings.miniPlayerBackgroundStyle

                preferences[PLAYER_DESIGN] = settings.playerDesign
                preferences[NEW_PLAYER_DESIGN] = (settings.playerDesign != "Old player")
                preferences[PLAYER_BG_STYLE] = settings.playerBackgroundStyle
                preferences[HIDE_PLAYER_THUMBNAIL] = settings.hidePlayerThumbnail
                preferences[CROP_ALBUM_ART] = settings.cropAlbumArt
                preferences[ANIMATED_COVERS] = settings.animatedCovers
                preferences[INLINE_LYRICS_NEW_PLAYER] = settings.inlineLyricsNewPlayer
                preferences[INLINE_LYRICS_OLD_PLAYER] = settings.inlineLyricsOldPlayer
                preferences[INLINE_LYRICS_IMMERSIVE] = settings.inlineLyricsImmersive
                preferences[ANIMATED_COVER_SOURCE] = settings.animatedCoverSource
                preferences[ANIMATED_COVERS_WIFI_ONLY] = settings.animatedCoversWifiOnly
                preferences[SPOTIFY_ACCOUNT_CANVAS] = settings.spotifyAccountCanvas
                preferences[SPOTIFY_CANVAS] = settings.spotifyCanvas
                preferences[PLAYER_BUTTON_COLORS] = settings.playerButtonColors
                preferences[PLAYER_SLIDER_STYLE] = settings.playerSliderStyle
                preferences[SHOW_DOWNLOAD_BUTTON] = settings.showDownloadButton
                preferences[ENABLE_SWIPE_TO_CHANGE_SONG] = settings.enableSwipeToChangeSong
                preferences[SHOW_PLAYER_AUDIO_STATS] = settings.showPlayerAudioStats
                preferences[MINI_PLAYER_SWIPE_SENSITIVITY] = settings.miniPlayerSwipeSensitivity

                preferences[EXPERIMENTAL_LYRICS] = settings.experimentalLyrics
                preferences[LYRICS_TEXT_POSITION] = settings.lyricsTextPosition
                preferences[RESPECT_AGENT_POSITIONING] = settings.respectAgentPositioning
                preferences[CHANGE_LYRICS_ON_TAP] = settings.changeLyricsOnTap
                preferences[AUTO_SCROLL_LYRICS] = settings.autoScrollLyrics
                preferences[HIDE_STATUS_BAR_ON_FULLSCREEN] = settings.hideStatusBarOnFullscreen
                preferences[HIDE_NAVIGATION_BAR_IN_PLAYER] = settings.hideNavigationBarInPlayer
                preferences[LYRICS_ANIMATION] = settings.lyricsAnimation
                preferences[ENABLE_GLOWING_LYRICS] = settings.enableGlowingLyricsEffect
                preferences[STANDARD_LYRICS_BLUR] = settings.standardLyricsBlur
                preferences[SNOWFALL_ANIMATION] = settings.snowfallAnimation
                preferences[REDUCE_EFFECTS] = settings.reduceEffects
                preferences[REDUCE_EFFECTS_ON_BATTERY_SAVER] = settings.reduceEffectsOnBatterySaver
                preferences[LYRICS_TEXT_SIZE] = settings.lyricsTextSize
                preferences[LYRICS_LINE_SPACING] = settings.lyricsLineSpacing

                preferences[DEFAULT_OPEN_TAB] = settings.defaultOpenTab
                preferences[DEFAULT_LIBRARY_CHIP] = settings.defaultLibraryChip
                preferences[SWIPE_LEFT_QUEUE_RIGHT_PLAY_NEXT] = settings.swipeLeftQueueRightPlayNext
                preferences[SWIPE_TO_REMOVE_SONG_FROM_PLAYLIST] = settings.swipeToRemoveSongFromPlaylist
                preferences[SLIM_BOTTOM_NAV_BAR] = settings.slimBottomNavigationBar
                preferences[LISTEN_TOGETHER_IN_TOP_BAR] = settings.listenTogetherInTopBar
                preferences[GRID_CELL_SIZE] = settings.gridCellSize
                preferences[DISPLAY_DENSITY] = settings.displayDensity

                preferences[SHOW_LIKED_PLAYLIST] = settings.showLikedPlaylist
                preferences[SHOW_DOWNLOADED_PLAYLIST] = settings.showDownloadedPlaylist
                preferences[SHOW_TOP_PLAYLIST] = settings.showTopPlaylist
                preferences[SHOW_WEEKLY_MOST_PLAYLIST] = settings.showWeeklyMostPlaylist
                preferences[SHOW_MONTHLY_MOST_PLAYLIST] = settings.showMonthlyMostPlaylist
                preferences[SHOW_CACHED_PLAYLIST] = settings.showCachedPlaylist
                preferences[SHOW_UPLOADED_PLAYLIST] = settings.showUploadedPlaylist
            }
        } catch (e: Exception) {
            android.util.Log.e("AppearanceSettings", "Failed to update appearance settings", e)
        }
    }

    internal suspend fun setAppSurfaceStyle(style: AppSurfaceStyle) {
        try {
            dataStore.edit { preferences ->
                preferences[LIQUID_GLASS] = style != AppSurfaceStyle.SOLID
                preferences[FROSTED_LIQUID_GLASS] = style == AppSurfaceStyle.FROSTED_LIQUID
                preferences[FROST_GLASS] = style == AppSurfaceStyle.FROST
                preferences[LIGHT_GLASS] = style == AppSurfaceStyle.LIGHT
            }
        } catch (error: IOException) {
            android.util.Log.e("AppearanceSettings", "Failed to save app style", error)
        }
    }

    suspend fun setImmersiveBlendTarget(target: ImmersiveBlendTarget, enabled: Boolean) {
        // Merge against the saved set so overlapping toggles keep each other's edits.
        dataStore.edit { preferences ->
            val current = preferences[IMMERSIVE_BLEND_TARGETS] ?: ImmersiveBlendTarget.entries.mapTo(mutableSetOf()) { it.name }
            preferences[IMMERSIVE_BLEND_TARGETS] = if (enabled) current + target.name else current - target.name
        }
    }

    suspend fun setHideStatusBarInPlayer(hidden: Boolean) {
        dataStore.edit { it[HIDE_STATUS_BAR_ON_FULLSCREEN] = hidden }
    }

    suspend fun setHideNavigationBarInPlayer(hidden: Boolean) {
        dataStore.edit { it[HIDE_NAVIGATION_BAR_IN_PLAYER] = hidden }
    }

    suspend fun hideMostPlayedPlaylist(playlistId: String) {
        val key = when (playlistId) {
            "smart_top_50" -> SHOW_TOP_PLAYLIST
            "smart_weekly_most" -> SHOW_WEEKLY_MOST_PLAYLIST
            "smart_monthly_most" -> SHOW_MONTHLY_MOST_PLAYLIST
            else -> return
        }
        dataStore.edit { it[key] = false }
    }
}

package com.auralis.music

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.auralis.music.data.datastore.AppearanceSettingsDataStore
import com.auralis.music.data.datastore.AppearanceDefaults1146Migration
import kotlinx.coroutines.runBlocking
import com.auralis.music.domain.model.AppearanceSettings
import com.auralis.music.domain.model.ImmersiveBlendTarget
import com.auralis.music.ui.theme.shouldReduceEffects
import com.auralis.music.ui.theme.withReducedEffects
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceDefaultsTest {
    @Test
    fun `1146 upgrades existing appearance once and preserves subsequent choices`() = runBlocking {
        val oldPreferences = mutablePreferencesOf(
            AppearanceSettingsDataStore.LYRICS_TEXT_POSITION to "Right",
            AppearanceSettingsDataStore.PLAYER_SLIDER_STYLE to "Wavy",
            AppearanceSettingsDataStore.LIGHT_GLASS to true
        )
        assertTrue(AppearanceDefaults1146Migration.shouldMigrate(oldPreferences))
        val migrated = AppearanceDefaults1146Migration.migrate(oldPreferences)
        val settings = AppearanceSettingsDataStore.fromPreferences(migrated)
        assertEquals("Left", settings.lyricsTextPosition)
        assertEquals("Slim", settings.playerSliderStyle)
        assertTrue(settings.lightGlass)
        val customized = migrated.toMutablePreferences().apply {
            this[AppearanceSettingsDataStore.LYRICS_TEXT_POSITION] = "Centre"
            this[AppearanceSettingsDataStore.PLAYER_SLIDER_STYLE] = "Wavy"
        }
        assertFalse(AppearanceDefaults1146Migration.shouldMigrate(customized))
        assertEquals("Centre", AppearanceSettingsDataStore.fromPreferences(customized).lyricsTextPosition)
        assertEquals("Wavy", AppearanceSettingsDataStore.fromPreferences(customized).playerSliderStyle)
    }

    @Test
    fun `light glass requires an explicit saved choice`() {
        val preferences = mutablePreferencesOf(AppearanceSettingsDataStore.LIQUID_GLASS to true)
        assertFalse(AppearanceSettingsDataStore.fromPreferences(preferences).lightGlass)
        preferences[AppearanceSettingsDataStore.LIGHT_GLASS] = true
        assertTrue(AppearanceSettingsDataStore.fromPreferences(preferences).lightGlass)
    }

    @Test
    fun `battery saver changes drawing settings without changing saved choices`() {
        val saved = AppearanceSettings(
            liquidGlass = true, lightGlass = true, reduceEffectsOnBatterySaver = true
        )
        assertFalse(saved.shouldReduceEffects(batterySaverOn = false))
        assertTrue(saved.shouldReduceEffects(batterySaverOn = true))

        val drawing = saved.withReducedEffects()
        assertTrue(drawing.reduceEffects)
        assertFalse(drawing.liquidGlass)
        assertFalse(drawing.animatedCovers)
        assertFalse(drawing.spotifyCanvas)
        assertFalse(drawing.highRefreshRate)
        assertEquals(saved.lyricsAnimation, drawing.lyricsAnimation)
        assertTrue(saved.liquidGlass && saved.lightGlass && saved.highRefreshRate)
    }

    @Test
    fun `fresh install matches phone appearance with liquid glass off by default`() {
        val snapshot = javaClass.getResourceAsStream("/appearance/personal-defaults.json")!!
            .bufferedReader().use { JSONObject(it.readText()) }
        val preferences = mutablePreferencesOf()
        snapshot.keys().forEach { key ->
            when (val value = snapshot.get(key)) {
                is Boolean -> preferences[booleanPreferencesKey(key)] = value
                is Int -> preferences[intPreferencesKey(key)] = value
                is Number -> preferences[floatPreferencesKey(key)] = value.toFloat()
                is String -> preferences[stringPreferencesKey(key)] = value
                else -> error("Unsupported appearance setting: $key")
            }
        }
        assertEquals(50, snapshot.length())
        val phoneSettings = AppearanceSettingsDataStore.fromPreferences(preferences)
        assertEquals(phoneSettings.copy(liquidGlass = false), AppearanceSettings())
        assertEquals(phoneSettings.copy(liquidGlass = false), AppearanceSettingsDataStore.fromPreferences(emptyPreferences()))
        assertTrue(phoneSettings.liquidGlass) // An existing saved choice still wins.
    }

    @Test
    fun `saved choices override defaults including legacy new player flag`() {
        val preferences = mutablePreferencesOf(
            AppearanceSettingsDataStore.NEW_PLAYER_DESIGN to true,
            AppearanceSettingsDataStore.LIQUID_GLASS to false,
            AppearanceSettingsDataStore.LYRICS_ANIMATION to "Fade",
            AppearanceSettingsDataStore.MINI_PLAYER_BG_STYLE to "Blur",
            AppearanceSettingsDataStore.SHOW_TOP_PLAYLIST to true
        )
        val settings = AppearanceSettingsDataStore.fromPreferences(preferences)
        assertEquals("New player", settings.playerDesign)
        assertTrue(settings.newPlayerDesign)
        assertFalse(settings.liquidGlass)
        assertEquals("Fade", settings.lyricsAnimation)
        assertEquals("Blur", settings.miniPlayerBackgroundStyle)
        assertTrue(settings.showTopPlaylist)
        preferences[AppearanceSettingsDataStore.PLAYER_DESIGN] = "Immersive player"
        assertEquals("Immersive player", AppearanceSettingsDataStore.fromPreferences(preferences).playerDesign)
    }

    @Test
    fun `player system bars are separate saved preferences`() {
        val statusOnly = AppearanceSettingsDataStore.fromPreferences(
            mutablePreferencesOf(AppearanceSettingsDataStore.HIDE_STATUS_BAR_ON_FULLSCREEN to true)
        )
        assertTrue(statusOnly.hideStatusBarOnFullscreen)
        assertFalse(statusOnly.hideNavigationBarInPlayer)

        val navigationOnly = AppearanceSettingsDataStore.fromPreferences(
            mutablePreferencesOf(AppearanceSettingsDataStore.HIDE_NAVIGATION_BAR_IN_PLAYER to true)
        )
        assertFalse(navigationOnly.hideStatusBarOnFullscreen)
        assertTrue(navigationOnly.hideNavigationBarInPlayer)
    }

    @Test
    fun `immersive blend accepts individual choices and preserves all off`() {
        val key = AppearanceSettingsDataStore.IMMERSIVE_BLEND_TARGETS
        val preferences = mutablePreferencesOf(key to setOf("PLAY_PAUSE", "VOLUME", "unknown"))
        assertEquals(
            setOf(ImmersiveBlendTarget.PLAY_PAUSE, ImmersiveBlendTarget.VOLUME),
            AppearanceSettingsDataStore.fromPreferences(preferences).immersiveBlendTargets
        )
        preferences[key] = emptySet()
        assertTrue(AppearanceSettingsDataStore.fromPreferences(preferences).immersiveBlendTargets.isEmpty())
        assertEquals(
            ImmersiveBlendTarget.entries.toSet(),
            AppearanceSettingsDataStore.fromPreferences(emptyPreferences()).immersiveBlendTargets
        )
    }

    @Test
    fun `legacy experimental lyrics still migrate and saved slider aliases normalize`() {
        val preferences = mutablePreferencesOf(
            AppearanceSettingsDataStore.EXPERIMENTAL_LYRICS to true,
            AppearanceSettingsDataStore.PLAYER_SLIDER_STYLE to "Thin Line"
        )
        val settings = AppearanceSettingsDataStore.fromPreferences(preferences)
        assertEquals("MetroLyrics", settings.lyricsAnimation)
        assertEquals("Slim", settings.playerSliderStyle)
        preferences[AppearanceSettingsDataStore.LYRICS_ANIMATION] = "Spicy Lyrics"
        assertEquals("Spicy Lyrics", AppearanceSettingsDataStore.fromPreferences(preferences).lyricsAnimation)
    }
}

package com.auralis.music.windows.settings

import androidx.datastore.preferences.core.edit
import com.auralis.music.data.datastore.DiscordRpcDataStore
import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.desktop.settings.DesktopDataStores
import com.auralis.music.domain.model.AiTranslationSettings
import com.auralis.music.domain.model.AudioQuality
import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourceKind
import com.auralis.music.domain.model.LosslessSourcesSettings
import com.auralis.music.domain.model.SettingsBackupCodec
import com.auralis.music.util.KeyValueStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class InMemoryStore : KeyValueStore {
    private val map = linkedMapOf<String, String>()
    override fun getString(key: String, default: String): String? = map[key] ?: default
    override fun putStrings(values: Map<String, String>) {
        map.putAll(values)
    }
    override fun clear() {
        map.clear()
    }
}

class DesktopSettingsBackupTest {

    @Test
    fun `export without secrets omits keys and never leaks discord auth`() = runTest {
        val dir = Files.createTempDirectory("auralis-backup-src").toFile()
        try {
            val stores = DesktopDataStores(dir)
            stores.settings.setAudioQuality(AudioQuality.HIGH)
            stores.appearance.updateSettings(stores.appearance.getInitialSettings().copy(liquidGlass = false, appTheme = "DARK"))
            stores.content.update {
                it.copy(contentCountry = "JP", spicyLyricsApiKey = "spicy-secret", proxyUsername = "user", proxyPassword = "pw")
            }
            stores.aiTranslation.updateSettings(AiTranslationSettings(apiKey = "ai-secret", targetLanguage = "Japanese"))
            stores.rawStoresByName()["discord_rpc_preferences"]!!.edit { prefs ->
                prefs[DiscordRpcDataStore.DISCORD_TOKEN] = "discord-secret-token"
                prefs[DiscordRpcDataStore.IS_LOGGED_IN] = true
                prefs[DiscordRpcDataStore.ENABLE_RICH_PRESENCE] = true
            }
            LosslessSourcesManager.init(InMemoryStore())
            LosslessSourcesManager.update {
                LosslessSourcesSettings(
                    enabled = true,
                    wifiOnly = false,
                    sources = listOf(LosslessSourceConfig("1", "Muzo", LosslessSourceKind.MUZO_DIRECT, "https://data.kouzu.in", "muzo-secret"))
                )
            }

            val stripped = DesktopSettingsBackupManager.exportPayload(
                stores = stores,
                includeSecrets = false,
                appVersion = "1.0.0",
                includePlatformSingletons = false
            )
            assertNull(stripped.content["spicy_lyrics_api_key"])
            assertNull(stripped.content["proxy_username"])
            assertNull(stripped.content["proxy_password"])
            assertNull(stripped.aiTranslation["ai_api_key"])
            assertNull(stripped.losslessSources)
            assertNull(stripped.discordRpc["discord_token"])
            assertNull(stripped.discordRpc["discord_is_logged_in"])
            assertEquals(true, stripped.discordRpc["discord_enable_rich_presence"]?.boolValue)

            // Restoring stripped backup onto a device that has its own secrets preserves those secrets.
            val targetDir = Files.createTempDirectory("auralis-backup-dst").toFile()
            try {
                val target = DesktopDataStores(targetDir)
                target.content.update { it.copy(spicyLyricsApiKey = "local-spicy") }
                target.aiTranslation.updateSettings(AiTranslationSettings(apiKey = "local-ai"))
                target.rawStoresByName()["discord_rpc_preferences"]!!.edit { prefs ->
                    prefs[DiscordRpcDataStore.DISCORD_TOKEN] = "local-discord-token"
                    prefs[DiscordRpcDataStore.IS_LOGGED_IN] = true
                }

                DesktopSettingsBackupManager.restorePayload(target, stripped, restorePlatformSingletons = false).getOrThrow()

                assertEquals("JP", target.content.settingsFlow.first().contentCountry)
                assertEquals("local-spicy", target.content.settingsFlow.first().spicyLyricsApiKey)
                assertEquals("Japanese", target.aiTranslation.settingsFlow.first().targetLanguage)
                assertEquals("local-ai", target.aiTranslation.settingsFlow.first().apiKey)
                val targetDiscord = target.discord.settingsFlow.first()
                assertEquals("local-discord-token", targetDiscord.discordToken)
                assertTrue(targetDiscord.enableRichPresence)
                assertEquals(false, target.appearance.settingsFlow.first().liquidGlass)
                assertEquals(AudioQuality.HIGH, target.settings.settingsFlow.first().audioQuality)
            } finally {
                targetDir.deleteRecursively()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `write and read roundtrip with secrets restores full configuration`() = runTest {
        val dir = Files.createTempDirectory("auralis-backup-full-src").toFile()
        val backupFile = File(dir, "backup.json")
        try {
            val stores = DesktopDataStores(dir)
            stores.settings.setPlaybackRate(1.5f)
            stores.aiTranslation.updateSettings(AiTranslationSettings(apiKey = "openrouter-key", model = "test-model"))
            LosslessSourcesManager.init(InMemoryStore())
            LosslessSourcesManager.update {
                LosslessSourcesSettings(
                    enabled = true,
                    wifiOnly = true,
                    sources = listOf(LosslessSourceConfig("id-1", "Muzo", LosslessSourceKind.MUZO_DIRECT, "https://data.kouzu.in", "mk_123"))
                )
            }

            DesktopSettingsBackupManager.writeToFile(
                stores = stores,
                file = backupFile,
                includeSecrets = true,
                includePlatformSingletons = false
            ).getOrThrow()
            val payload = DesktopSettingsBackupManager.readFromFile(backupFile).getOrThrow()

            val targetDir = Files.createTempDirectory("auralis-backup-full-dst").toFile()
            try {
                val target = DesktopDataStores(targetDir)
                LosslessSourcesManager.init(InMemoryStore())
                DesktopSettingsBackupManager.restorePayload(target, payload, restorePlatformSingletons = false).getOrThrow()

                assertEquals(1.5f, target.settings.settingsFlow.first().playbackRate)
                assertEquals("openrouter-key", target.aiTranslation.settingsFlow.first().apiKey)
                assertEquals("test-model", target.aiTranslation.settingsFlow.first().model)
                assertEquals("mk_123", LosslessSourcesManager.settings.value.sources.single().apiKey)
                assertTrue(LosslessSourcesManager.settings.value.enabled)
            } finally {
                targetDir.deleteRecursively()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `desktop preferences replaceAll preserves transient keys and applies snapshot`() {
        val src = DesktopPreferencesStore(InMemoryStore())
        src.set("zoom", 1.25)
        src.set("roundness", 18.0)
        src.set("fontRevision", 4)
        val exported = src.exportFilteredJson(SettingsBackupCodec.DESKTOP_TRANSIENT_KEYS)

        val dst = DesktopPreferencesStore(InMemoryStore())
        dst.set("fontRevision", 9)
        dst.set("staleToggle", true)
        dst.replaceAll(exported, preservedKeys = SettingsBackupCodec.DESKTOP_TRANSIENT_KEYS)

        assertEquals(1.25, dst.number("zoom", 1.0))
        assertEquals(18.0, dst.number("roundness", 12.0))
        assertEquals(9, dst.configuration().optInt("fontRevision"))
        assertTrue(!dst.configuration().has("staleToggle"))
    }
}

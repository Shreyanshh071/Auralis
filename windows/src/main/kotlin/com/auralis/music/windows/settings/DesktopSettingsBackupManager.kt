package com.auralis.music.windows.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.data.datastore.SettingsStores
import com.auralis.music.desktop.settings.DesktopDataStores
import com.auralis.music.domain.model.BackupPreferenceValue
import com.auralis.music.domain.model.BackupValueType
import com.auralis.music.domain.model.DesktopSettingsBackup
import com.auralis.music.domain.model.SettingsBackupCodec
import com.auralis.music.domain.model.SettingsBackupPayload
import com.auralis.music.domain.model.SettingsBackupSummary
import com.auralis.music.windows.discord.DiscordCardPreferences
import com.auralis.music.windows.discord.DiscordCardSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Exports and restores all Auralis settings on Desktop (Windows and macOS). */
internal object DesktopSettingsBackupManager {

    fun defaultBackupFilename(nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        return "auralis-settings-$stamp.json"
    }

    suspend fun exportPayload(
        stores: SettingsStores,
        includeSecrets: Boolean,
        appVersion: String = runCatching { DesktopReleaseCheck.version }.getOrDefault(""),
        includePlatformSingletons: Boolean = true
    ): SettingsBackupPayload = withContext(Dispatchers.IO) {
        val raw = (stores as? DesktopDataStores)?.rawStoresByName().orEmpty()
        val contentExclusions = if (includeSecrets) emptySet() else SettingsBackupCodec.CONTENT_SECRET_KEYS
        val aiExclusions = if (includeSecrets) emptySet() else SettingsBackupCodec.AI_TRANSLATION_SECRET_KEYS
        val systemSettings = if (includePlatformSingletons) DesktopSystemPreferences.store.settings.value else null

        SettingsBackupPayload(
            formatVersion = SettingsBackupPayload.CURRENT_FORMAT_VERSION,
            app = SettingsBackupPayload.APP_NAME,
            platform = "desktop",
            appVersion = appVersion,
            exportedAtMillis = System.currentTimeMillis(),
            includesSecrets = includeSecrets,
            appLanguageTag = if (includePlatformSingletons) DesktopAppLanguage.currentTag() else null,
            appearance = raw["auralis_appearance_settings"]?.exportMap().orEmpty(),
            player = raw["auralis_settings"]?.exportMap().orEmpty(),
            content = raw["auralis_content"]?.exportMap(contentExclusions).orEmpty(),
            privacy = raw["auralis_privacy"]?.exportMap().orEmpty(),
            storage = raw["auralis_storage"]?.exportMap().orEmpty(),
            updater = raw["auralis_updater"]?.exportMap().orEmpty(),
            aiTranslation = raw["auralis_ai_translation"]?.exportMap(aiExclusions).orEmpty(),
            discordRpc = raw["discord_rpc_preferences"]?.exportMap(SettingsBackupCodec.DISCORD_EXCLUDED_KEYS).orEmpty(),
            losslessSources = if (includeSecrets) LosslessSourcesManager.settings.value else null,
            desktopExtras = if (includePlatformSingletons) {
                DesktopSettingsBackup(
                    desktopPreferencesJson = DesktopPreferences.store.exportFilteredJson(SettingsBackupCodec.DESKTOP_TRANSIENT_KEYS),
                    closeToTray = systemSettings?.closeToTray,
                    songNotifications = systemSettings?.songNotifications,
                    discordCardJson = DiscordCardPreferences.store.settings.value.json().toString()
                )
            } else null
        )
    }

    suspend fun writeToFile(
        stores: SettingsStores,
        file: File,
        includeSecrets: Boolean,
        includePlatformSingletons: Boolean = true
    ): Result<SettingsBackupSummary> = runCatching {
        val payload = exportPayload(stores, includeSecrets, includePlatformSingletons = includePlatformSingletons)
        val encoded = SettingsBackupCodec.encode(payload)
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            file.writeText(encoded, Charsets.UTF_8)
        }
        SettingsBackupCodec.summarize(payload)
    }

    suspend fun readFromFile(file: File): Result<SettingsBackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            SettingsBackupCodec.decode(file.readText(Charsets.UTF_8)).getOrThrow()
        }
    }

    suspend fun restorePayload(
        stores: SettingsStores,
        payload: SettingsBackupPayload,
        restorePlatformSingletons: Boolean = true
    ): Result<SettingsBackupSummary> = runCatching {
        withContext(Dispatchers.IO) {
            val raw = (stores as? DesktopDataStores)?.rawStoresByName().orEmpty()
            val preservedContent = if (payload.includesSecrets) emptySet() else SettingsBackupCodec.CONTENT_SECRET_KEYS
            val preservedAi = if (payload.includesSecrets) emptySet() else SettingsBackupCodec.AI_TRANSLATION_SECRET_KEYS

            raw["auralis_appearance_settings"]?.restoreMap(payload.appearance)
            raw["auralis_settings"]?.restoreMap(payload.player)
            raw["auralis_content"]?.restoreMap(payload.content, preservedKeys = preservedContent)
            raw["auralis_privacy"]?.restoreMap(payload.privacy)
            raw["auralis_storage"]?.restoreMap(payload.storage)
            raw["auralis_updater"]?.restoreMap(payload.updater)
            raw["auralis_ai_translation"]?.restoreMap(payload.aiTranslation, preservedKeys = preservedAi)
            raw["discord_rpc_preferences"]?.restoreMap(payload.discordRpc, preservedKeys = SettingsBackupCodec.DISCORD_EXCLUDED_KEYS)

            payload.losslessSources?.let { restoredLossless ->
                LosslessSourcesManager.update { restoredLossless }
            }

            if (restorePlatformSingletons) {
                payload.desktopExtras?.let { extras ->
                    extras.desktopPreferencesJson?.takeIf { it.isNotBlank() }?.let { prefsJson ->
                        DesktopPreferences.store.replaceAll(prefsJson, preservedKeys = SettingsBackupCodec.DESKTOP_TRANSIENT_KEYS)
                    }
                    if (extras.closeToTray != null || extras.songNotifications != null) {
                        DesktopSystemPreferences.store.update { current ->
                            current.copy(
                                closeToTray = extras.closeToTray ?: current.closeToTray,
                                songNotifications = extras.songNotifications ?: current.songNotifications
                            )
                        }
                    }
                    extras.discordCardJson?.takeIf { it.isNotBlank() }?.let { cardRaw ->
                        DiscordCardPreferences.store.update { DiscordCardSettings.parse(cardRaw) }
                    }
                }
            }
        }

        if (restorePlatformSingletons) {
            payload.appLanguageTag?.let { tag ->
                if (tag != DesktopAppLanguage.currentTag() && (tag.isBlank() || tag in DesktopAppLanguage.available())) {
                    withContext(Dispatchers.Main) {
                        DesktopAppLanguage.apply(tag)
                    }
                }
            }
        }

        SettingsBackupCodec.summarize(payload)
    }

    private suspend fun DataStore<Preferences>.exportMap(
        excludedKeys: Set<String> = emptySet()
    ): Map<String, BackupPreferenceValue> {
        val prefs = data.first()
        val out = linkedMapOf<String, BackupPreferenceValue>()
        prefs.asMap().forEach { (key, value) ->
            if (key.name !in excludedKeys) {
                SettingsBackupCodec.toBackupValue(value)?.let { out[key.name] = it }
            }
        }
        return out
    }

    private suspend fun DataStore<Preferences>.restoreMap(
        values: Map<String, BackupPreferenceValue>,
        preservedKeys: Set<String> = emptySet()
    ) {
        if (values.isEmpty()) return
        edit { mutablePrefs ->
            val keysToRemove = mutablePrefs.asMap().keys.filter { it.name !in preservedKeys }
            keysToRemove.forEach { mutablePrefs.remove(it) }
            values.forEach { (name, entry) ->
                if (name in preservedKeys) return@forEach
                when (entry.type) {
                    BackupValueType.BOOLEAN -> entry.boolValue?.let { mutablePrefs[booleanPreferencesKey(name)] = it }
                    BackupValueType.INT -> entry.intValue?.let { mutablePrefs[intPreferencesKey(name)] = it }
                    BackupValueType.LONG -> entry.longValue?.let { mutablePrefs[longPreferencesKey(name)] = it }
                    BackupValueType.FLOAT -> entry.floatValue?.takeIf { it.isFinite() }?.let { mutablePrefs[floatPreferencesKey(name)] = it }
                    BackupValueType.DOUBLE -> entry.doubleValue?.takeIf { it.isFinite() }?.let { mutablePrefs[doublePreferencesKey(name)] = it }
                    BackupValueType.STRING -> entry.stringValue?.let { mutablePrefs[stringPreferencesKey(name)] = it }
                    BackupValueType.STRING_SET -> entry.stringSetValue?.let { mutablePrefs[stringSetPreferencesKey(name)] = it.toSet() }
                }
            }
        }
    }
}

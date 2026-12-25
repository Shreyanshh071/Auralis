package com.auralis.music.data.datastore

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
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
import com.auralis.music.data.network.AudioVersionPreference
import com.auralis.music.domain.model.AndroidSettingsBackup
import com.auralis.music.domain.model.BackupPreferenceValue
import com.auralis.music.domain.model.BackupValueType
import com.auralis.music.domain.model.SettingsBackupCodec
import com.auralis.music.domain.model.SettingsBackupPayload
import com.auralis.music.domain.model.SettingsBackupSummary
import com.auralis.music.ui.i18n.AppLanguage
import com.auralis.music.util.SharedPreferencesKeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Exports and restores all Auralis settings on Android as a portable JSON backup. */
object SettingsBackupManager {

    private fun ensureLosslessInitialized(context: Context) {
        LosslessSourcesManager.init(
            SharedPreferencesKeyValueStore(
                context.applicationContext.getSharedPreferences("auralis_lossless_sources", Context.MODE_PRIVATE)
            )
        )
    }

    fun defaultBackupFilename(nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        return "auralis-settings-$stamp.json"
    }

    suspend fun exportPayload(
        context: Context,
        includeSecrets: Boolean
    ): SettingsBackupPayload = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        ensureLosslessInitialized(app)
        CatalogSettingsStore.init(app)
        val audioVersionPrefs = app.getSharedPreferences("auralis_audio_versions_v1", Context.MODE_PRIVATE)

        val contentExclusions = if (includeSecrets) emptySet() else SettingsBackupCodec.CONTENT_SECRET_KEYS
        val aiExclusions = if (includeSecrets) emptySet() else SettingsBackupCodec.AI_TRANSLATION_SECRET_KEYS
        val appVersion = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

        SettingsBackupPayload(
            formatVersion = SettingsBackupPayload.CURRENT_FORMAT_VERSION,
            app = SettingsBackupPayload.APP_NAME,
            platform = "android",
            appVersion = appVersion,
            exportedAtMillis = System.currentTimeMillis(),
            includesSecrets = includeSecrets,
            appLanguageTag = AppLanguage.currentTag(app),
            appearance = app.appearanceSettingsDataStore.exportMap(),
            player = app.settingsDataStore.exportMap(),
            content = app.contentSettingsDataStore.exportMap(contentExclusions),
            privacy = app.privacyDataStore.exportMap(),
            storage = app.storageDataStore.exportMap(),
            updater = app.updaterDataStore.exportMap(),
            aiTranslation = app.aiTranslationDataStore.exportMap(aiExclusions),
            discordRpc = app.discordDataStore.exportMap(SettingsBackupCodec.DISCORD_EXCLUDED_KEYS),
            losslessSources = if (includeSecrets) LosslessSourcesManager.settings.value else null,
            androidExtras = AndroidSettingsBackup(
                downloadMetadata = app.downloadMetadataDataStore.exportMap(),
                preferAudioOnly = audioVersionPrefs.getBoolean("prefer_audio_only", true),
                catalogSource = CatalogSettingsStore.source.value.name
            )
        )
    }

    suspend fun writeToUri(
        context: Context,
        uri: Uri,
        includeSecrets: Boolean
    ): Result<SettingsBackupSummary> = runCatching {
        val payload = exportPayload(context, includeSecrets)
        val encoded = SettingsBackupCodec.encode(payload)
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(encoded.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Could not open output destination.")
        }
        SettingsBackupCodec.summarize(payload)
    }

    suspend fun shareBackup(
        context: Context,
        includeSecrets: Boolean
    ): Result<SettingsBackupSummary> = runCatching {
        val payload = exportPayload(context, includeSecrets)
        val encoded = SettingsBackupCodec.encode(payload)
        val fileName = defaultBackupFilename(payload.exportedAtMillis)
        val shareFile = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "settings_backup").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() }
            }
            File(dir, fileName).apply { writeText(encoded, Charsets.UTF_8) }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Share Auralis settings backup").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        SettingsBackupCodec.summarize(payload)
    }

    suspend fun readFromUri(context: Context, uri: Uri): Result<SettingsBackupPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("Could not read the selected file.")
            SettingsBackupCodec.decode(raw).getOrThrow()
        }
    }

    suspend fun restorePayload(
        context: Context,
        payload: SettingsBackupPayload
    ): Result<SettingsBackupSummary> = runCatching {
        val app = context.applicationContext
        withContext(Dispatchers.IO) {
            ensureLosslessInitialized(app)
            CatalogSettingsStore.init(app)
            AudioVersionPreference.init(app)

            val preservedContent = if (payload.includesSecrets) emptySet() else SettingsBackupCodec.CONTENT_SECRET_KEYS
            val preservedAi = if (payload.includesSecrets) emptySet() else SettingsBackupCodec.AI_TRANSLATION_SECRET_KEYS

            app.appearanceSettingsDataStore.restoreMap(payload.appearance, preservedKeys = setOf(APPEARANCE_DEFAULTS_1146.name))
            app.settingsDataStore.restoreMap(payload.player)
            app.contentSettingsDataStore.restoreMap(payload.content, preservedKeys = preservedContent)
            app.privacyDataStore.restoreMap(payload.privacy)
            app.storageDataStore.restoreMap(payload.storage)
            app.updaterDataStore.restoreMap(payload.updater)
            app.aiTranslationDataStore.restoreMap(payload.aiTranslation, preservedKeys = preservedAi)
            app.discordDataStore.restoreMap(payload.discordRpc, preservedKeys = SettingsBackupCodec.DISCORD_EXCLUDED_KEYS)

            payload.losslessSources?.let { restoredLossless ->
                LosslessSourcesManager.update { restoredLossless }
            }

            payload.androidExtras?.let { extras ->
                app.downloadMetadataDataStore.restoreMap(extras.downloadMetadata)
                extras.preferAudioOnly?.let { AudioVersionPreference.setEnabled(it) }
                extras.catalogSource?.let { rawSource ->
                    CatalogSource.entries.firstOrNull { it.name == rawSource }?.let(CatalogSettingsStore::select)
                }
            }
        }

        payload.appLanguageTag?.let { tag ->
            if (tag != AppLanguage.currentTag(context)) {
                withContext(Dispatchers.Main) {
                    AppLanguage.apply(context, tag)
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

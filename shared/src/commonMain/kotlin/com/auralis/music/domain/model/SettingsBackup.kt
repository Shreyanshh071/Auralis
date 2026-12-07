package com.auralis.music.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Primitive and collection types supported by Jetpack DataStore Preferences. */
@Serializable
enum class BackupValueType {
    BOOLEAN,
    INT,
    LONG,
    FLOAT,
    DOUBLE,
    STRING,
    STRING_SET
}

/** Lossless typed wrapper for a single persisted preference value. */
@Serializable
data class BackupPreferenceValue(
    val type: BackupValueType,
    val boolValue: Boolean? = null,
    val intValue: Int? = null,
    val longValue: Long? = null,
    val floatValue: Float? = null,
    val doubleValue: Double? = null,
    val stringValue: String? = null,
    val stringSetValue: List<String>? = null
)

/** Android-only settings that live outside the shared DataStore files. */
@Serializable
data class AndroidSettingsBackup(
    val downloadMetadata: Map<String, BackupPreferenceValue> = emptyMap(),
    val preferAudioOnly: Boolean? = null,
    val catalogSource: String? = null
)

/** Desktop-only settings (Windows and macOS). */
@Serializable
data class DesktopSettingsBackup(
    val desktopPreferencesJson: String? = null,
    val closeToTray: Boolean? = null,
    val songNotifications: Boolean? = null,
    val discordCardJson: String? = null
)

/** Portable backup archive covering every Auralis setting across Android and Desktop. */
@Serializable
data class SettingsBackupPayload(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val app: String = APP_NAME,
    val platform: String = "",
    val appVersion: String = "",
    val exportedAtMillis: Long = 0L,
    val includesSecrets: Boolean = false,
    val appLanguageTag: String? = null,
    val appearance: Map<String, BackupPreferenceValue> = emptyMap(),
    val player: Map<String, BackupPreferenceValue> = emptyMap(),
    val content: Map<String, BackupPreferenceValue> = emptyMap(),
    val privacy: Map<String, BackupPreferenceValue> = emptyMap(),
    val storage: Map<String, BackupPreferenceValue> = emptyMap(),
    val updater: Map<String, BackupPreferenceValue> = emptyMap(),
    val aiTranslation: Map<String, BackupPreferenceValue> = emptyMap(),
    val discordRpc: Map<String, BackupPreferenceValue> = emptyMap(),
    val losslessSources: LosslessSourcesSettings? = null,
    val androidExtras: AndroidSettingsBackup? = null,
    val desktopExtras: DesktopSettingsBackup? = null
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
        const val APP_NAME = "Auralis"
    }
}

/** Human-readable preview shown before applying a restored backup file. */
data class SettingsBackupSummary(
    val formatVersion: Int,
    val platform: String,
    val appVersion: String,
    val exportedAtMillis: Long,
    val includesSecrets: Boolean,
    val totalEntries: Int,
    val sectionLabels: List<String>
)

/** Serializes, validates, and summarizes Auralis settings backup JSON payloads. */
object SettingsBackupCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    /** Discord authentication identity and token keys that must never leave the device. */
    val DISCORD_EXCLUDED_KEYS: Set<String> = setOf(
        "discord_is_logged_in",
        "discord_username",
        "discord_discriminator",
        "discord_avatar_url",
        "discord_token",
        "discord_social_sdk_migrated"
    )

    /** Optional secret keys inside shared content preferences. */
    val CONTENT_SECRET_KEYS: Set<String> = setOf(
        "spicy_lyrics_api_key",
        "proxy_username",
        "proxy_password"
    )

    /** Optional secret keys inside AI lyrics translation preferences. */
    val AI_TRANSLATION_SECRET_KEYS: Set<String> = setOf(
        "ai_api_key"
    )

    /** Transient desktop counters/timestamps excluded from desktop preferences backups. */
    val DESKTOP_TRANSIENT_KEYS: Set<String> = setOf(
        "fontRevision"
    )

    fun encode(payload: SettingsBackupPayload): String = json.encodeToString(payload)

    fun decode(raw: String): Result<SettingsBackupPayload> = runCatching {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Backup file is empty." }
        val payload = json.decodeFromString<SettingsBackupPayload>(trimmed)
        require(payload.app.equals(SettingsBackupPayload.APP_NAME, ignoreCase = true)) {
            "This file is not an Auralis settings backup."
        }
        require(payload.formatVersion in 1..SettingsBackupPayload.CURRENT_FORMAT_VERSION) {
            "Unsupported backup format version (${payload.formatVersion}). Please update Auralis first."
        }
        val summary = summarize(payload)
        require(summary.totalEntries > 0) {
            "This backup file does not contain any settings to restore."
        }
        payload
    }

    fun summarize(payload: SettingsBackupPayload): SettingsBackupSummary {
        val sections = mutableListOf<String>()
        var count = 0

        fun addSection(label: String, entries: Int) {
            if (entries > 0) {
                sections += label
                count += entries
            }
        }

        addSection("Appearance & Theme", payload.appearance.size)
        addSection("Player & Audio", payload.player.size)
        addSection("Content & Region", payload.content.size)
        addSection("Privacy", payload.privacy.size)
        addSection("Storage", payload.storage.size)
        addSection("Updates", payload.updater.size)
        addSection("AI Lyrics Translation", payload.aiTranslation.size)
        addSection("Discord Rich Presence", payload.discordRpc.size)
        if (payload.losslessSources != null) {
            addSection("Lossless Audio (FLAC)", 2 + payload.losslessSources.sources.size)
        }
        if (payload.appLanguageTag != null) {
            addSection("App Language", 1)
        }
        payload.androidExtras?.let { extras ->
            addSection("Download Metadata", extras.downloadMetadata.size)
            val androidAudioCount = (if (extras.preferAudioOnly != null) 1 else 0) +
                (if (extras.catalogSource != null) 1 else 0)
            addSection("Audio & Catalog Options", androidAudioCount)
        }
        payload.desktopExtras?.let { extras ->
            val desktopCount = (if (!extras.desktopPreferencesJson.isNullOrBlank()) 1 else 0) +
                (if (extras.closeToTray != null) 1 else 0) +
                (if (extras.songNotifications != null) 1 else 0) +
                (if (!extras.discordCardJson.isNullOrBlank()) 1 else 0)
            addSection("Desktop Preferences & Hotkeys", desktopCount)
        }

        return SettingsBackupSummary(
            formatVersion = payload.formatVersion,
            platform = payload.platform,
            appVersion = payload.appVersion,
            exportedAtMillis = payload.exportedAtMillis,
            includesSecrets = payload.includesSecrets,
            totalEntries = count,
            sectionLabels = sections
        )
    }

    /** Wraps an untyped preference map entry into a serializable [BackupPreferenceValue]. */
    fun toBackupValue(value: Any?): BackupPreferenceValue? = when (value) {
        is Boolean -> BackupPreferenceValue(BackupValueType.BOOLEAN, boolValue = value)
        is Int -> BackupPreferenceValue(BackupValueType.INT, intValue = value)
        is Long -> BackupPreferenceValue(BackupValueType.LONG, longValue = value)
        is Float -> if (value.isFinite()) BackupPreferenceValue(BackupValueType.FLOAT, floatValue = value) else null
        is Double -> if (value.isFinite()) BackupPreferenceValue(BackupValueType.DOUBLE, doubleValue = value) else null
        is String -> BackupPreferenceValue(BackupValueType.STRING, stringValue = value)
        is Set<*> -> {
            val items = value.filterIsInstance<String>()
            if (items.size == value.size) BackupPreferenceValue(BackupValueType.STRING_SET, stringSetValue = items)
            else null
        }
        else -> null
    }
}

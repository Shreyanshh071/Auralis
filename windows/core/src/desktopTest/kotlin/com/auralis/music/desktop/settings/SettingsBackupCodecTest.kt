package com.auralis.music.desktop.settings

import com.auralis.music.domain.model.AndroidSettingsBackup
import com.auralis.music.domain.model.BackupPreferenceValue
import com.auralis.music.domain.model.BackupValueType
import com.auralis.music.domain.model.DesktopSettingsBackup
import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourceKind
import com.auralis.music.domain.model.LosslessSourcesSettings
import com.auralis.music.domain.model.SettingsBackupCodec
import com.auralis.music.domain.model.SettingsBackupPayload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsBackupCodecTest {

    @Test
    fun `roundtrip preserves typed preferences and platform sections`() {
        val payload = SettingsBackupPayload(
            platform = "android",
            appVersion = "2.1.0",
            exportedAtMillis = 1_764_500_000_000L,
            includesSecrets = true,
            appLanguageTag = "hi",
            appearance = mapOf(
                "liquid_glass" to BackupPreferenceValue(BackupValueType.BOOLEAN, boolValue = true),
                "mini_player_swipe_sensitivity" to BackupPreferenceValue(BackupValueType.INT, intValue = 35),
                "lyrics_text_size" to BackupPreferenceValue(BackupValueType.FLOAT, floatValue = 28.5f),
                "app_theme" to BackupPreferenceValue(BackupValueType.STRING, stringValue = "AMOLED")
            ),
            content = mapOf(
                "romanized_scripts" to BackupPreferenceValue(BackupValueType.STRING_SET, stringSetValue = listOf("KATAKANA", "HANGUL"))
            ),
            losslessSources = LosslessSourcesSettings(
                enabled = true,
                wifiOnly = true,
                sources = listOf(
                    LosslessSourceConfig(
                        id = "muzo-1",
                        name = "Muzo",
                        kind = LosslessSourceKind.MUZO_DIRECT,
                        baseUrl = "https://data.kouzu.in",
                        apiKey = "mk_live_123"
                    )
                )
            ),
            androidExtras = AndroidSettingsBackup(preferAudioOnly = false, catalogSource = "SPOTIFY"),
            desktopExtras = DesktopSettingsBackup(closeToTray = true, songNotifications = true)
        )

        val encoded = SettingsBackupCodec.encode(payload)
        val decoded = SettingsBackupCodec.decode(encoded).getOrThrow()

        assertEquals(payload, decoded)
        val summary = SettingsBackupCodec.summarize(decoded)
        assertTrue(summary.sectionLabels.contains("Appearance & Theme"))
        assertTrue(summary.sectionLabels.contains("Lossless Audio (FLAC)"))
        assertTrue(summary.sectionLabels.contains("App Language"))
        assertTrue(summary.totalEntries >= 10)
    }

    @Test
    fun `decode rejects unrelated json and unsupported format versions`() {
        assertTrue(SettingsBackupCodec.decode("""{"foo":"bar"}""").isFailure)
        val future = SettingsBackupCodec.encode(SettingsBackupPayload(formatVersion = 999))
        assertTrue(SettingsBackupCodec.decode(future).isFailure)
        val empty = SettingsBackupCodec.encode(SettingsBackupPayload(formatVersion = 1))
        assertTrue(SettingsBackupCodec.decode(empty).isFailure)
    }

    @Test
    fun `toBackupValue drops non-finite floating point numbers`() {
        assertNull(SettingsBackupCodec.toBackupValue(Float.NaN))
        assertNull(SettingsBackupCodec.toBackupValue(Double.POSITIVE_INFINITY))
        val valid = SettingsBackupCodec.toBackupValue(1.25f)
        assertEquals(BackupValueType.FLOAT, valid?.type)
        assertEquals(1.25f, valid?.floatValue)
    }
}

package com.auralis.music.data.datastore

import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourcesSettings
import com.auralis.music.domain.model.ResolvedLosslessStream
import com.auralis.music.util.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Local-only store and reactive state holder for user-configured lossless audio sources.
 * Keeps endpoints and credentials on-device rather than syncing secrets to cloud preferences.
 */
object LosslessSourcesManager {
    private const val PREF_KEY = "lossless_sources_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Volatile
    private var backingStore: KeyValueStore? = null
    private val lock = Any()

    private val _settings = MutableStateFlow(LosslessSourcesSettings())
    val settings: StateFlow<LosslessSourcesSettings> = _settings.asStateFlow()

    /** Per-track resolved lossless stream metadata so the player can show FLAC quality badges. */
    private val activeStreamsByTrack = ConcurrentHashMap<String, ResolvedLosslessStream>()
    private val _activeStream = MutableStateFlow<Pair<String, ResolvedLosslessStream>?>(null)
    val activeStream: StateFlow<Pair<String, ResolvedLosslessStream>?> = _activeStream.asStateFlow()

    fun init(store: KeyValueStore) {
        synchronized(lock) {
            backingStore = store
            val raw = store.getString(PREF_KEY, "")?.trim().orEmpty()
            _settings.value = if (raw.isEmpty()) {
                LosslessSourcesSettings()
            } else {
                runCatching { json.decodeFromString<LosslessSourcesSettings>(raw) }
                    .getOrDefault(LosslessSourcesSettings())
            }
        }
    }

    fun update(transform: (LosslessSourcesSettings) -> LosslessSourcesSettings) {
        synchronized(lock) {
            val next = transform(_settings.value)
            _settings.value = next
            backingStore?.putStrings(mapOf(PREF_KEY to json.encodeToString(next)))
        }
    }

    fun setEnabled(enabled: Boolean) = update { it.copy(enabled = enabled) }

    fun setWifiOnly(wifiOnly: Boolean) = update { it.copy(wifiOnly = wifiOnly) }

    fun upsertSource(config: LosslessSourceConfig): LosslessSourceConfig {
        val rawUrl = config.baseUrl.ifBlank {
            if (config.kind == com.auralis.music.domain.model.LosslessSourceKind.MUZO_DIRECT) {
                com.auralis.music.domain.model.LosslessSourceGuide.MUZO_PORTAL_URL
            } else ""
        }
        val cleanUrl = normalizeBaseUrl(rawUrl)
        val normalized = config.copy(
            id = config.id.ifBlank { UUID.randomUUID().toString() },
            name = config.name.trim().ifBlank { "Lossless Source" },
            baseUrl = cleanUrl,
            apiKey = config.apiKey.trim(),
            username = config.username.trim()
        )
        update { current ->
            val index = current.sources.indexOfFirst { it.id == normalized.id }
            val updated = if (index >= 0) {
                current.sources.toMutableList().apply { set(index, normalized) }
            } else {
                current.sources + normalized
            }
            current.copy(sources = updated)
        }
        return normalized
    }

    fun removeSource(id: String) = update { current ->
        current.copy(sources = current.sources.filterNot { it.id == id })
    }

    fun toggleSource(id: String, enabled: Boolean) = update { current ->
        current.copy(sources = current.sources.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun moveSource(id: String, delta: Int) = update { current ->
        val list = current.sources.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        val to = (from + delta).coerceIn(0, (list.size - 1).coerceAtLeast(0))
        if (from >= 0 && to != from) {
            val item = list.removeAt(from)
            list.add(to, item)
        }
        current.copy(sources = list)
    }

    fun recordResolvedStream(trackId: String, stream: ResolvedLosslessStream?) {
        if (trackId.isBlank()) return
        if (stream == null) {
            activeStreamsByTrack.remove(trackId)
            if (_activeStream.value?.first == trackId) _activeStream.value = null
        } else {
            activeStreamsByTrack[trackId] = stream
            _activeStream.value = trackId to stream
        }
    }

    fun resolvedStreamFor(trackId: String): ResolvedLosslessStream? = activeStreamsByTrack[trackId]

    fun normalizeBaseUrl(raw: String): String =
        raw.trim()
            .removeSuffix("/manifest.json")
            .removeSuffix("/info")
            .removeSuffix("/resolve")
            .trimEnd('/')
}

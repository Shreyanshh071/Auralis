package com.auralis.music.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.TrackSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey

val Context.queueDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "auralis_queue",
    corruptionHandler = ReplaceFileCorruptionHandler {
        emptyPreferences()
    }
)

data class PersistedQueue(
    val tracks: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val lastPositionMs: Long = 0L,
    val isUserQueue: Boolean = false,
    val isShuffled: Boolean = false,
    val repeatMode: String = "OFF",
    val listenedIndices: Set<Int> = emptySet(),
    /** Ids in the order the list was started, so shuffle off can restore it after a restart. */
    val originalOrderIds: List<String> = emptyList(),
    val allowAutoplay: Boolean = true
)

private val Context.queueProgress by preferencesDataStore(
    name = "auralis_queue_progress",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class QueueDataStore(private val context: Context) {
    private val dataStore = context.queueDataStore

    private val snapshots = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
    private val progress = context.queueProgress.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    val persistedQueueFlow: Flow<PersistedQueue> = snapshots.combine(progress) { prefs, checkpoint ->
        val json = prefs[QUEUE_JSON] ?: "[]"
        val index = prefs[CURRENT_INDEX] ?: -1
        val pos = restoredPosition(prefs, checkpoint)
        val isUser = prefs[IS_USER_QUEUE] ?: false
        val shuffled = prefs[IS_SHUFFLED] ?: false
        val repeat = prefs[REPEAT_MODE] ?: "OFF"
        PersistedQueue(
            tracks = deserializeTracks(json),
            currentIndex = index,
            lastPositionMs = pos,
            isUserQueue = isUser,
            isShuffled = shuffled,
            repeatMode = repeat,
            listenedIndices = prefs[LISTENED_INDICES].orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toSet(),
            originalOrderIds = prefs[ORIGINAL_ORDER].orEmpty().split('\n').filter { it.isNotBlank() },
            allowAutoplay = prefs[ALLOW_AUTOPLAY] ?: true
        )
    }

    suspend fun saveQueue(
        tracks: List<Track>,
        currentIndex: Int,
        positionMs: Long = 0L,
        isUserQueue: Boolean = false,
        isShuffled: Boolean = false,
        repeatMode: String = "OFF",
        listenedIndices: Set<Int> = emptySet(),
        originalOrderIds: List<String> = emptyList(),
        allowAutoplay: Boolean = true
    ): String {
        // A new revision invalidates older checkpoints even if a song occurs twice
        // or the process exits between writing the snapshot and its next checkpoint.
        val revision = java.util.UUID.randomUUID().toString()
        val json = serializeTracks(tracks)
        dataStore.edit { prefs ->
            prefs[REVISION] = revision
            prefs[QUEUE_JSON] = json
            prefs[CURRENT_INDEX] = currentIndex
            prefs[LAST_POSITION_MS] = positionMs
            prefs[IS_USER_QUEUE] = isUserQueue
            prefs[ALLOW_AUTOPLAY] = allowAutoplay
            prefs[IS_SHUFFLED] = isShuffled
            prefs[REPEAT_MODE] = repeatMode
            prefs[LISTENED_INDICES] = listenedIndices.sorted().joinToString(",")
            prefs[ORIGINAL_ORDER] = originalOrderIds.joinToString("\n")
        }
        return revision
    }

    suspend fun savePosition(revision: String, positionMs: Long) {
        context.queueProgress.edit { prefs ->
            prefs[REVISION] = revision
            prefs[LAST_POSITION_MS] = positionMs
        }
    }

    suspend fun clearPersistedQueue() {
        dataStore.edit { prefs ->
            prefs.remove(REVISION)
            prefs.remove(QUEUE_JSON)
            prefs.remove(CURRENT_INDEX)
            prefs.remove(LAST_POSITION_MS)
            prefs.remove(IS_USER_QUEUE)
            prefs.remove(ALLOW_AUTOPLAY)
            prefs.remove(IS_SHUFFLED)
            prefs.remove(REPEAT_MODE)
            prefs.remove(LISTENED_INDICES)
            prefs.remove(ORIGINAL_ORDER)
        }
        context.queueProgress.edit { it.clear() }
    }

    companion object {
        internal val REVISION = stringPreferencesKey("queue_revision")
        internal fun restoredPosition(snapshot: Preferences, progress: Preferences): Long {
            val revision = snapshot[REVISION]
            if (revision != null && revision == progress[REVISION]) {
                progress[LAST_POSITION_MS]?.let { return it }
            }
            return snapshot[LAST_POSITION_MS] ?: 0L
        }
        private val QUEUE_JSON = stringPreferencesKey("persisted_queue_json")
        private val CURRENT_INDEX = intPreferencesKey("persisted_current_index")
        private val LISTENED_INDICES = stringPreferencesKey("persisted_listened_indices")
        internal val LAST_POSITION_MS = longPreferencesKey("persisted_position_ms")
        private val IS_USER_QUEUE = booleanPreferencesKey("persisted_is_user_queue")
        private val ALLOW_AUTOPLAY = booleanPreferencesKey("persisted_allow_autoplay")
        private val IS_SHUFFLED = booleanPreferencesKey("persisted_is_shuffled")
        private val REPEAT_MODE = stringPreferencesKey("persisted_repeat_mode")
        private val ORIGINAL_ORDER = stringPreferencesKey("persisted_original_order")

        internal fun serializeTracks(tracks: List<Track>): String {
            val array = JSONArray()
            for (t in tracks) {
                val obj = JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("album", t.album ?: "")
                    put("duration", t.duration)
                    put("thumbnail", t.thumbnail)
                    put("source", t.source.name)
                    put("channelTitle", t.channelTitle ?: "")
                    put("views", t.views ?: "")
                    put("dominantColor", t.dominantColor ?: 0)
                    com.auralis.music.domain.model.TrackArtists.encode(t.artists)?.let { put("artists", it) }
                }
                array.put(obj)
            }
            return array.toString()
        }

        internal fun deserializeTracks(jsonString: String): List<Track> {
            val result = mutableListOf<Track>()
            try {
                val array = JSONArray(jsonString)
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val title = obj.optString("title")
                    val artist = obj.optString("artist")
                    val album = obj.optString("album").ifBlank { null }
                    val duration = obj.optLong("duration", 0L)
                    val thumbnail = obj.optString("thumbnail")
                    val sourceStr = obj.optString("source", TrackSource.YOUTUBE.name)
                    val source = try { TrackSource.valueOf(sourceStr) } catch (_: Exception) { TrackSource.YOUTUBE }
                    val channelTitle = obj.optString("channelTitle").ifBlank { null }
                    val views = obj.optString("views").ifBlank { null }
                    val domColor = obj.optInt("dominantColor", 0).let { if (it != 0) it else null }

                    if (id.isNotBlank() && title.isNotBlank()) {
                        result.add(
                            Track(
                                id = id,
                                title = title,
                                artist = artist,
                                album = album,
                                duration = duration,
                                thumbnail = thumbnail,
                                source = source,
                                channelTitle = channelTitle,
                                views = views,
                                dominantColor = domColor,
                                artists = com.auralis.music.domain.model.TrackArtists.decode(obj.optString("artists"))
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Return empty list on parse failure
            }
            return result
        }
    }
}

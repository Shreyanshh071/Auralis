package com.auralis.music.ui.components

import androidx.compose.runtime.*
import com.auralis.music.domain.model.Track
import com.auralis.music.util.KeyValueStore

/** Likes use the account library. Negative feedback is local and isolated by account. */
class SongRatings(
    private val disk: KeyValueStore,
    uid: String?,
    private val setFavorite: (Track, Boolean) -> Unit
) {
    private val key = if (uid.isNullOrBlank()) "guest" else "account.$uid"
    var disliked by mutableStateOf(disk.getString(key, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toSet())
        private set
    var liked by mutableStateOf<Set<String>?>(null)
        private set

    private fun save(ids: Set<String>) {
        if (ids == disliked) return
        disliked = ids
        disk.putStrings(mapOf(key to ids.joinToString("\n")))
    }

    fun observeFavorites(ids: Set<String>) {
        liked = ids
        // A later heart on another device takes precedence over local negative feedback.
        if (disliked.any { it in ids }) save(disliked - ids)
    }

    fun like(track: Track, enabled: Boolean) {
        save(disliked - track.id)
        setFavorite(track, enabled)
    }

    fun toggleDislike(track: Track) {
        if (track.id in disliked) {
            save(disliked - track.id)
        } else {
            setFavorite(track, false)
            save(disliked + track.id)
        }
    }
}

val LocalSongRatings = staticCompositionLocalOf<SongRatings?> { null }

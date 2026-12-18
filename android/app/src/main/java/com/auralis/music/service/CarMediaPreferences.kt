package com.auralis.music.service

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

internal enum class PinnedPlayback(val label: String) {
    IN_ORDER("Play in order"), SHUFFLE("Shuffle"), SHOW_TRACKS("Show tracks")
}

internal enum class SearchPlayback(val label: String) {
    QUEUE("Play search results"), SINGLE_SONG("Play single song"), RADIO("Start radio")
}

internal object CarMediaPreferences {
    data class Options(
        val quickAddId: String? = null,
        val pinnedIds: List<String> = emptyList(),
        val pinnedPlayback: PinnedPlayback = PinnedPlayback.IN_ORDER,
        val searchPlayback: SearchPlayback = SearchPlayback.QUEUE
    )
    private val mutable = MutableStateFlow(Options())
    val options = mutable.asStateFlow()

    fun load(context: Context) {
        val prefs = context.getSharedPreferences("auralis_car_media", Context.MODE_PRIVATE)
        val pins = runCatching {
            val array = JSONArray(prefs.getString("pinned_ids", "[]"))
            List(array.length()) { array.getString(it) }.distinct().take(6)
        }.getOrDefault(emptyList())
        mutable.value = Options(
            prefs.getString("quick_add_id", null), pins,
            PinnedPlayback.entries.firstOrNull { it.name == prefs.getString("pinned_playback", null) } ?: PinnedPlayback.IN_ORDER,
            SearchPlayback.entries.firstOrNull { it.name == prefs.getString("search_playback", null) } ?: SearchPlayback.QUEUE
        )
    }

    fun save(context: Context, value: Options) {
        val normalized = value.copy(pinnedIds = value.pinnedIds.distinct().take(6))
        context.getSharedPreferences("auralis_car_media", Context.MODE_PRIVATE).edit()
            .putString("quick_add_id", normalized.quickAddId)
            .putString("pinned_ids", JSONArray(normalized.pinnedIds).toString())
            .putString("pinned_playback", normalized.pinnedPlayback.name)
            .putString("search_playback", normalized.searchPlayback.name)
            .apply()
        mutable.value = normalized
    }
}

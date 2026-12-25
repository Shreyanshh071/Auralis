package com.auralis.music.windows.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.SearchResults
import com.auralis.music.domain.repository.SearchRepository
import com.auralis.music.data.network.UserSearchRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The Windows search screen's state; the same flow as the phone's SearchViewModel.performSearch. */
class DesktopSearchState(private val repository: SearchRepository, private val scope: CoroutineScope, private val mayRecordHistory: suspend () -> Boolean = { true }) {
    private fun visible(result: SearchResults): SearchResults {
        if (!com.auralis.music.windows.settings.DesktopPreferences.store.bool("hideVideos")) return result
        fun allowed(item: com.auralis.music.domain.model.SearchTopResult?) = item !is com.auralis.music.domain.model.SearchTopResult.SongResult || !item.track.isMusicVideo
        return result.copy(songs=result.songs.filterNot {it.isMusicVideo},recommendations=result.recommendations.filterNot {it.isMusicVideo},
            topResult=result.topResult?.takeIf(::allowed),runnerUp=result.runnerUp?.takeIf(::allowed),rankedMatches=result.rankedMatches.filter(::allowed))
    }
    var query by mutableStateOf("")
        private set
    /** The committed route remains stable while the title-bar field is being edited. */
    var submittedQuery by mutableStateOf<String?>(null)
        private set
    var results by mutableStateOf(SearchResults())
        private set
    var isSearching by mutableStateOf(false)
        private set
    var searchFailed by mutableStateOf(false)
        private set
    var hasSubmitted by mutableStateOf(false)
        private set
    /** While typing: up to three text suggestions and the songs that already match, as on the phone. */
    var suggestions by mutableStateOf(emptyList<String>())
        private set
    var liveSongs by mutableStateOf(emptyList<com.auralis.music.domain.model.Track>())
        private set

    var liveArtists by mutableStateOf(emptyList<Artist>())
        private set

    val recentQueries = repository.getRecentSearchQueries()

    private var searchJob: Job? = null
    private var suggestionsJob: Job? = null
    private var liveSongsJob: Job? = null
    private var liveArtistsJob: Job? = null
    private val suggestionCache = LinkedHashMap<String, List<String>>()
    private val artistCache = LinkedHashMap<String, List<Artist>>()
    private val artistSeparators = Regex("[^\\p{L}\\p{N}]+")
    private val liveSongCache = LinkedHashMap<String, List<com.auralis.music.domain.model.Track>>()

    /** The phone's SearchViewModel.onQueryChange: typing drops the submitted results and looks up suggestions. */
    fun onQueryChange(newQuery: String) {
        suggestionsJob?.cancel()
        liveSongsJob?.cancel()
        liveArtistsJob?.cancel()
        searchJob?.cancel()
        if (newQuery.isBlank()) {
            clear()
            return
        }
        val trimmed = newQuery.trim()
        val cacheKey = trimmed.lowercase()
        val reusable = com.auralis.music.domain.search.SearchQueryMatcher.partitionResults(liveSongs, trimmed).first
        query = newQuery
        isSearching = false
        searchFailed = false
        hasSubmitted = false
        // Keep still-relevant suggestions while refining a query, rather than
        // collapsing the popup on every keystroke before the next reply arrives.
        suggestions = suggestionCache[cacheKey]
            ?: suggestions.filter { it.startsWith(trimmed, ignoreCase = true) }
        liveArtists = artistCache[cacheKey] ?: liveArtists.filter { artistMatches(it, trimmed) }
        liveSongs = liveSongCache[cacheKey] ?: reusable.take(8)
        results = SearchResults()

        suggestionsJob = scope.launch {
            delay(55)
            val found = try {
                UserSearchRequest.run { repository.getSuggestions(trimmed).take(3) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            if (query.trim() == trimmed && !hasSubmitted) {
                suggestionCache.rememberPreview(cacheKey, found)
                suggestions = found
            }
        }
        liveArtistsJob = scope.launch {
            if (trimmed.length < 2) return@launch
            delay(100)
            try {
                val found = UserSearchRequest.run { repository.searchLiveArtists(trimmed) }
                    .filter { artistMatches(it, trimmed) }
                    .distinctBy { it.name.lowercase() }.take(2)
                if (query.trim() == trimmed && !hasSubmitted) {
                    artistCache.rememberPreview(cacheKey, found)
                    liveArtists = found
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep cached matches when the optional artist request fails.
            }
        }
        liveSongsJob = scope.launch {
            // Let a short burst of typing settle, then show either provider as soon as it arrives.
            delay(75)
            try {
                UserSearchRequest.run { repository.searchLiveSongs(trimmed) { songs ->
                    scope.launch {
                        if (query.trim() == trimmed && !hasSubmitted && songs.isNotEmpty()) {
                            val visible = songs.filterNot {it.isMusicVideo && com.auralis.music.windows.settings.DesktopPreferences.store.bool("hideVideos")}.take(8)
                            liveSongCache.rememberPreview(cacheKey, visible)
                            liveSongs = visible
                        }
                    }
                } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep already received songs if the optional second request fails.
            }
        }
    }

    /** [recordHistory] false keeps the search out of Recent searches (the self-test's own). */
    fun search(text: String = query, recordHistory: Boolean = true) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return
        searchJob?.cancel()
        suggestionsJob?.cancel()
        liveSongsJob?.cancel()
        liveArtistsJob?.cancel()
        query = trimmed
        submittedQuery = trimmed
        hasSubmitted = true
        searchFailed = false
        // A recent identical search shows complete at once while it refreshes.
        val cached = repository.cachedSearch(trimmed)?.takeIf { it.isNotEmpty() }
        results = visible(cached ?: SearchResults())
        isSearching = cached == null
        searchJob = scope.launch {
            if (recordHistory) launch { runCatching { if (mayRecordHistory()) repository.recordSearchQuery(trimmed) } }
            try {
                val finished = UserSearchRequest.run { repository.search(trimmed) { received ->
                    scope.launch {
                        if (trimmed.equals(query, ignoreCase = true)) {
                            results = visible(received)
                            isSearching = false
                        }
                    }
                } }
                if (trimmed.equals(query, ignoreCase = true)) {
                    results = visible(finished)
                    searchFailed = finished.requestFailed
                    isSearching = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (trimmed.equals(query, ignoreCase = true)) {
                    isSearching = false
                    searchFailed = true
                }
            }
        }
    }

    fun clear() {
        searchJob?.cancel()
        suggestionsJob?.cancel()
        liveSongsJob?.cancel()
        liveArtistsJob?.cancel()
        suggestions = emptyList()
        liveSongs = emptyList()
        liveArtists = emptyList()
        query = ""
        results = SearchResults()
        isSearching = false
        searchFailed = false
        hasSubmitted = false
    }

    fun clearCache() {
        liveSongCache.clear()
        suggestionCache.clear()
        artistCache.clear()
    }

    private fun artistMatches(artist: Artist, query: String): Boolean {
        fun normalized(text: String) = text.lowercase().replace(artistSeparators, " ").trim()
        val typed = normalized(query)
        val name = normalized(artist.name)
        return typed.length >= 2 && name.isNotEmpty() &&
            (name.startsWith(typed) || typed.startsWith("$name "))
    }

    private fun <T> LinkedHashMap<String, List<T>>.rememberPreview(key: String, results: List<T>) {
        remove(key)
        put(key, results)
        if (size > 24) remove(keys.first())
    }

    fun removeRecent(query: String) {
        scope.launch { repository.removeSearchQuery(query) }
    }
}

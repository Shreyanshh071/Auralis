package com.auralis.music.windows.search

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.auralis.music.data.network.UserSearchRequest
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.SearchResults
import com.auralis.music.domain.model.SearchTopResult
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.repository.SearchRepository
import com.auralis.music.domain.recommendations.SimilarSeedPlanner
import com.auralis.music.domain.recommendations.TrackDeduplicator
import com.auralis.music.domain.search.SearchQueryMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The Windows search screen's state; the same flow as the phone's SearchViewModel.performSearch. */
class DesktopSearchState(
    private val repository: SearchRepository,
    private val scope: CoroutineScope,
    private val lookupPortrait: suspend (String, (Artist) -> Unit) -> Unit = { _, _ -> },
    private val relatedSongs: suspend (Track) -> List<Track> = { emptyList() },
    private val mayRecordHistory: suspend () -> Boolean = { true }
) {
    private fun visible(result: SearchResults): SearchResults {
        if (!com.auralis.music.windows.settings.DesktopPreferences.store.bool("hideVideos")) return result
        fun allowed(item: SearchTopResult?) = item !is SearchTopResult.SongResult || !item.track.isMusicVideo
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
    var liveSongs by mutableStateOf(emptyList<Track>())
        private set

    private var remoteArtists by mutableStateOf(emptyList<Artist>())
    private var localArtists by mutableStateOf(emptyMap<Char?, List<Artist>>())
    private fun knownArtists(term: String) = localArtists[artistKey(term).firstOrNull()].orEmpty()
    private var localSongs by mutableStateOf(emptyList<Track>())
    private val portraits = androidx.compose.runtime.mutableStateMapOf<String, Artist>()
    val liveArtists by derivedStateOf {
        matchingArtists(query, remoteArtists + knownArtists(query), liveSongs).map { artist ->
            portraits[artistKey(artist.name)]?.let { artist.withPortrait(it) } ?: artist
        }
    }

    internal suspend fun resolvePortrait(artist: Artist) = kotlinx.coroutines.coroutineScope {
        val key = artistKey(artist.name)
        fun publish(found: Artist) {
            if (found.thumbnail.isNullOrBlank() || artistKey(found.name) != key) return
            if (portraits.size >= 64) portraits.remove(portraits.keys.first())
            portraits[key] = found
        }
        delay(250)
        launch { lookupPortrait(artist.name, ::publish) }
        val songs = liveSongs
        val library = localSongs
        val titles = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            (songs.asSequence() + library.asSequence()).filter { track ->
                track.artists.any { it.name.equals(artist.name, true) } ||
                    track.artist.split(',').any { it.trim().equals(artist.name, true) }
            }.flatMap { listOfNotNull(it.title, it.album) }.distinct().take(12).toList()
        }
        try {
            com.auralis.music.desktop.browse.DesktopArtistPhotos.resolve(artist.name, titles)?.let {
                publish(artist.copy(thumbnail = it))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A portrait is optional when the provider is offline.
        }
    }

    internal suspend fun updateLibrary(tracks: List<Track>, artists: List<Artist>) {
        val byInitial = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            (artists + trackCredits(tracks)).filter { it.name.isNotBlank() }
                .distinctBy { artistKey(it.name) }.groupBy { artistKey(it.name).firstOrNull() }
        }
        localSongs = tracks
        localArtists = byInitial
    }

    val recentQueries = repository.getRecentSearchQueries()

    private var searchJob: Job? = null
    private var recommendationJob: Job? = null
    private var suggestionsJob: Job? = null
    private var liveSongsJob: Job? = null
    private var liveArtistsJob: Job? = null
    private val suggestionCache = LinkedHashMap<String, List<String>>()
    private val artistCache = LinkedHashMap<String, List<Artist>>()
    private var generation = 0L
    private val liveSongCache = LinkedHashMap<String, List<Track>>()

    /** Editing refreshes the dropdown independently of the submitted results. */
    fun onQueryChange(newQuery: String) {
        suggestionsJob?.cancel()
        liveSongsJob?.cancel()
        liveArtistsJob?.cancel()
        // The dropdown edits a draft while the submitted page can still finish loading.
        query = newQuery
        hasSubmitted = false
        if (newQuery.isBlank()) {
            suggestions = emptyList()
            liveSongs = emptyList()
            remoteArtists = emptyList()
            return
        }
        val trimmed = newQuery.trim()
        val cacheKey = trimmed.lowercase()
        val reusable = SearchQueryMatcher.partitionResults(liveSongs, trimmed).first
        // Keep still-relevant suggestions while refining a query, rather than
        // collapsing the popup on every keystroke before the next reply arrives.
        suggestions = suggestionCache[cacheKey]
            ?: suggestions.filter { it.startsWith(trimmed, ignoreCase = true) }
        remoteArtists = artistCache[cacheKey] ?: remoteArtists.filter { artistMatches(it, trimmed) }
        liveSongs = liveSongCache[cacheKey] ?: reusable.take(8)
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
            if (trimmed.length < 2 || cacheKey in artistCache) return@launch
            delay(250)
            try {
                val found = UserSearchRequest.run { repository.searchLiveArtists(trimmed) }
                    .filter { artistMatches(it, trimmed) }
                    .distinctBy { it.name.lowercase() }.take(2)
                if (query.trim() == trimmed && !hasSubmitted) {
                    artistCache.rememberPreview(cacheKey, found)
                    remoteArtists = found
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep cached matches when the optional artist request fails.
            }
        }
        liveSongsJob = scope.launch {
            // Let a short burst of typing settle, then show either provider as soon as it arrives.
            if (trimmed.length < 2 || cacheKey in liveSongCache) return@launch
            delay(220)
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
        recommendationJob?.cancel()
        suggestionsJob?.cancel()
        liveSongsJob?.cancel()
        liveArtistsJob?.cancel()
        val request = ++generation
        val sameQuery = query.trim().equals(trimmed, ignoreCase = true)
        val previewSongs = if (sameQuery) liveSongs else liveSongCache[trimmed.lowercase()]
            ?: SearchQueryMatcher.partitionResults(liveSongs, trimmed).first
        val previewArtists = if (sameQuery) liveArtists else artistCache[trimmed.lowercase()].orEmpty()
        val previous = results.takeIf { trimmed.equals(submittedQuery, ignoreCase = true) && it.isNotEmpty() }
        query = trimmed
        liveSongs = previewSongs
        remoteArtists = previewArtists
        suggestions = suggestionCache[trimmed.lowercase()].orEmpty()
        submittedQuery = trimmed
        hasSubmitted = true
        searchFailed = false
        // A recent identical search shows complete at once while it refreshes.
        val cached = repository.cachedSearch(trimmed)?.takeIf { it.isNotEmpty() }
        val preview = previewResults(trimmed, previewArtists + knownArtists(trimmed), previewSongs)
        var seedId: String? = null
        var related = emptyList<Track>()
        var latest = SearchResults()
        fun publish(page: SearchResults) {
            latest = page
            val seed = (page.topResult as? SearchTopResult.SongResult)?.track ?: page.songs.firstOrNull()
            if (seedId != seed?.id) {
                recommendationJob?.cancel()
                seedId = seed?.id
                related = emptyList()
                if (seed != null) recommendationJob = scope.launch {
                    val library = localSongs
                    val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        libraryRecommendations(seed, library)
                    }
                    if (request != generation || seedId != seed.id) return@launch
                    related = local
                    results = visible(latest.withRecommendations(related))
                    if (results.recommendations.size >= 12) return@launch
                    val radio = try {
                        relatedSongs(seed)
                    } catch (e: CancellationException) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        emptyList()
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (request == generation && seedId == seed.id && radio.isNotEmpty()) {
                        related = local.take(4) + radio + local.drop(4)
                        results = visible(latest.withRecommendations(related))
                    }
                }
            }
            results = visible(page.withRecommendations(related))
        }
        publish(visible(cached ?: previous ?: preview))
        isSearching = results.isEmpty()
        searchJob = scope.launch {
            if (recordHistory) launch { runCatching { if (mayRecordHistory()) repository.recordSearchQuery(trimmed) } }
            var finished = false
            var receivedOnline = false
            val libraryTracks = localSongs
            val libraryArtists = knownArtists(trimmed)
            if (cached == null && previous == null && libraryTracks.isNotEmpty()) launch {
                val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val term = trimmed.lowercase()
                    val songs = libraryTracks.asSequence().filter {
                        it.artist.contains(term, true) || it.title.contains(term, true)
                    }.sortedByDescending { it.title.equals(trimmed, ignoreCase = true) }.take(30).toList()
                    previewResults(trimmed, previewArtists + libraryArtists, previewSongs + songs)
                }
                if (request == generation && !receivedOnline && local.isNotEmpty()) {
                    publish(visible(local.copy(isComplete = finished)))
                    if (results.isNotEmpty()) isSearching = false
                }
            }
            try {
                val final = withTimeoutOrNull(20_000L) {
                    UserSearchRequest.run { repository.search(trimmed) { page ->
                        scope.launch receive@{
                            if (request != generation || finished) return@receive
                            val shown = visible(page)
                            if (shown.isEmpty()) return@receive
                            receivedOnline = true
                            publish(shown)
                            isSearching = false
                        }
                    } }
                }
                if (request == generation) {
                    searchFailed = final == null || final.requestFailed
                    val shown = final?.let(::visible)
                    if (shown != null && shown.isNotEmpty()) {
                        receivedOnline = true
                        publish(shown)
                    } else {
                        publish(latest.copy(isComplete = true))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (request == generation) searchFailed = true
            } finally {
                finished = true
                if (request == generation) {
                    isSearching = false
                    if (searchFailed) publish(latest.copy(isComplete = true))
                }
            }
        }
    }

    private fun previewResults(term: String, artists: List<Artist>, songs: List<Track>): SearchResults {
        val normalized = SearchQueryMatcher.normalize(term)
        fun exact(track: Track) = SearchQueryMatcher.normalize(track.title) == normalized
        val ranked = SearchQueryMatcher.partitionResults(songs.distinctBy { it.id }, term).first
            .sortedByDescending(::exact)
            .distinctBy { SearchQueryMatcher.normalize(it.title) to SearchQueryMatcher.normalize(it.artist) }
        val matches = matchingArtists(term, artists, ranked)
        val bestSong = ranked.firstOrNull()?.takeIf(::exact)
        return SearchResults(
            topResult = bestSong?.let { SearchTopResult.SongResult(it) }
                ?: matches.firstOrNull()?.let { SearchTopResult.ArtistResult(it) },
            artists = matches, songs = ranked, isComplete = false
        )
    }

    fun clear() {
        generation++
        recommendationJob?.cancel()
        searchJob?.cancel()
        suggestionsJob?.cancel()
        liveSongsJob?.cancel()
        liveArtistsJob?.cancel()
        suggestions = emptyList()
        liveSongs = emptyList()
        remoteArtists = emptyList()
        query = ""
        submittedQuery = null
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

    private fun <T> LinkedHashMap<String, List<T>>.rememberPreview(key: String, results: List<T>) {
        remove(key)
        put(key, results)
        if (size > 24) remove(keys.first())
    }

    fun removeRecent(query: String) {
        scope.launch { repository.removeSearchQuery(query) }
    }
}

private val artistSeparators = Regex("[^\\p{L}\\p{N}]+")
private fun libraryRecommendations(seed: Track, library: List<Track>): List<Track> {
    fun credits(track: Track) = track.artists.map { it.name }
        .ifEmpty { SimilarSeedPlanner.splitArtistCredit(track.artist) }
        .filter { it.isNotBlank() }.map(::artistKey)
    val artists = credits(seed).toSet()
    val album = mutableListOf<Track>()
    val byArtist = mutableListOf<Track>()
    for (song in library) {
        if (song.id == seed.id) continue
        if (!seed.albumId.isNullOrBlank() && song.albumId == seed.albumId) album.add(song)
        else if (credits(song).any { it in artists }) byArtist.add(song)
        if (album.size + byArtist.size >= 36) break
    }
    return album + byArtist
}

private fun SearchResults.withRecommendations(related: List<Track>): SearchResults {
    if (related.isEmpty()) return this
    val featured = (listOfNotNull(topResult, runnerUp) + rankedMatches)
        .filterIsInstance<SearchTopResult.SongResult>().map { it.track }
    val displayed = (featured + songs).distinctBy { it.id }
    val picks = mutableListOf<Track>()
    for (song in recommendations + related) {
        if (displayed.any { it.id == song.id || TrackDeduplicator.isDuplicateTrack(it, song) }) continue
        if (picks.any { it.id == song.id || TrackDeduplicator.isDuplicateTrack(it, song) }) continue
        picks.add(song)
        if (picks.size == 12) break
    }
    return copy(recommendations = picks)
}

private fun artistKey(text: String) = text.lowercase().replace(artistSeparators, " ").trim()

private fun artistMatches(artist: Artist, query: String): Boolean =
    artistPrefix(artistKey(artist.name), artistKey(query))

// Allow one missing, extra or mistyped character in a sufficiently long prefix.
private fun artistPrefix(name: String, typed: String): Boolean {
    if (typed.length < 2 || name.isEmpty()) return false
    if (name.startsWith(typed) || typed.startsWith("$name ")) return true
    if (typed.length < 5 || name.length < typed.length - 1 || name.first() != typed.first()) return false
    val i = name.commonPrefixWith(typed).length
    val rest = typed.drop(i + 1)
    return name.startsWith(rest, i) || name.startsWith(rest, i + 1) || name.startsWith(typed.drop(i), i + 1)
}

internal fun matchingArtists(query: String, candidates: List<Artist>, songs: List<Track>): List<Artist> {
    val typed = artistKey(query)
    if (typed.length < 2) return emptyList()
    val credits = trackCredits(songs)
    val matches = (candidates + credits).filter { artistPrefix(artistKey(it.name), typed) }
        .sortedWith(compareBy<Artist> {
            val name = artistKey(it.name)
            when {
                name == typed -> 0
                name.startsWith(typed) -> 1
                else -> 2
            }
        }.thenBy { it.id.isBlank() })
    return matches.groupBy { artistKey(it.name) }.values.map { group ->
        val best = group.first()
        group.firstOrNull { !it.thumbnail.isNullOrBlank() }?.let { best.withPortrait(it) } ?: best
    }
        .distinctBy { it.id.ifBlank { "name:${artistKey(it.name)}" } }
        .take(2)
}

private fun Artist.withPortrait(other: Artist): Artist {
    if (id.isNotBlank() && other.id.isNotBlank() && id != other.id) return this
    return copy(id = id.ifBlank { other.id }, thumbnail = thumbnail?.takeIf { it.isNotBlank() } ?: other.thumbnail)
}

private fun trackCredits(songs: List<Track>): List<Artist> = songs.flatMap { song ->
    val credits = song.artists.ifEmpty { listOf(com.auralis.music.domain.model.TrackArtist(song.artist)) }
    credits.flatMap { credit ->
        if (!credit.channelId.isNullOrBlank()) listOf(Artist(credit.channelId.orEmpty(), credit.name))
        else credit.name.split(creditSeparator).filter { it.isNotBlank() }.map { Artist("", it.trim()) }
    }
}

private val creditSeparator = Regex("""\s*[,;]\s*|\s+(?:feat\.?|ft\.?|featuring)\s+""", RegexOption.IGNORE_CASE)

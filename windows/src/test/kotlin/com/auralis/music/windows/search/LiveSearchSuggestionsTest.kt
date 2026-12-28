package com.auralis.music.windows.search

import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.TrackArtist
import com.auralis.music.domain.model.SearchTopResult
import com.auralis.music.domain.repository.SearchRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.lang.reflect.Proxy
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LiveSearchSuggestionsTest {
    @Test fun selectedSuggestionShowsMatchingDropdownSongBeforeNetworkReturns() = runTest {
        val song = Track(id = "song", title = "Tum Se Hi", artist = "Mohit Chauhan")
        val repository = Proxy.newProxyInstance(SearchRepository::class.java.classLoader,
            arrayOf(SearchRepository::class.java)) { _, method, args ->
            when (method.name) {
                "getRecentSearchQueries" -> MutableStateFlow(emptyList<String>())
                "getSuggestions" -> listOf("tum se hi")
                "searchLiveSongs" -> {
                    @Suppress("UNCHECKED_CAST")
                    val publish = args[1] as (List<Track>) -> Unit
                    publish(listOf(song.copy(id = "partial", title = "Tum Se", views = "411M plays"),
                        song, song.copy(id = "duplicate")))
                }
                "cachedSearch" -> null
                else -> error(method.name)
            }
        } as SearchRepository
        val state = DesktopSearchState(repository, backgroundScope)
        state.onQueryChange("tum")
        advanceTimeBy(240)
        state.search(state.suggestions.single(), recordHistory = false)
        assertEquals(SearchTopResult.SongResult(song), state.results.topResult)
        assertEquals(song, state.results.songs.first())
        assertEquals(1, state.results.songs.count { it.title == song.title })
        assertTrue(!state.isSearching)
        state.clear()
    }

    @Test fun textAndArtistsArriveWhileSongsArePendingAndClearWithTheQuery() = runTest {
        val artist = Artist("channel-id", "The Beatles")
        val fetchSongs: suspend () -> Unit = { awaitCancellation() }
        val repository = Proxy.newProxyInstance(SearchRepository::class.java.classLoader,
            arrayOf(SearchRepository::class.java)) { _, method, args ->
            when (method.name) {
                "getRecentSearchQueries" -> MutableStateFlow(emptyList<String>())
                "getSuggestions" -> listOf("the beatles songs")
                "searchLiveArtists" -> listOf(artist, artist.copy(id = "duplicate"), Artist("other-id", "Other"))
                "searchLiveSongs" -> {
                    @Suppress("UNCHECKED_CAST")
                    fetchSongs.startCoroutineUninterceptedOrReturn(args.last() as kotlin.coroutines.Continuation<Unit>)
                }
                else -> error("Unexpected search request ${method.name}")
            }
        } as SearchRepository

        val state = DesktopSearchState(repository, backgroundScope)
        state.onQueryChange("the beat")
        advanceTimeBy(60)
        runCurrent()
        assertEquals(listOf("the beatles songs"), state.suggestions)
        assertTrue(state.liveArtists.isEmpty())

        advanceTimeBy(210)
        runCurrent()
        assertEquals(listOf(artist), state.liveArtists)
        assertTrue(state.liveSongs.isEmpty())

        state.clear()
        assertTrue(state.suggestions.isEmpty())
        assertTrue(state.liveArtists.isEmpty())

        state.onQueryChange("the beat")
        assertEquals(listOf(artist), state.liveArtists)
        assertEquals(listOf("the beatles songs"), state.suggestions)
        state.clear()
    }

    @Test fun typoInArtistPrefixUsesOfficialArtistOrSongCredit() {
        val credit = Artist("UC123", "Arctic Monkeys")
        val official = credit.copy(thumbnail = "portrait")
        val songs = listOf(Track(id = "song", artist = credit.name, artists = listOf(TrackArtist(credit.name, credit.id))))
        assertEquals(listOf(credit), matchingArtists("artic mon", emptyList(), songs))
        assertEquals(listOf(official), matchingArtists("artic mon", listOf(official), songs))
        assertTrue(matchingArtists("other", listOf(official), songs).isEmpty())
    }

    @Test fun collaborationIsNotAnExtraArtistSuggestion() {
        val song = Track(id = "get-lucky", artist = "Daft Punk, Pharrell Williams, Nile Rodgers")
        val duo = Artist("UCduo", "Daft Punk")
        val photo = Artist("", "Daft Punk", "file:/portrait.png")
        assertEquals(listOf(duo.copy(thumbnail = photo.thumbnail)),
            matchingArtists("daft punk", listOf(duo, photo), listOf(song)))
        assertEquals("Pharrell Williams", matchingArtists("pharr", emptyList(), listOf(song)).single().name)
        assertEquals(listOf(duo), matchingArtists("daft punk",
            listOf(duo, photo.copy(id = "different")), emptyList()))
    }

    @Test fun rejectedOnlineSearchKeepsLocalArtistAndSongs() = runTest {
        val repository = Proxy.newProxyInstance(SearchRepository::class.java.classLoader,
            arrayOf(SearchRepository::class.java)) { _, method, _ ->
            when (method.name) {
                "getRecentSearchQueries" -> MutableStateFlow(emptyList<String>())
                "cachedSearch" -> null
                "search" -> throw java.io.IOException("Search HTTP 403")
                else -> error(method.name)
            }
        } as SearchRepository
        val state = DesktopSearchState(repository, this)
        val song = Track(id = "song", artist = "Daft Punk", title = "One More Time")
        state.updateLibrary(listOf(song), emptyList())
        state.onQueryChange("daft punk")
        assertEquals("Daft Punk", state.liveArtists.single().name)
        state.search(recordHistory = false)
        assertTrue(state.results.topResult is SearchTopResult.ArtistResult)
        coroutineContext[kotlinx.coroutines.Job]!!.children.toList().forEach { it.join() }
        assertTrue(state.searchFailed)
        assertEquals(listOf(song), state.results.songs)

        val related = listOf("Digital Love", "Aerodynamic", "Something About Us", "Voyager", "Veridis Quo")
            .map { song.copy(id = it, title = it) }
        state.updateLibrary(listOf(song, song.copy(id = "duplicate")) + related, emptyList())
        state.search(song.title, recordHistory = false)
        val jobs = coroutineContext[kotlinx.coroutines.Job]!!
        while (jobs.children.any()) jobs.children.toList().forEach { it.join() }
        assertEquals(SearchTopResult.SongResult(song), state.results.topResult)
        assertEquals(related, state.results.recommendations)
    }
}

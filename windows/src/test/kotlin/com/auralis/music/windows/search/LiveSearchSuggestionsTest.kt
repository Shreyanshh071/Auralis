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

        advanceTimeBy(50)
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
    }
}

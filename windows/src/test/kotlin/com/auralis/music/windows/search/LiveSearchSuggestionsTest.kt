package com.auralis.music.windows.search

import com.auralis.music.domain.model.Artist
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
}

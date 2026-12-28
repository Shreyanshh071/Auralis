package com.auralis.music.windows.search

import com.auralis.music.data.network.InnerTubeClient
import com.auralis.music.data.network.SearchSuggestionsClient
import com.auralis.music.data.repository.SearchHistoryStore
import com.auralis.music.data.repository.SearchRepositoryImpl
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.SearchResults
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.TrackArtist
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArtistCreditSearchTest {
    @Test fun linkedChannelWinsOverNamesakeThroughoutSearch() = runBlocking {
        val song = Track("song", title = "Tera Hone Laga Hoon", artist = "Pritam Chakraborty, Atif Aslam",
            album = "Ajab Prem Ki Ghazab Kahani", albumId = "MPREalbum",
            artists = listOf(TrackArtist("Pritam Chakraborty", "UCcomposer"), TrackArtist("Atif Aslam", "UCsinger")))
        val namesake = Artist("UCother", "Pritam Chakraborty", "wrong-photo")
        val composer = Artist("UCcomposer", "Pritam", "composer-photo")
        val offline = OkHttpClient.Builder().addInterceptor { throw IOException("Offline") }.build()
        val client = object : InnerTubeClient(offline) {
            override suspend fun search(query: String, params: String?) = when {
                query == song.title && params == FILTER_SONGS -> SearchResults(songs = listOf(song))
                query == song.title -> SearchResults(artists = listOf(namesake))
                else -> SearchResults(artists = listOf(namesake, composer))
            }
            override suspend fun getQueue(videoIds: List<String>) = listOf(song)
        }
        val history = object : SearchHistoryStore {
            override fun recentQueries() = flowOf(emptyList<String>())
            override suspend fun add(query: String, timestampMs: Long) {}
            override suspend fun remove(query: String) {}
            override suspend fun clear() {}
        }
        val repository = SearchRepositoryImpl(client, SearchSuggestionsClient(offline), history)
        val previews = mutableListOf<Artist>()
        val result = repository.search(song.title) { page -> page.primaryArtist?.let(previews::add) }
        assertTrue(previews.isNotEmpty())
        previews.forEach { assertEquals(composer.id, it.id) }
        assertEquals(composer, result.primaryArtist)
    }
}

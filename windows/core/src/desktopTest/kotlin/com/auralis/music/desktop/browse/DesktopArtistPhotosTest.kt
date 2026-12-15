package com.auralis.music.desktop.browse

import com.auralis.music.domain.model.*
import com.auralis.music.domain.repository.SearchRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopArtistPhotosTest {
    private val artist = Artist("UCexample", "Example Artist", thumbnail = "original")
    private val preview = ArtistPage(artist, bannerUrl = "original", topSongs = listOf(Track("song", "Example song", artist.name)))

    private class Repository(val load: suspend (suspend (ArtistPage) -> Unit) -> ArtistPage) : SearchRepository {
        override suspend fun getArtistPage(artist: Artist) = load { }
        override suspend fun getArtistPage(artist: Artist, onPreview: suspend (ArtistPage) -> Unit) = load(onPreview)
        override suspend fun search(query: String) = SearchResults()
        override suspend fun searchSongs(query: String) = emptyList<Track>()
        override suspend fun searchAlbums(query: String) = emptyList<PlaylistResult>()
        override suspend fun searchArtists(query: String) = emptyList<Artist>()
        override suspend fun searchPlaylists(query: String) = emptyList<PlaylistResult>()
        override suspend fun getSuggestions(query: String) = emptyList<String>()
        override suspend fun getAlbumTracks(album: PlaylistResult) = emptyList<Track>()
        override fun getRecentSearchQueries() = flowOf(emptyList<String>())
        override suspend fun recordSearchQuery(query: String) { }
        override suspend fun removeSearchQuery(query: String) { }
        override suspend fun clearSearchHistory() { }
    }

    @Test fun savedPortraitIsVisibleBeforeAnyNetworkResponse() = runTest {
        val network = CompletableDeferred<ArtistPage>()
        val state = DesktopBrowseState(Repository { network.await() }, this, hasSavedPhoto = { true }) { "saved" }
        state.openArtist(Artist("", artist.name))
        runCurrent()
        assertEquals("saved", (state.top as BrowsePage.Artist).page.bannerUrl)
        assertTrue((state.top as BrowsePage.Artist).isLoading)
        network.complete(preview)
        runCurrent()
        assertEquals("saved", (state.top as BrowsePage.Artist).page.bannerUrl)
    }

    @Test fun nameOnlyNavigationReusesHomeChannelAndKeepsLocalArtDuringNetworkLoad() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val local = artist.copy(thumbnail = "file:/local.png")
            var requested: Artist? = null
            val repository = object : SearchRepository by Repository({ preview }) {
                override suspend fun getArtistPage(artist: Artist, onPreview: suspend (ArtistPage) -> Unit): ArtistPage {
                    requested = artist
                    onPreview(preview)
                    return preview
                }
            }
            val state = DesktopBrowseState(repository, this, knownArtist = { local }, hasSavedPhoto = { false }) { null }
            state.openArtist(Artist("", artist.name))
            assertEquals(local.thumbnail, (state.top as BrowsePage.Artist).page.bannerUrl)
            runCurrent()
            assertEquals(local, requested)
            assertEquals(local.thumbnail, (state.top as BrowsePage.Artist).page.bannerUrl)
            state.openArtist(Artist("UCother", artist.name))
            runCurrent()
            assertEquals("UCother", requested?.id)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun photoUpgradesDuringCatalogueLoadingAndSurvivesItsCompletionAndReopening() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val catalogue = CompletableDeferred<Unit>()
            val photo = CompletableDeferred<String?>()
            var requests = 0
            val state = DesktopBrowseState(Repository { publish ->
                publish(preview)
                catalogue.await()
                preview.copy(description = "Full catalogue")
            }, this, hasSavedPhoto = { false }) { requests++; photo.await() }
            state.openArtist(artist)
            runCurrent()
            assertEquals("original", (state.top as BrowsePage.Artist).page.bannerUrl)
            assertTrue((state.top as BrowsePage.Artist).isLoading)
            photo.complete("high-quality")
            runCurrent()
            assertEquals("high-quality", (state.top as BrowsePage.Artist).page.bannerUrl)
            assertTrue((state.top as BrowsePage.Artist).isLoading)
            catalogue.complete(Unit)
            runCurrent()
            assertEquals("high-quality", (state.top as BrowsePage.Artist).page.bannerUrl)
            assertFalse((state.top as BrowsePage.Artist).isLoading)
            assertEquals("Full catalogue", (state.top as BrowsePage.Artist).page.description)
            state.pop()
            state.openArtist(artist)
            runCurrent()
            assertEquals("high-quality", (state.top as BrowsePage.Artist).page.bannerUrl)
            assertEquals(1, requests)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun failedPhotoKeepsOriginalAndCanRetryWithoutCancellingPageLoad() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var attempts = 0
            val state = DesktopBrowseState(Repository { preview }, this, hasSavedPhoto = { false }) {
                if (++attempts == 1) throw java.io.IOException("Offline")
                "high-quality"
            }
            state.openArtist(artist)
            runCurrent()
            assertEquals("original", (state.top as BrowsePage.Artist).page.bannerUrl)
            assertFalse((state.top as BrowsePage.Artist).isLoading)
            state.pop()
            state.openArtist(artist)
            runCurrent()
            assertEquals("high-quality", (state.top as BrowsePage.Artist).page.bannerUrl)
            assertEquals(2, attempts)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun sharedLookupCannotReopenDismissedPagesOrReplaceAnotherArtist() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val photo = CompletableDeferred<String?>()
            var requests = 0
            val state = DesktopBrowseState(Repository { preview }, this, hasSavedPhoto = { false }) { requests++; photo.await() }
            state.openArtist(artist)
            state.openArtist(artist)
            runCurrent()
            state.clear()
            val other = artist.copy(id = "UCother", name = "Other Artist")
            state.stack += BrowsePage.Artist(ArtistPage(other), isLoading = false)
            photo.complete("high-quality")
            runCurrent()
            assertEquals(1, requests)
            assertEquals(1, state.stack.size)
            assertEquals(other, (state.top as BrowsePage.Artist).page.artist)
        } finally { Dispatchers.resetMain() }
    }
}

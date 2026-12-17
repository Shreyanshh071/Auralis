package com.auralis.music.windows.library

import com.auralis.music.data.sync.AccountLibraryMerge
import com.auralis.music.data.sync.SyncedLibrary
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.components.SongRatings
import com.auralis.music.util.KeyValueStore
import com.auralis.music.windows.home.DesktopHomeShelf
import com.auralis.music.windows.home.filterSongRecommendations
import kotlin.test.*

class SongRatingsTest {
    private val store = object : KeyValueStore {
        val data = mutableMapOf<String, String>()
        override fun getString(key: String, default: String) = data[key] ?: default
        override fun putStrings(values: Map<String, String>) { data.putAll(values) }
        override fun clear() = data.clear()
    }
    private val song = Track(id = "x", title = "One", artist = "A")
    private var desktop = SyncedLibrary()
    private fun ratings(uid: String) = SongRatings(store, uid) { track, liked ->
        val remaining = desktop.favorites.filterNot { it.id == track.id }
        desktop = desktop.copy(favorites = if (liked) remaining + track else remaining)
    }

    @Test fun likeAndUnlikeUseTheAccountFavoritesMerge() {
        val menu = ratings("one")
        menu.like(song, true)
        val first = AccountLibraryMerge.merge(desktop, SyncedLibrary(), null, 1L)
        val phone = AccountLibraryMerge.merge(SyncedLibrary(), first.account, null, 2L)
        assertEquals(listOf(song), phone.addFavorites)
        assertTrue(phone.account.playlists.isEmpty())
        menu.like(song, false)
        val second = AccountLibraryMerge.merge(desktop, first.account, first.baseline, 3L)
        val update = AccountLibraryMerge.merge(phone.account, second.account, phone.baseline, 4L)
        assertEquals(setOf(song.id), update.removeFavorites)
    }

    @Test fun dislikeIsReversibleAndRemoteLikesClearItOnTheSameAccount() {
        val menu = ratings("one")
        menu.like(song, true)
        menu.toggleDislike(song)
        assertTrue(desktop.favorites.isEmpty())
        assertEquals(setOf(song.id), ratings("one").disliked)
        assertTrue(ratings("two").disliked.isEmpty())
        menu.toggleDislike(song)
        assertTrue(menu.disliked.isEmpty())
        menu.toggleDislike(song)
        menu.observeFavorites(setOf(song.id))
        assertTrue(ratings("one").disliked.isEmpty())
    }

    @Test fun suggestedSongsAndTheirOrderStayConsistent() {
        val keep = song.copy(id = "y")
        val mixed = DesktopHomeShelf("mix", "Mix", tracks = listOf(song, keep),
            order = listOf("track:x", "track:y"))
        val empty = DesktopHomeShelf("other", "Other", tracks = listOf(song))
        val result = filterSongRecommendations(listOf(mixed, empty), setOf("x")).single()
        assertEquals(listOf(keep), result.tracks)
        assertEquals(listOf("track:y"), result.order)
        assertEquals(2, mixed.tracks.size)
    }
}

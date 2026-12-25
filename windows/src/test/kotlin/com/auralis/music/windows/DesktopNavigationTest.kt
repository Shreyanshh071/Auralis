package com.auralis.music.windows

import com.auralis.music.desktop.browse.BrowsePage
import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.ArtistPage
import com.auralis.music.domain.model.PlaylistResult
import kotlin.test.*

class DesktopNavigationTest {
    @Test fun playlistBackReturnsToItsOriginAndForwardRestoresThePlaylist() {
        val library = DesktopRoute(DesktopDestination.LIBRARY, emptyList())
        val playlist = library.copy(playlistId = "local-list")
        for (origin in listOf(DesktopRoute(DesktopDestination.HOME, emptyList()), library)) {
            val history = DesktopNavigation()
            history.record(origin)
            history.record(playlist)
            history.record(playlist.copy())
            assertEquals(origin, history.back())
            history.record(origin)
            assertEquals(playlist, history.forward())
        }
    }

    @Test fun backAndForwardRestorePagesAndNewNavigationClearsForwardHistory() {
        val history = DesktopNavigation()
        val home = DesktopRoute(DesktopDestination.HOME, emptyList())
        val search = DesktopRoute(DesktopDestination.SEARCH, emptyList())
        val album = DesktopRoute(DesktopDestination.SEARCH, listOf(BrowsePage.Album(PlaylistResult("album", "Album"))))
        history.record(home); history.record(search); history.record(album)
        assertEquals(search, history.back())
        history.record(search) // Composition observes the restored route.
        assertEquals(home, history.back())
        assertEquals(search, history.forward())
        assertEquals(album, history.forward())
        history.back()
        history.record(DesktopRoute(DesktopDestination.LIBRARY, emptyList()))
        assertFalse(history.canGoForward)
        assertEquals(search, history.back())
    }

    @Test fun albumLoadingDoesNotCreateAnotherBackStep() {
        val history = DesktopNavigation()
        val home = DesktopRoute(DesktopDestination.HOME, emptyList())
        val album = BrowsePage.Album(PlaylistResult("album", "Album"))
        history.record(home)
        history.record(DesktopRoute(DesktopDestination.HOME, listOf(album)))
        history.record(DesktopRoute(DesktopDestination.HOME, listOf(album.copy(isLoading = false))))
        assertEquals(home, history.back())
        assertFalse((history.forward()!!.pages.single() as BrowsePage.Album).isLoading)
    }
    @Test fun artistLookupAndPortraitUpdatesKeepOneHistoryEntry() {
        val history = DesktopNavigation()
        val album = DesktopRoute(DesktopDestination.HOME, listOf(BrowsePage.Album(PlaylistResult("album", "Album"))))
        val seed = BrowsePage.Artist(ArtistPage(artist = Artist(id = "", name = "Shawn Mendes")))
        val resolved = seed.copy(page = ArtistPage(artist = Artist(id = "UC-verified", name = "Shawn Mendes")))
        val ready = resolved.copy(
            page = resolved.page.copy(bannerUrl = "file:/portrait.jpg"),
            isLoading = false
        )
        history.record(album)
        for (page in listOf(seed, resolved, ready)) {
            history.record(album.copy(pages = album.pages + page))
        }
        assertEquals(album, history.back())
        assertEquals(ready, history.forward()?.pages?.last())
    }

    @Test fun searchQueriesAndTheirResultPagesRestoreAsSeparateRoutes() {
        val history = DesktopNavigation()
        val home = DesktopRoute(DesktopDestination.HOME, emptyList())
        val first = DesktopRoute(DesktopDestination.SEARCH, emptyList(), "graduation")
        val second = DesktopRoute(DesktopDestination.SEARCH, emptyList(), "be my baby")
        val album = second.copy(pages = listOf(BrowsePage.Album(PlaylistResult("album", "Album"))))
        history.record(home)
        // Focusing the title-bar field stays on Home; only submitting creates a route.
        history.record(home)
        history.record(first); history.record(second); history.record(album)
        assertEquals(second, history.back())
        history.record(second)
        assertEquals(first, history.back())
        history.record(first)
        assertEquals(home, history.back())
        assertEquals(first, history.forward())
        assertEquals(second, history.forward())
        assertEquals(album, history.forward())
    }

}

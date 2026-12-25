package com.auralis.music.service

import com.auralis.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarBrowseTest {
    private val tracks = List(1100) { Track(id = "song/$it", title = "Song $it") }

    @Test fun pagesHandleUnpagedLegacyRequestsAndOverflow() {
        assertEquals(tracks, tracks.browsePage(0, Int.MAX_VALUE))
        assertEquals(tracks.takeLast(100), tracks.browsePage(2, 500))
        assertTrue(tracks.browsePage(Int.MAX_VALUE, Int.MAX_VALUE).isEmpty())
        assertTrue(tracks.browsePage(-1, 10).isEmpty())
        assertTrue(tracks.browsePage(1, 0).isEmpty())
    }

    @Test fun selectionKeepsNeighborsOutsideTheVisiblePage() {
        val selection = selectTrack(tracks.browsePage(10, 100).first(), tracks)
        assertEquals(1000, selection.index)
        assertEquals(tracks[999], selection.queue[selection.index - 1])
        assertEquals(tracks[1001], selection.queue[selection.index + 1])
    }

    @Test fun aRemovedSongCannotStartAnUnrelatedQueue() {
        val selection = selectTrack(tracks.last(), tracks.take(3))
        assertEquals(listOf(tracks.last()), selection.queue)
        assertEquals(tracks.last(), selection.track)
    }

    @Test fun offlineSearchMatchesAcrossFieldsAndRanksExactTitleFirst() {
        val exact = Track("1", "Ocean", "River", album = "The Tide")
        val other = Track("2", "Ocean Blue", "River")
        val songs = listOf(other, exact)
        assertEquals(listOf(exact, other), matchingDownloads(songs, "  ocean "))
        assertEquals(listOf(exact), matchingDownloads(songs, "tide   RIVER ocean"))
        assertTrue(matchingDownloads(songs, "mountain").isEmpty())
    }
}

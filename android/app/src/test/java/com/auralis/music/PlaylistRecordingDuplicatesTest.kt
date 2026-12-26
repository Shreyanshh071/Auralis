package com.auralis.music

import com.auralis.music.data.repository.uniquePlaylistRecordings
import com.auralis.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistRecordingDuplicatesTest {
    @Test fun youtubeCreditVariantsKeepFirstPosition() {
        val pairs = listOf(
            "Rakhlo Tum Chupaake" to "Arpit Bala & Adil",
            "Señorita" to "Shawn Mendes & Camila Cabello",
            "Ik Kudi" to "wolf.cryman & Arpit Bala",
            "Channa Mereya" to "Pritam & Arijit Singh",
            "Wavy" to "Karan Aujla & Jay Trak",
            "Die With A Smile" to "Lady Gaga & Bruno Mars",
            "Yeh Fitoor Mera" to "Arijit Singh"
        )
        val originals = pairs.map { (title, artist) -> Track(id = title, title = title, artist = artist, duration = 210) }
        val aliases = originals.map {
            val credits = if (it.artist == "Arijit Singh") "Amit Trivedi, Arijit Singh" else it.artist.replace(" & ", ", ")
            it.copy(id = "alias-" + it.id, artist = credits, duration = 209)
        }
        val alternate = aliases.first().copy(id = "alternate", duration = 227)
        val different = aliases.last().copy(id = "cover", artist = "Another artist")
        val rows = originals + aliases + alternate + different
        assertEquals(originals + alternate + different, uniquePlaylistRecordings(rows, youtubeImport = true))
        assertEquals(rows, uniquePlaylistRecordings(rows))
    }

    @Test fun staleAliasCannotReappearAfterMetadataRefresh() {
        val alias = Track(id = "alias", title = "Song", artist = "Artist", album = "Album")
        val full = alias.copy(id = "full", duration = 200)
        val live = full.copy(id = "live", duration = 245)
        val stale = alias.copy(album = null)
        assertEquals(listOf(full, live), uniquePlaylistRecordings(listOf(alias, full, live, stale)))
    }

    @Test fun repeatedJojiEntriesKeepOneKnownRecordingAndTheirOriginalPosition() {
        val alias = Track(id = "39MCYI0kFqQ", title = "Die For You", artist = "Joji", album = "SMITHEREENS")
        val original = alias.copy(id = "BHu5JM1v7dY", duration = 212)
        val chamber = Track(id = "MJoSyNdffGo", title = "Chamber Of Reflection", artist = "Mac DeMarco")
        val weeknd = original.copy(id = "QLCpqdqeoII", artist = "The Weeknd", album = "Starboy", duration = 261)
        val live = original.copy(id = "live", title = "Die For You (Live)")
        val otherRelease = original.copy(id = "other", album = "Different release")
        val unique = uniquePlaylistRecordings(listOf(alias, chamber, alias, original, weeknd, alias, chamber, live, otherRelease))
        assertEquals(listOf(original, chamber, weeknd, live, otherRelease), unique)
    }
}

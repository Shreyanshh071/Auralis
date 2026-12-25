package com.auralis.music

import com.auralis.music.data.repository.uniquePlaylistRecordings
import com.auralis.music.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistRecordingDuplicatesTest {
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

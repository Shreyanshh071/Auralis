package com.auralis.music.ui.viewmodel

import com.auralis.music.domain.model.Artist
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.TrackArtist
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistRadioTracksTest {
    @Test fun selectsOnlySongsCreditedToTheArtist() {
        val artist = Artist(id = "UCtameimpala", name = "Tame Impala")
        val solo = Track(id = "solo", title = "Let It Happen", artist = "Tame Impala")
        val collaboration = Track(id = "collab", artist = "Other Artist, Tame Impala", artists = listOf(
            TrackArtist("Other Artist"), TrackArtist("Tame Impala", "UCtameimpala")
        ))
        val similar = Track(id = "similar", title = "Tame Impala Tribute", artist = "Other Artist")
        val namesake = solo.copy(id = "namesake", artists = listOf(TrackArtist("Tame Impala", "UCother")))
        val unavailable = solo.copy(id = "unavailable:song")

        assertEquals(listOf(solo, collaboration), matchingArtistTracks(
            artist, listOf(solo, similar, collaboration, namesake, unavailable, solo)
        ))
    }
}

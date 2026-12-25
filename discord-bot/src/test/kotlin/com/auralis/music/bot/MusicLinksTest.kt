package com.auralis.music.bot

import com.auralis.music.data.network.InnerTubeClient
import com.auralis.music.domain.model.Track
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicLinksTest {
    private val trackResponse = """
        {"success":true,"data":[{"type":"track","title":"Blinding Lights","artist":"The Weeknd",
          "duration_ms":200000,"related":{"album":{"name":"After Hours"}},
          "platforms":{"youtube":"https://youtu.be/4NRXx6U8ABQ", "youtube_music":"https://music.youtube.com/watch?v=fHI8X4OXluQ"}}]}
    """.trimIndent()

    @Test fun recognizesShareLinksAndSpotifyUris() {
        val id = "4cOdK2wGLETKBW3PvgPWqT"
        assertEquals("https://open.spotify.com/track/$id", MusicLinks.external("spotify:track:$id").toString())
        assertEquals("https://open.spotify.com/track/$id", MusicLinks.external("<https://open.spotify.com/track/$id?si=abc>").toString())
        assertEquals("https://spotify.link/abc", MusicLinks.external("spotify.link/abc").toString())
        assertEquals("https://link.deezer.com/abc", MusicLinks.external("https://link.deezer.com/abc").toString())
        assertEquals("https://on.soundcloud.com/abc", MusicLinks.external("https://on.soundcloud.com/abc").toString())
        val apple = assertNotNull(MusicLinks.external("https://music.apple.com/in/album/album/123?i=456"))
        assertEquals("456", apple.queryParameter("i"))
        val amazon = assertNotNull(MusicLinks.external("https://music.amazon.in/albums/abc?trackAsin=def"))
        assertEquals("def", amazon.queryParameter("trackAsin"))
    }

    @Test fun checksTheHostBeforeClassifyingLinks() {
        assertNull(MusicLinks.external("https://example.org/spotify.com/track/123"))
        assertNull(MusicLinks.external("https://open.spotify.com.example.org/track/123"))
        assertNull(MusicLinks.external("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(MusicLinks.external("Spotify songs"))
        assertNull(MusicLinks.youtubeVideoId("https://example.org/youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", MusicLinks.youtubeVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("MPREb_abc", MusicLinks.youtubeAlbumId("https://music.youtube.com/browse/MPREb_abc"))
        assertEquals("OLAK5uy_abc", MusicLinks.youtubeAlbumId("https://music.youtube.com/playlist?list=OLAK5uy_abc"))
        assertNull(MusicLinks.youtubeAlbumId("https://music.youtube.com/playlist?list=PLabc"))
    }

    @Test fun keepsOnlyAnEligibleRecording() {
        val source = Track(title = "Blinding Lights", artist = "The Weeknd", duration = 200)
        val remix = source.copy(id = "remix", title = "Blinding Lights (Remix)")
        val cover = source.copy(id = "cover", artist = "Example Cover Band")
        val extended = source.copy(id = "extended", duration = 235)
        val correct = source.copy(id = "studio", duration = 201)
        assertNull(matchRecording(source, listOf(remix, cover, extended)))
        assertEquals(correct, matchRecording(source, listOf(remix, cover, extended, correct)))
        assertNull(matchRecording(remix, listOf(correct)))
    }

    @Test fun parsesTheDocumentedTrackResponse() {
        val match = assertNotNull(parseMusicLink(trackResponse))
        assertEquals("After Hours", match.recording()?.album)
        assertEquals(200L, match.recording()?.duration)
        assertEquals(listOf("fHI8X4OXluQ", "4NRXx6U8ABQ"), match.youtubeLinks.mapNotNull(MusicLinks::youtubeVideoId))
        assertNull(parseMusicLink("""{"success":false,"error":"Not found"}"""))
    }

    @Test fun selectsTheMatchingTrackAndKeepsTheOriginalRequest() = runBlocking {
        val original = "https://spotify.link/example"
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("api.musiclink.one", request.url.host)
            assertEquals("/v2/resolve", request.url.encodedPath)
            assertEquals(original, request.url.queryParameter("q"))
            assertEquals("Bearer test-key", request.header("Authorization"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(trackResponse.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val studio = Track(id = "fHI8X4OXluQ", title = "Blinding Lights", artist = "The Weeknd", album = "After Hours", duration = 200)
        val video = studio.copy(id = "4NRXx6U8ABQ", duration = 262)
        val youtube = object : InnerTubeClient() {
            override suspend fun getQueue(videoIds: List<String>): List<Track> {
                assertEquals(listOf(studio.id, video.id), videoIds)
                return listOf(video, studio)
            }
        }

        val selection = assertNotNull(AuralisCatalog(youtube, MusicLinkClient("test-key", http)).select(original))
        assertEquals(listOf(studio), selection.tracks)
        assertEquals(original, selection.originalLink)
    }

    @Test fun tellsChatAndTheCliWhyACollectionOrTrackCannotBeOpened() = runBlocking {
        val catalog = AuralisCatalog()
        val track = assertFailsWith<MusicLinkException> { catalog.select("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT") }
        assertTrue(track.message.orEmpty().contains("API key"))
        val playlist = assertFailsWith<MusicLinkException> { catalog.select("shuffle https://open.spotify.com/playlist/4cOdK2wGLETKBW3PvgPWqT") }
        assertTrue(playlist.message.orEmpty().contains("playlist can't be imported"))
    }
}

package com.auralis.music

import android.content.Context
import android.content.SharedPreferences
import com.auralis.music.data.datastore.LosslessSourcesManager
import com.auralis.music.data.network.AudioStreamResolver
import com.auralis.music.data.network.LosslessSourceResolver
import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourceKind
import com.auralis.music.domain.model.Track
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MuzoRecordingTest {
    private val lovely = Track("2NxGCAvkLNU", "LOVELY", "Vishal-Shekhar, Kanika Kapoor")

    @Test fun reusesPersistedMuzoResolutionWithoutMemoryCacheOrNetworkLookup() = runBlocking {
        val source = LosslessSourceConfig("saved-muzo", "Muzo", LosslessSourceKind.MUZO_DIRECT, "https://example.org", "new-key")
        val context = mockk<Context>()
        val prefs = mockk<SharedPreferences>()
        every { context.applicationContext } returns context
        every { context.getSharedPreferences("auralis_lossless_cache_v1", Context.MODE_PRIVATE) } returns prefs
        every { prefs.getString(lovely.id, null) } returns """{"url":"https://example.org/audio","sourceId":"saved-muzo","sourceName":"Muzo","format":"FLAC","cacheVersion":2,"durationSec":214}"""
        val previous = LosslessSourcesManager.settings.value
        try {
            LosslessSourcesManager.update { it.copy(enabled = true, wifiOnly = false, sources = listOf(source)) }
            AudioStreamResolver.clearCache()
            repeat(2) {
                val stream = AudioStreamResolver.resolveLosslessSource(context, lovely.id, lovely.id, lovely.title, lovely.artist, 214)
                assertEquals("https://example.org/audio", stream?.url)
                assertEquals(214L, stream?.durationSec)
                assertEquals("Bearer new-key", stream?.headers?.get("Authorization"))
                AudioStreamResolver.clearCache()
            }
        } finally {
            LosslessSourcesManager.update { previous }
            AudioStreamResolver.clearCache()
        }
    }

    private fun resolve(track: Track, bytes: ByteArray, backup: ByteArray? = null, responseId: String? = null) = runBlocking {
        val source = LosslessSourceConfig("test", "Muzo", LosslessSourceKind.MUZO_DIRECT, "https://example.org", "test")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath == "/audio" || request.url.encodedPath == "/backup") {
                assertEquals("bytes=0-65535", request.header("Range"))
                (if (request.url.encodedPath == "/backup") requireNotNull(backup) else bytes).toResponseBody()
            } else {
                org.json.JSONObject().apply {
                    put("url", "https://example.org/audio")
                    responseId?.let { put("id", it) }
                    if (backup != null) put("urls", org.json.JSONArray(listOf("https://example.org/audio", "https://example.org/backup")))
                }.toString().toResponseBody()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body).build()
        }.build()
        LosslessSourceResolver { client }.resolve(track, listOf(source))
    }

    private fun flac(title: String, artist: String, seconds: Long): ByteArray {
        val comments = Buffer().writeIntLe(0).writeIntLe(2)
        for (tag in listOf("TITLE=$title", "ARTIST=$artist")) {
            val bytes = tag.toByteArray()
            comments.writeIntLe(bytes.size).write(bytes)
        }
        val data = Buffer().writeUtf8("fLaC").writeInt(34).write(ByteArray(10))
            .writeLong((44100L shl 44) or (44100L * seconds)).write(ByteArray(16))
            .writeInt((0x84 shl 24) or comments.size.toInt())
        data.writeAll(comments)
        return data.readByteArray()
    }

    @Test fun rejectsGhungrooEvenWhenLovelyHasNoDuration() {
        assertNull(resolve(lovely, flac("Ghungroo", "Vishal-Shekhar", 303)))
    }

    @Test fun rejectsAnotherTrackWithSameArtistAndDuration() {
        val fein = Track("abcdefghijk", "FE!N", "Travis Scott", duration = 191)
        assertNull(resolve(fein, flac("Other song", "Travis Scott", 191)))
        assertEquals(191L, resolve(fein, flac("FE!N", "Travis Scott", 191))?.durationSec)
    }

    @Test fun acceptsMatchingTagsAndUsesFileDuration() {
        assertEquals(214L, resolve(lovely, flac("Lovely", "Vishal-Shekhar", 214))?.durationSec)
    }

    @Test fun triesAnotherMuzoUrlWhenTheFirstHasTheWrongRecording() {
        val result = resolve(lovely, flac("Ghungroo", "Vishal-Shekhar", 303), flac("Lovely", "Vishal-Shekhar", 214))
        assertEquals("https://example.org/backup", result?.url)
        assertEquals(214L, result?.durationSec)
        assertNull(resolve(lovely, flac("Ghungroo", "Vishal-Shekhar", 303), flac("Other", "Vishal-Shekhar", 214)))
    }

    @Test fun acceptsUntaggedFlacOnlyWithExactVideoIdAndMatchingKnownDuration() {
        val track = Track("R-hYM3BqTbA", "Self Aware", "Temper City", duration = 181)
        val bytes = Buffer().writeUtf8("fLaC").writeInt(34).write(ByteArray(10))
            .writeLong((44100L shl 44) or (44100L * 181)).write(ByteArray(16))
            .writeInt((0x83 shl 24) or 342).write(ByteArray(342)).readByteArray()
        assertEquals(181L, resolve(track, bytes, responseId = track.id)?.durationSec)
        assertNull(resolve(track, bytes))
        assertNull(resolve(track, bytes, responseId = "differentId"))
        assertNull(resolve(track.copy(duration = 210), bytes, responseId = track.id))
        assertNull(resolve(track.copy(duration = 0), bytes, responseId = track.id))
        assertNull(resolve(track, flac("Another song", "Temper City", 181), responseId = track.id))
    }

    @Test fun rejectsWrongArtistDurationOrIncompleteTags() {
        assertNull(resolve(lovely, flac("Lovely", "Billie Eilish", 214)))
        assertNull(resolve(lovely.copy(duration = 214), flac("Lovely", "Vishal-Shekhar", 303)))
        assertNull(resolve(lovely, flac("Lovely", "Vishal-Shekhar", 214).copyOf(52)))
    }
}

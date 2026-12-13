package com.auralis.music

import com.auralis.music.data.network.LosslessSourceResolver
import com.auralis.music.domain.model.LosslessSourceConfig
import com.auralis.music.domain.model.LosslessSourceKind
import com.auralis.music.domain.model.Track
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

    private fun resolve(track: Track, bytes: ByteArray) = runBlocking {
        val source = LosslessSourceConfig("test", "Muzo", LosslessSourceKind.MUZO_DIRECT, "https://example.org", "test")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = if (request.url.encodedPath == "/audio") {
                assertEquals("bytes=0-65535", request.header("Range"))
                bytes.toResponseBody()
            } else {
                """{"url":"https://example.org/audio"}""".toResponseBody()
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

    @Test fun rejectsWrongArtistDurationOrIncompleteTags() {
        assertNull(resolve(lovely, flac("Lovely", "Billie Eilish", 214)))
        assertNull(resolve(lovely.copy(duration = 214), flac("Lovely", "Vishal-Shekhar", 303)))
        assertNull(resolve(lovely, flac("Lovely", "Vishal-Shekhar", 214).copyOf(52)))
    }
}

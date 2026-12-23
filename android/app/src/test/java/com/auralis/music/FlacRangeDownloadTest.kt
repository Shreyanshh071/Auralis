package com.auralis.music

import com.auralis.music.data.download.downloadFlacRanges
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FlacRangeDownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val bytes = ByteArray(6 * 1024 * 1024 + 5) { (it % 251).toByte() }
    private val request = Request.Builder().url("https://example.invalid/audio").build()
    private val validator = "\"track-v1\""

    private fun response(start: Int, end: Int, tag: String) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(206).message("Partial Content")
        .header("Content-Range", "bytes $start-$end/${bytes.size}")
        .header("ETag", tag)
        .body(bytes.copyOfRange(start, end + 1).toResponseBody()).build()

    @Test fun parallelPartsProduceTheExactOriginalBytes() = runBlocking {
        val started = CountDownLatch(2)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            assertTrue(started.await(5, TimeUnit.SECONDS))
            assertEquals(validator, chain.request().header("If-Range"))
            val range = chain.request().header("Range")!!.removePrefix("bytes=").split("-")
            response(range[0].toInt(), range[1].toInt(), validator)
        }.build()
        val target = folder.newFile()
        response(0, bytes.lastIndex, validator).use {
            assertTrue(downloadFlacRanges(client, request, it, target, 10_000) {})
        }
        assertArrayEquals(bytes, target.readBytes())
    }

    @Test fun weakValidatorLeavesOriginalBodyReadable() = runBlocking {
        response(0, bytes.lastIndex, "W/$validator").use {
            assertFalse(downloadFlacRanges(OkHttpClient(), request, it, folder.newFile(), 10_000) {})
            assertArrayEquals(bytes, it.body!!.bytes())
        }
    }

    @Test fun changedRecordingCannotBeCombinedWithTheFirstPart() {
        val client = OkHttpClient.Builder().addInterceptor { response(0, 100, "changed") }.build()
        assertThrows(IOException::class.java) {
            runBlocking {
                response(0, bytes.lastIndex, validator).use {
                    downloadFlacRanges(client, request, it, folder.newFile(), 10_000) {}
                }
            }
        }
    }
}

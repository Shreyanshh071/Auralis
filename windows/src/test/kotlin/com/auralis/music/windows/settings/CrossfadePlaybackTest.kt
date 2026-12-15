package com.auralis.music.windows.settings

import com.auralis.music.desktop.playback.*
import com.auralis.music.domain.model.Track
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import javax.sound.sampled.*
import kotlin.test.*

class CrossfadePlaybackTest {
    @Test fun shortSourceFallsBackToFullRecordingBeforeTheQueueAdvances() = runBlocking {
        fun wave(seconds: Int): ByteArray {
            val frames = seconds * 8000
            val output = ByteArrayOutputStream()
            AudioInputStream(ByteArrayInputStream(ByteArray(frames * 2)), AudioFormat(8000f, 16, 1, true, false),
                frames.toLong()).use { AudioSystem.write(it, AudioFileFormat.Type.WAVE, output) }
            return output.toByteArray()
        }
        val track = Track("fixture0001", "Full recording", "Fixture", duration = 60)
        val nextTrack = track.copy(id = "fixture-next", title = "Next")
        val preview = File.createTempFile("preview", ".wav")
        val fullAudio = wave(60)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val native = File(System.getProperty("user.home"), "AppData/Local/Auralis/app/resources/vlc")
        val player = assertNotNull(VlcAudioPlayer.createOrNull(native))
        val playback = DesktopPlaybackController(player, scope, offlineFile = { preview }, filterTracks = { it },
            resolveStream = { id ->
                if (id == track.id) "http://127.0.0.1:${server.address.port}/full.wav?clen=${fullAudio.size}" else null
            })
        try {
            preview.writeBytes(wave(30))
            server.createContext("/full.wav") { exchange ->
                try {
                    val range = exchange.requestHeaders.getFirst("Range").removePrefix("bytes=").split("-")
                    val start = range[0].toInt()
                    val end = range[1].toInt().coerceAtMost(fullAudio.lastIndex)
                    val count = end - start + 1
                    exchange.responseHeaders.set("Content-Type", "audio/wav")
                    exchange.responseHeaders.set("Content-Range", "bytes $start-$end/${fullAudio.size}")
                    exchange.sendResponseHeaders(206, count.toLong())
                    exchange.responseBody.use { it.write(fullAudio, start, count) }
                } finally {
                    exchange.close()
                }
            }
            server.start()
            playback.preloadNext = false
            playback.autoLoadMore = false
            playback.crossfadeSeconds = 3f
            playback.setVolume(0f)
            playback.playFrom(track, listOf(track, nextTrack))
            withTimeout(15_000) {
                while (playback.lengthMs.value < 59_000 || playback.positionMs.value < 500) delay(25)
            }
            assertEquals(track.id, playback.queue.value.current?.id)
            assertEquals(8000, playback.audioStats(track.id)?.sampleRateHz)
            assertNull(playback.audioStats(nextTrack.id))
        } finally {
            playback.release()
            scope.coroutineContext[Job]?.cancelAndJoin()
            server.stop(0)
            preview.delete()
        }
    }

    @Test fun localTracksOverlapAndPauseStopsTheOutgoingStream() = runBlocking {
        val dir=kotlin.io.path.createTempDirectory("crossfade-playback").toFile()
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val native=File(System.getProperty("user.home"),"AppData/Local/Auralis/app/resources/vlc")
        val player=assertNotNull(VlcAudioPlayer.createOrNull(native))
        val wave=File(dir,"silent.wav")
        AudioInputStream(java.io.ByteArrayInputStream(ByteArray(8*8000*2)),AudioFormat(8000f,16,1,true,false),64000).use { AudioSystem.write(it,AudioFileFormat.Type.WAVE,wave) }
        val playback=DesktopPlaybackController(player,scope,offlineFile={wave})
        playback.autoLoadMore=false;playback.preloadNext=false;playback.setVolume(0f);playback.crossfadeSeconds=3f
        try {
            val one=Track("local:one","One","Local",duration=8);val two=one.copy(id="local:two",title="Two")
            playback.playFrom(one,listOf(one,two))
            withTimeout(15000) {while(playback.state.value!=VlcAudioPlayer.State.PLAYING) delay(25)}
            playback.next()
            val fading=VlcAudioPlayer::class.java.getDeclaredField("fading").apply {isAccessible=true}
            withTimeout(10000) {while(fading.get(player)==null || playback.state.value!=VlcAudioPlayer.State.PLAYING) delay(25)}
            assertNotNull(fading.get(player),"Outgoing native stream remains alive during the handoff")
            assertEquals("local:two",playback.queue.value.current?.id)
            delay(500)
            playback.setPaused(true)
            withTimeout(3000) {while(playback.state.value!=VlcAudioPlayer.State.PAUSED) delay(25)}
            assertNull(fading.get(player),"Pausing must stop the outgoing stream as well")
            playback.preventDuplicates=true;playback.addToQueue(two);playback.addToQueue(two)
            assertEquals(1,playback.queue.value.tracks.drop(playback.queue.value.index+1).count {it.id==two.id})
        } finally {playback.release();scope.coroutineContext[Job]?.cancelAndJoin();dir.deleteRecursively()}
    }
}

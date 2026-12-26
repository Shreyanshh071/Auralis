package com.auralis.music.windows.player

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import com.auralis.music.desktop.playback.CanvasVideoEngine
import com.auralis.music.domain.model.Artist
import com.auralis.music.ui.player.LocalPlaybackVisualsActive
import com.auralis.music.util.Log
import com.auralis.music.util.desktopAppDataDir
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.atomic.AtomicLong

private suspend fun <T> motionAttempt(source: String, action: suspend () -> T?): T? {
    return try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w("ArtistMotion", "$source unavailable: ${error.javaClass.simpleName}")
        null
    }
}

private suspend fun suppliedLoop(id: String): String? = withContext(Dispatchers.IO) {
    if (!id.matches(Regex("[A-Za-z0-9_-]{1,160}"))) return@withContext null
    File(desktopAppDataDir(), "artist-motion/$id.mp4").takeIf { it.isFile && it.length() > 0 }?.absolutePath
}

// Stay on the current source while frames arrive. A failed decoder or stalled stream
// releases its player before the next source starts.
private suspend fun showLoop(video: String, frame: MutableState<ImageBitmap?>) {
    val owner = currentCoroutineContext()
    val lastFrame = AtomicLong()
    var stop: (() -> Unit)? = null
    try {
        withContext(Dispatchers.IO) {
            stop = CanvasVideoEngine.play(video, frameShortSide = 540, loop = true) {
                if (!owner.isActive) return@play
                lastFrame.set(System.nanoTime())
                frame.value = it
            }
        }
        if (stop == null) return
        val started = System.nanoTime()
        while (true) {
            delay(1000)
            val last = lastFrame.get().takeIf { it != 0L } ?: started
            if (System.nanoTime() - last > 8_000_000_000L) break
        }
    } finally {
        withContext(NonCancellable + Dispatchers.IO) { stop?.invoke() }
        frame.value = null
    }
}

@Composable
internal fun rememberArtistMotion(artist: Artist): State<ImageBitmap?>? {
    val prefs by CanvasSettings.prefs.collectAsState()
    if (!prefs.enabled || !LocalPlaybackVisualsActive.current || artist.name.isBlank()) return null
    return key(artist.id, artist.name) {
        val frame = remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(artist.id, artist.name) {
            val artwork = motionAttempt("Artist artwork") { CanvasLookup.artistMotion(artist.name) }
            artwork?.header?.let { motionAttempt("Artist video") { showLoop(it, frame) } }
            motionAttempt("Supplied loop") { suppliedLoop(artist.id)?.let { showLoop(it, frame) } }
            artwork?.albumId?.let { id ->
                motionAttempt("Album artwork") {
                    CanvasLookup.albumMotion(artist.name, id)?.let { showLoop(it, frame) }
                }
            }
        }
        frame
    }
}

package com.auralis.music.windows.player

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import com.auralis.music.desktop.playback.CanvasVideoEngine
import com.auralis.music.ui.player.LocalPlaybackVisualsActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CompletableDeferred

@Composable
internal fun rememberArtistMotion(name: String): State<ImageBitmap?>? {
    val prefs by CanvasSettings.prefs.collectAsState()
    if (!prefs.enabled || !LocalPlaybackVisualsActive.current || name.isBlank()) return null
    return key(name) {
        val frame = remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(name) {
            var stop: (() -> Unit)? = null
            val ready = CompletableDeferred<Unit>()
            try {
                val video = CanvasLookup.artistMotion(name) ?: return@LaunchedEffect
                withContext(Dispatchers.IO) {
                    stop = CanvasVideoEngine.play(video, frameShortSide = 540, loop = true) {
                        frame.value = it
                        ready.complete(Unit)
                    }
                }
                if (stop == null || withTimeoutOrNull(10_000L) { ready.await() } == null) return@LaunchedEffect
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                com.auralis.music.util.Log.w("ArtistMotion", "Artist video unavailable: ${error.javaClass.simpleName}")
            } finally {
                stop?.invoke()
            }
        }
        frame
    }
}

package com.auralis.music.desktop.playback

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import com.auralis.music.util.Log
import java.nio.ByteBuffer

/** A silent, looping VLC player per video, drawing its frames into the cover. */
object CanvasVideoEngine {
    private val factory by lazy {
        runCatching {
            uk.co.caprica.vlcj.factory.MediaPlayerFactory("--quiet", "--intf=dummy", "--no-audio", "--no-osd", "--no-video-title-show",
                // The best version of the stream (Apple's HLS starts low and a 720 cap kept it there:
                // ~500px video stretched over the cover), up to 1440 square.
                "--no-snapshot-preview", "--adaptive-logic=highest", "--adaptive-maxwidth=1440", "--adaptive-maxheight=1440")
        }.onFailure { Log.w("AnimatedCovers", "No video playback available: ${it.message}") }.getOrNull()
    }
    val available: Boolean get() = factory != null

    /**
     * Frames are scaled by VLC to at most this on their shorter side: covers show them at 460dp or
     * less, so the full 1440 square was ~4x the pixels needed. Each such 8MB frame was copied into a
     * new array and uploaded to the GPU 30 times a second, and made full-window frames miss the
     * display's refresh, with a 30ms hitch every few frames.
     */
    private const val FRAME_SHORT_SIDE = 960

    /** Plays [url] and returns a stop function. A looping video follows the clock's play state only. */
    fun play(
        url: String,
        clock: com.auralis.music.data.service.PlaybackClockSource? = null,
        frameShortSide: Int = FRAME_SHORT_SIDE,
        loop: Boolean = clock == null,
        canPause: () -> Boolean = { true },
        videoVisible: (() -> Boolean)? = null,
        onFrame: (ImageBitmap) -> Unit
    ): (() -> Unit)? {
        require(frameShortSide in 1..2160)
        val started = System.nanoTime()
        val factory = factory ?: return null
        val player = factory.mediaPlayers().newEmbeddedMediaPlayer()
        var width = 0; var height = 0; var lastFrame = 0L
        val firstFrameShown = java.util.concurrent.atomic.AtomicBoolean(false)
        // One copy buffer per player: Skia copies the pixels into each frame's own image.
        var bytes = ByteArray(0)
        val surface = factory.videoSurfaces().newVideoSurface(
            object : uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback {
                override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat {
                    val scale = minOf(1f, frameShortSide.toFloat() / minOf(sourceWidth, sourceHeight).coerceAtLeast(1))
                    width = (sourceWidth * scale).toInt().coerceAtLeast(1); height = (sourceHeight * scale).toInt().coerceAtLeast(1)
                    return uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat(width, height)
                }
                override fun allocatedBuffers(buffers: Array<out ByteBuffer>) {}
            },
            object : uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback {
                override fun display(mediaPlayer: uk.co.caprica.vlcj.player.base.MediaPlayer, nativeBuffers: Array<out ByteBuffer>,
                    bufferFormat: uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat) {
                    if (videoVisible?.invoke() == false && firstFrameShown.get() && canPause()) return
                    val now = System.nanoTime()
                    if (now - lastFrame < 33_000_000L || width <= 0 || height <= 0) return
                    lastFrame = now
                    val buffer = nativeBuffers[0]
                    val length = width * height * 4
                    buffer.rewind()
                    if (buffer.remaining() < length) return
                    if (bytes.size != length) bytes = ByteArray(length)
                    buffer.get(bytes, 0, length)
                    val frame = canvasFrame(bytes, width, height) ?: return
                    onFrame(frame)
                    if (firstFrameShown.compareAndSet(false, true))
                        Log.i("AnimatedCovers", "First video frame in ${(System.nanoTime() - started) / 1_000_000L}ms (local=${java.io.File(url).isFile})")
                }
            },
            true)
        player.videoSurface().set(surface)
        val active = java.util.concurrent.atomic.AtomicBoolean(true)
        player.controls().setRepeat(loop)
        // A completed local canvas needs little read-ahead. Keep network buffering at VLC's
        // normal value for streamed covers; this option only shortens local-file startup.
        val options = mutableListOf(":no-audio", ":file-caching=100")
        // Spotify's cached TS segments stall VLC's native TS demuxer on the first picture
        // while its clock advances. FFmpeg's demuxer handles these local segments correctly.
        if (java.io.File(url).isFile && url.endsWith(".ts", ignoreCase = true)) options += ":demux=avformat"
        player.media().play(url, *options.toTypedArray())
        if (clock != null || videoVisible != null) Thread({
            while (active.get()) {
                runCatching {
                    if (!loop && clock != null) {
                        val position = clock.rawPositionMs()
                        if (kotlin.math.abs(player.status().time() - position) > 600) player.controls().setTime(position)
                    }
                    // Allow the stage to validate the first frame even if the song is paused.
                    if (!loop || (firstFrameShown.get() && canPause())) {
                        val pause = videoVisible?.invoke() == false || clock?.isPlaying() == false
                        if (videoVisible == null || player.status().isPlaying == pause) player.controls().setPause(pause)
                    }
                }
                Thread.sleep(if (videoVisible == null) 200 else 50)
            }
        }, "music-video-sync").apply { isDaemon = true; start() }
        return {
            active.set(false)
            // Stopping blocks briefly; never on the UI thread.
            Thread({ runCatching { player.controls().stop(); player.release() } }, "canvas-stop").apply { isDaemon = true }.start()
        }
    }
}

// Install RV32 directly in the bitmap Compose draws. Going through Image.makeRaster and
// toComposeImageBitmap allocated a second full frame and canvas on every video callback.
internal fun canvasFrame(bytes: ByteArray, width: Int, height: Int): ImageBitmap? {
    // RV32 leaves the fourth byte undefined. Pixel readers may still inspect it
    // even when the bitmap is marked opaque. Normalize the reusable copy buffer.
    for (index in 3 until bytes.size step 4) bytes[index] = 0xFF.toByte()
    val bitmap = Bitmap()
    val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    if (!bitmap.installPixels(info, bytes, width * 4)) {
        bitmap.close()
        return null
    }
    bitmap.setImmutable()
    return bitmap.asComposeImageBitmap()
}

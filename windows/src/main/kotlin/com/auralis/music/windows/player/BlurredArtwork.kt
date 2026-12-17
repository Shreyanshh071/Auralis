package com.auralis.music.windows.player

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import com.auralis.music.windows.settings.DesktopCaches
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Image
import org.jetbrains.skia.SamplingMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Artwork blurred once, at a small size, and cached. Blurring the drawn artwork with a render
 * effect redid a large blur on the GPU every frame the screen animated (the app background, and
 * twice per Familiar Artists poster for its frosted buttons), which made frames after a window
 * resize take 15-60ms. A small blurred bitmap scaled up looks the same and costs only a draw.
 *
 * [blurFraction] is the blur radius as a fraction of the width the picture is shown at, so the
 * result matches a render-effect blur of that radius at that width.
 */
private const val BLURRED_SIDE = 192

private val blurredCache = java.util.Collections.synchronizedMap(
    object : java.util.LinkedHashMap<String, ImageBitmap>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 32
    })

private fun blurredKey(artwork: String, blurFraction: Float) = "${auraTextureKey(artwork)}@${"%.4f".format(blurFraction)}"

private val blurLocks = Array(32) { Mutex() }

private fun artworkBytes(url: String): ByteArray? = runCatching {
    when {
        url.startsWith("file:") -> File(java.net.URI(url)).readBytes()
        File(url).isFile -> File(url).readBytes()
        else -> com.auralis.music.data.network.NetworkClientProvider.okHttpClient
            .newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
    }
}.getOrNull()

// Scale once in Skia. No full-size PNG, AWT raster or Java pixel array is needed.
private fun renderArtwork(bytes: ByteArray, blurFraction: Float): ImageBitmap? = runCatching {
    Image.makeFromEncoded(bytes).use { source ->
        val scale = BLURRED_SIDE.toFloat() / maxOf(source.width, source.height)
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        val target = Rect.makeWH(width.toFloat(), height.toFloat())
        Surface.makeRasterN32Premul(width, height).use { small ->
            small.canvas.drawImageRect(source, Rect.makeWH(source.width.toFloat(), source.height.toFloat()),
                target, SamplingMode.LINEAR, null, true)
            small.makeImageSnapshot().use { input ->
                if (blurFraction == 0f) return@runCatching input.toComposeImageBitmap()
                val sigma = (blurFraction * width * .58f).coerceAtLeast(.1f)
                Surface.makeRasterN32Premul(width, height).use { output ->
                    Paint().use { paint ->
                        ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP).use { blur ->
                            paint.imageFilter = blur
                            output.canvas.drawImageRect(input, target, paint)
                        }
                    }
                    output.makeImageSnapshot().use { it.toComposeImageBitmap() }
                }
            }
        }
    }
}.getOrNull()

internal fun decodeArtwork(url: String, blurFraction: Float = 0f): ImageBitmap? =
    artworkBytes(url)?.let { renderArtwork(it, blurFraction) }

internal suspend fun loadBlurredArtwork(artwork: String, blurFraction: Float): ImageBitmap? {
    val effectiveBlur = if (com.auralis.music.windows.dev.PerfFlags.off("blur")) 0f else blurFraction
    val key = blurredKey(artwork, effectiveBlur)
    blurredCache[key]?.let { return it }
    return blurLocks[key.hashCode().and(Int.MAX_VALUE) % blurLocks.size].withLock {
        blurredCache[key]?.let { return@withLock it }
        val bytes = withContext(Dispatchers.IO) { artworkBytes(auraTextureKey(artwork)) } ?: return@withLock null
        withContext(DesktopCaches.artworkDecoders) {
            renderArtwork(bytes, effectiveBlur)?.also { blurredCache[key] = it }
        }
    }
}

/** The blurred artwork, keeping the previous one until a new one is ready (no flash between songs). */
@Composable
internal fun rememberBlurredArtwork(artwork: String?, blurFraction: Float): State<ImageBitmap?> {
    val effectiveBlur = if (com.auralis.music.windows.dev.PerfFlags.off("blur")) 0f else blurFraction
    val cached = remember { mutableStateOf(artwork?.let { blurredCache[blurredKey(it, effectiveBlur)] }) }
    LaunchedEffect(artwork, effectiveBlur) {
        if (artwork == null) cached.value = null
        else {
            var attempt = 0
            while (true) {
                val loaded = loadBlurredArtwork(artwork, effectiveBlur)
                if (loaded != null) { cached.value = loaded; break }
                kotlinx.coroutines.delay(minOf(30_000L, 1000L shl attempt.coerceAtMost(5)))
                attempt++
            }
        }
    }
    return cached
}

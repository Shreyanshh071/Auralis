package com.auralis.music.windows.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import com.auralis.music.ui.components.getOptimizedThumbnailUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val duplicateQuality = Regex("""(?:hq)+default\.jpg""")
private val videoIdPattern = Regex("[A-Za-z0-9_-]{11}")
private val videoThumbnailPattern = Regex("/vi(?:_webp)?/([A-Za-z0-9_-]{11})/")
private val googleWPattern = Regex("=w\\d+-h\\d+.*")
private val googleSPattern = Regex("=s\\d+.*")

/** Preserve the supplied artwork, including signed URLs, before trying exact-video fallbacks. */
internal fun homeArtworkSources(url: String?, trackId: String?): List<String> {
    val raw = url?.trim()?.takeIf { it.isNotEmpty() }?.let {
        (if (it.startsWith("//")) "https:$it" else it)
            .replace(duplicateQuality, "hqdefault.jpg")
    }
    val host = raw?.let { runCatching { java.net.URI(it).host?.lowercase() }.getOrNull() }
    val thumbnailVideo = if (host in listOf("i.ytimg.com", "img.youtube.com", "i1.ytimg.com"))
        raw?.let { videoThumbnailPattern.find(it)?.groupValues?.get(1) } else null
    val video = thumbnailVideo ?: trackId?.takeIf { videoIdPattern.matches(it) }
    return buildList {
        if (raw != null) {
            add(getOptimizedThumbnailUrl(raw) ?: raw)
            add(raw)
            if (host?.endsWith("googleusercontent.com") == true || host?.endsWith("ggpht.com") == true) {
                add(raw.replace(googleWPattern, "=w400-h400-l90-rj")
                    .replace(googleSPattern, "=s400-c"))
            }
        } else if (video != null) add("https://i.ytimg.com/vi/$video/hq720.jpg")
        if (video != null) {
            add("https://i.ytimg.com/vi/$video/hqdefault.jpg")
            add("https://i.ytimg.com/vi/$video/mqdefault.jpg")
        }
    }.distinct()
}

/**
 * Decode size for Home's covers (150dp tiles at up to 250% scaling), the same as the shared
 * renderer's tiles so a cover seen on Home is already in memory on an album or playlist page.
 */
private const val HOME_ARTWORK_PX = com.auralis.music.ui.components.DesktopArtworkRenderer.TILE_PX
internal const val HOME_ROW_PX = com.auralis.music.ui.components.DesktopArtworkRenderer.ROW_PX

/** Visible tiles load independently. Bound speculative requests and cancel them with the feed. */
internal suspend fun prefetchHomeArtwork(items: List<Pair<String?, String?>>, sizePx: Int = HOME_ARTWORK_PX) = withContext(Dispatchers.Default) {
    val context = coil3.PlatformContext.INSTANCE
    val loader = coil3.SingletonImageLoader.get(context)
    val urls = items.mapNotNull { (url, trackId) -> homeArtworkSources(url, trackId).firstOrNull() }.distinct()
    for (batch in urls.chunked(4)) {
        kotlinx.coroutines.coroutineScope {
            for (url in batch) launch {
                loader.execute(ImageRequest.Builder(context).data(url).size(sizePx).build())
            }
        }
    }
}

private val recoveredArtwork = object : java.util.LinkedHashMap<String, String>(64, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
}

@Composable
internal fun HomeArtwork(url: String?, modifier: Modifier, trackId: String? = null, contentDescription: String? = null,
    sizePx: Int = HOME_ARTWORK_PX) {
    val key = url.orEmpty() + "\n" + trackId.orEmpty()
    val sources = remember(key) {
        val candidates = homeArtworkSources(url, trackId)
        val known = synchronized(recoveredArtwork) { recoveredArtwork[key] }?.takeIf { it in candidates }
        if (known == null) candidates else listOf(known) + candidates.filter { it != known }
    }
    HomeArtworkImage(sources, modifier, contentDescription, sizePx) { source -> synchronized(recoveredArtwork) { recoveredArtwork[key] = source } }
}

private val LocalMusicNotePlaceholder = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.ui.graphics.painter.Painter?> { null }

@Composable
internal fun ProvideHomePlaceholderPainter(content: @Composable () -> Unit) {
    val painter = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Outlined.MusicNote)
    androidx.compose.runtime.CompositionLocalProvider(LocalMusicNotePlaceholder provides painter, content = content)
}

/** One retry for a transient failure, then a finite list of alternate sources. */
@Composable
internal fun HomeArtworkImage(sources: List<String>, modifier: Modifier, contentDescription: String? = null,
    sizePx: Int = HOME_ARTWORK_PX, onLoaded: (String) -> Unit = {}) {
    val context = LocalPlatformContext.current
    val loaded = rememberUpdatedState(onLoaded)
    val currentSources = rememberUpdatedState(sources)
    var attempt by remember(sources) { mutableIntStateOf(0) }
    var failed by remember(sources) { mutableStateOf(false) }
    var hasImage by remember(sources) { mutableStateOf(false) }
    val lastAttempt = sources.size // first source is attempted twice
    LaunchedEffect(sources, attempt, failed) {
        if (failed && sources.isNotEmpty() && attempt < lastAttempt) {
            delay(if (attempt == 0) 350L else 100L)
            failed = false
            attempt++
        }
    }
    val requestAttempt = attempt
    val source = sources.getOrNull((attempt - 1).coerceAtLeast(0))
    val request = remember(context, source, attempt, sizePx) {
        source?.let {
            ImageRequest.Builder(context).data(it).size(sizePx).apply {
                // A corrupt cached response must not poison the retry.
                if (attempt == 1) {
                    memoryCachePolicy(CachePolicy.WRITE_ONLY)
                    diskCachePolicy(CachePolicy.WRITE_ONLY)
                }
            }.build()
        }
    }
    val notePainter = LocalMusicNotePlaceholder.current
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (!hasImage) {
            if (notePainter != null) {
                Icon(notePainter, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .35f))
            } else {
                Icon(Icons.Outlined.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .35f))
            }
        }
        if (request != null) key(sources, attempt) {
            // Coil's model equality can treat requests with the same URL but new cache policies
            // as identical. Recreate the painter so a failed same-URL request actually restarts.
            AsyncImage(model = request, contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                onSuccess = {
                    hasImage = true
                    if (attempt == requestAttempt && sources == currentSources.value && source != null) loaded.value(source)
                },
                onError = { if (attempt == requestAttempt) failed = true })
        }
    }
}

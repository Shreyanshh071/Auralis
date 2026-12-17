package com.auralis.music.ui.lyrics.share

import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.effect.GaussianBlur
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import com.auralis.music.data.network.NetworkClientProvider
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.player.AnimatedCoverVideoCache
import com.auralis.music.ui.player.CanvasBackdrop
import com.auralis.music.ui.player.CanvasLookup
import com.auralis.music.ui.player.CanvasSource
import com.auralis.music.ui.player.CoverOnlyCanvas
import com.auralis.music.ui.player.PhoneCanvasLookup
import com.auralis.music.ui.player.rememberCoverWifiAvailable
import com.auralis.music.ui.theme.LocalAppearanceSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal data class LiveLyricBackgrounds(val cover: String? = null, val canvas: String? = null)

internal data class LiveLyricMotionBackground(val url: String, val animatedCover: Boolean) {
    // Crop before blurring so the radius is in output pixels on every source.
    @OptIn(UnstableApi::class)
    fun videoEffects(width: Int = LiveLyricCard.WIDTH, height: Int = LiveLyricCard.HEIGHT): List<Effect> = buildList {
        add(Presentation.createForWidthAndHeight(
            width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        ))
        // Blur the moving cover before the separate lyric overlay is drawn.
        if (animatedCover) add(GaussianBlur(5.5f))
    }
}

@Composable
internal fun rememberLiveLyricBackgrounds(track: Track, spotifyId: String?): LiveLyricBackgrounds {
    val context = LocalContext.current.applicationContext
    val settings = LocalAppearanceSettings.current
    val source = CanvasSource.from(settings.animatedCoverSource)
    val canFetch = rememberCoverWifiAvailable(settings.animatedCoversWifiOnly)
    // Reset synchronously so a track change cannot expose the previous track's options.
    return key(track, spotifyId, source, canFetch) {
        val backgrounds by produceState(LiveLyricBackgrounds()) {
            if (!canFetch) return@produceState
            launch {
                val cover = findBackground {
                    CanvasLookup.find(context, track, source)
                        ?: if (source != CanvasSource.AUTO) CanvasLookup.find(context, track, CanvasSource.AUTO) else null
                }
                value = value.copy(cover = cover)
            }
            val canvas = findBackground {
                CanvasBackdrop.urlFor(track.id) ?: PhoneCanvasLookup.find(context, track, spotifyId)?.let { result ->
                    result.path.takeIf {
                        CoverOnlyCanvas.check(context, result.spotifyId, it, track.thumbnail) == false
                    }
                }
            }
            value = value.copy(canvas = canvas)
        }
        backgrounds
    }
}

private suspend fun findBackground(lookup: suspend () -> String?): String? =
    withTimeoutOrNull(20_000) {
        try {
            lookup()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

@OptIn(UnstableApi::class)
@Composable
internal fun LiveLyricBackgroundPreview(
    background: LiveLyricMotionBackground,
    modifier: Modifier,
    onReady: () -> Unit,
    onError: () -> Unit
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val ready by rememberUpdatedState(onReady)
    val reportError by rememberUpdatedState(onError)
    val player = remember(context, background) {
        val upstream = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(NetworkClientProvider.okHttpClient))
        val data = CacheDataSource.Factory()
            .setCache(AnimatedCoverVideoCache.get(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(data)).build().apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setMaxVideoSize(1280, 1280).build()
            repeatMode = Player.REPEAT_MODE_ONE
            if (background.animatedCover) setVideoEffects(background.videoEffects())
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() = ready()
            override fun onPlayerError(error: PlaybackException) = reportError()
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(background.url))
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, lifecycleState) {
        player.playWhenReady = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    }
    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            AspectRatioFrameLayout(viewContext).apply {
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                addView(TextureView(viewContext).also(player::setVideoTextureView),
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
    )
}

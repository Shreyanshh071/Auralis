package com.auralis.music.ui.tv

import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.drawBehind
import kotlin.random.Random
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.auralis.music.domain.model.Track
import com.auralis.music.ui.player.CanvasLookup
import com.auralis.music.ui.player.CanvasLoop
import com.auralis.music.ui.player.CanvasSource
import kotlinx.coroutines.CancellationException

internal class TvStage(val url: String?, val failed: () -> Unit) {
    var ready by mutableStateOf(false)
}

internal class SongVisuals(track: Track, context: android.content.Context) {
    private val prefs = context.getSharedPreferences("tv_song_visuals", 0)
    private val id = track.id
    var selected by mutableStateOf(VisualChoice.entries.firstOrNull { it.name == prefs.getString(id, null) }
        ?: VisualChoice.DEFAULT)
        private set
    var menu by mutableStateOf(false)
    var album by mutableStateOf<String?>(null)
    var checkedAlbum by mutableStateOf(false)
    var missingCanvas by mutableStateOf(false)
    var failedCanvas by mutableStateOf<String?>(null)

    fun select(choice: VisualChoice) {
        selected = choice
        prefs.edit().putString(id, choice.takeUnless { it == VisualChoice.DEFAULT }?.name).apply()
        menu = false
    }
}

@Composable
internal fun rememberTvStage(track: Track, canvas: String?, options: TvOptions, visuals: SongVisuals): TvStage {
    val context = LocalContext.current.applicationContext
    val spotify = canvas?.takeUnless { it == visuals.failedCanvas }
    val preferAlbum = visuals.selected == VisualChoice.ALBUM && options.animated
    val needAlbum = options.animated && !options.reduced && (preferAlbum || spotify == null || visuals.menu)
    LaunchedEffect(visuals, track.album, needAlbum) {
        if (needAlbum && !visuals.checkedAlbum) {
            kotlinx.coroutines.delay(500)
            visuals.album = try {
                CanvasLookup.find(context, track, CanvasSource.AUTO)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { null }
            visuals.checkedAlbum = true
        }
    }
    val album = visuals.album.takeIf { options.animated }
    val url = when {
        options.reduced -> null
        preferAlbum && album != null -> album
        else -> spotify ?: album
    }
    return remember(visuals, url) {
        TvStage(url) {
            if (url == spotify) visuals.failedCanvas = url else visuals.album = null
        }
    }
}

@Composable
internal fun TvStageBackdrop(stage: TvStage, playing: Boolean) {
    val url = stage.url ?: return
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    key(stage) {
        // Reuse one decoder for the sharp left side and the soft color behind the lyrics.
        val stageWidth = .58f
        val frame = rememberGraphicsLayer()
        Box(Modifier.fillMaxSize()) {
            if (stage.ready && Build.VERSION.SDK_INT >= 31) {
                // Desktop uses a centered 130% crop, sigma 5 at 80px wide, then grades
                // the softened colors. Work at reduced resolution to keep the TV GPU free.
                val grade = remember {
                    val matrix = android.graphics.ColorMatrix().apply {
                        setSaturation(2.5f)
                    }
                    android.graphics.ColorMatrixColorFilter(matrix)
                }
                val downsample = 8f
                Spacer(Modifier.fillMaxSize(1f / downsample).graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = downsample
                    scaleY = downsample
                    val radius = (size.width * 5f / 80f - .5f).coerceAtLeast(.5f) / .57735f
                    val blur = android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
                    renderEffect = android.graphics.RenderEffect.createColorFilterEffect(grade, blur).asComposeRenderEffect()
                }.drawBehind {
                    val zoom = 1.3f / stageWidth
                    translate(size.width * (1f - 1.3f) / 2f, size.height * (1f - zoom) / 2f) {
                        scale(zoom / downsample, zoom / downsample, Offset.Zero) { drawLayer(frame) }
                    }
                })
                // Dim after saturated channels have been clamped, as on desktop.
                Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(.35f)) })
            }
            Box(Modifier.fillMaxWidth(stageWidth).fillMaxHeight()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val edge = Brush.horizontalGradient(
                        .49f to Color.Black, .62f to Color.Black.copy(.88f),
                        .72f to Color.Black.copy(.57f), .82f to Color.Black.copy(.23f),
                        .92f to Color.Black.copy(.04f), 1f to Color.Transparent)
                    val shade = Brush.verticalGradient(.45f to Color.Transparent, .72f to Color.Black.copy(.55f))
                    val top = Brush.verticalGradient(0f to Color.Transparent, .09f to Color.Black.copy(.228f), .22f to Color.Black.copy(.76f))
                    onDrawWithContent {
                        frame.record { this@onDrawWithContent.drawContent() }
                        drawLayer(frame)
                        if (stage.ready) {
                            drawRect(Color.Black.copy(.2f))
                            drawRect(shade)
                            drawRect(edge, blendMode = BlendMode.DstIn)
                            drawRect(top, blendMode = BlendMode.DstIn)
                        }
                    }
                }) {
                CanvasLoop(url, playing && lifecycle.isAtLeast(Lifecycle.State.STARTED), 0f, null,
                    onFirstFrame = { stage.ready = true }, onShown = {}, onFailed = stage.failed, stage = true)
            }
            if (stage.ready) StageDust(playing && lifecycle.isAtLeast(Lifecycle.State.STARTED))
        }
    }
}

private data class Dust(val x: Float, val y: Float, val radius: Float, val alpha: Float, val speed: Float)

@Composable
private fun StageDust(playing: Boolean) {
    val motes = remember {
        val random = Random(42)
        List(145) {
            Dust(random.nextFloat(), random.nextFloat(), .6f + random.nextFloat() * 1.7f,
                .22f + random.nextFloat() * .55f, .004f + random.nextFloat() * .009f)
        }
    }
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            kotlinx.coroutines.delay(32)
            val now = withFrameMillis { it }
            seconds += (now - last).coerceAtMost(100) / 1000f
            last = now
        }
    }
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind {
        val time = seconds
        for (mote in motes) {
            val y = (mote.y + time * mote.speed) % 1f
            val x = (mote.x + time * mote.speed * .35f) % 1f
            drawCircle(Color.White, mote.radius * size.height / 1080f,
                Offset(x * size.width, (1f - y) * size.height), alpha = mote.alpha)
        }
    })
}

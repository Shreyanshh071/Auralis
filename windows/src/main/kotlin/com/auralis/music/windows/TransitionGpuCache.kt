package com.auralis.music.windows

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.auralis.music.util.Log
import com.auralis.music.windows.dev.PerformanceProfiler
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.jetbrains.skiko.GraphicsApi
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkikoRenderDelegate
import java.awt.Container
import java.awt.Window
import java.lang.reflect.Field
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Exposes the active GPU-backed Skia [Surface] while a frame renders on Windows (OpenGL/Direct3D)
 * or macOS (Metal), allowing short fullscreen transitions to snapshot heavy blurred subtrees once
 * into GPU-resident textures instead of re-rasterizing every blur and glass layer on every frame.
 *
 * When unattached (e.g. headless tests) or using software rendering, [currentSurface] returns null
 * and [transitionGpuCache] transparently falls back to live [drawContent].
 */
internal object TransitionGpuCacheHost {
    private const val TAG = "TransitionGpuCache"

    private class RenderFrameContext(
        val surface: Surface,
        val directContext: DirectContext?
    )

    private val activeFrame = ThreadLocal<RenderFrameContext?>()
    private val pendingClose = java.util.concurrent.ConcurrentLinkedQueue<Image>()

    @Volatile private var warnedFallback = false

    fun attachWindow(window: Window) {
        val layer = findSkiaLayer(window) ?: return
        val existing = layer.renderDelegate ?: return
        if (existing is SurfaceTrackingDelegate) return
        layer.renderDelegate = SurfaceTrackingDelegate(layer, existing)
    }

    internal fun currentSurface(): Surface? = activeFrame.get()?.surface
    internal fun currentContext(): DirectContext? = activeFrame.get()?.directContext

    internal fun <T> withTestSurface(surface: Surface, block: () -> T): T {
        val prev = activeFrame.get()
        activeFrame.set(RenderFrameContext(surface, null))
        return try {
            block()
        } finally {
            drainPendingCloses()
            activeFrame.set(prev)
        }
    }

    /** Close discarded textures on the render thread so GL/D3D/Metal deletes them with a live context. */
    internal fun scheduleClose(image: Image?) {
        if (image == null || image.isClosed) return
        if (activeFrame.get() != null) {
            runCatching { image.close() }
        } else {
            pendingClose.add(image)
        }
    }

    internal fun drainPendingCloses() {
        while (true) {
            val img = pendingClose.poll() ?: break
            runCatching {
                if (!img.isClosed) img.close()
            }
        }
    }

    internal fun warnOnce(error: Throwable) {
        if (warnedFallback) return
        warnedFallback = true
        Log.w(TAG, "GPU transition cache unavailable; falling back to live draw: ${error.javaClass.simpleName}: ${error.message}")
    }

    private fun isHardwareApi(api: GraphicsApi?): Boolean = when (api) {
        GraphicsApi.OPENGL, GraphicsApi.DIRECT3D, GraphicsApi.METAL -> true
        else -> false
    }

    private class SurfaceTrackingDelegate(
        private val layer: SkiaLayer,
        private val delegate: SkikoRenderDelegate
    ) : SkikoRenderDelegate {
        private var cachedRedrawer: Any? = null
        private var cachedHandler: Any? = null
        private var surfaceField: Field? = null
        private var contextField: Field? = null

        private fun resolveContext(): RenderFrameContext? {
            if (!isHardwareApi(runCatching { layer.renderApi }.getOrNull())) return null
            val manager = runCatching {
                SkiaLayer::class.java.getDeclaredField("redrawerManager")
                    .apply { isAccessible = true }.get(layer)
            }.getOrNull() ?: return null
            val redrawer = runCatching {
                manager.javaClass.getMethod("getRedrawer").invoke(manager)
            }.getOrNull() ?: return null
            if (redrawer !== cachedRedrawer || cachedHandler == null) {
                cachedRedrawer = redrawer
                cachedHandler = runCatching {
                    redrawer.javaClass.getDeclaredField("contextHandler")
                        .apply { isAccessible = true }.get(redrawer)
                }.getOrNull()
                val baseClass = cachedHandler?.let { h ->
                    generateSequence<Class<*>>(h.javaClass) { it.superclass }
                        .firstOrNull { c -> c.declaredFields.any { it.name == "surface" } }
                }
                surfaceField = baseClass?.let { c ->
                    runCatching { c.getDeclaredField("surface").apply { isAccessible = true } }.getOrNull()
                }
                contextField = baseClass?.let { c ->
                    runCatching { c.getDeclaredField("context").apply { isAccessible = true } }.getOrNull()
                }
            }
            val handler = cachedHandler ?: return null
            val surface = runCatching { surfaceField?.get(handler) as? Surface }.getOrNull() ?: return null
            if (surface.isClosed) return null
            val directContext = runCatching { contextField?.get(handler) as? DirectContext }.getOrNull()
                ?.takeUnless { it.isClosed }
            return RenderFrameContext(surface, directContext)
        }

        override fun onRender(canvas: org.jetbrains.skia.Canvas, width: Int, height: Int, nanoTime: Long) {
            val prev = activeFrame.get()
            val resolved = resolveContext()
            activeFrame.set(resolved)
            try {
                if (resolved != null) drainPendingCloses()
                delegate.onRender(canvas, width, height, nanoTime)
            } finally {
                if (resolved != null) drainPendingCloses()
                activeFrame.set(prev)
            }
        }
    }

    private fun findSkiaLayer(container: Container): SkiaLayer? {
        for (child in container.components) {
            if (child is SkiaLayer) return child
            if (child is Container) findSkiaLayer(child)?.let { return it }
        }
        return null
    }
}

private const val MAX_TRANSITION_TEXTURE_SIDE = 8192

private class TransitionGpuSnapshotState {
    var image: Image? = null
    var width: Int = 0
    var height: Int = 0
    var key: Any? = null
    var context: DirectContext? = null
    var layerHasContent: Boolean = false
    var srcRect: Rect = Rect.makeWH(0f, 0f)
    var dstRect: Rect = Rect.makeWH(0f, 0f)

    fun matches(targetW: Int, targetH: Int, key: Any?, ctx: DirectContext?): Boolean {
        val img = image ?: return false
        return !img.isClosed && width == targetW && height == targetH && this.key == key && context === ctx
    }

    fun release(layer: GraphicsLayer?) {
        val old = image
        image = null
        width = 0
        height = 0
        key = null
        context = null
        TransitionGpuCacheHost.scheduleClose(old)
        if (layer != null && layerHasContent) {
            layerHasContent = false
            layer.record(Density(1f), LayoutDirection.Ltr, IntSize(1, 1)) {}
        }
    }
}

/**
 * While [active] is true, rasterizes this subtree once into a GPU-resident offscreen Skia [Image]
 * (preserving full blur, glass, and shadow pixels) and draws that single textured quad on every
 * subsequent frame until [active] becomes false or [invalidationKey] / size / GPU context changes.
 *
 * When [active] flips false, the GPU texture and recorded display list are released immediately.
 */
@Composable
internal fun Modifier.transitionGpuCache(
    active: Boolean,
    invalidationKey: Any? = Unit,
    bleed: Dp = 0.dp
): Modifier {
    val state = remember { TransitionGpuSnapshotState() }
    val layer = rememberGraphicsLayer()
    DisposableEffect(active, state, layer) {
        if (!active && (state.image != null || state.layerHasContent)) {
            state.release(layer)
        }
        onDispose {
            if (!active) state.release(layer)
        }
    }
    DisposableEffect(state, layer) {
        onDispose { state.release(layer) }
    }
    return this.drawWithContent {
        if (!active) {
            if (state.image != null || state.layerHasContent) state.release(layer)
            drawContent()
            return@drawWithContent
        }
        val surface = TransitionGpuCacheHost.currentSurface()
        val ctx = TransitionGpuCacheHost.currentContext()
        if (surface == null || surface.isClosed || size.width < 1f || size.height < 1f) {
            if (state.image != null || state.layerHasContent) state.release(layer)
            drawContent()
            return@drawWithContent
        }
        val padPx = bleed.toPx().roundToInt().coerceAtLeast(0)
        val targetW = ceil(size.width).toInt() + padPx * 2
        val targetH = ceil(size.height).toInt() + padPx * 2
        if (targetW !in 1..MAX_TRANSITION_TEXTURE_SIDE || targetH !in 1..MAX_TRANSITION_TEXTURE_SIDE) {
            if (state.image != null || state.layerHasContent) state.release(layer)
            drawContent()
            return@drawWithContent
        }

        val cached = if (state.matches(targetW, targetH, invalidationKey, ctx)) {
            PerformanceProfiler.count("effect.transition_cache_hit")
            state.image!!
        } else {
            PerformanceProfiler.count("effect.transition_cache_miss")
            val copiedDensity = Density(density, fontScale)
            val recorded = runCatching {
                state.layerHasContent = true
                layer.record(IntSize(targetW, targetH)) {
                    val previousDensity = drawContext.density
                    drawContext.density = copiedDensity
                    try {
                        translate(padPx.toFloat(), padPx.toFloat()) {
                            this@drawWithContent.drawContent()
                        }
                    } finally {
                        drawContext.density = previousDensity
                    }
                }
                val info = ImageInfo.makeN32Premul(targetW, targetH, surface.imageInfo.colorSpace)
                val offscreen = surface.makeSurface(info) ?: return@runCatching null
                try {
                    offscreen.canvas.clear(0)
                    val previousCanvas = drawContext.canvas
                    val previousLayer = drawContext.graphicsLayer
                    drawContext.canvas = offscreen.canvas.asComposeCanvas()
                    drawContext.graphicsLayer = null
                    try {
                        drawLayer(layer)
                    } finally {
                        drawContext.graphicsLayer = previousLayer
                        drawContext.canvas = previousCanvas
                    }
                    offscreen.makeImageSnapshot()
                } finally {
                    offscreen.close()
                }
            }.onFailure { TransitionGpuCacheHost.warnOnce(it) }.getOrNull()

            if (recorded == null) {
                state.release(layer)
                drawContent()
                return@drawWithContent
            }
            val old = state.image
            state.image = recorded
            state.width = targetW
            state.height = targetH
            state.key = invalidationKey
            state.context = ctx
            state.srcRect = Rect.makeWH(targetW.toFloat(), targetH.toFloat())
            state.dstRect = Rect.makeXYWH(-padPx.toFloat(), -padPx.toFloat(), targetW.toFloat(), targetH.toFloat())
            TransitionGpuCacheHost.scheduleClose(old)
            // Keep the display list cleared after baking the GPU texture so no extra refs linger.
            state.layerHasContent = false
            layer.record(copiedDensity, layoutDirection, IntSize(1, 1)) {}
            recorded
        }

        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawImageRect(
                cached,
                state.srcRect,
                state.dstRect,
                SamplingMode.LINEAR,
                null,
                false
            )
        }
    }
}

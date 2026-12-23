package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.awt.Cursor

@Composable
internal fun SidebarResizeHandle(onDrag: (Float) -> Unit, onDragging: (Boolean) -> Unit) {
    val density = LocalDensity.current.density
    // The gap between panels is the handle.
    Box(Modifier.width(8.dp).fillMaxHeight()
        .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
        .draggable(rememberDraggableState { onDrag(it / density) }, Orientation.Horizontal,
            onDragStarted = { onDragging(true) }, onDragStopped = { onDragging(false) }))
}

internal fun sidebarWidth(requested: Float, minimum: Float, maximum: Float): Float =
    requested.coerceIn(minimum, maximum.coerceAtLeast(minimum))

internal fun nowPlayingWidthLimit(windowWidth: Float, panelHeight: Float, leftWidth: Float): Float =
    minOf(460f, (panelHeight - 16f).coerceAtLeast(0f) * .40f + 32f,
        windowWidth - leftWidth - 360f - 32f)

internal data class SidebarLayout(val left: Float = 232f, val right: Float = 340f,
    val leftCollapsed: Boolean = false)

internal object SidebarLayoutPreferences {
    private val store by lazy { com.auralis.music.util.PropertiesFileKeyValueStore(
        java.io.File(com.auralis.music.util.desktopAppDataDir(), "desktop-sidebars.properties")) }
    fun load() = SidebarLayout(
        sidebarWidth(store.getString("left", "232")?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 232f, 180f, 320f),
        sidebarWidth(store.getString("right", "340")?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 340f, 280f, 460f),
        store.getString("leftCollapsed", "false") == "true")
    fun save(layout: SidebarLayout) = store.putStrings(mapOf("left" to layout.left.toString(), "right" to layout.right.toString(),
        "leftCollapsed" to layout.leftCollapsed.toString()))
}

/** Only layout reads the moving edge. Keep the page at its widest size while the edge moves. */
internal class SidebarWidth(initial: Dp) {
    private val edge = Animatable(initial, Dp.VectorConverter)
    private val minimum = mutableStateOf(initial)
    private var dragWidth by mutableStateOf<Dp?>(null)
    private var dragMinimum by mutableStateOf(initial)
    private var held by mutableStateOf(false)
    var dragReleaseCount by mutableIntStateOf(0)
        private set
    val value get() = dragWidth ?: edge.value
    val moving get() = held || dragWidth != null || edge.isRunning

    fun startDrag(compact: Dp) {
        dragMinimum = compact
        dragWidth = value
        held = true
    }

    fun dragBy(delta: Dp, compact: Dp, maximum: Dp) {
        if (held) dragWidth = (value + delta).coerceIn(compact, maximum.coerceAtLeast(compact))
    }

    fun finishDrag(expandedMinimum: Dp, compact: Dp): Dp {
        held = false
        dragReleaseCount++
        return sidebarDragTarget(value, expandedMinimum, compact)
    }

    fun settledAt(target: Dp) = !held && dragWidth == null && edge.value == target && minimum.value == target

    suspend fun moveTo(target: Dp, immediate: Boolean = false) {
        if (held) return
        dragWidth?.let { from ->
            edge.snapTo(from)
            if (held) return
            minimum.value = minOf(dragMinimum, target)
            dragWidth = null
        }
        if (immediate || edge.value == target) {
            edge.snapTo(target)
            minimum.value = target
            return
        }
        minimum.value = minOf(minimum.value, target)
        // Apply the new grid constraints and prepare incoming artwork before the tween.
        androidx.compose.runtime.withFrameNanos { }
        // Start promptly and ease into the stop. Shorten a reversal from partway across.
        val distance = kotlin.math.abs(target.value - edge.value.value)
        val duration = (240f * kotlin.math.sqrt(distance / 168f)).toInt().coerceIn(100, 270)
        edge.animateTo(target, tween(duration, easing = CubicBezierEasing(.24f, .45f, .32f, 1f)))
        minimum.value = target
    }

    fun clippedPixels(density: androidx.compose.ui.unit.Density): Int = with(density) {
        val layoutMinimum = if (dragWidth != null) dragMinimum else minimum.value
        (value.roundToPx() - layoutMinimum.roundToPx()).coerceAtLeast(0)
    }

    val dragging get() = held
}

internal fun sidebarDragTarget(width: Dp, expandedMinimum: Dp, compact: Dp): Dp =
    if (width <= compact + (expandedMinimum - compact) * .4f) compact else maxOf(width, expandedMinimum)

@Composable
internal fun nowPlayingSidebarWidth(target: Dp, windowSize: Any, reducedMotion: Boolean, session: Long?): SidebarWidth {
    // restoreQueue leaves the session at zero. Starting playback increments it.
    // Only reset the width on entry. Starting playback during a drag must keep the drag alive.
    val restored = remember(target > 0.dp) { session == 0L && target > 0.dp }
    return androidx.compose.runtime.key(restored) {
        animatedSidebarWidth(target, windowSize, reducedMotion)
    }
}

@Composable
internal fun animatedSidebarWidth(target: Dp, windowSize: Any, immediate: Boolean, spanPrefix: String? = null): SidebarWidth {
    val width = remember(windowSize, immediate, if (immediate) target else null) { SidebarWidth(target) }
    val highRefresh = com.auralis.music.ui.theme.LocalAppearanceSettings.current.highRefreshRate
    val dragging = width.dragging
    LaunchedEffect(width, target, dragging, width.dragReleaseCount) {
        if (!dragging && !width.settledAt(target)) {
            val started = System.nanoTime()
            val spanName = spanPrefix?.let { prefix ->
                val dir = if (target.value < width.value.value) "collapse" else "expand"
                "${prefix}_$dir"
            }
            if (spanName != null) com.auralis.music.windows.dev.PerformanceProfiler.beginSpan(spanName)
            try {
                runDesktopTransition(highRefresh, limitFrameGaps = true, maxFrameNanos = 22_000_000L) {
                    width.moveTo(target, immediate)
                }
            } finally {
                if (spanName != null) com.auralis.music.windows.dev.PerformanceProfiler.endSpan(spanName)
            }
            if (com.auralis.music.windows.dev.FrameLog.enabled) {
                val stats = com.auralis.music.windows.dev.FrameLog.stats(started, System.nanoTime())
                com.auralis.music.util.Log.i("StartupSampler", "[sidebar] $stats")
            }
        }
    }
    return width
}

internal fun Modifier.panelWidth(width: SidebarWidth) = layout { measurable, constraints ->
    val pixels = constraints.constrainWidth(width.value.roundToPx())
    val panel = measurable.measure(constraints.copy(minWidth = pixels, maxWidth = pixels))
    layout(panel.width, panel.height) { panel.placeRelative(0, 0) }
}

// The surrounding rounded clip reveals the page. Text and lazy grids reflow only at the
// wider and narrower endpoints, even if both panels move or the user reverses direction.
internal fun Modifier.pageViewport(left: SidebarWidth, right: SidebarWidth?) = layout { measurable, constraints ->
    val extra = left.clippedPixels(this) + (right?.clippedPixels(this) ?: 0)
    val width = constraints.maxWidth + extra
    val page = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, page.height) { page.placeRelative(0, 0) }
}

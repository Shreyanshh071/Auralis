package com.auralis.music.windows.library

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import com.auralis.music.windows.OverlayMotionState
import com.auralis.music.windows.notifyFirstOverlayDraw
import com.auralis.music.windows.rememberOverlayMotion
import com.auralis.music.windows.menuPivot
import java.awt.KeyboardFocusManager
import java.awt.MouseInfo
import java.awt.event.MouseWheelEvent

private fun optionsPosition(point: IntOffset, window: IntSize, menu: IntSize): IntOffset {
    val fallback = songMenuPosition(point, window, menu)
    return if (point.x in menu.width..window.width) IntOffset(point.x - menu.width, fallback.y)
        else fallback
}

// Material vectors build their paths lazily. Populate the existing icon
// singletons before the first menu instead of composing a hidden popup.
internal fun prepareOptionsIcons() {
    Icons.AutoMirrored.Filled.PlaylistAdd
    Icons.AutoMirrored.Filled.PlaylistPlay
    Icons.AutoMirrored.Filled.QueueMusic
    Icons.Default.FavoriteBorder
    Icons.Default.ThumbDown
    Icons.Default.Add
    Icons.Default.Share
    Icons.Default.Download
    Icons.Default.Person
    Icons.Default.Album
    // First visit from the Home shelf also needs the playlist header and toolbar.
    Icons.Default.Shuffle
    Icons.Default.MoreHoriz
    Icons.Default.PlayArrow
    Icons.Default.ArrowDropDown
    Icons.Default.Search
    Icons.Default.Lock
}

@Composable
private fun rememberOptionsMotion(visible: Boolean, onExitComplete: () -> Unit) =
    rememberOverlayMotion(
        visible, enterDurationMs = 315, exitDurationMs = 195,
        enterEasing = CubicBezierEasing(.21f, .48f, .27f, 1.07f),
        exitEasing = CubicBezierEasing(.28f, .14f, .34f, 1f),
        onExitComplete = onExitComplete
    )

// Reveal a fixed-size glass layer from the button, including when the menu flips above it.
private class MenuReveal(val pivot: TransformOrigin, val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val button = with(density) { 32.dp.toPx() }
        val dx = (size.width - button).coerceAtLeast(0f) * (1f - progress)
        val dy = (size.height - button).coerceAtLeast(0f) * (1f - progress)
        val left = dx * pivot.pivotFractionX
        val top = dy * pivot.pivotFractionY
        return Outline.Rounded(RoundRect(left, top, left + (size.width - dx),
            top + (size.height - dy), CornerRadius(button / 2f)))
    }
}

private fun Modifier.optionsReveal(motion: OverlayMotionState, point: IntOffset, window: IntSize) =
    graphicsLayer {
        val bounds = IntSize(size.width.toInt(), size.height.toInt())
        val pivot = menuPivot(point, optionsPosition(point, window, bounds), bounds)
        val p = motion.value
        transformOrigin = pivot
        clip = p < 1f
        if (clip) shape = MenuReveal(pivot, p.coerceAtLeast(0f))
        scaleX = p.coerceAtLeast(1f)
        scaleY = scaleX
        alpha = (p * 7f).coerceIn(0f, 1f)
    }

// Move the rows with the revealing edge. Keep lettering legible as the panel collapses.
private fun Modifier.optionsRows(motion: OverlayMotionState, point: IntOffset, window: IntSize) =
    graphicsLayer {
        val bounds = IntSize(size.width.toInt(), size.height.toInt())
        val pivot = menuPivot(point, optionsPosition(point, window, bounds), bounds)
        val p = motion.value.coerceIn(0f, 1f)
        transformOrigin = pivot
        translationX = (pivot.pivotFractionX - .5f) * size.width * (1f - p)
        translationY = (pivot.pivotFractionY - .5f) * size.height * (1f - p)
        scaleX = .86f + .14f * p
        scaleY = scaleX
        alpha = ((p - .30f) / .60f).coerceIn(0f, 1f)
    }

/**
 * A song's, album's or playlist's options (the phone's sheet: same layout and options) as a menu
 * where it was asked for: at the right-click, or at the ⋮ that was clicked. Translucent dark
 * glass, not the item's cover. Kept inside the window; it opens left by default and flips at window edges.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun OptionsMenuPopup(
    onDismiss: () -> Unit,
    anchorPosition: IntOffset? = null,
    scrollBehind: LazyListState? = null,
    visible: Boolean = true,
    onExitComplete: () -> Unit = {},
    content: @Composable () -> Unit
) {
    com.auralis.music.windows.MacWindowChrome.ModalOverlayEffect()
    val invocation = LocalMenuInvocationAnchor.current
    val point = remember(anchorPosition) { anchorPosition ?: invocation?.point ?: pointerInWindow() }
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxHeight = (windowHeight - 24.dp).coerceAtLeast(240.dp)
    if (scrollBehind != null) {
        ScrollDismissOptionsPopup(point, maxHeight, scrollBehind, visible, onExitComplete, onDismiss, content)
        return
    }
    val provider = remember(point) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset =
                optionsPosition(point, windowSize, popupContentSize)
        }
    }
    val window = LocalWindowInfo.current.containerSize
    val motion = rememberOptionsMotion(
        visible = visible,
        onExitComplete = onExitComplete
    )
    Popup(popupPositionProvider = provider, onDismissRequest = { if (visible) onDismiss() }, properties = PopupProperties(focusable = true)) {
        Box(
            Modifier
                .notifyFirstOverlayDraw(motion)
                .optionsReveal(motion, point, window)
        ) {
            OptionsMenuSurface(maxHeight, captureBackdrop = visible,
                rows = Modifier.optionsRows(motion, point, window), content = content)
        }
    }
}

/** The popup receives wheel input while it owns focus. Forward queue scrolling during the fade. */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun ScrollDismissOptionsPopup(
    point: IntOffset,
    maxHeight: Dp,
    scrollBehind: LazyListState,
    visible: Boolean,
    onExitComplete: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    var dismissing by remember { mutableStateOf(false) }
    val active = visible && !dismissing
    val wheelStep = with(LocalDensity.current) { 48.dp.toPx() }
    fun forwardScroll(delta: Float): Float {
        dismissing = true
        return scrollBehind.dispatchRawDelta(delta)
    }
    val scroll = rememberScrollableState(::forwardScroll)
    val window = LocalWindowInfo.current.containerSize
    val motion = rememberOptionsMotion(
        visible = active,
        onExitComplete = {
            if (dismissing) onDismiss()
            onExitComplete()
        }
    )
    Popup(alignment = Alignment.TopStart, onDismissRequest = { if (active) onDismiss() }, properties = PopupProperties(focusable = true)) {
        Box(Modifier.fillMaxSize().scrollable(scroll, Orientation.Vertical, reverseDirection = true)
            .notifyFirstOverlayDraw(motion)
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val delta = event.changes.filterNot { it.isConsumed }.sumOf { it.scrollDelta.y.toDouble() }.toFloat()
                if (delta.isFinite() && delta != 0f) {
                    val wheel = event.nativeEvent as? MouseWheelEvent
                    val step = if (wheel?.scrollType == MouseWheelEvent.WHEEL_BLOCK_SCROLL) {
                        scrollBehind.layoutInfo.viewportSize.height.toFloat()
                    } else {
                        wheelStep * ((wheel?.scrollAmount ?: 3) / 3f)
                    }
                    forwardScroll(delta * step)
                    event.changes.forEach { it.consume() }
                }
            }) {
            Box(Modifier.matchParentSize().pointerInput(onDismiss, active) { detectTapGestures { if (active) onDismiss() } })
            Layout(
                content = {
                    Box(Modifier.optionsReveal(motion, point, window).pointerInput(Unit) { detectTapGestures {} }) {
                        OptionsMenuSurface(maxHeight, captureBackdrop = active,
                            rows = Modifier.optionsRows(motion, point, window), content = content)
                    }
                },
                modifier = Modifier.fillMaxSize()
            ) { measurables, constraints ->
                val menu = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val position = optionsPosition(point, IntSize(width, height), IntSize(menu.width, menu.height))
                layout(width, height) { menu.place(position.x, position.y) }
            }
        }
    }
}

/** The menu's glass: translucent dark with a faint top sheen and a hairline edge. */
@Composable
internal fun OptionsMenuSurface(maxHeight: Dp, content: @Composable () -> Unit) =
    OptionsMenuSurface(maxHeight = maxHeight, captureBackdrop = true, content = content)

@Composable
internal fun OptionsMenuSurface(maxHeight: Dp, captureBackdrop: Boolean, rows: Modifier = Modifier, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * .88f, density.fontScale)) {
        com.auralis.music.ui.components.CoverSheetTheme {
            com.auralis.music.windows.LiquidPopupSurface(
                modifier = Modifier.widthIn(max = 380.dp).heightIn(max = maxHeight),
                captureBackdrop = captureBackdrop
            ) {
                val resize = if (com.auralis.music.ui.theme.LocalReducedMotion.current) Modifier
                    else Modifier.animateContentSize(tween(230, easing = FastOutSlowInEasing))
                Box(rows.then(resize).padding(vertical = 11.dp)) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
                }
            }
        }
    }
}

/** The pointer in window pixels (where the right-click or the â‹® click happened). */
internal fun pointerInWindow(): IntOffset = runCatching {
    val window = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        ?: java.awt.Window.getWindows().firstOrNull { it.isVisible && it.isFocused }
        ?: error("No focused window")
    val pointer = MouseInfo.getPointerInfo().location
    val origin = window.locationOnScreen
    val scale = window.graphicsConfiguration.defaultTransform
    IntOffset(((pointer.x - origin.x) * scale.scaleX).toInt(), ((pointer.y - origin.y) * scale.scaleY).toInt())
}.getOrDefault(IntOffset(32, 64))

package com.auralis.music.windows.library

import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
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
import com.auralis.music.windows.menuPopupMotion
import com.auralis.music.windows.notifyFirstOverlayDraw
import com.auralis.music.windows.rememberOverlayMotion
import java.awt.KeyboardFocusManager
import java.awt.MouseInfo
import java.awt.event.MouseWheelEvent

/**
 * A song's, album's or playlist's options (the phone's sheet: same layout and options) as a menu
 * where it was asked for: at the right-click, or at the ⋮ that was clicked. Translucent dark
 * glass, not the item's cover. Kept inside the window; it opens up or left when there's no room.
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
                songMenuPosition(point, windowSize, popupContentSize)
        }
    }
    val motion = rememberOverlayMotion(
        visible = visible,
        enterDurationMs = 140,
        exitDurationMs = 110,
        waitForFirstDraw = true,
        onExitComplete = onExitComplete
    )
    Popup(popupPositionProvider = provider, onDismissRequest = { if (visible) onDismiss() }, properties = PopupProperties(focusable = true)) {
        Box(
            Modifier
                .notifyFirstOverlayDraw(motion)
                .menuPopupMotion(motion.value, minScale = .94f, origin = TransformOrigin(0.5f, 0f))
        ) {
            OptionsMenuSurface(maxHeight, captureBackdrop = visible, content = content)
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
    val motion = rememberOverlayMotion(
        visible = active,
        enterDurationMs = 140,
        exitDurationMs = 110,
        waitForFirstDraw = true,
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
                    Box(Modifier.menuPopupMotion(motion.value, minScale = .94f, origin = TransformOrigin(0.5f, 0f)).pointerInput(Unit) { detectTapGestures {} }) {
                        OptionsMenuSurface(maxHeight, captureBackdrop = active, content = content)
                    }
                },
                modifier = Modifier.fillMaxSize()
            ) { measurables, constraints ->
                val menu = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val position = songMenuPosition(point, IntSize(width, height), IntSize(menu.width, menu.height))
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
internal fun OptionsMenuSurface(maxHeight: Dp, captureBackdrop: Boolean, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * .88f, density.fontScale)) {
        com.auralis.music.ui.components.CoverSheetTheme {
            com.auralis.music.windows.LiquidPopupSurface(
                modifier = Modifier.width(380.dp).heightIn(max = maxHeight),
                captureBackdrop = captureBackdrop
            ) {
                Box(Modifier.padding(top = 16.dp, bottom = 20.dp)) {
                    CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
                }
            }
        }
    }
}

/** The pointer in window pixels (where the right-click or the â‹® click happened). */
private fun pointerInWindow(): IntOffset = runCatching {
    val window = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        ?: java.awt.Window.getWindows().firstOrNull { it.isVisible && it.isFocused }
        ?: error("No focused window")
    val pointer = MouseInfo.getPointerInfo().location
    val origin = window.locationOnScreen
    val scale = window.graphicsConfiguration.defaultTransform
    IntOffset(((pointer.x - origin.x) * scale.scaleX).toInt(), ((pointer.y - origin.y) * scale.scaleY).toInt())
}.getOrDefault(IntOffset(32, 64))

package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.foundation.clickable as foundationClickable
import com.auralis.music.ui.components.clickable
import com.auralis.music.ui.theme.LocalAppearanceSettings
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.CompletableDeferred

@Stable
internal class OverlayMotionState(
    private val progress: Animatable<Float, AnimationVector1D>,
    internal val firstDraw: CompletableDeferred<Unit>
) {
    val value: Float get() = progress.value
}

/**
 * Keeps a boolean-driven overlay composed until its exit transition completes.
 */
@Composable
internal fun AnimatedModalSlot(
    visible: Boolean,
    content: @Composable (targetVisible: Boolean, onExitComplete: () -> Unit) -> Unit
) {
    var mounted by remember { mutableStateOf(visible) }
    if (visible && !mounted) mounted = true
    if (mounted) {
        content(visible) { if (!visible) mounted = false }
    }
}

/**
 * Keeps the last non-null overlay payload mounted while its exit animation finishes.
 */
@Composable
internal fun <T : Any> AnimatedNullableSlot(
    value: T?,
    content: @Composable (item: T, targetVisible: Boolean, onExitComplete: () -> Unit) -> Unit
) {
    var retained by remember { mutableStateOf<T?>(value) }
    if (value != null) retained = value
    val current = value ?: retained
    if (current != null) {
        content(current, value != null) { if (value == null) retained = null }
    }
}

/**
 * Animates overlay visibility after the first painted frame so layout/composition overhead
 * never consumes the opening animation, and notifies [onExitComplete] when dismissed.
 */
internal val DesktopDecelerateEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
internal val LocalOverlayVisualsGate = androidx.compose.runtime.staticCompositionLocalOf<TransientVisualsGate?> { null }

@Composable
internal fun rememberOverlayMotion(
    visible: Boolean,
    enterDurationMs: Int = 180,
    exitDurationMs: Int = 140,
    waitForFirstDraw: Boolean = true,
    enterEasing: androidx.compose.animation.core.Easing = FastOutSlowInEasing,
    exitEasing: androidx.compose.animation.core.Easing = FastOutLinearInEasing,
    onExitComplete: () -> Unit = {}
): OverlayMotionState {
    val reduced = LocalReducedMotion.current
    val highRefresh = LocalAppearanceSettings.current.highRefreshRate
    val gate = LocalOverlayVisualsGate.current
    val progress = remember { Animatable(if (reduced && visible) 1f else 0f) }
    val firstDraw = remember { CompletableDeferred<Unit>() }
    val currentOnExitComplete by rememberUpdatedState(onExitComplete)

    LaunchedEffect(visible, reduced, gate) {
        val target = if (visible) 1f else 0f
        if (reduced || progress.value == target) {
            progress.snapTo(target)
        } else {
            // animateTo already waits for the next display frame.
            if (visible && waitForFirstDraw) firstDraw.await()
            val animate: suspend () -> Unit = {
                runDesktopTransition(highRefresh, limitFrameGaps = true, maxFrameNanos = 18_000_000L) {
                    val duration = if (visible) enterDurationMs else exitDurationMs
                    val easing = if (visible) enterEasing else exitEasing
                    progress.animateTo(target, tween(duration, easing = easing))
                }
            }
            if (gate == null) animate() else gate.duringOverlayMotion(animate)
        }
        if (!visible) currentOnExitComplete()
    }
    return remember(progress, firstDraw) { OverlayMotionState(progress, firstDraw) }
}

internal fun Modifier.notifyFirstOverlayDraw(motion: OverlayMotionState): Modifier =
    drawWithContent {
        drawContent()
        motion.firstDraw.complete(Unit)
    }

internal fun Modifier.modalCardMotion(
    motion: OverlayMotionState,
    minScale: Float = 0.95f,
    translationDp: Dp = 14.dp
): Modifier = graphicsLayer {
    val progress = motion.value
    alpha = progress.coerceIn(0f, 1f)
    val scale = minScale + (1f - minScale) * progress
    scaleX = scale
    scaleY = scale
    translationY = translationDp.toPx() * (1f - progress)
}

internal fun menuPivot(point: IntOffset, position: IntOffset, size: IntSize) = TransformOrigin(
    ((point.x - position.x).toFloat() / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
    ((point.y - position.y).toFloat() / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
)

// Sample progress in the layer so the glass and all menu rows stay composed during motion.
internal fun Modifier.menuPopupMotion(
    motion: OverlayMotionState,
    origin: (IntSize) -> TransformOrigin
): Modifier = graphicsLayer {
    val p = motion.value.coerceIn(0f, 1f)
    val collapsed = (32.dp.toPx() / size.width.coerceAtLeast(1f)).coerceAtMost(1f)
    scaleX = collapsed + (1f - collapsed) * p
    scaleY = scaleX
    alpha = (p * 4f).coerceAtMost(1f)
    transformOrigin = origin(IntSize(size.width.toInt(), size.height.toInt()))
}

@Composable
internal fun rememberMenuMotion(visible: Boolean, onExitComplete: () -> Unit) =
    rememberOverlayMotion(visible, enterDurationMs = 270, exitDurationMs = 240,
        enterEasing = DesktopDecelerateEasing,
        exitEasing = CubicBezierEasing(.3f, .05f, .2f, 1f),
        onExitComplete = onExitComplete)

/**
 * Full-window centered modal popup with smooth scrim + card enter/exit animation and Escape handling.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun AnimatedModalPopup(
    onDismiss: () -> Unit,
    visible: Boolean = true,
    onExitComplete: () -> Unit = {},
    scrimAlpha: Float = 0.42f,
    enterDurationMs: Int = 180,
    exitDurationMs: Int = 140,
    minScale: Float = 0.95f,
    translationDp: Dp = 14.dp,
    captureGlass: Boolean = false,
    content: @Composable BoxScope.(motion: OverlayMotionState, modalGlass: PopupGlassSource?) -> Unit
) {
    MacWindowChrome.ModalOverlayEffect()
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val width = with(density) { size.width.toDp() }
    val height = with(density) { size.height.toDp() }
    val focus = remember { FocusRequester() }
    val position = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ) = IntOffset.Zero
        }
    }
    val motion = rememberOverlayMotion(
        visible = visible,
        enterDurationMs = enterDurationMs,
        exitDurationMs = exitDurationMs,
        waitForFirstDraw = true,
        onExitComplete = onExitComplete
    )
    Popup(
        popupPositionProvider = position,
        onDismissRequest = { if (visible) onDismiss() },
        properties = PopupProperties(focusable = true)
    ) {
        LaunchedEffect(visible) { if (visible) runCatching { focus.requestFocus() } }
        val modalGlass = if (captureGlass) rememberPopupGlassSource() else null
        Box(
            Modifier
                .size(width, height)
                .onPreviewKeyEvent {
                    if (it.key == Key.Escape) {
                        if (visible && it.type == KeyEventType.KeyUp) onDismiss()
                        true
                    } else false
                }
                .focusRequester(focus)
                .focusable()
                .notifyFirstOverlayDraw(motion)
                .then(if (modalGlass != null) Modifier.recordPopupGlass(modalGlass) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val a = scrimAlpha * motion.value.coerceIn(0f, 1f)
                        if (a > 0f) drawRect(Color.Black, alpha = a)
                    }
                    .foundationClickable(remember { MutableInteractionSource() }, indication = null) {
                        if (visible) onDismiss()
                    }
            )
            Box(
                Modifier.modalCardMotion(
                    motion = motion,
                    minScale = minScale,
                    translationDp = translationDp
                )
            ) {
                content(motion, modalGlass)
            }
        }
    }
}

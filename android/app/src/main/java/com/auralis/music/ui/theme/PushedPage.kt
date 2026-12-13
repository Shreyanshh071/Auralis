package com.auralis.music.ui.theme

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlinx.coroutines.flow.first
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput

// ============================================================================
// PUSH / POP FOR PAGES OPENED INSIDE A SCREEN
// ============================================================================
//
// Settings cards expand in place. Pages without a source card use the detail slide.

internal class PushProgress(
    private val push: State<Float>,
    tileState: MutableState<Rect?>
) : State<Float> {
    var tile by tileState
    var viewport by mutableStateOf(Rect.Zero)
    val backGesture = Animatable(0f)
    override val value: Float get() = push.value.coerceIn(0f, 1f) * (1f - backGesture.value * .65f)
}

private val LocalPushProgress = compositionLocalOf<PushProgress?> { null }

@Composable
internal fun rememberPushProgress(pushed: Boolean): PushProgress {
    val tile = remember { mutableStateOf<Rect?>(null) }
    val reduced = LocalReducedMotion.current
    val motion = LocalInterfaceMotion.current
    val animation = when {
        reduced -> snap()
        tile.value != null -> if (pushed) motion.tileExpansion else motion.tileCollapse
        else -> motion.progress
    }
    val progress = animateFloatAsState(
        targetValue = if (pushed) 1f else 0f,
        animationSpec = animation,
        label = "pushProgress"
    )
    val state = remember(progress, tile) { PushProgress(progress, tile) }
    LaunchedEffect(pushed) {
        if (pushed) {
            state.backGesture.snapTo(0f)
        } else {
            snapshotFlow { progress.value }.first { it == 0f }
            state.tile = null
        }
    }
    return state
}

/** A cancelled system gesture springs back without changing the destination. */
@Composable
internal fun PageBackGesture(enabled: Boolean, onBack: () -> Unit) {
    val gesture = LocalPushProgress.current?.backGesture ?: return
    val motion = LocalInterfaceMotion.current
    val scope = rememberCoroutineScope()
    PredictiveBackHandler(enabled = enabled && !motion.reduced) { events ->
        try {
            events.collect { gesture.snapTo(it.progress.coerceIn(0f, 1f)) }
            onBack()
        } catch (cancelled: CancellationException) {
            scope.launch { gesture.animateTo(0f, motion.progress) }
            throw cancelled
        }
    }
}

/**
 * Keep the grid stationary behind an expanding card. Other pages drift left.
 * Draw-phase only, so it never recomposes the parent. Place it after the parent's
 * background so the backdrop stays opaque and nothing beneath shows through.
 */
fun Modifier.auralisPushParent(progress: State<Float>): Modifier = composed {
    // This backdrop must stay outside the fading/moving layer. Otherwise two
    // translucent pages briefly expose Home underneath the profile/settings stack.
    background(MaterialTheme.colorScheme.background).onGloballyPositioned {
        if (progress is PushProgress) {
            val origin = it.positionInRoot()
            progress.viewport = Rect(origin.x, origin.y, origin.x + it.size.width, origin.y + it.size.height)
        }
    }.graphicsLayer {
        val p = progress.value
        val anchored = (progress as? PushProgress)?.tile != null
        translationX = if (anchored) 0f else -size.width / 8f * p
        // A fractional alpha here composites the entire glass grid into another texture.
        alpha = if (anchored) tileGridAlpha(p) else 1f - p * p
    }
}

/**
 * Page side: hosts the pushed page ([page] null = none) with the forward-enter
 * and backward-exit. Page -> page (About -> Updater) is a forward push.
 */
@Composable
internal fun <T : Any> AuralisPushedPage(
    page: T?,
    parent: PushProgress? = null,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit
) {
    val motion = LocalInterfaceMotion.current
    val reduced = LocalReducedMotion.current
    var host by remember { mutableStateOf(Offset.Zero) }
    val activePage by rememberUpdatedState(page)
    val forwardEnter = auralisDetailForwardEnter()
    val forwardExit = auralisDetailForwardExit()
    val backwardExit = auralisDetailBackwardExit()
    // AnimatedContent caches one content lambda per state for as long as that page stays
    // visible, so a directly-captured `content` would keep the arguments (e.g. settings)
    // from when the page opened. Reading through State always renders the latest ones.
    val currentContent by rememberUpdatedState(content)
    AnimatedContent(
        targetState = page,
        modifier = modifier.fillMaxSize().onGloballyPositioned { host = it.positionInRoot() },
        transitionSpec = {
            when {
                parent?.tile != null && (initialState == null || targetState == null) ->
                    EnterTransition.None togetherWith ExitTransition.None
                initialState == null -> forwardEnter togetherWith ExitTransition.None
                targetState == null -> EnterTransition.None togetherWith backwardExit
                else -> forwardEnter togetherWith forwardExit
            }.using(null)
        },
        label = "pushedPage"
    ) { current ->
        if (current != null) {
            val tile = remember(current) { parent?.tile }
            // AnimatedContent retains the outgoing page until its own animation finishes.
            if (tile != null) transition.animateFloat(
                transitionSpec = {
                    when {
                        reduced -> snap()
                        targetState == EnterExitState.Visible -> motion.tileExpansion
                        else -> motion.tileCollapse
                    }
                },
                label = "tileExpansion"
            ) { if (it == EnterExitState.Visible) 1f else 0f }
            // Being hit-testable stops taps on the page's empty areas from reaching the
            // parent underneath; events are observed, never consumed, so the page's own
            // controls behave exactly as before.
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    }
                    .then(
                        if (parent == null) Modifier
                        else if (tile != null) Modifier.graphicsLayer {
                            // A sibling page opens with its own slide, so keep the outgoing page full size.
                            val progress = if (activePage != null && activePage != current) 1f
                                else parent.value
                            revealTile(tile.translate(-host), progress)
                            alpha = tilePageAlpha(progress)
                        } else Modifier.graphicsLayer {
                            val drag = parent.backGesture.value
                            translationX = size.width * .10f * drag
                            alpha = 1f - .45f * drag
                        }
                    )
            ) {
                CompositionLocalProvider(LocalPushProgress provides parent?.takeIf { current == activePage }) {
                    currentContent(current)
                }
            }
        }
    }
}

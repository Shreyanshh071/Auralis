package com.auralis.music.ui.theme

import androidx.activity.compose.PredictiveBackHandler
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
// Profile -> Settings, Settings -> a section, Appearance -> Theme & colours.
// These pages are drawn over their parent rather than routed through a NavHost,
// so they used to swap in and out on a single frame. This applies NavHost-style
// push/pop to them with the same tokens the Explore/Library detail stack uses:
// the page slides in from +1/8 width while the parent drifts to -1/8, both
// fading together. Back reverses the movement.
// ============================================================================

internal class PushProgress(private val push: State<Float>) : State<Float> {
    val backGesture = Animatable(0f)
    override val value: Float get() = push.value * (1f - backGesture.value * .65f)
}

private val LocalPushProgress = compositionLocalOf<PushProgress?> { null }

@Composable
internal fun rememberPushProgress(pushed: Boolean): PushProgress {
    val progress = animateFloatAsState(
        targetValue = if (pushed) 1f else 0f,
        animationSpec = if (LocalReducedMotion.current) snap() else LocalInterfaceMotion.current.progress,
        label = "pushProgress"
    )
    val state = remember(progress) { PushProgress(progress) }
    LaunchedEffect(pushed) {
        if (pushed) state.backGesture.snapTo(0f)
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
 * Parent side of the push: drifts left and fades out while a page covers it.
 * Draw-phase only, so it never recomposes the parent. Place it after the parent's
 * background so the backdrop stays opaque and nothing beneath shows through.
 */
fun Modifier.auralisPushParent(progress: State<Float>): Modifier = composed {
    // This backdrop must stay outside the fading/moving layer. Otherwise two
    // translucent pages briefly expose Home underneath the profile/settings stack.
    background(MaterialTheme.colorScheme.background).graphicsLayer {
        val p = progress.value
        translationX = -size.width / 8f * p
        alpha = 1f - p * p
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
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            when {
                initialState == null -> forwardEnter togetherWith ExitTransition.None
                targetState == null -> EnterTransition.None togetherWith backwardExit
                else -> forwardEnter togetherWith forwardExit
            }.using(null)
        },
        label = "pushedPage"
    ) { current ->
        if (current != null) {
            // Being hit-testable stops taps on the page's empty areas from reaching the
            // parent underneath; events are observed, never consumed, so the page's own
            // controls behave exactly as before.
            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (parent == null) Modifier else Modifier.graphicsLayer {
                            val drag = parent.backGesture.value
                            translationX = size.width * .10f * drag
                            alpha = 1f - .45f * drag
                        }
                    )
                    .pointerInput(Unit) {
                        awaitPointerEventScope { while (true) awaitPointerEvent() }
                    }
            ) {
                CompositionLocalProvider(LocalPushProgress provides parent?.takeIf { current == activePage }) {
                    currentContent(current)
                }
            }
        }
    }
}

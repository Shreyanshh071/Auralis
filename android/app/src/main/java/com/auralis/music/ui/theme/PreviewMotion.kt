package com.auralis.music.ui.theme

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive

/** Live previews suspend decorative clocks while offscreen or being paged. */
val LocalPreviewMotionActive = compositionLocalOf<Boolean?> { null }

@Composable
internal fun rememberPreviewRotation(durationMillis: Int, target: Float = 360f): State<Float> {
    val modalActive = com.auralis.music.ui.player.LocalPlayerModalVisualState.current?.animationsActive
    val active = LocalPreviewMotionActive.current != false && modalActive != false
    val reduced = LocalReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val angle = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lifecycle, active, reduced, durationMillis, target) {
        if (!active || reduced || target == 0f) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var previous = withFrameNanos { it }
            while (isActive) withFrameNanos { now ->
                val delta = (now - previous) / 1_000_000f
                angle.floatValue = (angle.floatValue + delta * target / durationMillis) % target
                previous = now
            }
        }
    }
    return angle
}

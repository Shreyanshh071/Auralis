package com.auralis.music.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import com.auralis.music.domain.model.MotionPreferences
import com.auralis.music.domain.model.MotionStyle

/** Only visual transitions use this clock. Playback, lyrics and gesture distances use real time. */
@Immutable
internal class InterfaceMotion(
    val preferences: MotionPreferences = MotionPreferences(),
    val reduced: Boolean = preferences.reduced
) {
    private val speed = preferences.speed.takeIf { it.isFinite() }?.coerceIn(.5f, 2f) ?: 1f
    private val stiffness = when (preferences.style) {
        MotionStyle.SMOOTH -> 450f
        MotionStyle.EXPRESSIVE -> 370f
        MotionStyle.SNAPPY -> 790f
    } * speed * speed
    private val damping = when (preferences.style) {
        MotionStyle.SMOOTH -> .97f
        MotionStyle.EXPRESSIVE -> .82f
        MotionStyle.SNAPPY -> .94f
    }
    // Coordinated artwork and staggered rows need a shared time line across multiple layers.
    fun duration(millis: Int): Int = if (reduced) 0 else (millis / speed).toInt()

    val touchEnabled = preferences.touchFeedback && !reduced
    val blurEnabled = preferences.elementBlur && !reduced

    fun <T> travel(threshold: T? = null): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(damping, stiffness, threshold)

    fun <T> control(): FiniteAnimationSpec<T> =
        if (reduced) snap() else spring(damping, stiffness * 1.65f)

    // Alpha and constrained positions must settle without crossing the end point.
    val progress: FiniteAnimationSpec<Float> =
        if (reduced) snap() else spring(1f, stiffness, .002f)
    val tileExpansion: FiniteAnimationSpec<Float> =
        if (reduced) snap() else spring(.88f, stiffness / 3f, .001f)
    // Ease into the return so the first frames leave time for the grid to reappear.
    val tileCollapse: FiniteAnimationSpec<Float> =
        if (reduced) snap() else tween(duration(560), easing = CubicBezierEasing(.4f, 0f, .1f, 1f))
    val fade: FiniteAnimationSpec<Float> =
        if (reduced) snap() else spring(1f, stiffness * 1.45f, .004f)
    val sheet: FiniteAnimationSpec<Float> =
        if (reduced) snap() else spring(1f, stiffness * .8f, .0005f)
    val press: FiniteAnimationSpec<Float> =
        if (touchEnabled) spring(1f, stiffness * 8f) else snap()
    val release: FiniteAnimationSpec<Float> =
        if (touchEnabled) spring(damping - .12f, stiffness * 1.8f) else snap()
}

internal val LocalInterfaceMotion = staticCompositionLocalOf { InterfaceMotion() }

/** Run once when a dialog or sheet enters composition. The host still owns dismissal and dragging. */
@Composable
internal fun Modifier.surfaceEntrance(fromBottom: Boolean = false): Modifier {
    val motion = LocalInterfaceMotion.current
    if (motion.reduced) return this
    val amount = remember { Animatable(0f) }
    LaunchedEffect(Unit) { amount.animateTo(1f, motion.travel(.002f)) }
    return graphicsLayer {
        val remaining = 1f - amount.value
        alpha = (1f - remaining * remaining).coerceIn(0f, 1f)
        if (fromBottom) {
            translationY = 12.dp.toPx() * remaining
        } else {
            scaleX = 1f - .055f * remaining
            scaleY = scaleX
        }
    }
}

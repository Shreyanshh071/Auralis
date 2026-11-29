package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/**
 * Shows one page at a time and moves between them like iOS navigation (the user's choice,
 * 2026-11-29): opening a page pushes it in from the right over the old one, which drifts left by a
 * third and dims; Back is the reverse; switching main pages is a quick crossfade.
 *
 * - The panel behind the pages is see-through (the aura shows through it), so the page underneath is
 *   clipped at the moving page's edge: the two pages never show through each other.
 * - A new page is composed and drawn twice, nearly invisible, before anything moves, so its first
 *   slow draw doesn't land in the middle of the motion (Home alone takes hundreds of ms to compose).
 * - Pages for which [keepAlive] is true stay composed after they are left (not measured, placed or
 *   drawn, playback visuals off), so going back to them is instant.
 *
 * The push moves by the panel's width; [shiftPx] is kept for the callers' signature.
 */
@Composable
internal fun <T : Any> PageHost(
    target: T,
    motion: (from: T, to: T) -> PageMotion,
    @Suppress("UNUSED_PARAMETER") shiftPx: Int,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    keyOf: (T) -> Any = { it },
    keepAlive: (T) -> Boolean = { false },
    onChange: () -> Unit = {},
    content: @Composable (T) -> Unit
) {
    val slots = remember { LinkedHashMap<Any, PageSlot<T>>() }
    val targetKey = keyOf(target)
    var leaving by remember { mutableStateOf<Any?>(null) }
    var previous by remember { mutableStateOf<Any?>(null) }
    var composed by remember { mutableStateOf(listOf<Any>()) }
    // The change in progress (null between changes and while the new page warms up), 0..1 through it.
    var running by remember { mutableStateOf<PageMotion?>(null) }
    val progress = remember { Animatable(1f) }
    val incomingAlpha = remember { Animatable(1f) }
    val slot = slots.getOrPut(targetKey) { PageSlot(target) }
    slot.page = target
    val currentMotion by rememberUpdatedState(motion)
    val currentKeepAlive by rememberUpdatedState(keepAlive)
    val currentOnChange by rememberUpdatedState(onChange)

    LaunchedEffect(targetKey) {
        val from = previous
        previous = targetKey
        if (from == null || from == targetKey) {
            composed = (composed + targetKey).distinct()
            return@LaunchedEffect
        }
        currentOnChange()
        val out = slots[from]
        val m = if (reduced) PageMotion.Switch else out?.let { currentMotion(it.page, target) } ?: PageMotion.Switch
        leaving = from
        running = null
        progress.snapTo(0f)
        incomingAlpha.snapTo(WARM_ALPHA)
        withFrameNanos { }
        withFrameNanos { }
        running = m
        if (m == PageMotion.Switch) {
            incomingAlpha.snapTo(0f)
            incomingAlpha.animateTo(1f, tween(160, easing = LinearOutSlowInEasing))
            progress.snapTo(1f)
        } else {
            incomingAlpha.snapTo(1f)
            progress.animateTo(1f, tween(360, easing = PushEasing))
        }
        running = null
        leaving = null
        val keep = slots.filter { (k, s) -> k == targetKey || currentKeepAlive(s.page) }.keys
        slots.keys.retainAll(keep)
        composed = keep.toList()
    }

    val activeVisuals = com.auralis.music.ui.player.LocalPlaybackVisualsActive.current
    val shadowWidth = 28.dp
    Box(modifier) {
        // Until the change's effect runs, the page being left is still `previous`: keep showing it.
        val outgoing = leaving ?: previous?.takeIf { it != targetKey }
        val motionNow = running
        // Draw order: on Back the page leaving is on top (it slides off); otherwise the new one is.
        val back = motionNow == PageMotion.Back
        val base = composed.filter { it != targetKey && it != outgoing && it in slots }
        val pair = listOfNotNull(outgoing?.takeIf { it in slots && it != targetKey }, targetKey)
        val keys = base + if (back) pair.reversed() else pair
        for (k in keys) key(k) {
            // No `return@key` here: a non-local return inside key() compiled to an illegal method.
            val s = slots.getValue(k)
            val isIncoming = k == targetKey
            val isOutgoing = !isIncoming && k == outgoing
            val shown = isIncoming || isOutgoing
            Box(
                Modifier.fillMaxSize()
                    .then(if (shown) Modifier else Modifier.layout { _, _ -> layout(0, 0) {} })
                    .graphicsLayer {
                        val w = size.width
                        val p = progress.value
                        translationX = when (motionNow) {
                            PageMotion.Forward -> if (isIncoming) w * (1 - p) else if (isOutgoing) -w * PARALLAX * p else 0f
                            PageMotion.Back -> if (isIncoming) -w * PARALLAX * (1 - p) else if (isOutgoing) w * p else 0f
                            else -> 0f
                        }
                        // Warm-up: the new page is nearly invisible. Crossfade: the old page fades
                        // out as the new one fades in (it would show through the new page otherwise).
                        alpha = when {
                            isIncoming -> incomingAlpha.value
                            isOutgoing && motionNow == PageMotion.Switch -> 1f - incomingAlpha.value
                            else -> 1f
                        }
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .drawWithContent {
                        val w = size.width
                        val p = progress.value
                        val underneath = (motionNow == PageMotion.Forward && isOutgoing) || (motionNow == PageMotion.Back && isIncoming)
                        val moving = (motionNow == PageMotion.Forward && isIncoming) || (motionNow == PageMotion.Back && isOutgoing)
                        if (underneath) {
                            // The page underneath shows only up to the moving page's edge, dimmed.
                            val visible = if (motionNow == PageMotion.Forward) w * (1 - p) + w * PARALLAX * p
                                else w * p + w * PARALLAX * (1 - p)
                            clipRect(right = visible) { this@drawWithContent.drawContent() }
                            val dim = if (motionNow == PageMotion.Forward) p else 1 - p
                            drawRect(Color.Black, size = Size(visible.coerceAtMost(w), size.height), alpha = .18f * dim)
                        } else {
                            drawContent()
                            if (moving) {
                                // The moving page's shadow over the page underneath, fading as it settles.
                                val sw = shadowWidth.toPx()
                                val strength = .22f * (.4f + .6f * (1 - p))
                                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = strength)),
                                    startX = -sw, endX = 0f), topLeft = Offset(-sw, 0f), size = Size(sw, size.height))
                            }
                        }
                    }
            ) {
                CompositionLocalProvider(
                    com.auralis.music.ui.player.LocalPlaybackVisualsActive provides (activeVisuals && shown)
                ) { content(s.page) }
            }
        }
    }
}

/** iOS's navigation curve: a quick start that settles gently. */
private val PushEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/** How far the page underneath drifts during a push, as a share of the panel's width. */
private const val PARALLAX = 0.3f

/** The new page's alpha while it warms up (see PageHost): drawn, but invisible to the eye. */
private const val WARM_ALPHA = 0.002f

/**
 * One page in [PageHost]. The app once crashed on start in this file with ClassFormatError
 * "<anonymous>" (from a `return@key`); PageHostClassTest loads the classes to catch that.
 */
private class PageSlot<T>(var page: T)

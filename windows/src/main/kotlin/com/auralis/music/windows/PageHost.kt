package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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

/** Retains page state and draws a clipped push for browse routes or a fade-through for tab changes. */
@Composable
internal fun <T : Any> PageHost(
    target: T,
    motion: (from: T, to: T) -> PageMotion,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    keyOf: (T) -> Any = { it },
    keepAlive: (T) -> Boolean = { false },
    onChange: () -> Unit = {},
    content: @Composable (T) -> Unit
) {
    val slots = remember { LinkedHashMap<Any, PageSlot<T>>() }
    val targetKey = keyOf(target)
    var settled by remember { mutableStateOf(targetKey) }
    var change by remember { mutableStateOf<PageChange?>(null) }
    var retained by remember { mutableStateOf(listOf<Any>()) }
    val progress = remember { Animatable(1f) }
    val showingIncoming by remember { derivedStateOf { progress.value >= FadeHandoff } }
    val slot = slots.getOrPut(targetKey) { PageSlot(target) }
    slot.page = target
    val currentKeepAlive by rememberUpdatedState(keepAlive)
    val currentOnChange by rememberUpdatedState(onChange)
    // Read direction during composition, before navigation records the route and clears Back.
    val previousTarget = change?.to ?: settled
    val nextMotion = if (previousTarget == targetKey) PageMotion.Switch
        else motion(slots.getValue(previousTarget).page, target)

    LaunchedEffect(targetKey, reduced) {
        // When navigation interrupts a transition, start from the page that is most visible.
        val from = change?.let {
            val handoff = if (it.motion == PageMotion.Switch) FadeHandoff else .5f
            if (progress.value < handoff) it.from else it.to
        } ?: settled
        if (from != targetKey) currentOnChange()
        if (!reduced && from != targetKey) {
            progress.snapTo(0f)
            change = PageChange(from, targetKey, nextMotion)
            val spec = if (nextMotion == PageMotion.Switch) tween<Float>(200, easing = LinearEasing)
                else tween(280, easing = PushEasing)
            progress.animateTo(1f, spec)
        }
        settled = targetKey
        change = null
        slots.keys.retainAll(slots.filter { (k, s) -> k == targetKey || currentKeepAlive(s.page) }.keys)
        retained = slots.keys.toList()
    }

    val activeVisuals = com.auralis.music.ui.player.LocalPlaybackVisualsActive.current
    val shadowWidth = 28.dp
    Box(modifier.clipToBounds()) {
        val activeChange = change
        val outgoing = activeChange?.from
        val incoming = activeChange?.to ?: settled
        val motionNow = activeChange?.motion
        val pair = listOfNotNull(outgoing, incoming)
        val base = (retained + targetKey).filter { it !in pair }.distinct()
        val keys = base + if (motionNow == PageMotion.Back) pair.reversed() else pair
        for (k in keys) key(k) {
            val s = slots.getValue(k)
            val isIncoming = k == incoming
            val isOutgoing = k == outgoing
            val shown = isIncoming || isOutgoing
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val w = size.width
                        val p = progress.value
                        translationX = when (motionNow) {
                            PageMotion.Forward -> if (isIncoming) w * (1 - p) else if (isOutgoing) -w * PARALLAX * p else 0f
                            PageMotion.Back -> if (isIncoming) -w * PARALLAX * (1 - p) else if (isOutgoing) w * p else 0f
                            else -> 0f
                        }
                        alpha = when {
                            motionNow != PageMotion.Switch -> 1f
                            isIncoming -> LinearOutSlowInEasing.transform(((p - FadeHandoff) / (1 - FadeHandoff)).coerceIn(0f, 1f))
                            else -> 1f - FastOutLinearInEasing.transform((p / FadeHandoff).coerceIn(0f, 1f))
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
                    .layout { measurable, constraints ->
                        if (!shown && k != targetKey) {
                            layout(0, 0) {}
                        } else {
                            val page = measurable.measure(constraints)
                            layout(page.width, page.height) {
                                // Place only one page during a switch, including for hit testing.
                                if (shown && (motionNow != PageMotion.Switch ||
                                        isIncoming == showingIncoming)) {
                                    page.place(0, 0)
                                }
                            }
                        }
                    }
            ) {
                CompositionLocalProvider(
                    com.auralis.music.ui.player.LocalPlaybackVisualsActive provides (activeVisuals && isIncoming)
                ) { content(s.page) }
            }
        }
    }
}

/** iOS's navigation curve: a quick start that settles gently. */
private val PushEasing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

/** How far the page underneath drifts during a push, as a share of the panel's width. */
private const val PARALLAX = 0.3f

private const val FadeHandoff = .35f

private data class PageChange(val from: Any, val to: Any, val motion: PageMotion)

/**
 * One page in [PageHost]. The app once crashed on start in this file with ClassFormatError
 * "<anonymous>" (from a `return@key`); PageHostClassTest loads the classes to catch that.
 */
private class PageSlot<T>(var page: T)

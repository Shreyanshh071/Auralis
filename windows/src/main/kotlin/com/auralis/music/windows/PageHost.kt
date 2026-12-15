package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt

internal val LocalPageTransition = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }
private val LocalPageInactive = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

/** Retain page state and fade one complete page at a time against the persistent app background. */
@Composable
internal fun <T : Any> PageHost(
    target: T,
    motion: (from: T, to: T) -> PageMotion,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    keyOf: (T) -> Any = { it },
    animateInitial: Boolean = false,
    keepAlive: (T) -> Boolean = { false },
    onChange: () -> Unit = {},
    onTransitioning: (Boolean) -> Unit = {},
    content: @Composable (T) -> Unit
) {
    val highRefresh = com.auralis.music.ui.theme.LocalAppearanceSettings.current.highRefreshRate
    val parentInactive = LocalPageInactive.current
    val parentPaused = com.auralis.music.ui.player.LocalTransientVisualsPaused.current
    // Exercise the same layer compositing path during the window reveal so
    // the first sidebar click does not need to initialise it.
    val entrance = remember { Animatable(if (animateInitial && !reduced) .85f else 1f) }
    LaunchedEffect(reduced) {
        if (reduced) entrance.snapTo(1f)
        else if (entrance.value < 1f) entrance.animateTo(1f, tween(300))
    }
    val slots = remember { LinkedHashMap<Any, PageSlot<T>>() }
    val targetKey = keyOf(target)
    var settled by remember { mutableStateOf(targetKey) }
    var change by remember { mutableStateOf<PageChange?>(null) }
    var retained by remember { mutableStateOf(listOf<Any>()) }
    val slot = slots.getOrPut(targetKey) { PageSlot(target, content) }
    slot.page = target
    slot.content = content
    val currentKeepAlive by rememberUpdatedState(keepAlive)
    val currentOnChange by rememberUpdatedState(onChange)
    val currentOnTransitioning by rememberUpdatedState(onTransitioning)
    // Read direction during composition, before navigation records the route and clears Back.
    val previousTarget = change?.to ?: settled
    val nextMotion = if (previousTarget == targetKey) PageMotion.Switch
        else motion(slots.getValue(previousTarget).page, target)

    DisposableEffect(Unit) { onDispose { currentOnTransitioning(false) } }

    LaunchedEffect(targetKey, reduced) {
        val active = change
        val from = active?.let { if (it.progress.value < Handoff) it.from else it.to } ?: settled
        if (from != targetKey) currentOnChange()
        // A hidden child switching along with its parent must be ready at its final
        // position when the parent appears. Never animate both levels at once.
        if (!reduced && !parentInactive.value && (active != null || from != targetKey)) {
            currentOnTransitioning(true)
            try {
                val resume = active != null && (targetKey == active.from || targetKey == active.to)
                val transition = if (resume) checkNotNull(active) else PageChange(from, targetKey, nextMotion)
                change = transition
                val end = if (targetKey == transition.from) 0f else 1f
                val remaining = kotlin.math.abs(end - transition.progress.value)
                val duration = if (transition.motion == PageMotion.Switch) 290 else 320
                val spec = tween<Float>((duration * remaining).roundToInt(), easing = LinearEasing)
                runDesktopTransition(highRefresh, limitFrameGaps = true) {
                    transition.progress.animateTo(end, spec)
                }
            } finally {
                currentOnTransitioning(false)
            }
        }
        settled = targetKey
        change = null
        slots.keys.retainAll(slots.filter { (k, s) -> k == targetKey || currentKeepAlive(s.page) }.keys)
        retained = slots.keys.toList()
    }

    Box(modifier.clipToBounds()) {
        val activeChange = change
        val outgoing = activeChange?.from
        val incoming = activeChange?.to ?: settled
        // An interrupted first visit may still be visible but not yet retained.
        val keys = (retained + listOfNotNull(outgoing, incoming, targetKey)).distinct()
        for (k in keys) key(k) {
            val s = slots.getValue(k)
            val isIncoming = k == incoming
            val isOutgoing = k == outgoing
            val shown = isIncoming || isOutgoing
            SideEffect {
                s.paused.value = !isIncoming
                s.transitioning.value = activeChange != null && shown
            }
            val visible = remember(activeChange, shown, isIncoming) {
                derivedStateOf { shown && (activeChange == null || activeChange.opacity(isIncoming) > 0f) }
            }
            val slotPaused = remember(s, parentPaused) {
                derivedStateOf { parentPaused.value || s.paused.value }
            }
            Box(
                Modifier.fillMaxSize()
                    .zIndex(if (k == targetKey) 1f else 0f)
                    .graphicsLayer {
                        // Composite one whole page at a time. A single alpha for the layer
                        // keeps overlapping text, artwork and translucent rows together.
                        clip = true
                        alpha = when {
                            !shown -> 0f
                            activeChange == null -> entrance.value
                            else -> activeChange.opacity(isIncoming)
                        }
                    }
                    .drawWithContent {
                        // Some desktop backends still traverse a zero-alpha display list.
                        // Skip it without invalidating the cached page for each alpha step.
                        if (visible.value) drawContent()
                    }
                    .layout { measurable, constraints ->
                        if (!shown && k != targetKey) {
                            layout(0, 0) {}
                        } else {
                            val page = measurable.measure(constraints)
                            layout(page.width, page.height) {
                                if (shown) {
                                    page.place(0, 0)
                                }
                            }
                        }
                    }
            ) {
                PageSlotBody(s.page, slotPaused, s.paused, s.transitioning, s.content)
            }
        }
    }
}

@Composable
private fun <T : Any> PageSlotBody(
    page: T,
    slotPaused: State<Boolean>,
    inactive: State<Boolean>,
    transitioning: State<Boolean>,
    content: @Composable (T) -> Unit
) {
    val parentTransition = LocalPageTransition.current
    val moving = remember(parentTransition, transitioning) {
        derivedStateOf { parentTransition.value || transitioning.value }
    }
    CompositionLocalProvider(
        LocalPageTransition provides moving,
        com.auralis.music.ui.player.LocalTransientVisualsPaused provides slotPaused,
        LocalPageInactive provides inactive
    ) {
        PageSlotLeaf(page, content)
    }
}

@Composable
private fun <T : Any> PageSlotLeaf(
    page: T,
    content: @Composable (T) -> Unit
) {
    content(page)
}

private const val Handoff = .42f
private val PageEasing = CubicBezierEasing(.35f, 0f, .65f, 1f)

private class PageChange(val from: Any, val to: Any, val motion: PageMotion) {
    // The previous layers can still draw until the next composition commits.
    val progress = Animatable(0f)

    fun opacity(incoming: Boolean): Float {
        val phase = if (incoming) (progress.value - Handoff) / (1f - Handoff)
            else 1f - progress.value / Handoff
        return PageEasing.transform(phase.coerceIn(0f, 1f))
    }
}

/**
 * One page in [PageHost]. The app once crashed on start in this file with ClassFormatError
 * "<anonymous>" (from a `return@key`); PageHostClassTest loads the classes to catch that.
 */
@Stable
private class PageSlot<T>(initialPage: T, initialContent: @Composable (T) -> Unit) {
    var page by mutableStateOf(initialPage)
    var content by mutableStateOf(initialContent)
    val paused = mutableStateOf(false)
    val transitioning = mutableStateOf(false)
}

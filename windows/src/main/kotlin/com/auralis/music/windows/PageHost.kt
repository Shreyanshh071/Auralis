package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import com.auralis.music.ui.components.LocalInactiveDesktopPage

internal val LocalPageTransition = staticCompositionLocalOf<State<Boolean>> { mutableStateOf(false) }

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
    cardExpansion: CardExpansion? = null,
    content: @Composable (T) -> Unit
) {
    val highRefresh = com.auralis.music.ui.theme.LocalAppearanceSettings.current.highRefreshRate
    val parentInactive = LocalInactiveDesktopPage.current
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
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    var lastExpansion by remember { mutableStateOf<PageCardExpansion?>(null) }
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
        if (!reduced && parentInactive?.value != true && (active != null || from != targetKey)) {
            currentOnTransitioning(true)
            try {
                val resume = active != null && (targetKey == active.from || targetKey == active.to)
                val anchor = cardExpansion?.take()
                val expansion = if (anchor != null) PageCardExpansion(from, targetKey, anchor)
                    else lastExpansion?.takeIf { it.from == targetKey && it.to == from }
                val transition = if (resume) checkNotNull(active) else PageChange(from, targetKey, nextMotion, expansion)
                lastExpansion = transition.card?.takeIf { it.to == targetKey }
                change = transition
                val end = if (targetKey == transition.from) 0f else 1f
                val remaining = kotlin.math.abs(end - transition.progress.value)
                val duration = when {
                    transition.card?.anchor?.playlist != null -> 310
                    transition.card != null -> 300
                    transition.motion == PageMotion.Switch -> 290
                    else -> 320
                }
                val spec = tween<Float>((duration * remaining).roundToInt(), easing = LinearEasing)
                // The first animateTo frame starts at zero while the header is positioned.
                runDesktopTransition(highRefresh, limitFrameGaps = true,
                    maxFrameNanos = when {
                        transition.card?.anchor?.playlist != null -> 22_000_000L
                        // Follow 20–50 fps displays in real time, still bounding isolated stalls.
                        transition.card != null -> 50_000_000L
                        else -> 33_333_334L
                    }) {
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

    Box(modifier.clipToBounds().then(if (cardExpansion != null) Modifier.onGloballyPositioned {
        hostOrigin = it.positionInRoot()
    } else Modifier)) {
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
            val inactive = remember(s, parentInactive) {
                derivedStateOf { parentInactive?.value == true || s.paused.value }
            }
            Box(
                Modifier.fillMaxSize()
                    .zIndex(if (k == (activeChange?.card?.to ?: targetKey)) 1f else 0f)
                    .graphicsLayer {
                        // Composite one whole page at a time. A single alpha for the layer
                        // keeps overlapping text, artwork and translucent rows together.
                        clip = true
                        alpha = when {
                            !shown -> 0f
                            activeChange == null -> entrance.value
                            else -> activeChange.opacity(isIncoming)
                        }
                        val expansion = activeChange?.card
                        val bounds = if (expansion?.to == k && expansion.anchor.playlist == null)
                            expansion.anchor.origin else null
                        if (activeChange != null && bounds != null && size.width > 0f && size.height > 0f) {
                            val fraction = PageEasing.transform(activeChange.progress.value.coerceIn(0f, 1f))
                            val reveal = if (activeChange.to == k) fraction else 1f - fraction
                            val start = 1f - reveal
                            val width = reveal + start * (bounds.width / size.width).coerceIn(.02f, 1f)
                            val height = reveal + start * (bounds.height / size.height).coerceIn(.02f, 1f)
                            transformOrigin = TransformOrigin.Center
                            scaleX = maxOf(width, height)
                            scaleY = scaleX
                            translationX = (bounds.center.x - hostOrigin.x - size.width / 2) * start
                            translationY = (bounds.center.y - hostOrigin.y - size.height / 2) * start
                            shape = com.auralis.music.windows.player.ExpansionViewport(width, height, scaleX, 16f * start)
                        } else {
                            transformOrigin = TransformOrigin.Center
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            translationY = 0f
                            shape = androidx.compose.ui.graphics.RectangleShape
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
                PageSlotBody(s.page, slotPaused, inactive, s.transitioning, s.content)
            }
        }
        if (cardExpansion != null) {
            val card = activeChange?.card
            val playlist = card?.anchor?.playlist
            val hero = playlist?.let { cardExpansion.heroBounds(it.id) }
            if (hero != null && playlist != null && card != null) {
                DisposableEffect(playlist.id) {
                    cardExpansion.movingCover = playlist.id
                    onDispose { cardExpansion.movingCover = null }
                }
                val density = LocalDensity.current
                val coverSize = with(density) { hero.width.toDp() }
                val source = card.anchor.origin
                // Only the artwork moves. Both pages keep their native glyph sizes.
                Box(Modifier.zIndex(2f).size(coverSize).graphicsLayer {
                    val amount = activeChange.shelfFraction()
                    val start = 1f - amount
                    val side = (source.width - 16.dp.toPx()).coerceAtLeast(1f)
                    val center = Offset(source.center.x, source.top + source.width / 2)
                    val position = center * start + hero.center * amount - hostOrigin
                    scaleX = (side * start + hero.width * amount) / size.width.coerceAtLeast(1f)
                    scaleY = scaleX
                    translationX = position.x - size.width / 2
                    translationY = position.y - size.height / 2
                }.clip(RoundedCornerShape(12.dp))) {
                    com.auralis.music.ui.library.PlaylistCoverArt(playlist, emptyList(), 12.dp)
                }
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
        LocalInactiveDesktopPage provides inactive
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
private val ShelfCoverEasing = CubicBezierEasing(.26f, .08f, .74f, .92f)

private data class PageCardExpansion(val from: Any, val to: Any, val anchor: CardAnchor)

private class PageChange(val from: Any, val to: Any, val motion: PageMotion, val card: PageCardExpansion? = null) {
    // The previous layers can still draw until the next composition commits.
    val progress = Animatable(0f)

    fun shelfFraction(): Float {
        val p = progress.value.coerceIn(0f, 1f)
        return ShelfCoverEasing.transform(if (to == card?.to) p else 1f - p)
    }

    fun opacity(incoming: Boolean): Float {
        if (card != null) {
            if (card.anchor.playlist != null) {
                val phase = shelfFraction()
                val playlistPage = (if (incoming) to else from) == card.to
                // Slightly overlap the eased fades so the backdrop never flashes
                // through an empty page while the cover is in flight.
                return if (playlistPage) smoothFade(phase, .22f, .84f)
                    else 1f - smoothFade(phase, .16f, .78f)
            }
            val t = PageEasing.transform(progress.value.coerceIn(0f, 1f))
            val destination = if (incoming) to else from
            return if (destination == card.to) {
                if (incoming) (t * 5f).coerceAtMost(1f) else ((1f - t) * 5f).coerceAtMost(1f)
            } else {
                // Stop replaying Home's full display list once the expanding card dominates.
                val reveal = if (incoming) 1f - t else t
                1f - smoothFade(reveal, 0f, .68f)
            }
        }
        val phase = if (incoming) (progress.value - Handoff) / (1f - Handoff)
            else 1f - progress.value / Handoff
        return PageEasing.transform(phase.coerceIn(0f, 1f))
    }

    private fun smoothFade(value: Float, start: Float, end: Float): Float {
        val fraction = ((value - start) / (end - start)).coerceIn(0f, 1f)
        return fraction * fraction * (3f - 2f * fraction)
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

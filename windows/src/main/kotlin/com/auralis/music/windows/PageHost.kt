package com.auralis.music.windows

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shows one page at a time and animates between them (see [pageTransform] for the motion).
 *
 * Why not AnimatedContent: a page change composed the whole new page in the frame the animation
 * started (Home alone is ~500ms+ to compose), so the clock jumped past most of the motion and it
 * looked like a stutter, whatever the curve. Here the new page is composed and drawn twice, nearly
 * invisible, first; the motion starts after. Fades use ModulateAlpha (no offscreen page layers).
 *
 * Pages for which [keepAlive] is true stay composed after they are left (not measured, placed or
 * drawn, and with playback visuals off), so going back to them shows them at once instead of
 * rebuilding them.
 */
@Composable
internal fun <T : Any> PageHost(
    target: T,
    motion: (from: T, to: T) -> PageMotion,
    shiftPx: Int,
    reduced: Boolean,
    modifier: Modifier = Modifier,
    keyOf: (T) -> Any = { it },
    keepAlive: (T) -> Boolean = { false },
    onChange: () -> Unit = {},
    content: @Composable (T) -> Unit
) {
    val slots = remember { LinkedHashMap<Any, PageSlot<T>>() }
    val targetKey = keyOf(target)
    // The page left last, shown while it fades out; null once the motion is over.
    var leaving by remember { mutableStateOf<Any?>(null) }
    var previous by remember { mutableStateOf<Any?>(null) }
    // Composed pages: the target, the one leaving, and every kept-alive page visited.
    var composed by remember { mutableStateOf(listOf<Any>()) }
    val first = slots.isEmpty()
    // The very first page shows at once; later ones start transparent and fade in.
    val slot = slots.getOrPut(targetKey) { PageSlot(target, if (first) 1f else 0f) }
    slot.page = target
    val currentMotion by rememberUpdatedState(motion)
    val currentKeepAlive by rememberUpdatedState(keepAlive)
    val currentOnChange by rememberUpdatedState(onChange)

    LaunchedEffect(targetKey) {
        val from = previous
        previous = targetKey
        if (from == null || from == targetKey) {
            slot.alpha.snapTo(1f); slot.offset.snapTo(0f); slot.scale.snapTo(1f)
            composed = (composed + targetKey).distinct()
            return@LaunchedEffect
        }
        currentOnChange()
        val out = slots[from]
        val m = out?.let { currentMotion(it.page, target) } ?: PageMotion.Switch
        val sign = when (m) { PageMotion.Forward -> 1f; PageMotion.Back -> -1f; PageMotion.Switch -> 0f }
        leaving = from
        // Barely visible (not 0, which skips drawing) for two frames: the new page's first, slow draw
        // happens before anything moves, without showing through the old page.
        // Switching back mid-motion to a page still on screen carries on from where it is.
        val alreadyShowing = slot.alpha.value > .3f
        if (!alreadyShowing) {
            slot.alpha.snapTo(WARM_ALPHA)
            slot.offset.snapTo(if (reduced) 0f else sign * shiftPx)
            slot.scale.snapTo(if (reduced || m != PageMotion.Switch) 1f else .98f)
            out?.let { it.offset.snapTo(0f) }
            withFrameNanos { }
            withFrameNanos { }
        }
        coroutineScope {
            if (out != null) {
                launch { out.alpha.animateTo(0f, tween(90, easing = FastOutLinearInEasing)) }
                if (!reduced && sign != 0f) launch { out.offset.animateTo(-sign * shiftPx * .3f, tween(90, easing = FastOutLinearInEasing)) }
            }
            launch { delay(90); slot.alpha.animateTo(1f, tween(210, easing = LinearOutSlowInEasing)) }
            launch { slot.offset.animateTo(0f, tween(300, easing = FastOutSlowInEasing)) }
            launch { slot.scale.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
        }
        leaving = null
        out?.let { it.offset.snapTo(0f); it.alpha.snapTo(0f) }
        // Forget pages that aren't kept alive (their saved state stays with the caller).
        val keep = slots.filter { (k, s) -> k == targetKey || currentKeepAlive(s.page) }.keys
        slots.keys.retainAll(keep)
        composed = keep.toList()
    }

    val activeVisuals = com.auralis.music.ui.player.LocalPlaybackVisualsActive.current
    Box(modifier) {
        // Until the change's effect runs, the page being left is still `previous`: keep showing it,
        // so the first frame of a change never shows neither page.
        val outgoing = leaving ?: previous?.takeIf { it != targetKey }
        val keys = (composed + listOfNotNull(outgoing)).distinct().filter { it != targetKey && it in slots } + targetKey
        for (k in keys) key(k) {
            // No `return@key` here: a non-local return inside key() compiled to an illegal method.
            val s = slots.getValue(k)
            val shown = k == targetKey || k == outgoing
            Box(
                Modifier.fillMaxSize()
                    .then(if (shown) Modifier else Modifier.layout { _, _ -> layout(0, 0) {} })
                    .graphicsLayer {
                        // ModulateAlpha: each drawing is faded directly. The default (offscreen
                        // layer) rendered the whole page, blurs and glass included, into a texture
                        // every frame of the fade. A scrim can't do it either: the panel is
                        // see-through over the aura, so a scrim tinted it and showed both pages.
                        alpha = s.alpha.value
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                        translationX = s.offset.value
                        scaleX = s.scale.value
                        scaleY = s.scale.value
                    }
            ) {
                CompositionLocalProvider(
                    com.auralis.music.ui.player.LocalPlaybackVisualsActive provides (activeVisuals && shown)
                ) { content(s.page) }
            }
        }
    }
}

/** The new page's alpha while it warms up (see PageHost): drawn, but invisible to the eye. */
private const val WARM_ALPHA = 0.002f

/**
 * One page's animation state in [PageHost]. Top level on purpose: a class local to the generic
 * composable compiled to an illegal method name ("<anonymous>") and the app crashed on start.
 */
private class PageSlot<T>(var page: T, initialAlpha: Float) {
    val alpha = Animatable(initialAlpha)
    val offset = Animatable(0f)
    val scale = Animatable(1f)
}

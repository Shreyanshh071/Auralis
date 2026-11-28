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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.background
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shows one page at a time and animates between them (see [pageTransform] for the motion).
 *
 * Why not AnimatedContent: a page change composed the whole new page in the frame the animation
 * started (Home alone is ~500ms+ to compose), so the clock jumped past most of the motion and it
 * looked like a stutter, whatever the curve. Here the new page is composed and drawn twice under
 * the old one first, and the motion starts after; the fade is a scrim, not page transparency.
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

    // The fade is a scrim of the panel's colour drawn over the pages, not page alpha: a fading page
    // made Skia render the whole page (blurs, glass, artwork) into an offscreen layer every frame,
    // which on top of the new page's first draw gave 185-400ms frames right after each change
    // (trace-frames G gaps, 2026-11-28).
    val scrim = remember { Animatable(0f) }
    // The new page is placed under the old one (which draws on an opaque backing) for two frames
    // before anything moves, so its first, slow draw happens while the screen is still.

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
        slot.alpha.snapTo(1f)
        slot.offset.snapTo(if (reduced) 0f else sign * shiftPx)
        slot.scale.snapTo(if (reduced || m != PageMotion.Switch) 1f else .98f)
        out?.let { it.offset.snapTo(0f); it.alpha.snapTo(1f) }
        withFrameNanos { }
        withFrameNanos { }
        coroutineScope {
            // Out: the old page slides a little and the scrim covers it (90ms) ...
            if (out != null && !reduced && sign != 0f) launch { out.offset.animateTo(-sign * shiftPx * .3f, tween(90, easing = FastOutLinearInEasing)) }
            launch { slot.offset.animateTo(0f, tween(300, easing = FastOutSlowInEasing)) }
            launch { slot.scale.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
            scrim.animateTo(1f, tween(90, easing = FastOutLinearInEasing))
            // ... then only the new page is shown, uncovered as it settles (210ms).
            leaving = null
            scrim.animateTo(0f, tween(210, easing = LinearOutSlowInEasing))
        }
        out?.let { it.offset.snapTo(0f) }
        // Forget pages that aren't kept alive (their saved state stays with the caller).
        val keep = slots.filter { (k, s) -> k == targetKey || currentKeepAlive(s.page) }.keys
        slots.keys.retainAll(keep)
        composed = keep.toList()
    }

    val activeVisuals = com.auralis.music.ui.player.LocalPlaybackVisualsActive.current
    val backing = androidx.compose.material3.MaterialTheme.colorScheme.surface
    Box(modifier.drawWithContent {
        drawContent()
        val a = scrim.value
        if (a > 0f) drawRect(backing, alpha = a)
    }) {
        // Until the change's effect runs, the page being left is still `previous`: keep showing it,
        // so the first frame of a change never shows neither page.
        val outgoing = leaving ?: previous?.takeIf { it != targetKey }
        // The page leaving draws on top (on an opaque backing) until it is hidden.
        val keys = (composed.filter { it != targetKey && it != outgoing && it in slots } + targetKey +
            listOfNotNull(outgoing?.takeIf { it in slots && it != targetKey }))
        for (k in keys) key(k) {
            // No `return@key` here: a non-local return inside key() compiled to an illegal method.
            val s = slots.getValue(k)
            val isOutgoing = k == outgoing && k != targetKey
            val shown = k == targetKey || isOutgoing
            Box(
                Modifier.fillMaxSize()
                    .then(if (shown) Modifier else Modifier.layout { _, _ -> layout(0, 0) {} })
                    .graphicsLayer {
                        translationX = s.offset.value
                        scaleX = s.scale.value
                        scaleY = s.scale.value
                    }
                    .then(if (isOutgoing) Modifier.background(backing) else Modifier)
            ) {
                CompositionLocalProvider(
                    com.auralis.music.ui.player.LocalPlaybackVisualsActive provides (activeVisuals && shown)
                ) { content(s.page) }
            }
        }
    }
}

/**
 * One page's animation state in [PageHost]. Top level on purpose: a class local to the generic
 * composable compiled to an illegal method name ("<anonymous>") and the app crashed on start.
 */
private class PageSlot<T>(var page: T, initialAlpha: Float) {
    val alpha = Animatable(initialAlpha)
    val offset = Animatable(0f)
    val scale = Animatable(1f)
}

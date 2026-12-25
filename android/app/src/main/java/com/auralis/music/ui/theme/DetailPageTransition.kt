package com.auralis.music.ui.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut

internal const val DetailPageDurationMillis = 300
internal const val DetailArtworkDurationMillis = 340

/** Move only the covering page. The page underneath keeps its layout and scroll position. */
internal fun <S> AnimatedContentTransitionScope<S>.detailPageTransition(
    isBack: Boolean,
    reducedMotion: Boolean,
    motion: InterfaceMotion,
    hasArtworkOpening: Boolean = false
): ContentTransform = when {
    reducedMotion -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    isBack -> ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = if (hasArtworkOpening) {
            fadeOut(tween(motion.duration(DetailArtworkDurationMillis), easing = FastOutSlowInEasing))
        } else {
            fadeOut(motion.fade) + scaleOut(motion.travel(.0005f), targetScale = .955f)
        },
        targetContentZIndex = -1f,
        sizeTransform = null
    )
    hasArtworkOpening -> ContentTransform(
        targetContentEnter = fadeIn(tween(motion.duration(DetailArtworkDurationMillis), easing = FastOutSlowInEasing)),
        initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
        targetContentZIndex = 1f,
        sizeTransform = null
    )
    else -> ContentTransform(
        targetContentEnter = fadeIn(motion.fade) +
            scaleIn(motion.travel(.0005f), initialScale = .955f),
        initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
        targetContentZIndex = 1f,
        sizeTransform = null
    )
}

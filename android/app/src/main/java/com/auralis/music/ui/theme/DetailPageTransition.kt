package com.auralis.music.ui.theme

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

/** Move only the covering page. The page underneath keeps its layout and scroll position. */
internal fun <S> AnimatedContentTransitionScope<S>.detailPageTransition(
    isBack: Boolean,
    reducedMotion: Boolean
): ContentTransform = when {
    reducedMotion -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    isBack -> ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 12 } +
            fadeOut(tween(220, easing = FastOutSlowInEasing)),
        targetContentZIndex = -1f,
        sizeTransform = null
    )
    else -> ContentTransform(
        targetContentEnter = slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 12 } +
            fadeIn(tween(260, easing = FastOutSlowInEasing)),
        initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
        targetContentZIndex = 1f,
        sizeTransform = null
    )
}

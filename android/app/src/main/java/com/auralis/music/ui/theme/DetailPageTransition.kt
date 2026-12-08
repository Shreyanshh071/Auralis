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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.graphics.TransformOrigin

internal const val DetailArtworkDurationMillis = 340

/** Move only the covering page. The page underneath keeps its layout and scroll position. */
internal fun <S> AnimatedContentTransitionScope<S>.detailPageTransition(
    isBack: Boolean,
    reducedMotion: Boolean,
    hasArtworkOpening: Boolean = false
): ContentTransform = when {
    reducedMotion -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    isBack -> ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it / 12 } +
            fadeOut(tween(220, easing = FastOutSlowInEasing)),
        targetContentZIndex = -1f,
        sizeTransform = null
    )
    hasArtworkOpening -> ContentTransform(
        targetContentEnter = fadeIn(tween(DetailArtworkDurationMillis, easing = FastOutSlowInEasing)),
        initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
        targetContentZIndex = 1f,
        sizeTransform = null
    )
    else -> ContentTransform(
        targetContentEnter = slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 6 } +
            scaleIn(
                initialScale = .96f,
                transformOrigin = TransformOrigin(.5f, 0f),
                animationSpec = tween(320, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(290, easing = FastOutSlowInEasing)),
        initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
        targetContentZIndex = 1f,
        sizeTransform = null
    )
}

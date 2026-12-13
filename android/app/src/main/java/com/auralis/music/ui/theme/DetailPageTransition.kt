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
    hasArtworkOpening: Boolean = false
): ContentTransform = when {
    reducedMotion -> ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    isBack -> ContentTransform(
        targetContentEnter = EnterTransition.None,
        initialContentExit = fadeOut(tween(DetailArtworkDurationMillis, easing = FastOutSlowInEasing)) +
            if (hasArtworkOpening) ExitTransition.None else scaleOut(tween(DetailArtworkDurationMillis), targetScale = .90f),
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
        targetContentEnter = fadeIn(tween(DetailArtworkDurationMillis)) +
            scaleIn(tween(DetailArtworkDurationMillis), initialScale = .90f),
        initialContentExit = ExitTransition.KeepUntilTransitionsFinished,
        targetContentZIndex = 1f,
        sizeTransform = null
    )
}

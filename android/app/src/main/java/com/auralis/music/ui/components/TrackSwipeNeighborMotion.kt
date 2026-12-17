package com.auralis.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.auralis.music.ui.theme.LocalReducedMotion
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

internal val LocalTrackSwipeNeighborMotion = staticCompositionLocalOf<TrackSwipeNeighborMotion?> { null }

@Composable
internal fun ProvideTrackSwipeNeighborMotion(listId: String, content: @Composable () -> Unit) {
    val motion = rememberTrackSwipeNeighborMotion(listId).takeUnless { LocalReducedMotion.current }
    CompositionLocalProvider(LocalTrackSwipeNeighborMotion provides motion, content = content)
}

@Composable
internal fun rememberTrackSwipeNeighborMotion(albumId: String): TrackSwipeNeighborMotion {
    val motion = remember(albumId) { TrackSwipeNeighborMotion() }
    LaunchedEffect(motion) { motion.animateNeighbors() }
    return motion
}

/** One spring per distance from the dragged row. Neighboring rows only translate visually. */
internal class TrackSwipeNeighborMotion {
    private data class Pull(val row: Int, val distance: Float = 0f, val released: Boolean = false)

    private var owner: Any? = null
    private var pull by mutableStateOf(Pull(row = -1, released = true))
    private var settlingPull by mutableStateOf<Pull?>(null)
    private val adjacent = Animatable(0f)
    private val second = Animatable(0f)

    fun start(owner: Any, row: Int) {
        this.owner = owner
        pull = Pull(row)
    }

    fun pull(owner: Any, offset: Float, rowWidth: Int) {
        if (this.owner !== owner || rowWidth <= 0) return
        // Resistance increases smoothly with travel and scales with the available width.
        val distance = offset / (1f + abs(offset) / (rowWidth * .5f))
        pull = pull.copy(distance = distance)
    }

    fun release(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        pull = pull.copy(released = true)
    }

    fun translationFor(row: Int): Float {
        val current = pull
        if (current.row < 0) return 0f
        return when (abs(row - current.row)) {
            1 -> if (settlingPull === current) adjacent.value else current.distance * .40f
            2 -> if (settlingPull === current) second.value else current.distance * .17f
            else -> 0f
        }
    }

    suspend fun animateNeighbors() {
        snapshotFlow { pull.takeIf { it.released && it.distance != 0f } }.collectLatest { target ->
            if (target == null) return@collectLatest
            adjacent.snapTo(target.distance * .40f)
            second.snapTo(target.distance * .17f)
            settlingPull = target
            coroutineScope {
                launch { adjacent.animateTo(0f, spring(.42f, stiffness = 320f)) }
                launch { second.animateTo(0f, spring(.42f, stiffness = 210f)) }
            }
        }
    }
}

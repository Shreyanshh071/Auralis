package com.auralis.music.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.auralis.music.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/** The parent refresh gesture owns the top edge on pages that support refreshing. */
internal val LocalRefreshPull = staticCompositionLocalOf<(() -> Float)?> { null }

/** Translate only scrolling content at its bounds, then return it with a damped spring. */
@Composable
internal fun Modifier.rubberBandOverscroll(
    state: ScrollableState,
    enabled: Boolean = true
): Modifier {
    if (!enabled || LocalReducedMotion.current) return this
    val refreshPull = LocalRefreshPull.current
    val maxOffset = with(LocalDensity.current) { 76.dp.toPx() }
    val scope = rememberCoroutineScope()
    val offset = remember(state) { mutableFloatStateOf(0f) }
    val connection = remember(state, maxOffset, refreshPull) {
        object : NestedScrollConnection {
            private var settling: Job? = null

            fun release() {
                if (offset.floatValue == 0f || settling?.isActive == true) return
                settling = scope.launch {
                    animate(
                        initialValue = offset.floatValue,
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                    ) { value, _ -> offset.floatValue = value }
                    offset.floatValue = 0f
                }
            }

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                settling?.cancel()
                val current = offset.floatValue
                if (current == 0f || current * available.y >= 0f) return Offset.Zero
                val consumed = available.y.sign * minOf(abs(available.y), abs(current) * 2f)
                offset.floatValue = current + consumed / 2f
                return Offset(0f, consumed)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
                if (!state.canScrollForward && !state.canScrollBackward) return Offset.Zero
                val atStart = available.y > 0f && !state.canScrollBackward
                val atEnd = available.y < 0f && !state.canScrollForward
                if ((!atStart && !atEnd) || (atStart && refreshPull != null)) return Offset.Zero
                settling?.cancel()
                val resistance = (1f - abs(offset.floatValue) / maxOffset).coerceIn(0f, 1f)
                offset.floatValue = (offset.floatValue + available.y * .5f * resistance * resistance)
                    .coerceIn(-maxOffset, maxOffset)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                release()
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                release()
                return Velocity.Zero
            }
        }
    }
    // Also settle after a cancelled drag or when scrolling stops without a fling.
    LaunchedEffect(state, connection) {
        snapshotFlow { state.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) connection.release()
        }
    }
    return this.nestedScroll(connection).clipToBounds().graphicsLayer {
        val refreshingOffset = if (refreshPull != null && state.canScrollForward && !state.canScrollBackward) {
            maxOffset * .65f * refreshPull().coerceIn(0f, 1f)
        } else 0f
        translationY = offset.floatValue + refreshingOffset
    }
}

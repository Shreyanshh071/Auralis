package com.auralis.music.ui.player

import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf

/** False for minimized windows and content covered by an opaque player.
 * Keep playback and UI state alive without running invisible visual clocks or decoders.
 */
val LocalPlaybackVisualsActive = compositionLocalOf { true }

/**
 * Transient pause flag read inside visual clock coroutines (`snapshotFlow`) rather than composition,
 * so pausing background effects during page switches or modals triggers zero recompositions.
 */
val LocalTransientVisualsPaused = staticCompositionLocalOf<State<Boolean>> {
    mutableStateOf(false)
}

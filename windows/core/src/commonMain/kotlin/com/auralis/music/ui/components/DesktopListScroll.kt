package com.auralis.music.ui.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Desktop supplies its AWT-aware wheel handling to shared list screens. */
val LocalDesktopListScroll = staticCompositionLocalOf<@Composable (ScrollableState) -> Modifier> { { Modifier } }

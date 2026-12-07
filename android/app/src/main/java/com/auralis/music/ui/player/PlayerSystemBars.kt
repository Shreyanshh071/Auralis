package com.auralis.music.ui.player

import android.view.Window
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

// Keep controls and sheet travel anchored when Android temporarily reveals a hidden bar.
@OptIn(ExperimentalLayoutApi::class)
internal val playerStatusBarInsets: WindowInsets
    @Composable get() = WindowInsets.statusBarsIgnoringVisibility

@OptIn(ExperimentalLayoutApi::class)
internal val playerNavigationBarInsets: WindowInsets
    @Composable get() = WindowInsets.navigationBarsIgnoringVisibility

@Composable
internal fun PlayerSystemBars(window: Window?, hideStatusBar: Boolean, hideNavigationBar: Boolean) {
    val statusBar = if (hideStatusBar) WindowInsetsCompat.Type.statusBars() else 0
    val navigationBar = if (hideNavigationBar) WindowInsetsCompat.Type.navigationBars() else 0
    val hiddenBars = statusBar or navigationBar
    if (window == null || hiddenBars == 0) return

    val view = LocalView.current
    DisposableEffect(window, view, hiddenBars) {
        val controller = WindowCompat.getInsetsController(window, view)
        val previousBehavior = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(hiddenBars)
        onDispose {
            controller.show(hiddenBars)
            controller.systemBarsBehavior = previousBehavior
        }
    }
}

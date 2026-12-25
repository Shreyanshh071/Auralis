package com.auralis.music.windows

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import java.awt.Rectangle
import androidx.compose.ui.awt.ComposeWindow
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser

/** Window geometry saved before entering borderless fullscreen (Compose fallback). */
internal data class WindowGeometry(
    val placement: WindowPlacement,
    val position: WindowPosition,
    val size: DpSize
) {
    fun restore(state: WindowState) {
        state.placement = WindowPlacement.Floating
        state.position = position
        state.size = size
        state.placement = placement
    }
}

// Both rectangles are in physical screen coordinates, including on secondary monitors.
private fun setFullscreenBounds(hwnd: HWND, rect: WinDef.RECT) {
    val current = WinDef.RECT()
    if (User32.INSTANCE.GetWindowRect(hwnd, current) &&
        current.left == rect.left && current.top == rect.top &&
        current.right == rect.right && current.bottom == rect.bottom
    ) return
    check(User32.INSTANCE.SetWindowPos(hwnd, null, rect.left, rect.top,
        rect.right - rect.left, rect.bottom - rect.top,
        WinUser.SWP_NOZORDER or WinUser.SWP_NOACTIVATE))
}

internal class FullscreenRestore(private val bounds: WinDef.RECT?, private val geometry: WindowGeometry) {
    fun restore(window: java.awt.Window?, state: WindowState) {
        val savedBounds = bounds
        if (savedBounds != null && window is ComposeWindow && runCatching {
                setFullscreenBounds(HWND(Pointer(window.windowHandle)), savedBounds)
            }.isSuccess) return
        geometry.restore(state)
    }
}

/** Resize the existing HWND without triggering a restore/maximize cycle in the shell. */
internal fun WindowState.enterBorderlessFullscreen(window: java.awt.Window?, bounds: Rectangle): FullscreenRestore {
    val geometry = WindowGeometry(placement, position, size)
    val handle = if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) {
        (window as? ComposeWindow)?.windowHandle
    } else null
    val native = handle?.let { h ->
        runCatching {
            val user32 = User32.INSTANCE
            val hwnd = HWND(Pointer(h))
            val saved = WinDef.RECT()
            check(user32.GetWindowRect(hwnd, saved))
            val monitor = WinUser.MONITORINFO()
            check(user32.GetMonitorInfo(user32.MonitorFromWindow(hwnd, WinUser.MONITOR_DEFAULTTONEAREST), monitor).booleanValue())
            setFullscreenBounds(hwnd, monitor.rcMonitor)
            saved
        }.onFailure { com.auralis.music.util.Log.w("AuralisWindow", "Native fullscreen failed: ${it.message}") }.getOrNull()
    }
    if (native == null) {
        // AWT exclusive fullscreen can iconify on activation loss to capture overlays.
        placement = WindowPlacement.Floating
        position = WindowPosition.Absolute(bounds.x.dp, bounds.y.dp)
        size = DpSize(bounds.width.dp, bounds.height.dp)
    }
    return FullscreenRestore(native, geometry)
}

/**
 * Handles macOS window placement transitions for player and immersive fullscreen.
 *
 * On macOS, decorated windows (`undecorated = false`) with traffic lights must not be
 * forced into [WindowPlacement.Floating] when entering player fullscreen, because setting
 * [WindowPlacement.Floating] on an already maximized window unmaximizes it and causes it
 * to shrink down to its restored floating bounds.
 *
 * - When entering player fullscreen:
 *   - If currently [WindowPlacement.Maximized] or [WindowPlacement.Fullscreen], retain it and record it.
 *   - If currently [WindowPlacement.Floating], record [WindowPlacement.Floating] and expand to [WindowPlacement.Maximized].
 * - When exiting player fullscreen:
 *   - Restore to [WindowPlacement.Floating] if the window was previously floating.
 *   - Keep [WindowPlacement.Maximized] or [WindowPlacement.Fullscreen] if the window was already in that state.
 */
internal fun applyMacPlayerFullscreen(
    enabled: Boolean,
    currentPlacement: WindowPlacement,
    savedPlacement: WindowPlacement?,
    onSetPlacement: (WindowPlacement) -> Unit
): WindowPlacement? {
    return if (enabled) {
        val prev = currentPlacement
        if (currentPlacement != WindowPlacement.Maximized && currentPlacement != WindowPlacement.Fullscreen) {
            onSetPlacement(WindowPlacement.Maximized)
        }
        prev
    } else {
        savedPlacement?.let { prev ->
            if (prev != WindowPlacement.Maximized && prev != WindowPlacement.Fullscreen) {
                onSetPlacement(prev)
            }
        }
        null
    }
}

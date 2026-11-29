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

/**
 * How to leave borderless fullscreen: the window's exact Win32 placement from before (maximized or not,
 * plus its restore rectangle), or the Compose geometry if the native call failed.
 */
internal class FullscreenRestore(private val native: WinUser.WINDOWPLACEMENT?, private val geometry: WindowGeometry) {
    fun restore(window: java.awt.Window?, state: WindowState) {
        val handle = (window as? ComposeWindow)?.windowHandle
        if (native != null && handle != null && runCatching {
                check(User32.INSTANCE.SetWindowPlacement(HWND(Pointer(handle)), native).booleanValue())
            }.isSuccess) return
        geometry.restore(state)
    }
}

/**
 * Covers the window's monitor without a frame. On Windows this is one SetWindowPlacement call: done
 * through Compose (placement = Floating, then position and size), a maximized window's un-maximize
 * landed after the new bounds and left it at its small restore rectangle (screen recording 2026-11-29).
 */
internal fun WindowState.enterBorderlessFullscreen(window: java.awt.Window?, bounds: Rectangle): FullscreenRestore {
    val geometry = WindowGeometry(placement, position, size)
    val handle = (window as? ComposeWindow)?.windowHandle
    val native = handle?.let { h ->
        runCatching {
            val user32 = User32.INSTANCE
            val hwnd = HWND(Pointer(h))
            val saved = WinUser.WINDOWPLACEMENT()
            check(user32.GetWindowPlacement(hwnd, saved).booleanValue())
            val monitor = WinUser.MONITORINFO()
            check(user32.GetMonitorInfo(user32.MonitorFromWindow(hwnd, WinUser.MONITOR_DEFAULTTONEAREST), monitor).booleanValue())
            // rcNormalPosition is in workspace coordinates: relative to the primary monitor's work area.
            val primary = WinUser.MONITORINFO()
            check(user32.GetMonitorInfo(user32.MonitorFromPoint(WinDef.POINT.ByValue(0, 0), WinUser.MONITOR_DEFAULTTOPRIMARY), primary).booleanValue())
            val dx = primary.rcWork.left - primary.rcMonitor.left
            val dy = primary.rcWork.top - primary.rcMonitor.top
            val target = WinUser.WINDOWPLACEMENT()
            target.flags = 0
            target.showCmd = 4 // SW_SHOWNOACTIVATE: an idle-started immersive never takes focus
            target.ptMinPosition = saved.ptMinPosition
            target.ptMaxPosition = saved.ptMaxPosition
            target.rcNormalPosition = WinDef.RECT().apply {
                left = monitor.rcMonitor.left - dx
                top = monitor.rcMonitor.top - dy
                right = monitor.rcMonitor.right - dx
                bottom = monitor.rcMonitor.bottom - dy
            }
            check(user32.SetWindowPlacement(hwnd, target).booleanValue())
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

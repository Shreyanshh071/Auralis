package com.auralis.music.windows.media

import androidx.compose.runtime.mutableStateOf
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.RECT

/**
 * Whether the main window is fully hidden behind the foreground window (Windows), checked once a
 * second. Measured 2026-11-28: open but idle and paused behind other windows, the app still drew
 * ~40 frames a second, mostly the artwork auras' slow drift. Nobody sees a covered window, so the
 * auras stop while it is covered and carry on from the same point when it isn't. Only the auras use
 * this: Canvas videos keep playing, since stopping them would restart them on every Alt-Tab.
 */
internal object WindowOcclusion {
    val covered = mutableStateOf(false)

    private const val GW_HWNDNEXT = 2
    private const val DWMWA_EXTENDED_FRAME_BOUNDS = 9
    private const val DWMWA_CLOAKED = 14

    /** True when the foreground window (another app's) is above [handle] and covers all of it. */
    fun isCovered(handle: Long): Boolean = runCatching {
        val user32 = User32.INSTANCE
        val own = HWND(Pointer(handle))
        val fg = user32.GetForegroundWindow() ?: return false
        if (Pointer.nativeValue(fg.pointer) == handle) return false
        if (!user32.IsWindowVisible(fg) || iconic(fg) || iconic(own) || cloaked(fg)) return false
        val fgRect = bounds(fg) ?: return false
        val ownRect = bounds(own) ?: return false
        if (fgRect.left > ownRect.left || fgRect.top > ownRect.top || fgRect.right < ownRect.right || fgRect.bottom < ownRect.bottom) return false
        // Above us in z-order? (The desktop is the foreground after clicking it, but lies below.)
        val below = com.sun.jna.platform.win32.WinDef.DWORD(GW_HWNDNEXT.toLong())
        var next = user32.GetWindow(fg, below)
        var steps = 0
        while (next != null && steps++ < 4000) {
            if (Pointer.nativeValue(next.pointer) == handle) return true
            next = user32.GetWindow(next, below)
        }
        false
    }.getOrDefault(false)

    private fun iconic(hwnd: HWND): Boolean =
        NativeLibrary.getInstance("user32").getFunction("IsIconic").invokeInt(arrayOf(hwnd)) != 0

    private fun cloaked(hwnd: HWND): Boolean = runCatching {
        val value = Memory(4).apply { setInt(0, 0) }
        NativeLibrary.getInstance("dwmapi").getFunction("DwmGetWindowAttribute")
            .invokeInt(arrayOf(hwnd, DWMWA_CLOAKED, value, 4)) == 0 && value.getInt(0) != 0
    }.getOrDefault(false)

    /** The visible frame (without the invisible resize borders), or the window rectangle. */
    private fun bounds(hwnd: HWND): RECT? {
        val rect = RECT()
        val ok = runCatching {
            NativeLibrary.getInstance("dwmapi").getFunction("DwmGetWindowAttribute")
                .invokeInt(arrayOf(hwnd, DWMWA_EXTENDED_FRAME_BOUNDS, rect.pointer, rect.size())) == 0
        }.getOrDefault(false)
        if (ok) { rect.read(); return rect }
        return if (User32.INSTANCE.GetWindowRect(hwnd, rect)) rect else null
    }
}

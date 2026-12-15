package com.auralis.music.windows

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.type
import com.auralis.music.ui.components.DesktopModalInput
import java.awt.event.KeyEvent.VK_COMMA
import java.awt.event.KeyEvent.VK_DOWN
import java.awt.event.KeyEvent.VK_ESCAPE
import java.awt.event.KeyEvent.VK_F
import java.awt.event.KeyEvent.VK_I
import java.awt.event.KeyEvent.VK_K
import java.awt.event.KeyEvent.VK_L
import java.awt.event.KeyEvent.VK_LEFT
import java.awt.event.KeyEvent.VK_M
import java.awt.event.KeyEvent.VK_P
import java.awt.event.KeyEvent.VK_Q
import java.awt.event.KeyEvent.VK_RIGHT
import java.awt.event.KeyEvent.VK_SPACE
import java.awt.event.KeyEvent.VK_U
import java.awt.event.KeyEvent.VK_UP
import java.awt.event.KeyEvent.VK_W

/** What the keyboard shortcuts can do. */
interface ShortcutActions {
    fun togglePlayPause()
    fun next()
    fun previous()
    fun seekBy(deltaMs: Long)
    fun volumeBy(delta: Float)
    fun toggleMute()
    fun focusSearch()
    fun togglePlayer()
    fun showLyrics()
    fun showQueue()
    /** Closes the player, otherwise goes back through local pages and navigation history. */
    fun closePlayer(): Boolean
    fun openSettings() {}
    fun closeWindow() {}
    fun minimizeWindow() {}
    fun openImmersive() {}
    fun toggleLockScreenPreview() {}
}

/**
 * Desktop keyboard shortcuts, checked before the focused control sees the key. Keys that
 * also edit text (Space, arrows, Ctrl/Cmd+arrows, K, M) only act when no text field has focus, so
 * typing and moving through a search is never interrupted.
 *
 * Modifiers adapt to the OS: Command (⌘) on macOS, Control (Ctrl) on Windows.
 *
 * | Keys | Action |
 * |---|---|
 * | Space / K | Play / pause |
 * | Ctrl+→ / ⌘→ / Ctrl+← / ⌘← | Next / previous song |
 * | → / ← | Forward / back 5 s (Shift: 15 s) |
 * | Ctrl+↑ / ⌘↑ / Ctrl+↓ / ⌘↓ | Volume up / down |
 * | M | Mute / unmute |
 * | Ctrl+F / ⌘F or Ctrl+K / ⌘K | Search |
 * | ⌘, | Settings (macOS) |
 * | ⌘W / ⌘M | Close window to tray / Minimize (macOS) |
 * | Ctrl+P / ⌘P | Open / close the player |
 * | Ctrl+L / ⌘L | Player with lyrics |
 * | ⌘⇧L | Preview Lock Screen overlay (macOS) |
 * | Ctrl+Q / ⌘U | Player with queue |
 * | I | Immersive mode |
 * | Esc | Close the player, otherwise return to the previous page |
 */
fun handleShortcut(event: KeyEvent, typing: Boolean, actions: ShortcutActions): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
    val cmdOrCtrl = if (isMac) event.isMetaPressed || event.isCtrlPressed else event.isCtrlPressed
    // Compare key codes, not keys: an arrow on the number pad (Num Lock off) is a different Key
    // from the main arrow key but the same key code, and both should work.
    val code = runCatching { event.key.nativeKeyCode }.getOrDefault(0)

    // Work everywhere, even in the search field.
    if (cmdOrCtrl) {
        when (code) {
            VK_UP -> { actions.volumeBy(0.05f); return true }
            VK_DOWN -> { actions.volumeBy(-0.05f); return true }
            VK_F, VK_K -> { actions.focusSearch(); return true }
            VK_COMMA -> { actions.openSettings(); return true }
            VK_P -> { actions.togglePlayer(); return true }
            VK_L -> {
                if (event.isShiftPressed) actions.toggleLockScreenPreview() else actions.showLyrics()
                return true
            }
            else -> {}
        }
    }

    // macOS window management shortcuts: ⌘W (close window) and ⌘M (minimize)
    if (isMac && event.isMetaPressed) {
        when (code) {
            VK_W -> { actions.closeWindow(); return true }
            VK_M -> { actions.minimizeWindow(); return true }
            VK_U -> { actions.showQueue(); return true }
            else -> {}
        }
    }

    // Windows queue shortcut (Ctrl+Q), or Ctrl+Q on Mac
    if ((!isMac && event.isCtrlPressed && code == VK_Q) || (isMac && event.isCtrlPressed && !event.isMetaPressed && code == VK_Q)) {
        actions.showQueue()
        return true
    }

    if ((code == VK_ESCAPE || event.key == Key.Escape) && actions.closePlayer()) return true
    if (typing) return false

    if (cmdOrCtrl) {
        when (code) {
            VK_RIGHT -> actions.next()
            VK_LEFT -> actions.previous()
            else -> return false
        }
        return true
    }
    val step = if (event.isShiftPressed) 15_000L else 5_000L
    when (code) {
        VK_SPACE, VK_K -> actions.togglePlayPause()
        VK_RIGHT -> actions.seekBy(step)
        VK_LEFT -> actions.seekBy(-step)
        VK_M -> actions.toggleMute()
        VK_I -> actions.openImmersive()
        else -> return false
    }
    return true
}

/** Window preview runs before Compose sends the event to the focused popup or text field. */
internal class WindowShortcutRouter {
    private val window = Any()
    private val pressedKeys = mutableMapOf<Key, Any>()

    fun preview(event: KeyEvent, handleWindowShortcut: (KeyEvent) -> Boolean): Boolean {
        val layer = DesktopModalInput.top ?: window
        val firstLayer = when (event.type) {
            KeyEventType.KeyDown -> pressedKeys.getOrPut(event.key) { layer }
            KeyEventType.KeyUp -> pressedKeys.remove(event.key)
            else -> null
        }
        // A held key and its release belong to the surface that received the original press.
        if (firstLayer != null && firstLayer !== layer) return true
        return layer === window && handleWindowShortcut(event)
    }

    fun clearPressedKeys() = pressedKeys.clear()
}

/** Player collapse does not consume a page-history entry. Local back handlers then precede the root. */
internal fun handleEscapeBack(playerOpen: Boolean, closePlayer: () -> Unit): Boolean {
    if (playerOpen) {
        closePlayer()
        return true
    }
    return com.auralis.music.ui.components.DesktopBackDispatcher.back()
}

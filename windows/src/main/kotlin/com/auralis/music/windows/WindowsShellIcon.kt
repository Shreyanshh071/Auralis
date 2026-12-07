package com.auralis.music.windows

import com.auralis.music.util.Log
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary

private const val SHCNE_UPDATEITEM = 0x00002000
private const val SHCNF_PATHW = 0x0005

private interface IconShell : StdCallLibrary {
    fun SHChangeNotify(eventId: Int, flags: Int, item: WString, reserved: Pointer?)
}

/** Ask Explorer to reload the packaged launcher icon after the app starts. */
internal fun refreshPackagedWindowsIcon() {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return
    val executable = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() } ?: return
    runCatching {
        val shell = Native.load("shell32", IconShell::class.java)
        shell.SHChangeNotify(SHCNE_UPDATEITEM, SHCNF_PATHW, WString(executable), null)
    }.onFailure { Log.w("WindowsShellIcon", "Could not refresh the Windows launcher icon: " + it.message) }
}

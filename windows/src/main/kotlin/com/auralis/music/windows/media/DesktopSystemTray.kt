package com.auralis.music.windows.media

import com.auralis.music.domain.model.Track
import com.auralis.music.desktop.playback.DesktopPlaybackController.RepeatMode
import com.auralis.music.util.Log
import java.awt.*
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Keeps the tray and playback controls available while the main window is hidden. */
internal class DesktopSystemTray(
    private val onOpen: () -> Unit,
    private val onQuit: () -> Unit,
    private val pointerLocation: () -> Point? = { MouseInfo.getPointerInfo()?.location },
    private val onRestart: () -> Unit = {},
    private val onHide: (() -> Unit)? = null,
    private val playback: TrayPlayback? = null
) : AutoCloseable {
    private var icon: TrayIcon? = null
    private var menu: DesktopTrayMenu? = null
    private var updateNativeMenu: ((TrayTrackState) -> Unit)? = null
    val available get() = icon != null
    fun install() {
        check(EventQueue.isDispatchThread())
        if (available) return
        if (!SystemTray.isSupported()) return
        val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        runCatching {
            if (isMac) {
                System.setProperty("apple.awt.enableTemplateImages", "true")
            }
            val image = (if (isMac) macTrayImage() else trayImage()) ?: return
            if (isMac) {
                // macOS: native Cocoa NSMenu via AWT PopupMenu for genuine macOS glass, typography, and styling
                val popup = PopupMenu().apply {
                    playback?.let { addPlaybackItems(it) }
                    val openItem = MenuItem("Open Auralis").apply {
                        addActionListener { onOpen() }
                    }
                    val quitItem = MenuItem("Quit Auralis").apply {
                        addActionListener { onQuit() }
                    }
                    add(openItem)
                    onHide?.let { hide -> add(MenuItem("Hide to tray").apply { addActionListener { hide() } }) }
                    add(MenuItem("Restart Auralis").apply { addActionListener { onRestart() } })
                    addSeparator()
                    add(quitItem)
                }
                val tray = TrayIcon(image, "Auralis", popup).apply {
                    isImageAutoSize = false
                }
                SystemTray.getSystemTray().add(tray)
                icon = tray
                Log.i("AuralisTray", "macOS native status menu installed")
            } else {
                val popup = DesktopTrayMenu(onOpen, onQuit, onRestart, onHide, playback)
                menu = popup
                fun showMenu(e: MouseEvent) {
                    if (!e.isPopupTrigger) return
                    // Windows tray events use physical pixels. MouseInfo supplies AWT's logical
                    // screen coordinates, matching JWindow even at 125/150% or mixed monitor DPI.
                    popup.showAt(pointerLocation() ?: e.locationOnScreen)
                }
                val tray = TrayIcon(image, "Auralis").apply {
                    // The multi-resolution tile supplies each tray size; AWT's own resize blurs it.
                    isImageAutoSize = false
                    addActionListener { popup.dismiss(); onOpen() }
                    addMouseListener(object : MouseAdapter() {
                        override fun mousePressed(e: MouseEvent) = showMenu(e)
                        override fun mouseReleased(e: MouseEvent) = showMenu(e)
                    })
                }
                SystemTray.getSystemTray().add(tray)
                icon = tray
                Log.i("AuralisTray", "Windows tray installed")
            }
        }.onFailure {
            menu?.close()
            menu = null
            Log.w("AuralisTray", "Tray unavailable: ${it.message}")
        }
    }

    private fun PopupMenu.addPlaybackItems(player: TrayPlayback) {
        var state = TrayTrackState()
        fun item(label: String, action: () -> Unit) = MenuItem(label).apply {
            addActionListener { action() }
            add(this)
        }
        val title = MenuItem("Nothing playing").apply { isEnabled = false; add(this) }
        val play = item("Play", player::playPause)
        val previous = item("Previous track", player::previous)
        val next = item("Next track", player::next)
        val shuffle = item("Shuffle", player::shuffle)
        val repeat = item("Repeat", player::repeat)
        val mute = item("Mute", player::mute)
        val like = item("Like") { state.track?.let(player::like) }
        val playlists = Menu("Add to playlist").also { add(it) }
        addSeparator()
        updateNativeMenu = { latest ->
            if (latest.playlists != state.playlists) {
                playlists.removeAll()
                latest.playlists.forEach { target ->
                    playlists.add(MenuItem(target.title).apply {
                        addActionListener { state.track?.let { player.addToPlaylist(it, target) } }
                    })
                }
            }
            state = latest
            val hasTrack = state.track != null
            title.label = formatNativeTrayTitle(state.track?.title)
            play.label = if (state.playing) "Pause" else "Play"
            play.isEnabled = hasTrack
            previous.isEnabled = hasTrack
            next.isEnabled = state.canGoNext
            shuffle.label = if (state.shuffled) "Turn shuffle off" else "Turn shuffle on"
            shuffle.isEnabled = hasTrack && !state.inRoom
            repeat.label = when (state.repeat) {
                RepeatMode.ALL -> "Repeat all"
                RepeatMode.ONE -> "Repeat one"
                RepeatMode.OFF -> "Repeat off"
            }
            repeat.isEnabled = hasTrack && !state.inRoom
            mute.label = if (state.muted) "Unmute" else "Mute"
            like.label = if (state.liked) "Unlike" else "Like"
            like.isEnabled = hasTrack
            playlists.isEnabled = hasTrack && state.playlists.isNotEmpty()
        }
        updateNativeMenu?.invoke(state)
    }

    suspend fun observePlayback() = coroutineScope {
        val player = playback ?: return@coroutineScope
        var state = TrayTrackState()
        var artwork: BufferedImage? = null
        var artworkJob: Job? = null
        player.state.collect { latest ->
            val lastTrack = state.track
            state = latest
            updateNativeMenu?.invoke(state)
            val panel = menu?.content?.player ?: return@collect
            if (lastTrack?.id != state.track?.id || lastTrack?.thumbnail != state.track?.thumbnail) {
                artworkJob?.cancel()
                artwork = null
                artworkJob = latest.track?.let { track ->
                    launch {
                        artwork = try { trayArtwork(track) } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            Log.w("AuralisTray", "Could not load artwork: ${error.javaClass.simpleName}")
                            null
                        }
                        panel.update(state, artwork)
                    }
                }
            }
            panel.update(state, artwork)
        }
    }
    /**
     * macOS menu bar template icons (all-white monochrome glyph on transparent background).
     * Automatically adapts to light/dark themes and selection highlights via apple.awt.enableTemplateImages.
     */
    private fun macTrayImage(): Image? {
        val tiles = listOf(16, 18, 20, 24, 32, 36, 40, 48).mapNotNull { size ->
            javaClass.classLoader.getResourceAsStream("app-icon/tray_mac_$size.png")?.use(ImageIO::read)
        }
        if (tiles.isEmpty()) return trayImage()
        val base = SystemTray.getSystemTray().trayIconSize.width.takeIf { it > 0 } ?: 20
        return java.awt.image.BaseMultiResolutionImage(tiles.indexOfFirst { it.width >= base }.coerceAtLeast(0), *tiles.toTypedArray())
    }

    /**
     * The Auralis tile drawn for each tray size, with the knot smaller than in the taskbar tiles
     * (more brown around it), rather than AWT's blurry shrink of the 256px logo.
     */
    private fun trayImage(): Image? {
        val tiles = listOf(16, 20, 24, 32, 40, 48).mapNotNull { size ->
            javaClass.classLoader.getResourceAsStream("app-icon/tray_$size.png")?.use(ImageIO::read)
        }
        if (tiles.isEmpty()) return null
        val base = SystemTray.getSystemTray().trayIconSize.width.takeIf { it > 0 } ?: 16
        return java.awt.image.BaseMultiResolutionImage(tiles.indexOfFirst { it.width >= base }.coerceAtLeast(0), *tiles.toTypedArray())
    }
    override fun close() {
        menu?.close()
        menu = null
        updateNativeMenu = null
        icon?.let { SystemTray.getSystemTray().remove(it) }
        icon = null
    }
}

/** Start notifications only after playback actually starts, not while a new queue item buffers. */
internal class SongNotificationTracker(initialTrackId: String?) {
    private var startedId = initialTrackId
    fun started(track: Track?, playing: Boolean, enabled: Boolean, background: Boolean): Track? {
        if (!playing || track == null || track.id == startedId) return null
        startedId = track.id
        return track.takeIf { enabled && background }
    }
}

internal fun shouldCloseToTray(enabled: Boolean, trayAvailable: Boolean) = enabled && trayAvailable

internal const val MAX_NATIVE_TRAY_TITLE_LENGTH = 28

/** Song name only, capped so long titles never stretch the macOS menu bar popup. */
internal fun formatNativeTrayTitle(title: String?, maxLength: Int = MAX_NATIVE_TRAY_TITLE_LENGTH): String {
    val clean = title?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
    if (clean.isEmpty()) return "Nothing playing"
    if (clean.length <= maxLength) return clean
    return clean.take((maxLength - 1).coerceAtLeast(1)).trimEnd() + "…"
}

package com.auralis.music.windows.media

import java.awt.*
import java.awt.event.ActionEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import java.awt.event.InputEvent
import java.awt.image.BufferedImage
import com.auralis.music.domain.model.Track
import java.io.File
import javax.imageio.ImageIO
import javax.swing.JWindow
import java.util.concurrent.TimeUnit
import kotlin.test.*

class DesktopSystemTrayTest {
    @Test fun muteAndUnmuteAnimateBothWays() {
        if (GraphicsEnvironment.isHeadless()) return
        val done = java.util.concurrent.CountDownLatch(1)
        val frames = mutableSetOf<List<Int>>()
        lateinit var window: JWindow
        lateinit var timer: javax.swing.Timer
        var forward = 0
        EventQueue.invokeAndWait {
            val button = TrayMuteButton {}
            window = JWindow().apply {
                contentPane.add(button)
                pack()
                setLocation(-width, -height)
                isVisible = true
            }
            fun frame(): List<Int> {
                val image = BufferedImage(button.width, button.height, BufferedImage.TYPE_INT_ARGB)
                val graphics = image.createGraphics()
                try { button.printAll(graphics) } finally { graphics.dispose() }
                return image.getRGB(0, 0, image.width, image.height, null, 0, image.width).toList()
            }
            val start = frame()
            button.setMuted(true, reducedMotion = true)
            val end = frame()
            assertNotEquals(start, end)
            button.setMuted(false, reducedMotion = true)
            button.setMuted(true, reducedMotion = false)
            var reversing = false
            timer = javax.swing.Timer(16) {
                val current = frame()
                if (current != start && current != end) frames.add(current)
                if (!reversing && current == end) {
                    forward = frames.size
                    frames.clear()
                    reversing = true
                    button.setMuted(false, reducedMotion = false)
                } else if (reversing && current == start) {
                    timer.stop()
                    done.countDown()
                }
            }.apply { start() }
        }
        try {
            assertTrue(done.await(4, TimeUnit.SECONDS))
            assertTrue(forward > 1 && frames.size > 1)
        } finally {
            EventQueue.invokeAndWait { timer.stop(); window.dispose() }
        }
    }

    @Test fun playPauseMorphDrawsIntermediateFramesAndSnapsWithReducedMotion() {
        val frames = mutableSetOf<List<Int>>()
        val settled = java.util.concurrent.CountDownLatch(1)
        EventQueue.invokeAndWait {
            val icon = TrayPlayPauseIcon()
            val button = object : javax.swing.JButton() {
                var onPaint: (() -> Unit)? = null
                override fun isShowing() = true
                override fun repaint() { onPaint?.invoke() }
            }
            fun frame(): List<Int> {
                val size = icon.iconWidth
                val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
                val graphics = image.createGraphics()
                try { icon.paintIcon(button, graphics, 0, 0) } finally { graphics.dispose() }
                return image.getRGB(0, 0, size, size, null, 0, size).toList()
            }
            val start = frame()
            icon.setPlaying(button, playing = true, reducedMotion = true)
            val end = frame()
            assertNotEquals(start, end)
            icon.setPlaying(button, playing = false, reducedMotion = true)
            assertEquals(start, frame())
            button.onPaint = {
                val pixels = frame()
                if (pixels == end) settled.countDown() else if (pixels != start) frames.add(pixels)
            }
            icon.setPlaying(button, playing = true, reducedMotion = false)
        }
        assertTrue(settled.await(3, TimeUnit.SECONDS))
        EventQueue.invokeAndWait { assertTrue(frames.size > 1) }
    }

    @Test fun trayPlayerShowsTrackActionsAndArtworkFade() {
        EventQueue.invokeAndWait {
            val track = Track(id = "sample", title = "Midnight in the City", artist = "Auralis")
            val target = TrayPlaylist("one", "My playlist")
            val actions = mutableListOf<String>()
            val controls = object : TrayControls {
                override fun playPause() { actions += "play" }
                override fun previous() { actions += "previous" }
                override fun next() { actions += "next" }
                override fun shuffle() { actions += "shuffle" }
                override fun repeat() { actions += "repeat" }
                override fun mute() { actions += "mute" }
                override val reducedMotion = false
                override fun like(track: Track) { actions += "like" }
                override fun addToPlaylist(track: Track, playlist: TrayPlaylist) { actions += playlist.id }
            }
            val panel = TrayMenuPanel({}, {}, {}, {}, controls)
            val player = assertNotNull(panel.player)
            val playlists = listOf(target) + (2..12).map { TrayPlaylist("id-$it", "Playlist $it") }
            val state = TrayTrackState(track, canGoNext = true, liked = true, playlists = playlists)
            val art = ImageIO.read(checkNotNull(javaClass.getResource("/app-icon/tile_48.png")))
            player.update(state, art)
            fun layoutAll(component: Container) {
                component.doLayout()
                component.components.filterIsInstance<Container>().forEach(::layoutAll)
            }
            fun buttons(component: Container): List<TrayButton> =
                component.components.filterIsInstance<Container>().filter { it.isVisible }.flatMap {
                    if (it is TrayButton) listOf(it) else buttons(it)
                }
            fun click(name: String) {
                buttons(panel).single { it.accessibleContext.accessibleName == name }.doClick(0)
            }
            panel.size = panel.preferredSize
            layoutAll(panel)
            val preview = BufferedImage(panel.width, panel.height, BufferedImage.TYPE_INT_ARGB)
            val graphics = preview.createGraphics()
            try { panel.printAll(graphics) } finally { graphics.dispose() }
            val output = File("build/reports/tray-player.png")
            output.parentFile.mkdirs()
            ImageIO.write(preview, "png", output)
            assertNotEquals(preview.getRGB(5, 30), preview.getRGB(5, 180))
            assertEquals(trayBase.rgb, preview.getRGB(5, 180))
            assertFalse(buttons(panel).any { it.text == "Start radio" })
            click("Play")
            click("Unlike")
            click("Add to playlist")
            assertTrue(panel.pickingPlaylist)
            assertFalse(player.isVisible)
            assertTrue(buttons(panel).none { it.text == "Quit Auralis" || it.text == "Mute" })
            val mainSize = panel.size
            panel.size = panel.preferredSize
            layoutAll(panel)
            assertEquals(mainSize.width, panel.width)
            val picker = BufferedImage(panel.width, panel.height, BufferedImage.TYPE_INT_ARGB)
            val pickerGraphics = picker.createGraphics()
            try { panel.printAll(pickerGraphics) } finally { pickerGraphics.dispose() }
            ImageIO.write(picker, "png", File("build/reports/tray-playlists.png"))
            val row = buttons(panel).single { it.text == target.title }
            val scroll = javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane::class.java, row) as javax.swing.JScrollPane
            assertEquals(7 * row.height, scroll.viewport.height)
            scroll.dispatchEvent(java.awt.event.MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL, 0, 0,
                10, 10, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, 1))
            assertTrue(scroll.viewport.viewPosition.y > 0)
            click("Back")
            assertEquals(mainSize, panel.preferredSize)
            click("Add to playlist")
            click(target.title)
            assertFalse(panel.pickingPlaylist)
            assertEquals(listOf("play", "like", target.id), actions)
            player.update(state.copy(playing = true, track = track.copy(title = "A very long title ".repeat(10))), art)
            layoutAll(panel)
            assertEquals(panel.width, panel.preferredSize.width)
            click("Pause")
        }
    }

    @Test fun nativeTrayInstallsOpenAndQuitActionsAndRemovesItself() {
        if (!SystemTray.isSupported()) return
        val isMac = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
        if (isMac) return // macOS uses native Cocoa NSMenu (tested in MacDesktopLifecycleTest)
        EventQueue.invokeAndWait {
            val system = SystemTray.getSystemTray()
            val before = system.trayIcons.toSet()
            var opens = 0
            var quits = 0
            var restarts = 0
            val anchor = Point(200, 200)
            val tray = DesktopSystemTray({ opens++ }, { quits++ }, { anchor }, { restarts++ })
            try {
                tray.install()
                assertTrue(tray.available)
                tray.install()
                val added = (system.trayIcons.toSet() - before).single()
                assertNull(added.popupMenu)
                fun openMenu(): JWindow {
                    val event = MouseEvent(Canvas(), MouseEvent.MOUSE_RELEASED, 0, 0,
                        300, 300, 300, 300, 1, true, MouseEvent.BUTTON3)
                    added.mouseListeners.forEach { it.mouseReleased(event) }
                    return Window.getWindows().filterIsInstance<JWindow>()
                        .single { it.isVisible && it.contentPane is TrayMenuPanel }
                }
                val openedWindow = openMenu()
                // A 150% Windows tray event reports 300 physical pixels; the popup must
                // use the pointer's 200 logical pixels, rather than scaling it a second time.
                val configuration = openedWindow.graphicsConfiguration
                val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
                val usable = Rectangle(configuration.bounds).apply {
                    x += insets.left; y += insets.top
                    width -= insets.left + insets.right; height -= insets.top + insets.bottom
                }
                assertEquals(trayMenuLocation(anchor, openedWindow.size, usable), openedWindow.location)
                (openedWindow.contentPane as TrayMenuPanel).openButton.doClick(0)
                assertFalse(openedWindow.isVisible)
                val restartMenu = openMenu()
                (restartMenu.contentPane as TrayMenuPanel).restartButton.doClick(0)
                assertFalse(restartMenu.isVisible)
                val quitMenu = openMenu()
                assertFalse(openedWindow.isDisplayable)
                (quitMenu.contentPane as TrayMenuPanel).quitButton.doClick(0)
                assertFalse(quitMenu.isVisible)
                assertEquals(1, opens)
                assertEquals(1, quits)
                assertEquals(1, restarts)
            } finally { tray.close() }
            assertEquals(before, system.trayIcons.toSet())
            assertFalse(Window.getWindows().filterIsInstance<JWindow>()
                .any { it.isDisplayable && it.contentPane is TrayMenuPanel })
        }
    }

    @Test fun menuStaysInsideMonitorWorkingArea() {
        val size = Dimension(234, 136)
        val monitor = Rectangle(-1920, 0, 1920, 1040)
        for (point in listOf(Point(-1919, 1039), Point(-1, 1039), Point(-1900, 1))) {
            val position = trayMenuLocation(point, size, monitor)
            assertTrue(monitor.contains(Rectangle(position, size)))
        }
        assertEquals(9, trayMenuLocation(Point(-1900, 1), size, monitor).y)
    }

    @Test fun escapeAndFocusLossDismissWithoutInvokingActions() {
        if (GraphicsEnvironment.isHeadless()) return
        EventQueue.invokeAndWait {
            var actions = 0
            val menu = DesktopTrayMenu({ actions++ }, { actions++ })
            try {
                menu.showAt(Point(300, 300))
                val window = javax.swing.SwingUtilities.getWindowAncestor(menu.content)
                assertTrue(window.isVisible)
                menu.content.actionMap.get("dismiss").actionPerformed(ActionEvent(menu.content, 0, "dismiss"))
                assertFalse(window.isVisible)
                menu.showAt(Point(300, 300))
                val reopened = javax.swing.SwingUtilities.getWindowAncestor(menu.content)
                reopened.windowFocusListeners.forEach {
                    it.windowLostFocus(WindowEvent(reopened, WindowEvent.WINDOW_LOST_FOCUS))
                }
                assertFalse(reopened.isVisible)
                assertEquals(0, actions)
            } finally { menu.close() }
        }
    }

    @Test fun menuLabelsFitAndRenderPreview() {
        EventQueue.invokeAndWait {
            val panel = TrayMenuPanel({}, {})
            panel.size = panel.preferredSize
            panel.doLayout()
            for (button in listOf(panel.openButton, panel.restartButton, panel.quitButton)) {
                val labelWidth = button.getFontMetrics(button.font).stringWidth(button.text)
                assertTrue(button.width >= labelWidth + button.insets.left + button.insets.right +
                    button.icon.iconWidth + button.iconTextGap)
            }
            val preview = BufferedImage(panel.width, panel.height, BufferedImage.TYPE_INT_ARGB)
            val graphics = preview.createGraphics()
            try { panel.printAll(graphics) } finally { graphics.dispose() }
            val output = File("build/reports/tray-menu.png")
            output.parentFile.mkdirs()
            ImageIO.write(preview, "png", output)
        }
    }

    @Test fun nativeClickOutsideDismissesEvenWithoutFocusLoss() {
        if (GraphicsEnvironment.isHeadless()) return
        if (!System.getProperty("os.name").orEmpty().lowercase().contains("win")) return
        lateinit var menu: DesktopTrayMenu
        lateinit var target: Frame
        lateinit var watcher: TrayOutsideClicks
        var actions = 0
        val cleanup = mutableListOf<() -> Unit>()
        try {
            EventQueue.invokeAndWait {
                target = Frame("Auralis tray dismissal test").apply {
                    setBounds(20, 20, 160, 100)
                    isAlwaysOnTop = true
                    isVisible = true
                }
                cleanup += { target.dispose() }
                menu = DesktopTrayMenu({ actions++ }, { actions++ })
                cleanup += { menu.close() }
                menu.showAt(Point(500, 500))
                // Reproduce the shell retaining focus: dismissal must not depend on this event.
                val popup = javax.swing.SwingUtilities.getWindowAncestor(menu.content)
                popup.windowFocusListeners.forEach { popup.removeWindowFocusListener(it) }
                watcher = checkNotNull(menu.outsideClicks)
            }
            assertTrue(watcher.ready.await(2, TimeUnit.SECONDS))
            assertTrue(watcher.installed)
            Robot().apply {
                mouseMove(70, 80)
                mousePress(InputEvent.BUTTON1_DOWN_MASK)
                mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                waitForIdle()
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            var visible = true
            while (visible && System.nanoTime() < deadline) {
                EventQueue.invokeAndWait {
                    visible = javax.swing.SwingUtilities.getWindowAncestor(menu.content).isVisible
                }
                if (visible) Thread.sleep(10)
            }
            assertFalse(visible, "A click in another window must close the menu")
            assertEquals(0, actions)
            assertNull(menu.outsideClicks)
        } finally {
            EventQueue.invokeAndWait {
                cleanup.asReversed().forEach { it() }
            }
        }
    }

    @Test fun nativeTrayTitleShowsOnlySongNameWithinLimit() {
        assertEquals("Nothing playing", formatNativeTrayTitle(null))
        assertEquals("Nothing playing", formatNativeTrayTitle("   "))
        assertEquals("Othaiyadi Pathayila", formatNativeTrayTitle("Othaiyadi Pathayila"))
        assertEquals("Short  Title".replace("  ", " "), formatNativeTrayTitle("  Short   Title  "))
        val longTitle = "A Very Long Song Title That Would Stretch The Menu Bar"
        val formatted = formatNativeTrayTitle(longTitle)
        assertTrue(formatted.length <= MAX_NATIVE_TRAY_TITLE_LENGTH, formatted)
        assertTrue(formatted.endsWith("…"), formatted)
    }
}

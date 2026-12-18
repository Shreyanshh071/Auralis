package com.auralis.music.windows.media

import java.awt.*
import java.awt.event.*
import java.awt.geom.RoundRectangle2D
import javax.swing.*
import javax.swing.border.EmptyBorder

/** AWT's heavyweight PopupMenu cannot be themed. Keep this lightweight window on the AWT EDT. */
internal class DesktopTrayMenu(onOpen: () -> Unit, onQuit: () -> Unit, onRestart: () -> Unit = {},
    onHide: (() -> Unit)? = null, playback: TrayPlayback? = null) : AutoCloseable {
    private var window: JWindow? = null
    @Volatile
    private var lastFocusLostTime = 0L

    val isShowing: Boolean get() = window?.isVisible == true
    val hadRecentFocusLoss: Boolean get() = System.currentTimeMillis() - lastFocusLostTime < 150

    internal var outsideClicks: TrayOutsideClicks? = null
        private set
    internal val content = TrayMenuPanel({ dismiss(); onOpen() }, { dismiss(); onQuit() }, { dismiss(); onRestart() },
        onHide?.let { hide -> { dismiss(); hide() } }, playback)

    init {
        content.onPageChange = { window?.takeIf { it.isVisible }?.let(::resizePage) }
        content.actionMap.put("dismiss", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent) {
                if (content.pickingPlaylist) content.showActions() else dismiss()
            }
        })
    }

    fun showAt(anchor: Point) {
        check(EventQueue.isDispatchThread())
        lastFocusLostTime = 0L
        dismiss()
        content.showActions()
        val configuration = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
            .flatMap { it.configurations.toList() }.firstOrNull { it.bounds.contains(anchor) }
            ?: GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration
        // Recreate on the target monitor so Swing uses that monitor's DPI.
        window?.dispose()
        window = JWindow(configuration).apply {
            type = Window.Type.POPUP
            isAlwaysOnTop = true
            focusableWindowState = true
            contentPane = content
            addWindowFocusListener(object : WindowAdapter() {
                override fun windowLostFocus(e: WindowEvent) {
                    if (window === e.window) {
                        lastFocusLostTime = System.currentTimeMillis()
                        dismiss()
                    }
                }
            })
            packPage(this)
            location = trayMenuLocation(anchor, size, workArea(this))
            isVisible = true
            requestFocus()
            content.openButton.requestFocusInWindow()
        }
        watchOutsideClicks(checkNotNull(window))
    }

    private fun workArea(popup: JWindow): Rectangle {
        val config = popup.graphicsConfiguration
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        return Rectangle(config.bounds).apply {
            x += insets.left
            y += insets.top
            width -= insets.left + insets.right
            height -= insets.top + insets.bottom
        }
    }

    private fun packPage(popup: JWindow) = with(popup) {
        pack()
        if (graphicsConfiguration.device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
            shape = RoundRectangle2D.Double(0.0, 0.0, width.toDouble(), height.toDouble(), 28.0, 28.0)
        }
    }

    private fun resizePage(popup: JWindow) {
        val bottom = popup.y + popup.height
        outsideClicks?.close()
        packPage(popup)
        popup.setLocation(popup.x, maxOf(workArea(popup).y, bottom - popup.height))
        // The native outside-click watcher snapshots the window rectangle on installation.
        watchOutsideClicks(popup)
    }

    private fun watchOutsideClicks(popup: JWindow) {
        outsideClicks = if (System.getProperty("os.name").orEmpty().startsWith("Windows")) {
            runCatching { TrayOutsideClicks(popup, ::dismiss) }.getOrNull()
        } else null
    }

    fun dismiss() {
        outsideClicks?.close()
        outsideClicks = null
        window?.isVisible = false
    }
    override fun close() { dismiss(); window?.dispose(); window = null }
}

/** Prefer above the tray pointer, clamped to this monitor's working area (including negative origins). */
internal fun trayMenuLocation(anchor: Point, size: Dimension, usable: Rectangle): Point = Point(
    (anchor.x - size.width / 2).coerceIn(usable.x, maxOf(usable.x, usable.x + usable.width - size.width)),
    (if (anchor.y - size.height - 8 >= usable.y) anchor.y - size.height - 8 else anchor.y + 8)
        .coerceIn(usable.y, maxOf(usable.y, usable.y + usable.height - size.height))
)

internal fun trayDivider() = JSeparator().apply {
    foreground = Color(255, 255, 255, 30)
    isOpaque = false
    preferredSize = Dimension(200, 1)
    maximumSize = Dimension(Int.MAX_VALUE, 1)
    alignmentX = Component.LEFT_ALIGNMENT
}

internal class TrayMenuPanel(onOpen: () -> Unit, onQuit: () -> Unit, onRestart: () -> Unit = {},
    onHide: (() -> Unit)? = null, private val playback: TrayControls? = null) : JPanel() {
    internal val openButton = TrayButton("Open Auralis", TrayGlyph.OPEN, playback != null, onOpen)
    internal val quitButton = TrayButton("Quit Auralis", TrayGlyph.QUIT, action = onQuit)
    internal val restartButton = TrayButton("Restart Auralis", TrayGlyph.RESTART, playback != null, onRestart)
    internal val player = playback?.let { TrayPlayerPanel(it, openButton, ::showPlaylists, ::showActions) }
    var onPageChange: () -> Unit = {}
    private var picker: JPanel? = null
    val pickingPlaylist get() = picker != null
    private var wash: Image? = null

    fun showActions() {
        val page = picker ?: return
        remove(page)
        picker = null
        components.forEach { it.isVisible = true }
        onPageChange()
        player?.playlist?.requestFocusInWindow()
        revalidate()
        repaint()
    }

    private fun showPlaylists(state: TrayTrackState) {
        val track = state.track ?: return
        val controls = playback ?: return
        val pageWidth = preferredSize.width - insets.left - insets.right
        if (state.playlists.isEmpty()) return showActions()
        val back = TrayButton("Back", TrayGlyph.BACK, true, ::showActions)
        val header = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(back, BorderLayout.WEST)
            add(JLabel("Add to playlist").apply {
                font = Font("Segoe UI", Font.BOLD, 14)
                foreground = trayInk
            }, BorderLayout.CENTER)
            add(trayDivider(), BorderLayout.SOUTH)
        }
        val rows = JPanel(GridLayout(0, 1)).apply {
            isOpaque = false
            state.playlists.forEach { target ->
                add(TrayButton(target.title, TrayGlyph.LIST) {
                    controls.addToPlaylist(track, target)
                    showActions()
                }.apply {
                    toolTipText = target.title
                    addFocusListener(object : FocusAdapter() {
                        override fun focusGained(e: FocusEvent) {
                            scrollRectToVisible(Rectangle(size))
                        }
                    })
                })
            }
        }
        val scroll = JScrollPane(rows, JScrollPane.VERTICAL_SCROLLBAR_NEVER, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER).apply {
            isOpaque = false
            viewport.isOpaque = false
            border = null
            preferredSize = Dimension(pageWidth, 33 * minOf(state.playlists.size, 7))
            isWheelScrollingEnabled = false
            verticalScrollBar.unitIncrement = 33
            addMouseWheelListener { event ->
                val y = viewport.viewPosition.y + (event.preciseWheelRotation * 33).toInt()
                viewport.viewPosition = Point(0, y.coerceIn(0, (rows.height - viewport.height).coerceAtLeast(0)))
            }
        }
        picker?.let { remove(it) }
        components.forEach { it.isVisible = false }
        val page = JPanel(BorderLayout(0, 5)).apply {
            alignmentX = LEFT_ALIGNMENT
            isOpaque = false
            add(header, BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
        }
        picker = page
        add(page)
        onPageChange()
        back.requestFocusInWindow()
        revalidate()
        repaint()
    }

    // Average small regions of the cover once per song. Smooth interpolation expands them into a soft wash.
    fun setArtwork(image: java.awt.image.BufferedImage?) {
        wash = image?.let {
            val small = java.awt.image.BufferedImage(5, 4, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val g = small.createGraphics()
            try { g.drawImage(it.getScaledInstance(5, 4, Image.SCALE_AREA_AVERAGING), 0, 0, null) }
            finally { g.dispose() }
            small
        }
        repaint()
    }

    override fun paintComponent(graphics: Graphics) {
        super.paintComponent(graphics)
        val g = graphics.create() as Graphics2D
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            val fadeHeight = 152
            val image = wash
            if (image != null) g.drawImage(image, -24, -12, width + 48, fadeHeight + 12, null)
            else {
                g.color = Color(0x675978)
                g.fillRect(0, 0, width, fadeHeight)
            }
            g.paint = GradientPaint(0f, 0f, Color(18, 16, 24, 126), 0f, fadeHeight.toFloat(), trayBase)
            g.fillRect(0, 0, width, fadeHeight)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color(255, 255, 255, 34)
            g.drawRoundRect(0, 0, width - 1, height - 1, 28, 28)
        } finally { g.dispose() }
    }

    init {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        background = trayBase
        border = EmptyBorder(8, 8, 7, 8)
        val hideButton = onHide?.let { TrayButton("Hide to tray", TrayGlyph.HIDE, action = it) }
        if (player == null) {
            add(openButton)
            add(restartButton)
        } else add(player)
        if (hideButton != null) add(hideButton)
        add(Box.createVerticalStrut(4))
        add(trayDivider())
        add(Box.createVerticalStrut(4))
        if (player == null) add(quitButton) else {
            add(JPanel(BorderLayout()).apply {
                isOpaque = false
                alignmentX = LEFT_ALIGNMENT
                add(quitButton, BorderLayout.CENTER)
                add(JPanel(GridLayout(1, 2)).apply {
                    isOpaque = false
                    add(restartButton)
                    add(openButton)
                }, BorderLayout.EAST)
            })
        }
        val buttons = listOfNotNull(openButton, hideButton, restartButton, quitButton)
        buttons.forEachIndexed { index, button ->
            for (key in listOf("UP", "DOWN", "HOME", "END")) {
                button.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), key)
                button.actionMap.put(key, object : AbstractAction() {
                    override fun actionPerformed(e: ActionEvent) {
                        (when (key) {
                            "HOME" -> openButton
                            "END" -> quitButton
                            "UP" -> buttons[(index + buttons.size - 1) % buttons.size]
                            else -> buttons[(index + 1) % buttons.size]
                        }).requestFocusInWindow()
                    }
                })
            }
        }
        getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "dismiss")
        actionMap.put("dismiss", object : AbstractAction() {
            override fun actionPerformed(e: ActionEvent) { SwingUtilities.getWindowAncestor(this@TrayMenuPanel)?.isVisible = false }
        })
    }
}

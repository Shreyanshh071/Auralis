package com.auralis.music.windows.media

import com.auralis.music.desktop.playback.DesktopPlaybackController.RepeatMode
import java.awt.*
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.*
import javax.swing.border.EmptyBorder

internal class TrayPlayerPanel(private val playback: TrayControls, open: TrayButton,
    private val showPicker: (TrayTrackState) -> Unit, private val back: () -> Unit) : JPanel(BorderLayout(0, 4)) {
    private var state = TrayTrackState()
    private var artwork: BufferedImage? = null
    private val cover = object : JComponent() {
        override fun paintComponent(graphics: Graphics) {
            val g = graphics.create() as Graphics2D
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                val shape = RoundRectangle2D.Double(0.0, 0.0, width.toDouble(), height.toDouble(), 15.0, 15.0)
                g.color = Color(255, 255, 255, 24)
                g.fill(shape)
                g.clip(shape)
                val image = artwork
                if (image == null) {
                    g.color = trayInk
                    g.font = Font(Font.DIALOG, Font.PLAIN, 24)
                    g.drawString("♪", 13, 32)
                } else {
                    val side = minOf(image.width, image.height)
                    val x = (image.width - side) / 2
                    val y = (image.height - side) / 2
                    g.drawImage(image, 0, 0, width, height, x, y, x + side, y + side, null)
                }
            } finally { g.dispose() }
        }
    }.apply { preferredSize = Dimension(46, 46) }
    private val title = JLabel().apply { font = Font("Segoe UI", Font.BOLD, 14); foreground = trayInk }
    private val artist = JLabel().apply { font = Font("Segoe UI", Font.PLAIN, 12); foreground = Color(0xD1CCD4) }
    private val previous = TrayButton("Previous track", TrayGlyph.PREVIOUS, true, playback::previous)
    private val playIcon = TrayPlayPauseIcon()
    private val play = TrayButton("Play", playIcon, true, playback::playPause)
    private val next = TrayButton("Next track", TrayGlyph.NEXT, true, playback::next)
    private val shuffle = TrayButton("Shuffle", TrayGlyph.SHUFFLE, true, playback::shuffle)
    private val repeat = TrayButton("Repeat", TrayGlyph.REPEAT, true, playback::repeat)
    private val mute = TrayMuteButton(playback::mute)
    private val like = TrayButton("Like", TrayGlyph.HEART, true) { state.track?.let(playback::like) }
    internal val playlist = TrayButton("Add to playlist", TrayGlyph.PLAYLIST) {
        showPicker(state)
    }

    init {
        isOpaque = false
        alignmentX = LEFT_ALIGNMENT
        preferredSize = Dimension(258, 178)
        val meta = JPanel(BorderLayout(10, 0)).apply {
            isOpaque = false
            border = EmptyBorder(5, 6, 0, 1)
            add(cover, BorderLayout.WEST)
            add(JPanel(GridLayout(2, 1)).apply {
                isOpaque = false
                border = EmptyBorder(3, 0, 3, 0)
                add(title)
                add(artist)
            }, BorderLayout.CENTER)
            add(like, BorderLayout.EAST)
        }
        val controls = JPanel(GridLayout(1, 5)).apply {
            isOpaque = false
            listOf(shuffle, previous, play, next, repeat).forEach(::add)
            preferredSize = Dimension(258, 44)
        }
        val actions = JPanel(GridLayout(2, 1)).apply {
            isOpaque = false
            listOf(playlist, mute).forEach(::add)
        }
        add(JPanel(BorderLayout(0, 5)).apply {
            isOpaque = false
            add(meta, BorderLayout.NORTH)
            add(controls, BorderLayout.CENTER)
            add(trayDivider(), BorderLayout.SOUTH)
        }, BorderLayout.NORTH)
        add(actions, BorderLayout.CENTER)
        val openTrack = object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e)) open.doClick(0)
            }
        }
        listOf(cover, title, artist).forEach {
            it.addMouseListener(openTrack)
            it.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        }
        update(state, null)
    }

    fun update(nextState: TrayTrackState, image: BufferedImage?) {
        if (nextState.track?.id != state.track?.id) back()
        else if (!isVisible && nextState.playlists != state.playlists) showPicker(nextState)
        state = nextState
        title.text = state.track?.title ?: "Nothing playing"
        title.toolTipText = state.track?.title
        artist.text = state.track?.artist.orEmpty()
        artist.toolTipText = state.track?.artist
        if (image !== artwork) {
            artwork = image
            cover.repaint()
            (parent as? TrayMenuPanel)?.setArtwork(image)
        }
        val hasTrack = state.track != null
        playIcon.setPlaying(play, state.playing, playback.reducedMotion)
        play.describe(if (state.playing) "Pause" else "Play")
        play.isEnabled = hasTrack
        previous.isEnabled = hasTrack
        next.isEnabled = state.canGoNext
        shuffle.isEnabled = hasTrack && !state.inRoom
        shuffle.foreground = if (state.shuffled) trayAccent else trayInk
        shuffle.describe(if (state.shuffled) "Turn shuffle off" else "Turn shuffle on")
        repeat.isEnabled = hasTrack && !state.inRoom
        repeat.icon = if (state.repeat == RepeatMode.ONE) TrayGlyph.ONE else TrayGlyph.REPEAT
        repeat.describe(when (state.repeat) {
            RepeatMode.ONE -> "Repeat one"
            RepeatMode.ALL -> "Repeat all"
            RepeatMode.OFF -> "Repeat off"
        })
        repeat.foreground = if (state.repeat == RepeatMode.OFF) trayInk else trayAccent
        mute.setMuted(state.muted, playback.reducedMotion)
        like.isEnabled = hasTrack
        like.describe(if (state.liked) "Unlike" else "Like")
        like.icon = if (state.liked) TrayGlyph.LIKED else TrayGlyph.HEART
        like.foreground = if (state.liked) Color(0xFF809C) else trayInk
        playlist.isEnabled = hasTrack && state.playlists.isNotEmpty()
        playlist.toolTipText = if (state.playlists.isEmpty()) "No editable playlists" else null
    }
}

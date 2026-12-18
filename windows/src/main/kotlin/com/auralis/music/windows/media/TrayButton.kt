package com.auralis.music.windows.media

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.Size
import com.auralis.music.ui.player.PLAY_PAUSE_DURATION_MS
import com.auralis.music.ui.player.playPauseHalves
import java.awt.*
import java.awt.geom.Path2D
import javax.swing.*
import javax.swing.border.EmptyBorder

internal val trayInk = Color(0xF4F3F6)
internal val trayBase = Color(0x19191E)
internal val trayAccent = Color(0xE0C0FF)

internal enum class TrayGlyph(val pixels: Int = 16) : Icon {
    OPEN, HIDE, QUIT, RESTART, HEART(19), LIKED(19), PREVIOUS(19), NEXT(19),
    SHUFFLE(17), REPEAT(17), ONE(17), PLAYLIST, LIST, VOLUME, MUTED, BACK, CHEVRON;

    override fun getIconWidth() = pixels
    override fun getIconHeight() = pixels

    override fun paintIcon(c: Component, g: Graphics, x: Int, y: Int) {
        val p = g.create() as Graphics2D
        try {
            p.translate(x, y)
            p.scale(pixels / 24.0, pixels / 24.0)
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            p.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            p.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            p.color = if (c.isEnabled) c.foreground else Color(0x85838C)
            fun line(vararg points: Int) {
                val path = Path2D.Float()
                path.moveTo(points[0].toFloat(), points[1].toFloat())
                for (i in 2 until points.size step 2) path.lineTo(points[i].toFloat(), points[i + 1].toFloat())
                p.draw(path)
            }
            when (this) {
                NEXT, PREVIOUS -> {
                    if (this == PREVIOUS) { p.translate(24, 0); p.scale(-1.0, 1.0) }
                    p.fillPolygon(intArrayOf(3, 17, 3), intArrayOf(4, 12, 20), 3)
                    p.fillRoundRect(17, 4, 3, 16, 2, 2)
                }
                HEART, LIKED -> {
                    val heart = Path2D.Double().apply {
                        moveTo(12.0, 21.0)
                        curveTo(8.0, 17.0, 2.0, 14.0, 2.0, 8.5)
                        curveTo(2.0, 3.0, 8.0, 1.0, 12.0, 6.0)
                        curveTo(16.0, 1.0, 22.0, 3.0, 22.0, 8.5)
                        curveTo(22.0, 14.0, 16.0, 17.0, 12.0, 21.0)
                    }
                    if (this == LIKED) p.fill(heart) else p.draw(heart)
                }
                SHUFFLE -> {
                    line(3, 6, 6, 6, 9, 9)
                    line(3, 18, 6, 18, 16, 6, 21, 6)
                    line(15, 16, 17, 18, 21, 18)
                    for (h in listOf(6, 18)) line(18, h - 3, 21, h, 18, h + 3)
                }
                REPEAT, ONE -> {
                    line(3, 11, 3, 6, 20, 6)
                    line(17, 3, 20, 6, 17, 9)
                    line(21, 13, 21, 18, 4, 18)
                    line(7, 15, 4, 18, 7, 21)
                    if (this == ONE) line(10, 11, 12, 9, 12, 15)
                }
                PLAYLIST -> {
                    for (h in listOf(5, 10, 15)) line(3, h, if (h == 15) 10 else 15, h)
                    line(17, 13, 17, 21)
                    line(13, 17, 21, 17)
                }
                LIST -> {
                    line(3, 6, 20, 6)
                    line(3, 12, 20, 12)
                    line(3, 18, 13, 18)
                }
                VOLUME, MUTED -> {
                    line(3, 9, 7, 9, 12, 5, 12, 19, 7, 15, 3, 15, 3, 9)
                    if (this == MUTED) {
                        line(16, 10, 21, 15)
                        line(16, 15, 21, 10)
                    } else {
                        p.drawArc(9, 7, 9, 10, -45, 90)
                        p.drawArc(6, 3, 16, 18, -45, 90)
                    }
                }
                HIDE -> {
                    line(3, 14, 3, 20, 21, 20, 21, 14)
                    line(12, 3, 12, 15)
                    line(8, 11, 12, 15, 16, 11)
                }
                OPEN -> {
                    line(11, 5, 4, 5, 4, 20, 19, 20, 19, 13)
                    line(13, 3, 21, 3, 21, 11)
                    line(21, 3, 10, 14)
                }
                RESTART -> {
                    p.drawArc(3, 3, 18, 18, 40, 285)
                    line(20, 2, 20, 8, 14, 8)
                }
                QUIT -> {
                    p.drawArc(3, 3, 18, 18, 51, -282)
                    line(12, 2, 12, 11)
                }
                BACK -> line(15, 6, 9, 12, 15, 18)
                CHEVRON -> line(9, 6, 15, 12, 9, 18)
            }
        } finally { p.dispose() }
    }
}

private class TrayTransition(private val durationMs: Int) {
    var progress = 0f
        private set
    private var target = 0f
    private var timer: Timer? = null

    fun update(button: JButton, active: Boolean, reducedMotion: Boolean) {
        val end = if (active) 1f else 0f
        if (target == end && !reducedMotion) return
        timer?.stop()
        target = end
        if (!button.isShowing || reducedMotion || progress == end) {
            progress = end
            button.repaint()
            return
        }
        val start = progress
        val startedAt = System.nanoTime()
        timer = Timer(16) { event ->
            val elapsed = (System.nanoTime() - startedAt) / 1_000_000f
            val fraction = elapsed / durationMs
            if (fraction >= 1f || !button.isShowing) {
                progress = end
                (event.source as Timer).stop()
            } else {
                progress = start + (end - start) * FastOutSlowInEasing.transform(fraction)
            }
            button.repaint()
        }.apply { start() }
    }

}

internal class TrayPlayPauseIcon : Icon {
    private val transition = TrayTransition(PLAY_PAUSE_DURATION_MS)

    fun setPlaying(button: JButton, playing: Boolean, reducedMotion: Boolean) =
        transition.update(button, playing, reducedMotion)

    override fun getIconWidth() = 18
    override fun getIconHeight() = 18

    override fun paintIcon(c: Component, g: Graphics, x: Int, y: Int) {
        val paint = g.create() as Graphics2D
        try {
            paint.translate(x, y)
            paint.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            paint.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            paint.color = if (c.isEnabled) c.foreground else Color(0x85838C)
            playPauseHalves(Size(iconWidth.toFloat(), iconHeight.toFloat()), transition.progress) { points, round ->
                val path = Path2D.Float()
                path.moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) path.lineTo(points[i].x, points[i].y)
                path.closePath()
                paint.stroke = BasicStroke(round, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                paint.fill(path)
                paint.draw(path)
            }
        } finally { paint.dispose() }
    }
}

internal open class TrayButton(label: String, glyph: Icon, private val compact: Boolean = false,
    action: () -> Unit) : JButton(if (compact) "" else label, glyph) {
    init {
        font = Font("Segoe UI Semibold", Font.PLAIN, 13)
        foreground = trayInk
        alignmentX = LEFT_ALIGNMENT
        horizontalAlignment = if (compact) CENTER else LEFT
        border = EmptyBorder(0, if (compact) 0 else 9, 0, 0)
        iconTextGap = 10
        preferredSize = Dimension(if (compact) 36 else 190, 33)
        maximumSize = Dimension(Int.MAX_VALUE, 33)
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isRolloverEnabled = true
        disabledIcon = glyph
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        describe(label)
        addActionListener { action() }
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "activate")
        actionMap.put("activate", object : AbstractAction() {
            override fun actionPerformed(event: java.awt.event.ActionEvent) = doClick(0)
        })
    }

    fun describe(label: String) {
        getAccessibleContext().accessibleName = label
        if (compact) toolTipText = label else text = label
    }

    override fun paintComponent(g: Graphics) {
        val p = g.create() as Graphics2D
        try {
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val size = minOf(width, height, 34)
            if (isEnabled && (model.isRollover || model.isPressed || isFocusOwner)) {
                p.color = Color(255, 255, 255, if (model.isPressed) 45 else 23)
                if (compact) p.fillOval((width - size) / 2, (height - size) / 2, size, size)
                else p.fillRoundRect(0, 0, width, height, 14, 14)
            }
            if (icon == TrayGlyph.PLAYLIST) TrayGlyph.CHEVRON.paintIcon(this, p, width - 24, (height - 16) / 2)
        } finally { p.dispose() }
        paintLabel(g)
    }

    protected open fun paintLabel(g: Graphics) = super.paintComponent(g)
}

internal class TrayMuteButton(action: () -> Unit) : TrayButton("Mute", TrayGlyph.VOLUME, action = action) {
    private val transition = TrayTransition(210)

    fun setMuted(muted: Boolean, reducedMotion: Boolean) {
        describe(if (muted) "Unmute" else "Mute")
        icon = if (muted) TrayGlyph.MUTED else TrayGlyph.VOLUME
        transition.update(this, muted, reducedMotion)
    }

    override fun paintLabel(g: Graphics) {
        val progress = transition.progress
        fun draw(label: String, glyph: TrayGlyph, alpha: Float, offset: Float) {
            if (alpha <= 0f) return
            val p = g.create() as Graphics2D
            try {
                p.composite = AlphaComposite.SrcOver.derive(alpha.coerceAtMost(1f))
                glyph.paintIcon(this, p, insets.left, (height - glyph.iconHeight) / 2)
                p.color = foreground
                p.font = font
                val baseline = (height - p.fontMetrics.height) / 2 + p.fontMetrics.ascent
                p.drawString(label, (insets.left + glyph.iconWidth + iconTextGap).toFloat(), baseline + offset)
            } finally { p.dispose() }
        }
        draw("Mute", TrayGlyph.VOLUME, 1f - progress, -7f * progress)
        draw("Unmute", TrayGlyph.MUTED, progress, 7f * (1f - progress))
    }
}

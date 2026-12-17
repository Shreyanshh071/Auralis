package com.auralis.music.ui.lyrics.share

import android.graphics.Canvas
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.ui.lyrics.SpicyLyricsPresentation
import com.auralis.music.ui.lyrics.renderers.SpicyBackingText
import com.auralis.music.ui.lyrics.renderers.SpicyLineRenderer
import com.auralis.music.ui.lyrics.renderers.SpicyLyricsMotion

/** Adapts the player's measured renderer to the portrait card's fixed coordinates. */
internal class SpicyCardLine(
    line: LyricLine,
    private val end: Long,
    measurer: TextMeasurer,
    font: FontFamily?,
    lineSpacing: Float,
    contentWidth: Int = 290
) : LiveCardLine {
    private val start = line.time
    private val backing = line.isBackground
    private val text = SpicyBackingText.displayText(line.text, backing)
    private val fontSize = if (backing) 34f * SpicyLyricsPresentation.BACKGROUND_SIZE else 34f
    private val layout = measurer.measure(
        text = text,
        style = TextStyle(
            fontFamily = font,
            fontWeight = FontWeight.Bold,
            fontStyle = if (backing) FontStyle.Italic else FontStyle.Normal,
            fontSize = fontSize.sp,
            letterSpacing = (-.5).sp,
            lineHeight = (fontSize * lineSpacing).sp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)
        ),
        density = Density(2f * 23f / 34f),
        constraints = Constraints.fixedWidth(contentWidth * 2)
    )
    private val renderer = SpicyLineRenderer(line.copy(text = text), line.words, layout)
    private val scope = CanvasDrawScope()
    private val size = Size(layout.size.width.toFloat(), layout.size.height.toFloat())
    override val height = size.height / 2f

    override fun draw(canvas: Canvas, time: Long) {
        val inactiveAlpha = when {
            time < start -> SpicyLyricsMotion.UPCOMING_LINE_ALPHA
            time < end -> null
            backing -> .497f
            else -> {
                val fade = FastOutSlowInEasing.transform(((time - end) / 250f).coerceIn(0f, 1f))
                val alpha = SpicyLyricsPresentation.LEAD_ALPHA
                alpha + (SpicyLyricsMotion.SUNG_LINE_ALPHA - alpha) * fade
            }
        }
        canvas.save()
        canvas.scale(.5f, .5f)
        scope.draw(layout.layoutInput.density, layout.layoutInput.layoutDirection,
            androidx.compose.ui.graphics.Canvas(canvas), size) {
            renderer.draw(this, time, time * 1_000_000L, inactiveAlpha)
        }
        canvas.restore()
    }
}

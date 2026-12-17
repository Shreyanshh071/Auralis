package com.auralis.music.ui.lyrics.share

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.domain.model.LyricsAnimationMode
import com.auralis.music.ui.lyrics.SpicyLyricsPresentation
import com.auralis.music.ui.lyrics.renderers.SpicyBackingText
import com.auralis.music.ui.lyrics.renderers.SpicyWordPose
import java.text.BreakIterator
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

internal interface LiveCardLine {
    val height: Float
    fun draw(canvas: Canvas, time: Long)
}

internal class LiveLyricCardLine(
    line: LyricLine,
    private val end: Long,
    font: Typeface,
    private val animation: LyricsAnimationMode,
    contentWidth: Int = 290
) : LiveCardLine {
    private val start = line.time
    private val text = SpicyBackingText.displayText(line.text, line.isBackground)
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = if (line.isBackground) Typeface.create(font, font.style or Typeface.ITALIC) else font
        textSize = if (line.isBackground) 23f * SpicyLyricsPresentation.BACKGROUND_SIZE else 23f
        // Match the player's -0.5 sp tracking at its default 34 sp lead size.
        if (text.all { it.code < 0x0250 }) letterSpacing = -0.5f / 34f * (23f / textSize)
    }
    private val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentWidth)
        .setIncludePad(false)
        .build()
    override val height: Float get() = layout.height.toFloat()

    private val metro = animation == LyricsAnimationMode.METRO_LYRICS

    private val highlights = run {
        val characterEffect = animation == LyricsAnimationMode.APPLE_MUSIC_V2 || metro
        val characterBreaks = if (characterEffect) {
            BreakIterator.getCharacterInstance().also { it.setText(text) }
        } else null
        val words = SpicyBackingText.displayWords(text, line.words, line.isBackground).orEmpty()
        val timedRanges = buildList {
            var cursor = 0
            for (word in words) {
                val token = word.word.trim()
                if (token.isEmpty()) continue
                val from = text.indexOf(token, cursor)
                if (from < 0) continue
                cursor = from + token.length
                add(TimedRange(from, cursor, word.time, word.duration ?: 0L))
            }
        }
        val ranges = if (timedRanges.isEmpty() && characterEffect) {
            val span = (end - start).coerceAtLeast(1L)
            Regex("\\S+").findAll(text).mapIndexed { index, match ->
                val delay = if (metro) index * 30L
                    else span * match.range.first / text.length
                val duration = if (metro) 180L
                    else span * match.value.length / text.length
                TimedRange(match.range.first, match.range.last + 1, start + delay, duration.coerceAtLeast(1L))
            }.toList()
        } else timedRanges
        ranges.map { range ->
            val characters = buildList {
                if (characterBreaks != null) {
                    var from = range.from
                    while (from < range.until) {
                        val until = characterBreaks.following(from).takeIf { it != BreakIterator.DONE }
                            ?.coerceAtMost(range.until) ?: range.until
                        add(glyphs(from, until))
                        from = until
                    }
                }
            }
            Highlight(range, glyphs(range.from, range.until), characters)
        }
    }

    // Punch the timed ink out of the static paragraph when glyphs move. The
    // dim and lit portions are drawn together on the same transformed glyphs.
    private val untimedInk = if (metro && highlights.isNotEmpty()) {
        Path().apply {
            highlights.forEach { addPath(it.word.path) }
            fillType = Path.FillType.INVERSE_WINDING
        }
    } else null

    override fun draw(canvas: Canvas, time: Long) {
        val active = time in start until end
        val past = time >= end
        val animated = animation != LyricsAnimationMode.NONE
        val exit = if (!past) 0f else if (animated) ease(time - end, 260L) else 1f
        val focus = ease(time - start, 180L) * (1f - exit)
        val dim = (255 * (.28f + .06f * focus)).roundToInt()

        canvas.save()
        if (animation == LyricsAnimationMode.VIVIMUSIC) {
            val scale = 1f + .04f * focus
            canvas.scale(scale, scale, if (layout.getParagraphDirection(0) < 0) layout.width.toFloat() else 0f, height / 2f)
        }
        if (highlights.isEmpty()) {
            val emphasis = if (!animated && active) 1f else focus
            drawParagraph(canvas, dim + ((255 - dim) * emphasis).roundToInt())
        } else if (!active && (!past || exit >= 1f)) {
            drawParagraph(canvas, dim)
        } else {
            val lyricTime = minOf(time, end)
            if (untimedInk != null) {
                canvas.save()
                canvas.clipPath(untimedInk)
                drawParagraph(canvas, dim)
                canvas.restore()
                val lit = dim + ((255 - dim) * (1f - exit)).roundToInt()
                highlights.forEach { drawMetroHighlight(canvas, it, lyricTime, dim, lit, 1f - exit) }
            } else {
                drawParagraph(canvas, dim)
                val alpha = (255 * (1f - exit)).roundToInt()
                highlights.forEach { drawStaticHighlight(canvas, it, lyricTime, alpha) }
            }
        }
        canvas.restore()
    }

    private fun drawParagraph(canvas: Canvas, alpha: Int) {
        paint.color = white(alpha)
        layout.draw(canvas)
    }

    private fun drawStaticHighlight(canvas: Canvas, highlight: Highlight, time: Long, alpha: Int) {
        val elapsed = time - highlight.timing.start
        if (elapsed < 0L) return
        val duration = highlight.timing.duration
        val progress = highlight.timing.progressAt(time)
        when (animation) {
            LyricsAnimationMode.NONE -> drawGlyphs(canvas, highlight.word, alpha)
            LyricsAnimationMode.FADE -> {
                val fade = ease(elapsed, duration.takeIf { it > 0L } ?: 180L)
                drawGlyphs(canvas, highlight.word, (alpha * fade).roundToInt())
            }
            LyricsAnimationMode.VIVIMUSIC -> drawSweep(canvas, highlight.word, progress, alpha)
            LyricsAnimationMode.APPLE_MUSIC_V2 -> {
                if (progress >= 1f) {
                    drawGlyphs(canvas, highlight.word, alpha)
                } else {
                    highlight.characters.forEachIndexed { index, glyph ->
                        val reveal = (progress * highlight.characters.size - index).coerceIn(0f, 1f)
                        drawGlyphs(canvas, glyph, (alpha * reveal).roundToInt())
                    }
                }
            }
            LyricsAnimationMode.METRO_LYRICS, LyricsAnimationMode.SPICY_LYRICS -> Unit
        }
    }

    private fun drawMetroHighlight(
        canvas: Canvas,
        highlight: Highlight,
        time: Long,
        dim: Int,
        lit: Int,
        motion: Float
    ) {
        val timing = highlight.timing
        val progress = timing.progressAt(time)
        if (progress <= 0f) {
            drawGlyphs(canvas, highlight.word, dim)
            return
        }
        if (progress >= 1f) {
            drawGlyphs(canvas, highlight.word, lit)
            return
        }
        highlight.characters.forEachIndexed { index, glyph ->
            val reveal = (progress * highlight.characters.size - index).coerceIn(0f, 1f)
            val pulse = sin(PI * reveal).toFloat() * exp(-3f * reveal) * motion
            val pose = SpicyWordPose(1f + .10f * pulse, -.14f * pulse, pulse)
            drawSweep(canvas, glyph, reveal, lit, pose, dim)
        }
    }

    private fun applyPose(canvas: Canvas, glyphs: Glyphs, pose: SpicyWordPose) {
        canvas.translate(0f, pose.liftEm * paint.textSize)
        canvas.scale(pose.scale, pose.scale, glyphs.bounds.centerX(), glyphs.bounds.centerY())
    }

    private fun glyphs(from: Int, until: Int): Glyphs {
        val path = Path()
        layout.getSelectionPath(from, until, path)
        val bounds = RectF()
        path.computeBounds(bounds, true)
        return Glyphs(path, bounds, layout.isRtlCharAt(from))
    }

    private fun drawGlyphs(canvas: Canvas, glyphs: Glyphs, alpha: Int) {
        if (alpha <= 0) return
        canvas.save()
        canvas.clipPath(glyphs.path)
        paint.color = white(alpha)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawSweep(
        canvas: Canvas,
        glyphs: Glyphs,
        progress: Float,
        alpha: Int,
        pose: SpicyWordPose? = null,
        dim: Int = 0
    ) {
        if (alpha <= 0) return
        val bounds = glyphs.bounds
        val width = bounds.width()
        if ((progress <= 0f && pose == null) || width <= 0f) {
            drawGlyphs(canvas, glyphs, dim)
            return
        }
        val feather = minOf(12f, width * .4f)
        val origin = if (glyphs.rtl) bounds.right else bounds.left
        val direction = if (glyphs.rtl) -1f else 1f
        val reveal = (width + feather) * progress
        val front = origin + direction * reveal
        canvas.save()
        if (pose != null) applyPose(canvas, glyphs, pose)
        canvas.clipPath(glyphs.path)
        if (pose != null && pose.glow > 0f) {
            paint.setShadowLayer(5f * pose.glow, 0f, 0f, white((115 * pose.glow).roundToInt()))
        }
        paint.color = when {
            progress <= 0f -> white(dim)
            progress >= 1f -> white(alpha)
            else -> Color.WHITE
        }
        if (progress > 0f && progress < 1f) {
            paint.shader = LinearGradient(
                front - direction * feather, 0f, front, 0f,
                white(alpha), white(dim), Shader.TileMode.CLAMP
            )
        }
        layout.draw(canvas)
        paint.shader = null
        paint.clearShadowLayer()
        canvas.restore()
    }

    private fun white(alpha: Int): Int = Color.argb(alpha, 255, 255, 255)

    private data class TimedRange(val from: Int, val until: Int, val start: Long, val duration: Long) {
        fun progressAt(time: Long): Float = when {
            time < start -> 0f
            duration <= 0L -> 1f
            else -> ((time - start).toFloat() / duration).coerceIn(0f, 1f)
        }
    }
    private data class Glyphs(val path: Path, val bounds: RectF, val rtl: Boolean)
    private data class Highlight(
        val timing: TimedRange,
        val word: Glyphs,
        val characters: List<Glyphs>
    )

    private companion object {
        private fun ease(elapsed: Long, duration: Long): Float {
            val fraction = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
            return fraction * fraction * (3f - 2f * fraction)
        }
    }
}

package com.auralis.music.ui.lyrics.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.domain.model.Track
import kotlin.math.PI
import kotlin.math.sin

/** The same portrait frame is drawn by the panel preview and by the video encoder. */
internal class LiveLyricCard(
    val clip: LiveLyricClip,
    track: Track,
    private val artwork: Bitmap?,
    private val blurredArtwork: Bitmap?,
    lyricTypeface: Typeface,
    titleTypeface: Typeface,
    bodyTypeface: Typeface
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backdrop = LinearGradient(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
        Color.rgb(86, 57, 68), Color.rgb(27, 20, 28), Shader.TileMode.CLAMP)
    private val shade = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(),
        Color.argb(38, 0, 0, 0), Color.argb(164, 0, 0, 0), Shader.TileMode.CLAMP)
    private val imageBounds = RectF()
    private val footerArt = RectF(88f, 538f, 144f, 594f)
    private val artClip = Path().apply { addRoundRect(footerArt, 8f, 8f, Path.Direction.CW) }
    private val title = footerText(track.title, titleTypeface, 17f, Color.WHITE)
    private val artist = footerText(track.artist, bodyTypeface, 14f, 0xFFDDDADE.toInt())
    private val brand = footerText("AURALIS", titleTypeface, 11f, 0xFFBEB8BF.toInt())
    private val lines = clip.lines.map { CardLine(it, lyricTypeface) }

    fun draw(canvas: Canvas, elapsedMs: Long, width: Float, height: Float) {
        canvas.save()
        canvas.scale(width / WIDTH, height / HEIGHT)
        paint.color = Color.WHITE
        paint.shader = backdrop
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null
        blurredArtwork?.let { bitmap ->
            val phase = 2.0 * PI * elapsedMs / clip.durationMs
            val drift = (sin(phase) * 23).toFloat()
            val scale = maxOf((WIDTH + 64f) / bitmap.width, (HEIGHT + 64f) / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val left = (WIDTH - w) / 2 + drift
            val top = (HEIGHT - h) / 2 - drift
            imageBounds.set(left, top, left + w, top + h)
            paint.color = Color.WHITE
            canvas.drawBitmap(bitmap, null, imageBounds, paint)
        }
        paint.shader = shade
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        paint.shader = null
        paint.color = Color.argb(53, 16, 13, 19)
        canvas.drawRoundRect(67f, 233f, 413f, 616f, 24f, 24f, paint)

        val time = clip.lyricTimeAt(elapsedMs)
        val active = lines.indexOfLast { it.line.time <= time }
        val firstVisible = (active - 1).coerceIn(0, (lines.size - 4).coerceAtLeast(0))
        var y = 260f
        canvas.save()
        canvas.clipRect(88f, y, 392f, 526f)
        for (index in firstVisible until minOf(firstVisible + 4, lines.size)) {
            val line = lines[index]
            canvas.save()
            canvas.translate(88f, y)
            line.draw(canvas, time, index == active, index < active)
            canvas.restore()
            y += line.layout.height + 14
        }
        canvas.restore()

        artwork?.let { bitmap ->
            canvas.save()
            canvas.clipPath(artClip)
            val scale = maxOf(footerArt.width() / bitmap.width, footerArt.height() / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            imageBounds.set(footerArt.centerX() - w / 2, footerArt.centerY() - h / 2,
                footerArt.centerX() + w / 2, footerArt.centerY() + h / 2)
            paint.color = Color.WHITE
            canvas.drawBitmap(bitmap, null, imageBounds, paint)
            canvas.restore()
        } ?: run {
            paint.color = Color.argb(58, 255, 255, 255)
            canvas.drawRoundRect(footerArt, 8f, 8f, paint)
        }
        canvas.drawText(title.first, 157f, 554f, title.second)
        canvas.drawText(artist.first, 157f, 572f, artist.second)
        canvas.drawText(brand.first, 157f, 589f, brand.second)
        canvas.restore()
    }

    private fun footerText(text: String, font: Typeface, size: Float, color: Int): Pair<String, TextPaint> {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = size
            this.color = color
        }
        return TextUtils.ellipsize(text, paint, 235f, TextUtils.TruncateAt.END).toString() to paint
    }

    private class CardLine(val line: LyricLine, font: Typeface) {
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = 23f
        }
        val layout: StaticLayout = StaticLayout.Builder.obtain(line.text, 0, line.text.length, paint, 304)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        private val highlights = buildList {
            var cursor = 0
            for (word in line.words.orEmpty().flatMap { it.syllables ?: listOf(it) }) {
                val text = word.word.trim()
                if (text.isEmpty()) continue
                val start = line.text.indexOf(text, cursor)
                if (start == -1) continue
                cursor = start + text.length
                val path = Path()
                layout.getSelectionPath(start, cursor, path)
                val bounds = RectF()
                path.computeBounds(bounds, true)
                add(Highlight(word.time, word.duration, path, bounds, layout.isRtlCharAt(start)))
            }
        }

        fun draw(canvas: Canvas, time: Long, active: Boolean, past: Boolean) {
            paint.color = when {
                active && highlights.isEmpty() -> Color.WHITE
                past -> 0xABFFFFFF.toInt()
                active -> 0x7AFFFFFF
                else -> 0x51FFFFFF
            }
            layout.draw(canvas)
            if (!active) return
            paint.color = Color.WHITE
            for (word in highlights) {
                if (word.start > time) continue
                canvas.save()
                canvas.clipPath(word.path)
                if (word.duration != null && word.duration > 0 && time - word.start < word.duration) {
                    val bounds = word.bounds
                    val swept = bounds.width() * (time - word.start) / word.duration
                    if (word.rtl) canvas.clipRect(bounds.right - swept, bounds.top, bounds.right, bounds.bottom)
                    else canvas.clipRect(bounds.left, bounds.top, bounds.left + swept, bounds.bottom)
                }
                layout.draw(canvas)
                canvas.restore()
            }
        }
    }

    private data class Highlight(val start: Long, val duration: Long?, val path: Path, val bounds: RectF, val rtl: Boolean)

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 854
    }
}

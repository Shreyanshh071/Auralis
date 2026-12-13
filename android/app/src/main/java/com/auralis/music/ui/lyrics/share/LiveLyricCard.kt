package com.auralis.music.ui.lyrics.share

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.ColorUtils
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import com.auralis.music.domain.model.LyricsAnimationMode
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
    bodyTypeface: Typeface,
    animation: LyricsAnimationMode,
    measurer: TextMeasurer,
    playerFont: FontFamily?,
    lineSpacing: Float,
    private val brandLogo: Drawable?
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backdrop = LinearGradient(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
        Color.rgb(86, 57, 68), Color.rgb(27, 20, 28), Shader.TileMode.CLAMP)
    private val shade = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(),
        Color.argb(38, 0, 0, 0), Color.argb(164, 0, 0, 0), Shader.TileMode.CLAMP)
    private val coverVignette by lazy { createCoverVignette() }
    private val lyricShade = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(),
        intArrayOf(0x55000000, 0x89000000.toInt(), 0x90000000.toInt(), 0x63000000),
        floatArrayOf(0f, .31f, .68f, 1f), Shader.TileMode.CLAMP)
    private val cardBounds = RectF(67f, 233f, 413f, 616f)
    private val trackColor = track.dominantColor?.takeIf { it != 0 }?.let { ColorUtils.setAlphaComponent(it, 255) }
        ?: Color.rgb(86, 57, 68)
    private val animatedCardSurface by lazy {
        LinearGradient(
            cardBounds.left, cardBounds.top, cardBounds.right, cardBounds.bottom,
            ColorUtils.setAlphaComponent(ColorUtils.blendARGB(Color.rgb(25, 22, 28), trackColor, .20f), 125),
            ColorUtils.setAlphaComponent(ColorUtils.blendARGB(Color.rgb(18, 16, 21), trackColor, .10f), 155),
            Shader.TileMode.CLAMP
        )
    }
    private val imageBounds = RectF()
    private val footerArt = RectF(88f, 538f, 144f, 594f)
    private val artClip = Path().apply { addRoundRect(footerArt, 8f, 8f, Path.Direction.CW) }
    private val title = footerText(track.title, titleTypeface, 17f, Color.WHITE)
    private val artist = footerText(track.artist, bodyTypeface, 14f, 0xFFDDDADE.toInt())
    private val brandPaint = footerText("AURALIS", titleTypeface, 10.5f, 0xF2FFFFFF.toInt()).second.apply {
        letterSpacing = .13f
    }
    private val brandWidth = 36f + brandPaint.measureText("AURALIS")
    private val lines = clip.lines.mapIndexed { index, line ->
        if (animation == LyricsAnimationMode.SPICY_LYRICS) {
            SpicyCardLine(line, clip.spicyActiveEndsMs[index], measurer, playerFont, lineSpacing)
        } else {
            LiveLyricCardLine(line, clip.lineEndsMs[index], lyricTypeface, animation)
        }
    }
    init {
        brandLogo?.setBounds(165, 583, 179, 597)
        brandLogo?.setTint(0xC7FFFFFF.toInt())
    }

    private val lineAdvance = lines.map { it.height + LINE_GAP }
    private val blockHeight = lineAdvance.sum() - LINE_GAP
    private val lyricScale = minOf(1f, LYRIC_HEIGHT / (blockHeight + 8f).coerceAtLeast(1f))

    fun draw(canvas: Canvas, elapsedMs: Long, width: Float, height: Float, background: LiveLyricMotionBackground?) {
        canvas.save()
        canvas.scale(width / WIDTH, height / HEIGHT)
        if (background == null) drawStaticCover(canvas, elapsedMs)
        paint.color = Color.WHITE
        if (background?.animatedCover == true) {
            paint.shader = coverVignette
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
            paint.shader = lyricShade
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        } else {
            paint.shader = shade
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
        }
        paint.shader = if (background?.animatedCover == true) animatedCardSurface else null
        paint.color = if (background?.animatedCover == true) Color.WHITE else Color.argb(53, 16, 13, 19)
        canvas.drawRoundRect(cardBounds, 24f, 24f, paint)
        paint.shader = null
        drawLyricsAndFooter(canvas, elapsedMs)
        canvas.restore()
    }

    // Fade the moving frame into the soft album colors at all four edges.
    // The same shader runs on the preview canvas and the encoder's transparent overlay.
    private fun createCoverVignette(): Shader {
        val colors = blurredArtwork?.let { bitmap ->
            BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(WIDTH.toFloat() / bitmap.width, HEIGHT.toFloat() / bitmap.height)
                })
            }
        } ?: backdrop
        val mask = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x14000000, 0x24000000, 0x82000000.toInt(), 0xE8000000.toInt()),
            floatArrayOf(0f, .38f, .76f, 1f), Shader.TileMode.CLAMP
        ).apply {
            setLocalMatrix(Matrix().apply {
                setScale(WIDTH * .56f, HEIGHT * .54f)
                postTranslate(WIDTH * .5f, HEIGHT * .5f)
            })
        }
        return ComposeShader(colors, mask, PorterDuff.Mode.DST_IN)
    }

    private fun drawStaticCover(canvas: Canvas, elapsedMs: Long) {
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
    }

    private fun drawLyricsAndFooter(canvas: Canvas, elapsedMs: Long) {
        val time = clip.lyricTimeAt(elapsedMs)
        canvas.save()
        canvas.translate(88f, 260f)
        canvas.scale(lyricScale, lyricScale)
        lines.forEachIndexed { index, line ->
            line.draw(canvas, time)
            canvas.translate(0f, lineAdvance[index])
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
        paint.color = 0x24FFFFFF
        canvas.drawRoundRect(157f, 580f, 157f + brandWidth, 600f, 10f, 10f, paint)
        brandLogo?.draw(canvas)
        canvas.drawText("AURALIS", 185f, 594f, brandPaint)
    }

    private fun footerText(text: String, font: Typeface, size: Float, color: Int): Pair<String, TextPaint> {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = size
            this.color = color
        }
        return TextUtils.ellipsize(text, paint, 235f, TextUtils.TruncateAt.END).toString() to paint
    }

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 854
        private const val LINE_GAP = 12f
        private const val LYRIC_HEIGHT = 266f
    }
}

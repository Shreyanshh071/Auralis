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
import kotlin.math.ceil
import kotlin.math.sin

/** The same live frame is drawn by the panel preview and by the video encoder (Story or Card). */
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
    private val brandLogo: Drawable?,
    val story: Boolean = true
) {
    private val contentWidth: Int = if (story) 290 else (WIDTH - CARD_MARGIN.toInt() * 2)
    private val lines = clip.lines.mapIndexed { index, line ->
        if (animation == LyricsAnimationMode.SPICY_LYRICS) {
            SpicyCardLine(line, clip.spicyActiveEndsMs[index], measurer, playerFont, lineSpacing, contentWidth)
        } else {
            LiveLyricCardLine(line, clip.lineEndsMs[index], lyricTypeface, animation, contentWidth)
        }
    }
    private val lineAdvance = lines.map { it.height + LINE_GAP }
    private val blockHeight = (lineAdvance.sum() - LINE_GAP).coerceAtLeast(1f)

    val width: Int = WIDTH
    val height: Int = if (story) {
        HEIGHT
    } else {
        val raw = CARD_LYRICS_TOP + blockHeight + CARD_GAP_BELOW_LYRICS + CARD_FOOTER_SIZE + CARD_PAD_BOTTOM
        ((ceil(raw).toInt() + 1) and 1.inv()).coerceIn(220, HEIGHT)
    }

    private val lyricScale: Float = if (story) {
        minOf(1f, LYRIC_HEIGHT / (blockHeight + 8f).coerceAtLeast(1f))
    } else {
        val maxRoom = height - CARD_LYRICS_TOP - CARD_GAP_BELOW_LYRICS - CARD_FOOTER_SIZE - CARD_PAD_BOTTOM
        minOf(1f, maxRoom / (blockHeight + 4f).coerceAtLeast(1f))
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val backdrop = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
        Color.rgb(86, 57, 68), Color.rgb(27, 20, 28), Shader.TileMode.CLAMP)
    private val shade = LinearGradient(0f, 0f, 0f, height.toFloat(),
        Color.argb(38, 0, 0, 0), Color.argb(164, 0, 0, 0), Shader.TileMode.CLAMP)
    private val coverVignette by lazy { createCoverVignette() }
    private val lyricShade = LinearGradient(0f, 0f, 0f, height.toFloat(),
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

    private val footerArt: RectF = if (story) {
        RectF(88f, 538f, 144f, 594f)
    } else {
        val top = height - CARD_PAD_BOTTOM - CARD_FOOTER_SIZE
        RectF(CARD_MARGIN, top, CARD_MARGIN + CARD_FOOTER_SIZE, top + CARD_FOOTER_SIZE)
    }
    private val artClip = Path().apply { addRoundRect(footerArt, 8f, 8f, Path.Direction.CW) }

    private val footerTextX: Float = if (story) 157f else footerArt.right + 14f
    private val footerTextMaxW: Float = if (story) 235f else (width - CARD_MARGIN - footerTextX)
    private val title = footerText(track.title, titleTypeface, 17f, Color.WHITE, footerTextMaxW)
    private val artist = footerText(track.artist, bodyTypeface, 14f, 0xFFDDDADE.toInt(), footerTextMaxW)

    private val brandPaint = footerText("AURALIS", titleTypeface, 10.5f, 0xF2FFFFFF.toInt(), 200f).second.apply {
        letterSpacing = .13f
    }
    private val brandWidth = 36f + brandPaint.measureText("AURALIS")

    private val brandPillRect: RectF = if (story) {
        RectF(157f, 580f, 157f + brandWidth, 600f)
    } else {
        RectF(width - CARD_MARGIN - brandWidth, CARD_PAD_TOP, width - CARD_MARGIN, CARD_PAD_TOP + 20f)
    }

    init {
        val logoLeft = (brandPillRect.left + 8f).toInt()
        val logoTop = (brandPillRect.top + 3f).toInt()
        brandLogo?.setBounds(logoLeft, logoTop, logoLeft + 14, logoTop + 14)
        brandLogo?.setTint(0xC7FFFFFF.toInt())
    }

    fun draw(canvas: Canvas, elapsedMs: Long, targetWidth: Float, targetHeight: Float, background: LiveLyricMotionBackground?) {
        canvas.save()
        canvas.scale(targetWidth / width, targetHeight / height)
        if (background == null) drawStaticCover(canvas, elapsedMs)
        paint.color = Color.WHITE
        if (background?.animatedCover == true) {
            paint.shader = coverVignette
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = lyricShade
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        } else {
            paint.shader = shade
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }
        if (story) {
            paint.shader = if (background?.animatedCover == true) animatedCardSurface else null
            paint.color = if (background?.animatedCover == true) Color.WHITE else Color.argb(53, 16, 13, 19)
            canvas.drawRoundRect(cardBounds, 24f, 24f, paint)
        }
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
                    setScale(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
                })
            }
        } ?: backdrop
        val mask = RadialGradient(
            0f, 0f, 1f,
            intArrayOf(0x14000000, 0x24000000, 0x82000000.toInt(), 0xE8000000.toInt()),
            floatArrayOf(0f, .38f, .76f, 1f), Shader.TileMode.CLAMP
        ).apply {
            setLocalMatrix(Matrix().apply {
                setScale(width * .56f, height * .54f)
                postTranslate(width * .5f, height * .5f)
            })
        }
        return ComposeShader(colors, mask, PorterDuff.Mode.DST_IN)
    }

    private fun drawStaticCover(canvas: Canvas, elapsedMs: Long) {
        paint.color = Color.WHITE
        paint.shader = backdrop
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        blurredArtwork?.let { bitmap ->
            val phase = 2.0 * PI * elapsedMs / clip.durationMs
            val drift = (sin(phase) * 23).toFloat()
            val scale = maxOf((width + 64f) / bitmap.width, (height + 64f) / bitmap.height)
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val left = (width - w) / 2 + drift
            val top = (height - h) / 2 - drift
            imageBounds.set(left, top, left + w, top + h)
            paint.color = Color.WHITE
            canvas.drawBitmap(bitmap, null, imageBounds, paint)
        }
    }

    private fun drawLyricsAndFooter(canvas: Canvas, elapsedMs: Long) {
        val time = clip.lyricTimeAt(elapsedMs)
        val lyricsX = if (story) 88f else CARD_MARGIN
        val lyricsY = if (story) 260f else CARD_LYRICS_TOP

        canvas.save()
        canvas.translate(lyricsX, lyricsY)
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

        if (story) {
            canvas.drawText(title.first, footerTextX, 554f, title.second)
            canvas.drawText(artist.first, footerTextX, 572f, artist.second)
        } else {
            canvas.drawText(title.first, footerTextX, footerArt.top + 23f, title.second)
            canvas.drawText(artist.first, footerTextX, footerArt.top + 45f, artist.second)
        }

        paint.color = 0x24FFFFFF
        canvas.drawRoundRect(brandPillRect, 10f, 10f, paint)
        brandLogo?.draw(canvas)
        canvas.drawText("AURALIS", brandPillRect.left + 28f, brandPillRect.top + 14f, brandPaint)
    }

    private fun footerText(text: String, font: Typeface, size: Float, color: Int, maxWidth: Float): Pair<String, TextPaint> {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = size
            this.color = color
        }
        return TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString() to paint
    }

    companion object {
        const val WIDTH = 480
        const val HEIGHT = 854
        private const val LINE_GAP = 12f
        private const val LYRIC_HEIGHT = 266f

        private const val CARD_MARGIN = 32f
        private const val CARD_PAD_TOP = 24f
        private const val CARD_LYRICS_TOP = 64f
        private const val CARD_GAP_BELOW_LYRICS = 24f
        private const val CARD_FOOTER_SIZE = 56f
        private const val CARD_PAD_BOTTOM = 24f
    }
}

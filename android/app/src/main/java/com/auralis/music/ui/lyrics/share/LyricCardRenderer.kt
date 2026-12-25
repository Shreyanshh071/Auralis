package com.auralis.music.ui.lyrics.share

import com.auralis.music.ui.i18n.str

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import com.auralis.music.R
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.ui.lyrics.SpicyLyricsPresentation
import com.auralis.music.ui.lyrics.renderers.SpicyBackingText
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Draws the shareable lyric card: blurred artwork behind left-aligned lines, the Auralis mark top-right
 * and the song (art, title, artist) bottom-left. The share panel previews this exact bitmap, so what
 * the user sees is what gets saved or shared.
 */
object LyricCardRenderer {

    private const val CARD_WIDTH = 1080

    /** One design unit; the card is laid out as a 360-unit-wide card, like a phone-width preview. */
    private const val U = CARD_WIDTH / 360f

    /** Blurs the artwork once per track so re-rendering on every line toggle stays cheap. */
    fun prepareBackground(artwork: Bitmap): Bitmap {
        val downscaled = Bitmap.createScaledBitmap(artwork, 160, 160, true)
        val saturated = Bitmap.createBitmap(downscaled.width, downscaled.height, Bitmap.Config.ARGB_8888)
        Canvas(saturated).drawBitmap(
            downscaled, 0f, 0f,
            Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.2f) })
            }
        )
        if (downscaled !== artwork) downscaled.recycle()
        val blurred = fastBlur(saturated, 14)
        saturated.recycle()
        return blurred
    }

    fun renderCard(
        context: Context,
        trackTitle: String,
        artistName: String,
        lines: List<LyricLine>,
        artworkBitmap: Bitmap?,
        blurredBackground: Bitmap?,
        lyricTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        titleTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD),
        bodyTypeface: Typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL),
        story: Boolean = false
    ): Bitmap {
        if (story) {
            return renderStory(
                context = context,
                trackTitle = trackTitle,
                artistName = artistName,
                lines = lines,
                artworkBitmap = artworkBitmap,
                blurredBackground = blurredBackground,
                lyricTypeface = lyricTypeface,
                titleTypeface = titleTypeface,
                bodyTypeface = bodyTypeface
            )
        }
        val padH = 18 * U
        val padTop = 18 * U
        val padBottom = 18 * U
        val brandHeight = 25 * U
        val gapBrandToLyrics = 16 * U
        val gapLyricsToFooter = 20 * U
        val footerHeight = 44 * U
        val contentWidth = (CARD_WIDTH - 2 * padH).toInt()

        val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 16.5f * U
            typeface = lyricTypeface
            setShadowLayer(4 * U, 0f, U, AndroidColor.argb(70, 0, 0, 0))
        }
        val lyricText = SpannableStringBuilder().apply {
            for (line in lines) {
                val text = SpicyBackingText.displayText(line.text.trim(), line.isBackground)
                if (text.isEmpty()) continue
                if (isNotEmpty()) append('\n')
                val start = length
                append(text)
                if (line.isBackground) {
                    setSpan(StyleSpan(Typeface.ITALIC), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(RelativeSizeSpan(SpicyLyricsPresentation.BACKGROUND_SIZE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        val lyricLayout = buildLayout(lyricText, lyricPaint, contentWidth)

        val height = (padTop + brandHeight + gapBrandToLyrics + lyricLayout.height +
            gapLyricsToFooter + footerHeight + padBottom).toInt()
        val bitmap = Bitmap.createBitmap(CARD_WIDTH, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cardRect = RectF(0f, 0f, CARD_WIDTH.toFloat(), height.toFloat())
        val corner = 22 * U

        // ── Background ──
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(cardRect, corner, corner, Path.Direction.CW) })
        if (blurredBackground != null && !blurredBackground.isRecycled) {
            canvas.drawBitmap(
                blurredBackground,
                centerCropSource(blurredBackground.width, blurredBackground.height, cardRect),
                cardRect,
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
        } else {
            canvas.drawRect(cardRect, Paint().apply {
                shader = LinearGradient(
                    0f, 0f, CARD_WIDTH.toFloat(), height.toFloat(),
                    AndroidColor.rgb(74, 52, 60), AndroidColor.rgb(28, 22, 26), Shader.TileMode.CLAMP
                )
            })
        }
        // Even frosting so white text reads on any artwork, a touch deeper behind the footer.
        canvas.drawRect(cardRect, Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                intArrayOf(AndroidColor.argb(70, 0, 0, 0), AndroidColor.argb(85, 0, 0, 0), AndroidColor.argb(120, 0, 0, 0)),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        })
        canvas.restore()
        canvas.drawRoundRect(
            RectF(U / 2, U / 2, CARD_WIDTH - U / 2, height - U / 2), corner, corner,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = U
                color = AndroidColor.argb(46, 255, 255, 255)
            }
        )

        // ── Brand badge, top-right ──
        drawBrandBadge(
            context = context,
            canvas = canvas,
            rightEdge = CARD_WIDTH - padH,
            topEdge = padTop,
            badgeHeight = brandHeight,
            titleTypeface = titleTypeface
        )

        // ── Lyrics ──
        val lyricsTop = padTop + brandHeight + gapBrandToLyrics
        canvas.save()
        canvas.translate(padH, lyricsTop)
        lyricLayout.draw(canvas)
        canvas.restore()

        // ── Footer: art + title + artist ──
        val footerTop = lyricsTop + lyricLayout.height + gapLyricsToFooter
        val artSize = footerHeight
        val artRect = RectF(padH, footerTop, padH + artSize, footerTop + artSize)
        if (artworkBitmap != null && !artworkBitmap.isRecycled) {
            val rounded = roundedSquare(artworkBitmap, artSize.toInt(), 7 * U)
            canvas.drawBitmap(rounded, artRect.left, artRect.top, null)
            rounded.recycle()
        } else {
            canvas.drawRoundRect(artRect, 7 * U, 7 * U, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(70, 255, 255, 255)
            })
        }
        val textLeft = artRect.right + 12 * U
        val textWidth = CARD_WIDTH - padH - textLeft
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 14.5f * U
            typeface = titleTypeface
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(196, 255, 255, 255)
            textSize = 12.5f * U
            typeface = bodyTypeface
        }
        canvas.drawText(
            TextUtils.ellipsize(trackTitle, titlePaint, textWidth, TextUtils.TruncateAt.END).toString(),
            textLeft, baselineCentered(titlePaint, footerTop + artSize * 0.30f), titlePaint
        )
        canvas.drawText(
            TextUtils.ellipsize(artistName, artistPaint, textWidth, TextUtils.TruncateAt.END).toString(),
            textLeft, baselineCentered(artistPaint, footerTop + artSize * 0.74f), artistPaint
        )

        return bitmap
    }

    /**
     * 9:16 story layout (1080x1920): full-bleed blurred artwork backdrop with a centered
     * frosted glass card holding the lyrics and song credit + Auralis badge.
     */
    private fun renderStory(
        context: Context,
        trackTitle: String,
        artistName: String,
        lines: List<LyricLine>,
        artworkBitmap: Bitmap?,
        blurredBackground: Bitmap?,
        lyricTypeface: Typeface,
        titleTypeface: Typeface,
        bodyTypeface: Typeface
    ): Bitmap {
        val storyHeight = 1920
        val panelW = 760f
        val panelMaxH = 1280f
        val panelPad = 52f
        val panelRadius = 44f
        val storyThumb = 128f
        val bandPad = 40f
        val contentW = (panelW - panelPad * 2).toInt()
        val bandH = bandPad * 2 + storyThumb
        val lyricRoom = (panelMaxH - panelPad * 2 - bandH).toInt()

        val lyricText = SpannableStringBuilder().apply {
            for (line in lines) {
                val text = SpicyBackingText.displayText(line.text.trim(), line.isBackground)
                if (text.isEmpty()) continue
                if (isNotEmpty()) append('\n')
                val start = length
                append(text)
                if (line.isBackground) {
                    setSpan(StyleSpan(Typeface.ITALIC), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(RelativeSizeSpan(SpicyLyricsPresentation.BACKGROUND_SIZE), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }

        val ladder = floatArrayOf(58f, 54f, 50f, 46f, 42f, 38f, 34f, 30f)
        var chosenLayout: StaticLayout? = null
        for (size in ladder) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textSize = size
                typeface = lyricTypeface
                setShadowLayer(4f, 0f, 1.5f, AndroidColor.argb(64, 0, 0, 0))
            }
            val layout = buildLayout(lyricText, paint, contentW)
            chosenLayout = layout
            if (layout.height <= lyricRoom) break
        }
        val lyricLayout = chosenLayout!!
        val drawnLyricHeight = min(lyricLayout.height, lyricRoom)

        val panelH = panelPad + drawnLyricHeight + panelPad + bandH
        val left = (CARD_WIDTH - panelW) / 2f
        val top = (storyHeight - panelH) / 2f
        val panelRect = RectF(left, top, left + panelW, top + panelH)
        val bandTop = panelRect.bottom - bandH

        val bitmap = Bitmap.createBitmap(CARD_WIDTH, storyHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fullRect = RectF(0f, 0f, CARD_WIDTH.toFloat(), storyHeight.toFloat())

        // ── Full-bleed blurred backdrop ──
        if (blurredBackground != null && !blurredBackground.isRecycled) {
            canvas.drawBitmap(
                blurredBackground,
                centerCropSource(blurredBackground.width, blurredBackground.height, fullRect),
                fullRect,
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
        } else {
            canvas.drawRect(fullRect, Paint().apply {
                shader = LinearGradient(
                    0f, 0f, CARD_WIDTH.toFloat(), storyHeight.toFloat(),
                    AndroidColor.rgb(74, 52, 60), AndroidColor.rgb(24, 19, 24), Shader.TileMode.CLAMP
                )
            })
        }
        canvas.drawRect(fullRect, Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, storyHeight.toFloat(),
                AndroidColor.argb(46, 0, 0, 0), AndroidColor.argb(140, 0, 0, 0), Shader.TileMode.CLAMP
            )
        })

        // ── Centered frosted card + lighter footer band ──
        val panelPath = Path().apply { addRoundRect(panelRect, panelRadius, panelRadius, Path.Direction.CW) }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        fillPaint.color = 0x16000000
        canvas.drawRoundRect(panelRect, panelRadius, panelRadius, fillPaint)
        fillPaint.color = 0x20FFFFFF
        canvas.drawRoundRect(panelRect, panelRadius, panelRadius, fillPaint)

        canvas.save()
        canvas.clipPath(panelPath)
        fillPaint.color = 0x18FFFFFF
        canvas.drawRect(panelRect.left, bandTop, panelRect.right, panelRect.bottom, fillPaint)
        canvas.restore()

        canvas.drawRoundRect(
            panelRect, panelRadius, panelRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2f
                color = 0x28FFFFFF
            }
        )

        // ── Lyrics inside frosted card ──
        val x = left + panelPad
        canvas.save()
        canvas.clipRect(x, top + panelPad, x + contentW, top + panelPad + drawnLyricHeight)
        canvas.translate(x, top + panelPad)
        lyricLayout.draw(canvas)
        canvas.restore()

        // ── Footer: art + title + artist + Auralis mark ──
        val thumbY = bandTop + bandPad
        val artRect = RectF(x, thumbY, x + storyThumb, thumbY + storyThumb)
        if (artworkBitmap != null && !artworkBitmap.isRecycled) {
            val rounded = roundedSquare(artworkBitmap, storyThumb.toInt(), 20f)
            canvas.drawBitmap(rounded, artRect.left, artRect.top, null)
            rounded.recycle()
        } else {
            canvas.drawRoundRect(artRect, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(70, 255, 255, 255)
            })
        }

        val textX = x + storyThumb + 28f
        val room = left + panelW - panelPad - textX
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.WHITE
            textSize = 35f
            typeface = titleTypeface
        }
        val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE0FFFFFF.toInt()
            textSize = 32f
            typeface = bodyTypeface
        }
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xA6FFFFFF.toInt()
            textSize = 24f
            typeface = titleTypeface
            letterSpacing = 0.12f
        }

        val lineH = 42f
        var baseline = thumbY + (storyThumb - lineH * 3) / 2f + lineH - 10f
        canvas.drawText(
            TextUtils.ellipsize(trackTitle, titlePaint, room, TextUtils.TruncateAt.END).toString(),
            textX, baseline, titlePaint
        )
        baseline += lineH
        canvas.drawText(
            TextUtils.ellipsize(artistName, artistPaint, room, TextUtils.TruncateAt.END).toString(),
            textX, baseline, artistPaint
        )
        baseline += lineH
        var brandX = textX
        val iconDrawable = try {
            androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_auralis_tour_logo)?.mutate()?.apply {
                setTint(0xA6FFFFFF.toInt())
            }
        } catch (_: Exception) {
            null
        }
        if (iconDrawable != null) {
            val markH = 22f
            val markW = markH * (560f / 540f)
            iconDrawable.setBounds(
                brandX.toInt(),
                (baseline - markH + 2f).toInt(),
                (brandX + markW).toInt(),
                (baseline + 2f).toInt()
            )
            iconDrawable.draw(canvas)
            brandX += markW + 8f
        }
        canvas.drawText("AURALIS", brandX, baseline, brandPaint)

        return bitmap
    }

    /** Saves the card to Pictures/Auralis. */
    fun saveToGallery(context: Context, bitmap: Bitmap, trackTitle: String): Uri? {
        val sanitizedTitle = trackTitle.replace(Regex("[^a-zA-Z0-9_]"), "_").take(30)
        val filename = "Auralis_${sanitizedTitle}_${System.currentTimeMillis()}.png"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Auralis")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    /** Hands the card to the system share sheet through the app's FileProvider. */
    fun shareImage(context: Context, bitmap: Bitmap, trackTitle: String, artistName: String) {
        val cacheFolder = File(context.cacheDir, "shared_lyrics").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val imageFile = File(cacheFolder, "lyric_card_${System.currentTimeMillis()}.png")
        FileOutputStream(imageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        val contentUri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imageFile
        )

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            putExtra(Intent.EXTRA_TEXT, "$trackTitle — $artistName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, str(R.string.share_lyric_card)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun buildLayout(text: CharSequence, paint: TextPaint, width: Int): StaticLayout =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.28f)
                .setIncludePad(false)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, paint, width, Layout.Alignment.ALIGN_NORMAL, 1.28f, 0f, false)
        }

    private fun baselineCentered(paint: Paint, centerY: Float): Float {
        val fm = paint.fontMetrics
        return centerY - (fm.ascent + fm.descent) / 2f
    }

    /** Draws a unified Liquid Glass pill containing the crisp Auralis vector emblem and wordmark. */
    private fun drawBrandBadge(
        context: Context,
        canvas: Canvas,
        rightEdge: Float,
        topEdge: Float,
        badgeHeight: Float,
        titleTypeface: Typeface
    ) {
        val brandText = "AURALIS"
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb(245, 255, 255, 255)
            textSize = 10.2f * U
            typeface = titleTypeface
            letterSpacing = 0.12f
            textAlign = Paint.Align.LEFT
        }

        val iconDrawable = try {
            androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_auralis_tour_logo)?.mutate()?.apply {
                setTint(AndroidColor.argb(248, 255, 255, 255))
            }
        } catch (_: Exception) {
            null
        }

        val iconHeight = 14f * U
        val iconWidth = if (iconDrawable != null) iconHeight * (560f / 540f) else 0f
        val iconGap = if (iconDrawable != null) 6.5f * U else 0f
        val padStart = if (iconDrawable != null) 9.5f * U else 12f * U
        val padEnd = 10.5f * U
        val textWidth = brandPaint.measureText(brandText)

        val pillWidth = padStart + iconWidth + iconGap + textWidth + padEnd
        val pillRect = RectF(rightEdge - pillWidth, topEdge, rightEdge, topEdge + badgeHeight)
        val pillRadius = badgeHeight / 2f
        val pillCy = pillRect.centerY()

        // Subtle dark ambient backing so the glass capsule stays legible on bright album art.
        canvas.drawRoundRect(
            pillRect,
            pillRadius,
            pillRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.argb(72, 8, 8, 12)
            }
        )
        // Soft top-to-bottom frosted highlight.
        canvas.drawRoundRect(
            pillRect,
            pillRadius,
            pillRadius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    pillRect.left, pillRect.top,
                    pillRect.left, pillRect.bottom,
                    intArrayOf(
                        AndroidColor.argb(42, 255, 255, 255),
                        AndroidColor.argb(14, 255, 255, 255),
                        AndroidColor.argb(22, 255, 255, 255)
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
        )
        // Specular hairline rim.
        val inset = 0.45f * U
        canvas.drawRoundRect(
            RectF(pillRect.left + inset, pillRect.top + inset, pillRect.right - inset, pillRect.bottom - inset),
            pillRadius - inset,
            pillRadius - inset,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.9f * U
                shader = LinearGradient(
                    pillRect.left, pillRect.top,
                    pillRect.left, pillRect.bottom,
                    AndroidColor.argb(96, 255, 255, 255),
                    AndroidColor.argb(28, 255, 255, 255),
                    Shader.TileMode.CLAMP
                )
            }
        )

        if (iconDrawable != null) {
            val iconLeft = (pillRect.left + padStart).toInt()
            val iconTop = (pillCy - iconHeight / 2f).toInt()
            iconDrawable.setBounds(
                iconLeft,
                iconTop,
                (iconLeft + iconWidth).toInt(),
                (iconTop + iconHeight).toInt()
            )
            iconDrawable.draw(canvas)
        }

        val textBounds = Rect()
        brandPaint.getTextBounds(brandText, 0, brandText.length, textBounds)
        val textBaseline = pillCy - (textBounds.top + textBounds.bottom) / 2f
        val textX = pillRect.left + padStart + iconWidth + iconGap
        canvas.drawText(brandText, textX, textBaseline, brandPaint)
    }

    private fun centerCropSource(srcW: Int, srcH: Int, dst: RectF): Rect {
        val dstRatio = dst.width() / dst.height()
        val srcRatio = srcW.toFloat() / srcH
        return if (srcRatio > dstRatio) {
            val w = (srcH * dstRatio).toInt()
            val left = (srcW - w) / 2
            Rect(left, 0, left + w, srcH)
        } else {
            val h = (srcW / dstRatio).toInt()
            val top = (srcH - h) / 2
            Rect(0, top, srcW, top + h)
        }
    }

    private fun roundedSquare(bitmap: Bitmap, size: Int, radius: Float): Bitmap {
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, centerCropSource(bitmap.width, bitmap.height, rect), rect, paint)
        return output
    }

    /**
     * Fast in-place StackBlur implementation without native dependencies.
     */
    private fun fastBlur(sentBitmap: Bitmap, radius: Int): Bitmap {
        val bitmap = sentBitmap.copy(sentBitmap.config ?: Bitmap.Config.ARGB_8888, true)
        if (radius < 1) return bitmap

        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi: Int
        var yw: Int
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (idx in 0 until 256 * divsum) {
            dv[idx] = idx / divsum
        }

        yw = 0
        yi = 0

        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

        y = 0
        while (y < h) {
            bsum = 0
            gsum = 0
            rsum = 0
            boutsum = 0
            goutsum = 0
            routsum = 0
            binsum = 0
            ginsum = 0
            rinsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = (p and 0x0000ff)
                rbs = r1 - kotlin.math.abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]
                    ginsum += sir[1]
                    binsum += sir[2]
                } else {
                    routsum += sir[0]
                    goutsum += sir[1]
                    boutsum += sir[2]
                }
                i++
            }
            stackpointer = radius

            x = 0
            while (x < w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (y == 0) {
                    vmin[x] = min(x + radius + 1, wm)
                }
                p = pix[yw + vmin[x]]

                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = (p and 0x0000ff)

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]

                yi++
                x++
            }
            yw += w
            y++
        }

        x = 0
        while (x < w) {
            bsum = 0
            gsum = 0
            rsum = 0
            boutsum = 0
            goutsum = 0
            routsum = 0
            binsum = 0
            ginsum = 0
            rinsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = max(0, yp) + x

                sir = stack[i + radius]

                sir[0] = r[yi]
                sir[1] = g[yi]
                sir[2] = b[yi]

                rbs = r1 - kotlin.math.abs(i)

                rsum += r[yi] * rbs
                gsum += g[yi] * rbs
                bsum += b[yi] * rbs

                if (i > 0) {
                    rinsum += sir[0]
                    ginsum += sir[1]
                    binsum += sir[2]
                } else {
                    routsum += sir[0]
                    goutsum += sir[1]
                    boutsum += sir[2]
                }

                if (i < hm) {
                    yp += w
                }
                i++
            }
            yi = x
            stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (-0x1000000 and pix[yi]) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (x == 0) {
                    vmin[y] = min(y + r1, hm) * w
                }
                p = x + vmin[y]

                sir[0] = r[p]
                sir[1] = g[p]
                sir[2] = b[p]

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]

                yi += w
                y++
            }
            x++
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
        return bitmap
    }
}

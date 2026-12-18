package com.auralis.music.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.auralis.music.data.local.AuralisDatabase
import com.auralis.music.data.local.ImportedLyricsStore
import com.auralis.music.data.network.AudioStreamResolver
import com.auralis.music.data.network.LyricsClient
import com.auralis.music.data.repository.LyricsRepositoryImpl
import com.auralis.music.data.service.AuralisAudioPlayer
import com.auralis.music.domain.model.LyricsData
import com.auralis.music.domain.model.Track
import com.auralis.music.domain.model.SyncType
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class CarLyricArtwork(context: Context, private val player: AuralisAudioPlayer) {
    private val repository by lazy {
        val db = AuralisDatabase.getInstance(context.applicationContext)
        LyricsRepositoryImpl(LyricsClient(), db.lyricsDao(), db.negativeLyricsDao())
    }

    suspend fun load(track: Track): LyricsData? = withContext(Dispatchers.IO) {
        val video = AudioStreamResolver.getMatchedVideoId(track.id) ?: track.id
        val seconds = AudioStreamResolver.getEffectiveDurationSec(track.id, track.duration)
        ImportedLyricsStore.read(track.id) ?: ImportedLyricsStore.read(video) ?: withTimeoutOrNull(15_000) {
            repository.getLyrics(track.title, track.artist, seconds, video,
                album = track.album, channelTitle = track.channelTitle,
                durationMs = player.durationMs.value.takeIf { it > 0 } ?: seconds * 1000,
                audioLeadingSilenceMs = player.audioLeadingSilenceMs.value)
        }
    }?.takeIf { it.syncType != SyncType.PLAIN }

    fun render(data: LyricsData, position: Long): Pair<String, ByteArray>? {
        val lines = data.lines.filter { !it.isInstrumental && !it.isBackground }
        val index = lines.indexOfLast { it.time <= position }
        val line = lines.getOrNull(index) ?: return null
        val pieces = line.words.orEmpty().flatMap { it.syllables?.takeIf { s -> s.isNotEmpty() } ?: listOf(it) }
        val count = pieces.count { it.time <= position }
        val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(22, 27, 32))
        fun draw(text: CharSequence, color: Int, size: Float, y: Float, bold: Boolean): Int {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textSize = size
                typeface = if (bold) Typeface.create("sans-serif", Typeface.BOLD) else Typeface.DEFAULT
            }
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, 350)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(4)
                .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            canvas.save()
            canvas.translate(25f, y)
            layout.draw(canvas)
            canvas.restore()
            return layout.height
        }
        val previous = lines.getOrNull(index - 1)?.text.orEmpty()
        val next = lines.getOrNull(index + 1)?.text.orEmpty()
        draw(previous, Color.LTGRAY, 23f, 30f, false)
        val text = android.text.SpannableString(line.text)
        var cursor = 0
        pieces.take(count).forEach { part ->
            val start = line.text.indexOf(part.word.trim(), cursor, ignoreCase = true)
            if (start >= 0 && part.word.isNotBlank()) {
                cursor = start + part.word.trim().length
                text.setSpan(android.text.style.ForegroundColorSpan(Color.rgb(179, 245, 208)), start, cursor, 0)
            }
        }
        val height = draw(text, Color.WHITE, 34f, 130f, true)
        if (height < 160) draw(next, Color.LTGRAY, 22f, (145 + height).toFloat(), false)
        val bytes = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            out.toByteArray()
        }
        bitmap.recycle()
        return "$index:$count" to bytes
    }
}

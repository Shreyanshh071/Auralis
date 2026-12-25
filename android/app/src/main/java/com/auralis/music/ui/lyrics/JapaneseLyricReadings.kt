package com.auralis.music.ui.lyrics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.auralis.music.data.datastore.ContentSettingsStore
import com.auralis.music.domain.lyrics.LyricsRomanizer
import com.auralis.music.domain.model.LyricWord
import com.auralis.music.domain.model.RomanizationScript
import com.auralis.music.ui.screens.lyrics.LyricsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** True when the subtitle payload contains pronunciation rather than meaning. */
internal val LocalLyricsContainTranscription = staticCompositionLocalOf { false }

internal fun showLyricSubtitle(
    showRomanized: Boolean,
    hasAlignedReadings: Boolean,
    containsTranscription: Boolean
): Boolean = if (containsTranscription) !hasAlignedReadings else !showRomanized

@Composable
internal fun rememberJapaneseLyricReadings(text: String): List<LyricsRomanizer.JapaneseReading> {
    val settings by ContentSettingsStore.current.collectAsState()
    val japaneseContext = LocalJapaneseRomanizationContext.current
    val pronunciationRequested = LocalLyricsContainTranscription.current ||
        (settings.romanizationEnabled && RomanizationScript.JAPANESE in settings.romanizedScripts)
    if (!pronunciationRequested ||
        (!japaneseContext && !LyricsRomanizer.hasJapaneseKana(text))) return emptyList()
    return key(text, japaneseContext) {
        val readings by produceState(emptyList<LyricsRomanizer.JapaneseReading>()) {
            value = withContext(Dispatchers.Default) { LyricsRomanizer.japaneseReadings(text, japaneseContext) }
        }
        readings
    }
}

private data class ReadingGroup(val start: Int, val end: Int, val romaji: String? = null)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JapaneseLyricReadings(
    text: String,
    readings: List<LyricsRomanizer.JapaneseReading>,
    words: List<LyricWord>?,
    positionMs: () -> Long,
    active: Boolean,
    style: TextStyle,
    color: Color
) {
    val groups = remember(text, readings) {
        buildList {
            var cursor = 0
            for (reading in readings) {
                if (reading.start > cursor) add(ReadingGroup(cursor, reading.start))
                add(ReadingGroup(reading.start, reading.end, reading.romaji))
                cursor = reading.end
            }
            if (cursor < text.length) add(ReadingGroup(cursor, text.length))
        }
    }
    val timedSpans = remember(text, words) { LyricsEngine.mapWordsToLineSpans(text, words) }
    val arrangement = when (style.textAlign) {
        TextAlign.Center -> Arrangement.Center
        TextAlign.Right, TextAlign.End -> Arrangement.End
        else -> Arrangement.Start
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = arrangement,
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (group in groups) {
            val timed = remember(group, timedSpans) {
                timedSpans.filter { it.startIndex < group.end && group.start < it.endIndex }.map { it.word }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.graphicsLayer {
                if (active && timed.isNotEmpty()) {
                    val now = positionMs()
                    var progress = 0f
                    for (word in timed) progress += LyricsEngine.calculateWordProgress(word, now)
                    progress /= timed.size
                    alpha = .48f + .52f * progress
                }
            }) {
                Text(text.substring(group.start, group.end), style = style, color = color)
                Text(group.romaji.orEmpty().ifEmpty { " " }, style = style.copy(
                    fontSize = style.fontSize * .36f,
                    lineHeight = style.fontSize * .46f,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified
                ), color = color.copy(alpha = color.alpha * .78f), maxLines = 1)
            }
        }
    }
}

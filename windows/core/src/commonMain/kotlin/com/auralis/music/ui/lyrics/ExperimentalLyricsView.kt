package com.auralis.music.ui.lyrics


import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.auralis.music.ui.components.clickable
import com.auralis.music.ui.components.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sync
import com.auralis.music.ui.components.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import com.auralis.music.ui.components.IconButton
import androidx.compose.material3.MaterialTheme
import com.auralis.music.ui.components.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.auralis.music.domain.model.LyricLine
import com.auralis.music.domain.model.LyricWord
import com.auralis.music.domain.model.LyricsData
import com.auralis.music.domain.model.SyncType
import com.auralis.music.domain.model.Track
import com.auralis.music.data.service.PlaybackClockSource
import com.auralis.music.ui.screens.lyrics.LyricsEngine
import com.auralis.music.ui.theme.LocalAppearanceSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the sung line rests, as a fraction of the lyrics viewport. Every lyrics style uses it. */
const val LYRICS_ANCHOR_RATIO = 0.35f
private val LYRICS_ITEM_FALLBACK_HEIGHT_DP = 68.dp
private val LYRICS_ITEM_GAP_DP = 16.dp
private val LYRICS_FADE_TOP_DP = 44.dp
private val LYRICS_FADE_BOTTOM_DP = 120.dp
private const val LYRICS_PREVIEW_TIME = 8000L

/**
 * Top and bottom fading edge modifier for a floating depth effect.
 */
fun Modifier.fadingEdge(
    top: Dp = LYRICS_FADE_TOP_DP,
    bottom: Dp = LYRICS_FADE_BOTTOM_DP
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        // This modifier owns an offscreen layer; erase its previous translucent
        // contents before painting the moving lyrics and applying the edge mask.
        drawRect(Color.Transparent, blendMode = BlendMode.Clear)
        drawContent()
        val topPx = top.toPx()
        val bottomPx = bottom.toPx()
        if (topPx > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    1f to Color.Black,
                    startY = 0f,
                    endY = topPx
                ),
                blendMode = BlendMode.DstIn
            )
        }
        if (bottomPx > 0f) {
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black,
                    1f to Color.Transparent,
                    startY = size.height - bottomPx,
                    endY = size.height
                ),
                blendMode = BlendMode.DstIn
            )
        }
    }

/**
 * Timestamp container for genuine word-level karaoke timing.
 */
data class ExperimentalWordTimestamp(
    val text: String,
    val startTime: Double,
    val endTime: Double?,
    val hasTrailingSpace: Boolean = true
)

/**
 * Adapts only genuine provider word timing for the Experimental renderer.
 * A null list means line-level timing; a null [ExperimentalWordTimestamp.endTime]
 * means the provider supplied a start but no measurable interval.
 */
fun resolveExperimentalWordTimestamps(
    line: LyricLine,
    syncType: SyncType
): List<ExperimentalWordTimestamp>? {
    val sourceWords = line.words
    if (syncType != SyncType.RICHSYNC || sourceWords.isNullOrEmpty()) return null

    return sourceWords.mapIndexed { index, word ->
        ExperimentalWordTimestamp(
            text = word.word,
            startTime = word.time / 1000.0,
            endTime = word.duration
                ?.takeIf { it > 0L }
                ?.let { (word.time + it) / 1000.0 },
            hasTrailingSpace = index < sourceWords.lastIndex
        )
    }
}

/**
 * Some rich-sync files stretch a middle word across an instrumental break and
 * place the following word at the break's end. Repair only the displayed timing:
 * a multi-second outlier finishes its sweep at the line's normal word pace.
 *
 * CRITICAL: Subsequent words MUST ALWAYS remain anchored to their true audio start
 * timestamps. Never bring subsequent words forward in time (which caused highlights
 * to rush ahead of the singer at hyper speed on held notes and ballads).
 */
fun presentationWordTimestamps(words: List<ExperimentalWordTimestamp>): List<ExperimentalWordTimestamp> {
    if (words.size < 2) return words
    val ordinaryDurationsMs = words.mapNotNull { word ->
        word.endTime?.let { (it - word.startTime) * 1000.0 }
            ?.takeIf { it in 1.0..900.0 }
    }.sorted()
    if (ordinaryDurationsMs.isEmpty()) return words
    val medianMs = ordinaryDurationsMs[ordinaryDurationsMs.size / 2]
    val maxSweepMs = maxOf(600.0, medianMs * 1.75)

    return words.mapIndexed { index, word ->
        val start = word.startTime
        val end = word.endTime
        val nextStart = words.getOrNull(index + 1)?.startTime
        if (end == null || nextStart == null || nextStart <= start) {
            word
        } else {
            val durationMs = (end - start) * 1000.0
            // Only cap visual sweep for genuine multi-second instrumental rest anomalies
            // (e.g. provider attached a multi-second musical rest before the next word to this word's end).
            val anomalous = durationMs > 4_000.0 &&
                durationMs > medianMs * 6.0 && nextStart >= end - 0.2
            if (!anomalous) {
                word
            } else {
                val visualEnd = minOf(end, nextStart, start + maxSweepMs / 1000.0)
                word.copy(startTime = start, endTime = visualEnd)
            }
        }
    }
}

/** Exact source-timed sweep, or an instantaneous step when the end is unknown. */
fun experimentalWordProgress(
    word: ExperimentalWordTimestamp,
    currentPositionMs: Long
): Float {
    val startMs = word.startTime * 1000.0
    val endMs = word.endTime?.times(1000.0)
    if (endMs == null || endMs <= startMs) {
        return if (currentPositionMs.toDouble() >= startMs) 1f else 0f
    }
    return ((currentPositionMs.toDouble() - startMs) / (endMs - startMs))
        .coerceIn(0.0, 1.0)
        .toFloat()
}

private fun experimentalWordIsComplete(
    word: ExperimentalWordTimestamp,
    currentPositionMs: Long
): Boolean {
    val boundaryMs = (word.endTime ?: word.startTime) * 1000.0
    return currentPositionMs.toDouble() >= boundaryMs
}

data class ShapedTimedRange(
    val start: Int,
    val end: Int,
    val visibleStart: Int,
    val visibleEnd: Int,
    val completedStart: Int,
    val completedEnd: Int
)

/** Portion of a shaped word already sung by this timed fragment. */
fun shapedFragmentSweep(range: ShapedTimedRange, progress: Float, complete: Boolean): Pair<Float, Float> {
    val length = (range.visibleEnd - range.visibleStart).coerceAtLeast(1).toFloat()
    val start = if (complete) range.completedStart else range.start
    val end = if (complete) range.completedEnd.toFloat()
        else range.start + (range.end - range.start) * progress.coerceIn(0f, 1f)
    return ((start - range.visibleStart) / length).coerceIn(0f, 1f) to
        ((end - range.visibleStart) / length).coerceIn(0f, 1f)
}

/**
 * Keep provider fragments separate while giving the last fragment of each visible word
 * responsibility for any conjunct, vowel mark, or punctuation its own substring misses.
 */
fun mapShapedTimedRanges(
    text: String,
    words: List<ExperimentalWordTimestamp>,
    isBackground: Boolean = false
): List<ShapedTimedRange?> {
    var cursor = 0
    val spans = words.mapIndexed { index, word ->
        val token = word.text.let {
            if (isBackground) it.removePrefix(if (index == 0) "(" else "")
                .removeSuffix(if (index == words.lastIndex) ")" else "")
            else it
        }.trim()
        if (token.isEmpty()) return@mapIndexed null
        val start = text.indexOf(token, cursor)
        if (start < 0) return@mapIndexed null
        val end = start + token.length
        cursor = end
        start until end
    }
    return spans.mapIndexed { index, span ->
        if (span == null) return@mapIndexed null
        val start = span.first
        val end = span.last + 1
        var visibleStart = start
        while (visibleStart > 0 && !text[visibleStart - 1].isWhitespace()) visibleStart--
        var visibleEnd = end
        while (visibleEnd < text.length && !text[visibleEnd].isWhitespace()) visibleEnd++
        val followedByFragment = spans.asSequence().drop(index + 1).filterNotNull()
            .firstOrNull()?.first?.let { it < visibleEnd } ?: false
        ShapedTimedRange(
            start = start,
            end = end,
            visibleStart = visibleStart,
            visibleEnd = visibleEnd,
            completedStart = if (followedByFragment) start else visibleStart,
            completedEnd = if (followedByFragment) end else visibleEnd
        )
    }
}

private fun experimentalCharacterProgress(
    word: ExperimentalWordTimestamp,
    currentPositionMs: Long,
    characterIndex: Int,
    characterCount: Int
): Float {
    val wordProgress = experimentalWordProgress(word, currentPositionMs)
    if (word.endTime == null) return wordProgress
    val count = characterCount.coerceAtLeast(1).toDouble()
    return ((wordProgress - characterIndex / count) * count)
        .coerceIn(0.0, 1.0)
        .toFloat()
}

/**
 * A line start contains no information about its individual word onsets.
 * Keep line-only sources out of the word renderer rather than inventing timing.
 */
fun createFallbackPresentationTokens(
    mainText: String,
    lineTimeMs: Long
): List<ExperimentalWordTimestamp> {
    return emptyList()
}

/**
 * Reference token pulse behavior:
 * - Linear rise over 125ms
 * - Decay over 625ms (750ms total)
 * - Horizontal scale contribution: 0.025 * pulse
 * - Vertical scale contribution: 0.015 * pulse
 */
fun experimentalTokenPulse(timeSinceStartMs: Float): Float {
    return if (timeSinceStartMs in 0f..750f) {
        if (timeSinceStartMs < 125f) timeSinceStartMs / 125f
        else (1f - (timeSinceStartMs - 125f) / 625f).coerceAtLeast(0f)
    } else 0f
}

/**
 * Reference character nudge behavior:
 * - N = 0.038 * sin(pi * c) * exp(-3 * c)
 * - Horizontal contribution: 0.3 * N
 * - Vertical contribution: N
 * where c is the normalized character progress within the active token.
 */
fun experimentalCharacterNudge(c: Float): Float {
    return if (c in 0f..1f) {
        0.038f * sin(PI.toFloat() * c) * exp(-3f * c)
    } else 0f
}

private data class HyphenGroupWord(
    val pos: Int,
    val size: Int,
    val isLast: Boolean,
    val groupStartMs: Long,
    val groupEndMs: Long
)

private fun String.containsRtl(): Boolean {
    for (c in this) {
        val directionality = Character.getDirectionality(c).toInt()
        if (directionality == Character.DIRECTIONALITY_RIGHT_TO_LEFT.toInt() ||
            directionality == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC.toInt()
        ) {
            return true
        }
    }
    return false
}

// Conjunct-safe split (see toShapingClusters): plain grapheme clusters broke Indic conjuncts.
private fun String.toGraphemeClusters(): List<String> = toShapingClusters()

sealed class ExperimentalLyricsListItem {
    data class Line(val index: Int, val line: LyricLine) : ExperimentalLyricsListItem()
    data class Indicator(
        val afterLineIndex: Int,
        val gapStartMs: Long,
        val gapEndMs: Long
    ) : ExperimentalLyricsListItem()
}

/**
 * Identifies active line indices supporting simultaneous singers and overlapping lines.
 * Delegates to [LyricsEngine.findVisualActiveLineIndices] to guarantee that lines remain
 * highlighted across gaps until the next subsequent lyric begins.
 */
fun findExperimentalActiveLineIndices(
    lines: List<LyricLine>,
    position: Long
): Set<Int> = LyricsEngine.findVisualActiveLineIndices(lines, position, 0L)

data class ExperimentalPendingSeekTarget(
    val lineIndex: Int,
    val targetTimeMs: Long,
    val requestId: Long,
    val timestamp: Long = System.currentTimeMillis()
)

/** A delayed decoder/remote report may land beyond the first 350 ms of a phrase. */
fun ExperimentalPendingSeekTarget.hasReached(positionMs: Long, nowMs: Long, playing: Boolean): Boolean {
    val elapsed = (nowMs - timestamp).coerceIn(0L, 6000L)
    return positionMs >= targetTimeMs - 350L &&
        positionMs <= targetTimeMs + 350L + if (playing) elapsed * 2L else 0L
}

/**
 * Experimental Lyrics presentation.
 *
 * Distinct from standard Auralis MetroLyrics:
 * - Employs a custom floating Box layout with independent staggered coordinate animations.
 * - Supports multiple simultaneous active lines.
 * - Respects vocal agent positioning: v1 -> Left, v2 -> Right, v1000 -> Center.
 * - Positions background vocals centered, italicized, and scaled to 70% of base typography.
 * - Applies soft progressive dimming falloff away from active lines.
 * - Uses kinetic word typography on genuine RichSync tracks.
 * - Preserves strict line illumination on LINE_SYNC without synthetic word pacing.
 */
/** Active Spicy glyphs swell beyond their measured row; an offscreen texture clips that ink
 * even with clip=false. Only the out-of-focus rows need a blur texture. */
fun Modifier.lyricsBlurLayer(enabled: Boolean, activeSpicy: Boolean,
    overflow: androidx.compose.ui.unit.Dp = 0.dp,
    radius: androidx.compose.ui.unit.Density.() -> Float): Modifier =
    if (!enabled || activeSpicy) this else this
        .layout { measurable, constraints ->
            val outset = overflow.roundToPx()
            val content = measurable.measure(constraints.offset(horizontal = outset * 2, vertical = outset * 2))
            layout((content.width - outset * 2).coerceAtLeast(0), (content.height - outset * 2).coerceAtLeast(0)) {
                content.place(-outset, -outset)
            }
        }.graphicsLayer {
        compositingStrategy = CompositingStrategy.Offscreen
        val sigma = radius(this)
        renderEffect = if (sigma > .1f) androidx.compose.ui.graphics.BlurEffect(sigma, sigma,
            androidx.compose.ui.graphics.TileMode.Decal) else null
        clip = false
    }.drawWithContent {
        drawRect(Color.Transparent, blendMode = BlendMode.Clear)
        drawContent()
    }.padding(overflow)

@Suppress("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExperimentalLyricsView(
    lyrics: LyricsData?,
    positionState: State<Long>,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    isBuffering: Boolean = false,
    lyricsClockSource: PlaybackClockSource? = null,
    offsetMs: Long = 0L,
    onOffsetChange: ((Long) -> Unit)? = null,
    onSearchManually: (() -> Unit)? = null,
    headerContent: (@Composable () -> Unit)? = null,
    footerContent: (@Composable () -> Unit)? = null,
    track: Track? = null,
    standardLyricsBlur: Boolean = com.auralis.music.ui.theme.LocalAppearanceSettings.current.standardLyricsBlur,
    showCredits: Boolean = true,
    bottomInset: Dp = 12.dp
) {
    val lyricsUi = LocalLyricsUi.current
    val visualsActive = com.auralis.music.ui.player.LocalPlaybackVisualsActive.current
    val windowCovered = com.auralis.music.ui.player.LocalWindowCovered.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val appearance = LocalAppearanceSettings.current
    val spicyStyle = com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(appearance.lyricsAnimation) == com.auralis.music.domain.model.LyricsAnimationMode.SPICY_LYRICS
    val lyricsAnchorRatio = if (spicyStyle) .48f else LYRICS_ANCHOR_RATIO

    val rawLines = lyrics?.lines.orEmpty()
    val effectiveLines = remember(rawLines) {
        rawLines
            .map { if (lyrics?.provider == com.auralis.music.domain.model.LyricsProvider.SPICY_LYRICS) it
                else com.auralis.music.data.parser.WordTiming.splitMergedWordsInLine(it) }
            .filter { it.text.isNotBlank() || it.words?.any { w -> w.word.isNotBlank() } == true }
    }

    val playbackDurationMs = (track?.duration ?: 0L) * 1000L
    val rawFirstLineTime = effectiveLines.firstOrNull { !it.isInstrumental && (!spicyStyle || !it.isBackground) }?.time ?: 0L
    val introDurationMs = remember(effectiveLines, playbackDurationMs, spicyStyle) {
        val isValidIntro = rawFirstLineTime >= (if (spicyStyle) SPICY_INTERLUDE_MINIMUM_MS else 1500L) &&
            (spicyStyle || playbackDurationMs <= 0L || rawFirstLineTime < playbackDurationMs - 5000L)
        if (isValidIntro) rawFirstLineTime else 0L
    }

    val isSynced = (lyrics?.syncType != SyncType.PLAIN || effectiveLines.any { it.time > 0L }) && effectiveLines.isNotEmpty()
    val hasWordTimings = remember(effectiveLines) { effectiveLines.any { it.hasWordTiming } }
    val spicyVocalTimeline = remember(effectiveLines) { SpicyVocalTimeline(effectiveLines) }

    // Keep the fast clock in a State object. Passing a Long to every list row made the
    // entire visible lyrics list recompose about 40 times per second.
    val currentPositionState = remember { mutableLongStateOf(positionState.value + offsetMs) }

    val isIntroActiveState = remember(isSynced, introDurationMs) {
        derivedStateOf {
            if (!isSynced || introDurationMs < 1500L) return@derivedStateOf false
            currentPositionState.longValue < introDurationMs
        }
    }
    val introTimeState = remember {
        derivedStateOf {
            currentPositionState.longValue.coerceAtLeast(0L)
        }
    }

    // Spicy Lyrics' dots sit where the words start and are about a lowercase letter tall.
    val dotsAlignment = when (appearance.lyricsTextPosition.lowercase()) {
        "left" -> Alignment.Start
        "right" -> Alignment.End
        else -> Alignment.CenterHorizontally
    }
    val baseLyricSize = 34f
    val dotsSize = (baseLyricSize * (appearance.lyricsTextSize / 22f) * 0.58f).dp

    val mergedLyricsList = remember(effectiveLines, playbackDurationMs, lyrics?.durationMs, appearance.lyricsAnimation) {
        val list = mutableListOf<ExperimentalLyricsListItem>()
        val breaks = phoneInstrumentalBreaks(effectiveLines)
        effectiveLines.forEachIndexed { index, line ->
            list.add(ExperimentalLyricsListItem.Line(index, line))
            breaks[index]?.let { (start, end) ->
                list.add(ExperimentalLyricsListItem.Indicator(index, start, end))
            }
        }
        list
    }

    // MetroLyrics speaker-aware layout (7.7): engaged only for MetroLyrics and only when the
    // source names two or more vocalists; otherwise null and every line renders as before.
    val speakerStyles = remember(effectiveLines, appearance.lyricsAnimation) {
        MetroSpeakerLayout.forAppearance(effectiveLines, appearance)
    }
    // Singer sides (v1 left / v2 right) only for real duets. A one-singer song follows the
    // text-position setting whichever source answered: an untagged interim copy and the tagged
    // word-synced upgrade must lay out the same, or the view jumps from centre to left mid-song.
    val hasMultipleVocalists = remember(effectiveLines) { MetroSpeakerLayout.build(effectiveLines) != null }

    // Reset key: only changes on song change (or track identity change), not on same-song lyrics stage upgrades.
    val lyricsResetKey: Any? = track?.id?.takeIf { it.isNotBlank() } ?: lyrics

    val initialActiveLyricIndex = remember(lyricsResetKey) {
        if (effectiveLines.isNotEmpty()) {
            LyricsEngine.findActiveLyricIndex(effectiveLines, positionState.value, offsetMs)
        } else -1
    }

    // Interactive & selection state
    var activeLineIndices by remember { mutableStateOf(emptySet<Int>()) }
    var authoritativeTargetIndex by rememberSaveable(lyricsResetKey) { mutableIntStateOf(initialActiveLyricIndex) }
    var scrollRequestId by remember { mutableLongStateOf(0L) }
    var pendingSeekTarget by remember { mutableStateOf<ExperimentalPendingSeekTarget?>(null) }
    // True only once the player's position has been seen moving; gates every forward carry.
    var clockAdvancing by remember { mutableStateOf(false) }

    var deferredCurrentLineIndex by rememberSaveable(lyricsResetKey) {
        mutableIntStateOf(if (initialActiveLyricIndex >= 0) initialActiveLyricIndex else 0)
    }
    var lastPreviewTime by rememberSaveable { mutableLongStateOf(0L) }
    var isAutoScrollEnabled by rememberSaveable { mutableStateOf(appearance.autoScrollLyrics) }

    var isSelectionModeActive by rememberSaveable { mutableStateOf(false) }
    val selectedIndices = remember { mutableStateListOf<Int>() }
    var shareLyricsText by remember { mutableStateOf("") }
    var showShareSheet by remember { mutableStateOf(false) }

    lyricsUi.backHandler(isSelectionModeActive) {
        isSelectionModeActive = false
        selectedIndices.clear()
    }

    // Continuous playback clock interpolator (idles cleanly when paused or window is occluded)
    LaunchedEffect(lyrics, effectiveLines, isPlaying, isBuffering, lyricsClockSource, offsetMs, spicyStyle, visualsActive, windowCovered) {
        if (!visualsActive || windowCovered) return@LaunchedEffect
        if (effectiveLines.isEmpty()) {
            activeLineIndices = emptySet()
            return@LaunchedEffect
        }

        var lastBasePos = positionState.value
        var lastRawPos = lyricsClockSource?.rawPositionMs() ?: positionState.value
        var rawAdvancing = false

        while (isActive) {
            val entryPos = positionState.value
            val now = System.currentTimeMillis()
            val clockSourcePlaying = lyricsClockSource?.isPlaying() ?: isPlaying
            val clockSourceBuffering = isBuffering || (lyricsClockSource?.isBuffering() == true)
            val rawPos = lyricsClockSource?.rawPositionMs() ?: entryPos
            // "Playing" flips on before audio reaches the output (tap-to-seek on a paused song).
            // Until the raw reading actually moves forward, nothing may run ahead of it.
            rawAdvancing = advanceConfirmed(
                rawAdvancing, lastRawPos, rawPos, clockSourcePlaying && !clockSourceBuffering
            )
            lastRawPos = rawPos
            if (clockAdvancing != rawAdvancing) clockAdvancing = rawAdvancing

            // Prefer positionState.value when actively advancing (smoothly interpolated at 60fps
            // by rememberLyricsClock), falling back to rawPos if clock is uninitialized or lagging.
            val basePos = if (lyricsClockSource != null) {
                if (entryPos > 0L && kotlin.math.abs(entryPos - rawPos) <= 1500L) {
                    entryPos
                } else {
                    rawPos
                }
            } else {
                entryPos
            }

            // Check pending seek target convergence/timeout:
            // The seek is in-flight until audio is actually advancing at/near the target,
            // the player is ready (not buffering), and minimum dispatch time has elapsed.
            val pending = pendingSeekTarget
            val isSeekingInFlight = if (pending != null) {
                val hasAudioReached = pending.hasReached(rawPos, now, clockSourcePlaying)
                val hasConverged = hasAudioReached && !clockSourceBuffering &&
                    (rawAdvancing || !clockSourcePlaying)
                // Resuming a paused song can take longer than a seek; hold the pin while
                // playback is merely starting up, so the tapped line waits for the audio.
                val isTimedOut = (now - pending.timestamp) > 1500L &&
                    (rawAdvancing || !clockSourcePlaying || (now - pending.timestamp) > 6000L)
                if (hasConverged || isTimedOut) {
                    pendingSeekTarget = null
                    false
                } else {
                    true
                }
            } else false

            if (basePos != lastBasePos) lastBasePos = basePos

            val currentPos = if (isSeekingInFlight && pending != null) {
                // Pin strictly to the seek target timestamp so lyrics don't run ahead during buffering
                pending.targetTimeMs + offsetMs
            } else {
                // positionState already carries the raw audio clock by at most 100 ms.
                // Adding a second extrapolation here made every word run early.
                basePos + offsetMs
            }
            currentPositionState.longValue = currentPos

            if (isSeekingInFlight && pending != null) {
                val target = pending.lineIndex
                if (authoritativeTargetIndex != target) {
                    authoritativeTargetIndex = target
                }
                if (deferredCurrentLineIndex != target) {
                    deferredCurrentLineIndex = target
                }
                val forcedActive = setOf(target)
                if (activeLineIndices != forcedActive) {
                    activeLineIndices = forcedActive
                }
            } else {
                val initialActiveIndices = if (spicyStyle) spicyVocalTimeline.highlightedIndices(currentPos)
                    else findExperimentalActiveLineIndices(effectiveLines, currentPos)

                // Expand to include paired lead/background lines
                val newActiveIndices = initialActiveIndices.toMutableSet()
                for (i in initialActiveIndices) {
                    if (!spicyStyle && effectiveLines.getOrNull(i)?.isBackground == true) {
                        for (j in i - 1 downTo 0) {
                            if (effectiveLines.getOrNull(j)?.isBackground == false) {
                                newActiveIndices.add(j)
                                break
                            }
                        }
                    }
                }

                if (newActiveIndices != activeLineIndices) {
                    activeLineIndices = newActiveIndices
                }

                val primaryLine = LyricsEngine.findActiveLyricIndex(effectiveLines, currentPos)
                if (primaryLine != authoritativeTargetIndex) {
                    // Before the first line (-1) the view must follow the intro too: a song change
                    // seeds this from the previous song's end position, and keeping that through
                    // the next song's intro left the new lyrics parked at their last lines.
                    authoritativeTargetIndex = primaryLine
                    deferredCurrentLineIndex = primaryLine.coerceAtLeast(0)
                }
            }

            if (!isSeekingInFlight && !clockSourcePlaying && !clockSourceBuffering && positionState.value == entryPos) {
                snapshotFlow { positionState.value != entryPos || pendingSeekTarget != null }
                    .first { it }
            } else {
                withFrameMillis { }
            }
        }
    }

    val initialFirstVisibleIndex = remember(lyricsResetKey) {
        if (initialActiveLyricIndex >= 0) {
            val mappedIndex = mergedLyricsList.indexOfFirst {
                it is ExperimentalLyricsListItem.Line && it.index == initialActiveLyricIndex
            }
            if (mappedIndex >= 0) (mappedIndex - 1).coerceAtLeast(0) else 0
        } else 0
    }
    val listState = rememberSaveable(lyricsResetKey, saver = LazyListState.Saver) {
        LazyListState(
            firstVisibleItemIndex = initialFirstVisibleIndex,
            firstVisibleItemScrollOffset = 0
        )
    }
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    var isUserInteracting by remember { mutableStateOf(false) }
    var hasInitialCentered by remember { mutableStateOf(false) }
    var lastCenteredIndex by remember { mutableIntStateOf(-1) }
    var followingScrollJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val followingMotion = remember(lyricsResetKey) { LyricsScrollSpring() }
    val beginManualScroll: () -> Unit = {
        followingScrollJob?.cancel()
        followingMotion.reset()
        if (!isSelectionModeActive) {
            isAutoScrollEnabled = false
            isUserInteracting = true
            lastPreviewTime = System.currentTimeMillis()
        }
    }

    // Lyrics for the same song can arrive in stages (cached/plain, then an interim synced
    // copy, then the final word-synced upgrade) â€” each delivery is a new `lyrics` object even
    // though the song hasn't changed. Resetting scroll state on every one of those snapped the
    // list back to the top and re-jumped to the current line each time, which is the visible
    // "freeze then jump" during loading. Only hard-reset when the song itself changes; let a
    // same-song lyrics upgrade flow through the normal (animated) follow-the-line effect below.
    LaunchedEffect(lyricsResetKey) {
        isAutoScrollEnabled = appearance.autoScrollLyrics
        authoritativeTargetIndex = initialActiveLyricIndex
        deferredCurrentLineIndex = if (initialActiveLyricIndex >= 0) initialActiveLyricIndex else 0
        isSelectionModeActive = false
        selectedIndices.clear()
        hasInitialCentered = false
        lastCenteredIndex = -1
        pendingSeekTarget = null
    }

    LaunchedEffect(appearance.autoScrollLyrics) {
        followingScrollJob?.cancel()
        if (appearance.autoScrollLyrics) lastCenteredIndex = -1
        isAutoScrollEnabled = appearance.autoScrollLyrics
    }

    val activeListIndexState = remember(mergedLyricsList, hasWordTimings, isSynced, spicyStyle) {
        derivedStateOf {
            val isLineOnlyFallback = !hasWordTimings && isSynced
            val curPos = currentPositionState.longValue
            val curIdx = if (isLineOnlyFallback || authoritativeTargetIndex < 0) {
                // currentPositionState already includes the user's offset.
                LyricsEngine.findActiveLyricIndex(effectiveLines, curPos, 0L)
            } else {
                authoritativeTargetIndex
            }
            val isSeeking = pendingSeekTarget != null
            val activeIndicatorIndex = if (!isSeeking) {
                mergedLyricsList.indexOfFirst {
                    it is ExperimentalLyricsListItem.Indicator &&
                    curPos >= it.gapStartMs && curPos <= it.gapEndMs
                }
            } else -1

            if (activeIndicatorIndex >= 0) {
                activeIndicatorIndex
            } else {
                val scrollLine = if (spicyStyle) SpicyLyricsPresentation.scrollAnchor(effectiveLines, curPos, curIdx) else curIdx
                val lineIdx = mergedLyricsList.indexOfFirst {
                    it is ExperimentalLyricsListItem.Line && it.index == scrollLine
                }
                if (lineIdx >= 0) lineIdx else 0
            }
        }
    }

    val isCurrentLineCentered by remember(activeListIndexState, listState, isUserInteracting) {
        derivedStateOf {
            if (isUserInteracting || listState.isScrollInProgress) return@derivedStateOf false
            val activeIdx = activeListIndexState.value
            if (activeIdx !in mergedLyricsList.indices) return@derivedStateOf true
            val layoutInfo = listState.layoutInfo
            val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIdx } ?: return@derivedStateOf false
            val viewportHeight = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
            if (viewportHeight <= 0) return@derivedStateOf false
            val targetCenterY = layoutInfo.viewportStartOffset + (viewportHeight * lyricsAnchorRatio)
            val itemCenterY = item.offset + (item.size / 2f)
            kotlin.math.abs(itemCenterY - targetCenterY) < 100f
        }
    }

    val shouldShowResyncButton by remember(isAutoScrollEnabled, isCurrentLineCentered, isSynced, isSelectionModeActive, appearance.autoScrollLyrics) {
        derivedStateOf {
            if (!isSynced || isSelectionModeActive) return@derivedStateOf false
            if (appearance.autoScrollLyrics) {
                !isAutoScrollEnabled
            } else {
                !isCurrentLineCentered
            }
        }
    }

    val lyricRowHeights = remember(lyricsResetKey) { mutableMapOf<Int, Int>() }
    val centerActiveLine: suspend (targetIndex: Int, animate: Boolean) -> Unit = { targetIndex, animate ->
        if (targetIndex in mergedLyricsList.indices) {
            if (animate) listState.smoothCenterLyric(targetIndex, lyricsAnchorRatio, lyricRowHeights, followingMotion)
            else {
                // Initial layout only: measure the actual row before establishing
                // the anchor. Every later seek/idle return uses the single animation.
                listState.scrollToItem(targetIndex)
                withFrameMillis { }
                val info = listState.layoutInfo
                info.visibleItemsInfo.firstOrNull { it.index == targetIndex }?.let { item ->
                    val anchor = info.viewportStartOffset +
                        (info.viewportEndOffset - info.viewportStartOffset) * lyricsAnchorRatio
                    listState.scrollBy(item.offset + item.size / 2f - anchor)
                }
            }
        }
    }
    val followLine: (Int) -> Unit = { index ->
        followingScrollJob?.cancel()
        val animate = hasInitialCentered
        lastCenteredIndex = index
        hasInitialCentered = true
        followingScrollJob = scope.launch { centerActiveLine(index, animate) }
    }

    val resyncLyrics: () -> Unit = {
        if (appearance.autoScrollLyrics) {
            isAutoScrollEnabled = true
        }
        lastPreviewTime = 0L
        isUserInteracting = false
        pendingSeekTarget = null
        val target = LyricsEngine.findActiveLyricIndex(effectiveLines, currentPositionState.longValue)
        if (target != -1) {
            authoritativeTargetIndex = target
            deferredCurrentLineIndex = target
        }
        val activeIndex = if (target != -1) {
            mergedLyricsList.indexOfFirst {
                it is ExperimentalLyricsListItem.Line && it.index == target
            }.takeIf { it >= 0 } ?: activeListIndexState.value
        } else {
            activeListIndexState.value
        }
        if (activeIndex in mergedLyricsList.indices) {
            // Mark it handled first so the follow-the-line effect (restarted by re-enabling
            // auto scroll) does not launch a second, competing scroll to the same line.
            followLine(activeIndex)
        }
    }

    // Same as the standard view: with auto scroll on, resume following 1.5s after the user
    // stops scrolling (unless they are selecting lines), instead of waiting for Re-sync.
    LaunchedEffect(
        appearance.autoScrollLyrics,
        isAutoScrollEnabled,
        listState.isScrollInProgress,
        isSelectionModeActive,
        isSynced,
        lastPreviewTime
    ) {
        if (!appearance.autoScrollLyrics || !isSynced || isAutoScrollEnabled ||
            listState.isScrollInProgress || isSelectionModeActive
        ) return@LaunchedEffect
        delay(1_500L)
        resyncLyrics()
    }

    val lyricsNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && kotlin.math.abs(available.y) > 0.5f) {
                    beginManualScroll()
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput &&
                    (kotlin.math.abs(consumed.y) > 0.5f || kotlin.math.abs(available.y) > 0.5f)
                ) {
                    beginManualScroll()
                }
                return super.onPostScroll(consumed, available, source)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                isUserInteracting = false
                return super.onPostFling(consumed, available)
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            isUserInteracting = false
        }
    }

    LaunchedEffect(activeListIndexState, isSynced, isAutoScrollEnabled, mergedLyricsList) {
        if (!isSynced || !isAutoScrollEnabled) return@LaunchedEffect
        snapshotFlow {
            Triple(activeListIndexState.value, isUserInteracting, isSelectionModeActive)
        }
            .distinctUntilChanged()
            .collectLatest { (activeIndex, interacting, selecting) ->
                if (interacting || selecting) {
                    followingScrollJob?.cancel()
                    return@collectLatest
                }
                if (activeIndex !in mergedLyricsList.indices) return@collectLatest

                if (activeIndex != lastCenteredIndex || !hasInitialCentered) followLine(activeIndex)
            }
    }

    val playbackActiveForView = isPlaying || isBuffering || (lyricsClockSource?.isPlaying() == true)
    androidx.compose.runtime.CompositionLocalProvider(
        com.auralis.music.ui.player.LocalPlaybackActive provides playbackActiveForView
    ) {
    Column(modifier.fillMaxSize().padding(bottom = bottomInset)) {
    BoxWithConstraints(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier.weight(1f).fillMaxWidth()
    ) {
        val viewportHeight = maxHeight
        val topPadding = (viewportHeight * lyricsAnchorRatio - 40.dp).coerceAtLeast(32.dp)
        val bottomPadding = (viewportHeight * (1f - lyricsAnchorRatio) + 60.dp).coerceAtLeast(180.dp)

        if (effectiveLines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = lyricsUi.strings.noLyricsAvailable(),
                    fontSize = 18.sp,
                    color = Color.White.copy(alpha = 0.5f)
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .then(lyricsUi.resyncBackdropModifier())
                    .fillMaxSize()
                    .then(lyricsUi.manualScrollModifier(listState, beginManualScroll))
                    .fadingEdge(top = 44.dp, bottom = LYRICS_FADE_BOTTOM_DP)
                    .nestedScroll(lyricsNestedScrollConnection),
                contentPadding = PaddingValues(
                    top = topPadding,
                    bottom = bottomPadding,
                    start = 0.dp,
                    end = 0.dp
                ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                itemsIndexed(
                    items = mergedLyricsList,
                    key = { listIndex, listItem ->
                        when (listItem) {
                            is ExperimentalLyricsListItem.Line -> "exp_line_${listItem.line.time}_${listItem.index}"
                            is ExperimentalLyricsListItem.Indicator -> "exp_indicator_${listItem.gapStartMs}_${listItem.gapEndMs}_$listIndex"
                        }
                    }
                ) { listIndex, listItem ->
                    when (listItem) {
                        is ExperimentalLyricsListItem.Line -> {
                            val index = listItem.index
                            val line = listItem.line
                            val isActiveLine = activeLineIndices.contains(index)
                            val pairedMainLineIndex = if (line.isBackground) {
                                (index - 1 downTo 0).firstOrNull { effectiveLines.getOrNull(it)?.isBackground == false } ?: -1
                            } else -1

                            val pairedStartMs = effectiveLines.getOrNull(pairedMainLineIndex)?.time
                            val isInGapWithMain by remember(pairedStartMs, line.time, line.isBackground) {
                                derivedStateOf {
                                    pairedStartMs != null && line.isBackground &&
                                        currentPositionState.longValue in pairedStartMs..line.time
                                }
                            }

                            val speakerStyle = speakerStyles?.getOrNull(index)
                            val bgVisible = !isAutoScrollEnabled || (line.isBackground && (activeLineIndices.contains(pairedMainLineIndex) || activeLineIndices.contains(index) || isInGapWithMain))
                            val blurGeometry by remember(listIndex, listState, activeListIndexState, spicyStyle) {
                                derivedStateOf {
                                    // Spicy soft focus follows the phrase index, not each
                                    // scrolling pixel. Keep scrolling out of row composition.
                                    if (spicyStyle) LyricsBlurGeometry(Float.NaN, Float.NaN, 0f, 0f)
                                    else resolveLyricsBlurGeometry(
                                        layoutInfo = listState.layoutInfo,
                                        lineIndex = listIndex,
                                        activeIndex = activeListIndexState.value,
                                        fallbackActiveFraction = lyricsAnchorRatio
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                if (index == 0 && isIntroActiveState.value) {
                                    InstrumentalIntroIndicator(
                                        currentTimeMsState = introTimeState,
                                        introDurationMs = introDurationMs,
                                        isMetroLyrics = true,
                                        horizontalAlignment = dotsAlignment,
                                        dotSize = dotsSize,
                                        modifier = Modifier.padding(horizontal = 10.dp),
                                        onSkipIntro = { onSeekTo(introDurationMs) }
                                    )
                                }
                                if (index == 0 && !isSynced) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = Color.White.copy(alpha = 0.12f),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
                                        modifier = Modifier.padding(top = 4.dp, bottom = 18.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Info,
                                                contentDescription = null,
                                                tint = Color.White.copy(alpha = 0.70f),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = lyricsUi.strings.unsyncedLyrics(),
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = Color.White.copy(alpha = 0.85f)
                                            )
                                        }
                                    }
                                }

                                val prevLineItem = mergedLyricsList.getOrNull(listIndex - 1) as? ExperimentalLyricsListItem.Line
                                val nextLineItem = mergedLyricsList.getOrNull(listIndex + 1) as? ExperimentalLyricsListItem.Line
                                val isPrevSelected = prevLineItem != null && selectedIndices.contains(prevLineItem.index)
                                val isNextSelected = nextLineItem != null && selectedIndices.contains(nextLineItem.index)

                                ExperimentalLyricsLine(
                                    index = index,
                                    line = line,
                                    nextLineTime = effectiveLines.getOrNull(index + 1)?.time,
                                    isSynced = isSynced,
                                    isActiveLine = isActiveLine,
                                    bgVisible = bgVisible,
                                    isSelected = selectedIndices.contains(index),
                                    isPrevSelected = isPrevSelected,
                                    isNextSelected = isNextSelected,
                                    isSelectionModeActive = isSelectionModeActive,
                                    currentPositionState = currentPositionState,
                                    lyricsTextSize = baseLyricSize * (appearance.lyricsTextSize / 22f),
                                    lyricsLineSpacing = appearance.lyricsLineSpacing.coerceIn(1.1f, 1.6f),
                                    expressiveAccent = Color.White,
                                    lyricsTextPosition = appearance.lyricsTextPosition,
                                    isAutoScrollEnabled = isAutoScrollEnabled,
                                    displayedCurrentLineIndex = deferredCurrentLineIndex,
                                    syncType = lyrics?.syncType ?: SyncType.PLAIN,
                                    standardBlur = standardLyricsBlur,
                                    lineCenterPx = blurGeometry.lineCenterPx,
                                    activeLineCenterPx = blurGeometry.activeLineCenterPx,
                                    viewportStartPx = blurGeometry.viewportStartPx,
                                    viewportEndPx = blurGeometry.viewportEndPx,
                                    speakerStyle = speakerStyle,
                                    useAgentSides = hasMultipleVocalists,
                                    onSizeChanged = { lyricRowHeights[listIndex] = it },
                                    onClick = {
                                        if (isSelectionModeActive) {
                                            if (selectedIndices.contains(index)) {
                                                selectedIndices.remove(index)
                                                if (selectedIndices.isEmpty()) isSelectionModeActive = false
                                            } else if (selectedIndices.size < 5) {
                                                selectedIndices.add(index)
                                            } else {
                                                lyricsUi.showMessage(lyricsUi.strings.selectUpTo5Lines())
                                            }
                                        } else if (appearance.changeLyricsOnTap) {
                                            followingMotion.reset()
                                            val reqId = ++scrollRequestId
                                            pendingSeekTarget = ExperimentalPendingSeekTarget(
                                                lineIndex = index,
                                                targetTimeMs = line.time,
                                                requestId = reqId
                                            )
                                            authoritativeTargetIndex = index
                                            deferredCurrentLineIndex = index
                                            activeLineIndices = setOf(index)
                                            currentPositionState.longValue = line.time + offsetMs
                                            if (appearance.autoScrollLyrics) {
                                                isAutoScrollEnabled = true
                                            }
                                            isUserInteracting = false
                                            lastPreviewTime = 0L
                                            onSeekTo(line.time)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionModeActive) {
                                            isSelectionModeActive = true
                                            selectedIndices.add(index)
                                        }
                                    }
                                )
                            }
                        }
                        is ExperimentalLyricsListItem.Indicator -> {
                            val indicatorVisible = isSynced &&
                                currentPositionState.longValue >= (listItem.gapStartMs - if (spicyStyle) 0L else 300L) &&
                                currentPositionState.longValue <= listItem.gapEndMs
                            LyricsIntervalIndicator(
                                gapStartMs = listItem.gapStartMs,
                                gapEndMs = listItem.gapEndMs,
                                currentPositionMs = currentPositionState.longValue,
                                visible = indicatorVisible,
                                color = Color.White,
                                isMetroLyrics = true,
                                dotsAlignment = dotsAlignment,
                                dotSize = dotsSize,
                                modifier = Modifier.padding(horizontal = 10.dp),
                                onSkip = { onSeekTo(listItem.gapEndMs) }
                            )
                        }
                    }
                }

                if (!isSynced && onSearchManually != null) {
                    item(key = "unsynced_manual_search") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp, bottom = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OutlinedButton(
                                onClick = onSearchManually,
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White.copy(alpha = 0.85f)
                                ),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = lyricsUi.strings.search(),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = lyricsUi.strings.searchSyncedLyrics(),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating sync button when auto-scroll is disabled by manual scrolling or line is not centered
        androidx.compose.animation.AnimatedVisibility(
            visible = shouldShowResyncButton,
            enter = fadeIn() + androidx.compose.animation.slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + androidx.compose.animation.slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        ) {
            if (lyricsUi.resyncButton != null) lyricsUi.resyncButton.invoke(lyricsUi.strings.reSync(), resyncLyrics)
            else Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(32.dp))
                    .background(Color(0xFF1E1B18).copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(32.dp))
                    .clickable(onClick = resyncLyrics)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Sync,
                    contentDescription = lyricsUi.strings.reSync(),
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = lyricsUi.strings.reSync(),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Floating Action Bar for Selected Lyrics
        androidx.compose.animation.AnimatedVisibility(
            visible = isSelectionModeActive,
            enter = fadeIn() + androidx.compose.animation.slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + androidx.compose.animation.slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(32.dp))
                    .background(Color(0xFF2C251F).copy(alpha = 0.95f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(32.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = {
                        isSelectionModeActive = false
                        selectedIndices.clear()
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = lyricsUi.strings.cancelSelection(),
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }

                Button(
                    enabled = lyrics?.provider != com.auralis.music.domain.model.LyricsProvider.SPICY_LYRICS,
                    onClick = {
                        val selectedText = selectedIndices.sorted()
                            .take(5)
                            .mapNotNull { effectiveLines.getOrNull(it)?.text }
                            .filter { it.isNotBlank() }
                            .joinToString("\n")
                        if (selectedText.isNotBlank()) {
                            shareLyricsText = selectedText
                            showShareSheet = true
                        }
                        isSelectionModeActive = false
                        selectedIndices.clear()
                    },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF4A3E33),
                        contentColor = Color(0xFFE5C89C)
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = lyricsUi.strings.share(),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(lyricsUi.strings.share(), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
        if (showCredits) {
            LyricsCredits(lyrics, Modifier.align(Alignment.Start).padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
    }

    val shareSheet = lyricsUi.shareSheet
    if (showShareSheet && track != null && shareSheet != null && lyrics?.provider != com.auralis.music.domain.model.LyricsProvider.SPICY_LYRICS) {
        shareSheet(track, shareLyricsText) {
            showShareSheet = false
            selectedIndices.clear()
        }
    }
}

private val MetroSpeakerChangeGap = 6.dp
private val MetroSpeakerFarSidePadding = 48.dp

/**
 * Individual line presentation following vocal positioning & hierarchy.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExperimentalLyricsLine(
    index: Int,
    line: LyricLine,
    isSynced: Boolean,
    isActiveLine: Boolean,
    bgVisible: Boolean,
    isSelected: Boolean,
    isSelectionModeActive: Boolean,
    currentPositionState: State<Long>,
    lyricsTextSize: Float,
    lyricsLineSpacing: Float,
    expressiveAccent: Color,
    lyricsTextPosition: String,
    isAutoScrollEnabled: Boolean,
    displayedCurrentLineIndex: Int,
    syncType: SyncType,
    standardBlur: Boolean = false,
    lineCenterPx: Float = Float.NaN,
    activeLineCenterPx: Float = Float.NaN,
    viewportStartPx: Float = Float.NaN,
    viewportEndPx: Float = Float.NaN,
    speakerStyle: MetroSpeakerStyle? = null,
    useAgentSides: Boolean = false,
    onSizeChanged: (Int) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    nextLineTime: Long? = null,
    isPrevSelected: Boolean = false,
    isNextSelected: Boolean = false
) {
    // Speaker-aware MetroLyrics layout (7.7). Only lines the source attributed to a vocalist in
    // a multi-speaker song carry a side; every other line (and every line of a song without
    // multi-speaker metadata) keeps the original positioning below, unchanged.
    val speakerSide = speakerStyle?.side
    val mouseHover = LocalLyricsUi.current.roundedMouseHover
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val hoverAlpha = animateFloatAsState(if (mouseHover && hovered) .10f else 0f,
        tween(260, easing = CubicBezierEasing(.2f, 0f, 0f, 1f)), label = "lyricMouseHover")
    val agent = if (useAgentSides) line.agent else null
    val alignBackgroundCentered = line.isBackground && useAgentSides
    // Appearance > Lyrics style: MetroLyrics, Auralis (Fluid) or Apple Music (Letter by Letter).
    val animationMode = com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(LocalAppearanceSettings.current.lyricsAnimation)
    val isSpicy = animationMode == com.auralis.music.domain.model.LyricsAnimationMode.SPICY_LYRICS
    val hasStarted by remember(line.time, currentPositionState) { derivedStateOf { currentPositionState.value >= line.time } }
    // Trimmed text removes leading around single-line lyrics; apply the spacing preference
    // between lyric rows too, so it remains visible when a line does not wrap.
    val spacingAdjustment = (lyricsTextSize * (lyricsLineSpacing - 1.3f) / 2f).dp
    // The regular Spicy backing row is tight to its lead. It draws overflow instead
    // of spending layout height on gutters (and clipping its moving glyphs).
    val backgroundGutter = if (isSpicy) 0.dp else (lyricsTextSize * .25f).dp
    val baseTopPadding = ((if (line.isBackground) backgroundGutter else if (!isSynced) 4.dp else 12.dp) + spacingAdjustment).coerceAtLeast(0.dp)
    val baseBottomPadding = ((if (line.isBackground) backgroundGutter else if (!isSynced) 4.dp else 12.dp) + spacingAdjustment).coerceAtLeast(0.dp)
    // A little extra air where the singer changes, so each speaker's lines read as one group.
    val speakerChangeGap = if (speakerSide != null && speakerStyle.isRunStart && index > 0 && !line.isBackground && isSynced) {
        MetroSpeakerChangeGap
    } else 0.dp

    val isLineSelected = isSelected && isSelectionModeActive
    val selectionShape = RoundedCornerShape(
        topStart = if (isLineSelected && isPrevSelected) 0.dp else 18.dp,
        topEnd = if (isLineSelected && isPrevSelected) 0.dp else 18.dp,
        bottomStart = if (isLineSelected && isNextSelected) 0.dp else 18.dp,
        bottomEnd = if (isLineSelected && isNextSelected) 0.dp else 18.dp
    )
    val selectionBgAlpha by animateFloatAsState(
        targetValue = if (isLineSelected) 0.16f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "expSelectionBg"
    )

    val itemModifier = modifier
        .fillMaxWidth()
        .onSizeChanged { onSizeChanged(it.height) }
        .then(if (mouseHover && !isLineSelected) Modifier.padding(horizontal = 8.dp, vertical = 2.dp) else Modifier)
        .then(
            if (isLineSelected || selectionBgAlpha > 0.005f) Modifier.clip(selectionShape)
            else if (isSpicy) Modifier
            else Modifier.clip(RoundedCornerShape(if (mouseHover) 16.dp else 8.dp))
        )
        .combinedClickable(
            interactionSource = interactionSource,
            indication = if (mouseHover) null else LocalIndication.current,
            onClick = onClick,
            // Consume a hold without selecting on desktop. Retaining the hold
            // recognizer keeps its release from becoming a click-to-seek gesture.
            onLongClick = if (LocalLyricsUi.current.lyricSelectionEnabled) onLongClick else ({})
        )
        .then(
            if (selectionBgAlpha > 0.005f) {
                Modifier.background(Color.White.copy(alpha = selectionBgAlpha), selectionShape)
            } else {
                Modifier.drawBehind {
                    val fill = Color.White.copy(alpha = hoverAlpha.value)
                    if (isSpicy) drawRoundRect(fill, cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()))
                    else drawRect(fill)
                }
            }
        )
        .then(
            if (speakerSide != null) {
                // Keep the far side clear so a long line still visibly hugs its speaker's edge.
                Modifier.absolutePadding(
                    left = when (speakerSide) {
                        MetroSpeakerSide.START -> 16.dp
                        MetroSpeakerSide.END -> MetroSpeakerFarSidePadding
                        MetroSpeakerSide.CENTER -> 24.dp
                    },
                    right = when (speakerSide) {
                        MetroSpeakerSide.START -> MetroSpeakerFarSidePadding
                        MetroSpeakerSide.END -> 16.dp
                        MetroSpeakerSide.CENTER -> 24.dp
                    },
                    top = baseTopPadding + speakerChangeGap,
                    bottom = baseBottomPadding
                )
            } else {
                Modifier.padding(
                    start = when {
                        agent == "v1" -> 16.dp
                        agent == "v2" -> 16.dp
                        lyricsTextPosition.lowercase() in listOf("left", "right") -> 16.dp
                        else -> 24.dp
                    },
                    end = when {
                        agent == "v1" -> 16.dp
                        agent == "v2" -> 16.dp
                        lyricsTextPosition.lowercase() in listOf("left", "right") -> 16.dp
                        else -> 24.dp
                    },
                    top = baseTopPadding,
                    bottom = baseBottomPadding
                )
            }
        )

    val agentAlignment = when {
        speakerSide == MetroSpeakerSide.START -> AbsoluteAlignment.Left
        speakerSide == MetroSpeakerSide.END -> AbsoluteAlignment.Right
        speakerSide == MetroSpeakerSide.CENTER -> Alignment.CenterHorizontally
        agent == "v1" -> Alignment.Start
        agent == "v2" -> Alignment.End
        agent == "v1000" -> Alignment.CenterHorizontally
        alignBackgroundCentered -> Alignment.CenterHorizontally
        else -> when (lyricsTextPosition.lowercase()) {
            "left" -> Alignment.Start
            "right" -> Alignment.End
            else -> Alignment.CenterHorizontally
        }
    }

    val agentTextAlign = when {
        speakerSide == MetroSpeakerSide.START -> TextAlign.Left
        speakerSide == MetroSpeakerSide.END -> TextAlign.Right
        speakerSide == MetroSpeakerSide.CENTER -> TextAlign.Center
        agent == "v1" -> TextAlign.Left
        agent == "v2" -> TextAlign.Right
        agent == "v1000" -> TextAlign.Center
        alignBackgroundCentered -> TextAlign.Center
        else -> when (lyricsTextPosition.lowercase()) {
            "left" -> TextAlign.Left
            "right" -> TextAlign.Right
            else -> TextAlign.Center
        }
    }

    Box(
        modifier = itemModifier,
        contentAlignment = when {
            speakerSide == MetroSpeakerSide.START -> AbsoluteAlignment.CenterLeft
            speakerSide == MetroSpeakerSide.END -> AbsoluteAlignment.CenterRight
            speakerSide == MetroSpeakerSide.CENTER -> Alignment.Center
            agent == "v1" -> Alignment.CenterStart
            agent == "v2" -> Alignment.CenterEnd
            agent == "v1000" -> Alignment.Center
            alignBackgroundCentered -> Alignment.Center
            else -> when (lyricsTextPosition.lowercase()) {
                "left" -> Alignment.CenterStart
                "right" -> Alignment.CenterEnd
                else -> Alignment.Center
            }
        }
    ) {
        @Composable
        fun LineContent() {
            val targetBlur = if (!standardBlur || !isSynced || isSelected || isSelectionModeActive || isActiveLine || (mouseHover && hovered)) {
                0f
            } else if (isSpicy) {
                SpicyLyricsPresentation.blurSigmaPx(index, displayedCurrentLineIndex)
            } else {
                computeLyricsProgressiveBlur(
                    standardBlur = true,
                    isSynced = isSynced,
                    isPlain = syncType == SyncType.PLAIN,
                    isSelected = isSelected,
                    isCurrent = isActiveLine,
                    isUserInteracting = !isAutoScrollEnabled,
                    lineCenterPx = lineCenterPx,
                    activeLineCenterPx = activeLineCenterPx,
                    viewportStartPx = viewportStartPx,
                    viewportEndPx = viewportEndPx
                )
            }

            val animatedBlur = animateFloatAsState(
                targetValue = targetBlur,
                animationSpec = if (!standardBlur) snap() else tween(durationMillis = 350, easing = FastOutSlowInEasing),
                label = "expLineBlur"
            )

            // Unbounded: the default (Rectangle) clips each line's blur to its own box, so every
            // blurred line read as a hard-edged smudge rectangle instead of soft out-of-focus text.
            val blurModifier = Modifier.lyricsBlurLayer(
                standardBlur, isSpicy && isActiveLine,
                overflow = if (isSpicy) (lyricsTextSize * .5f).dp else 0.dp
            ) {
                animatedBlur.value.dp.toPx()
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(blurModifier),
                horizontalAlignment = agentAlignment
            ) {
                val inactiveAlpha = if (isSpicy) .51f else if (line.isBackground) 0.08f else 0.20f
                val activeAlpha = if (isSpicy) { if (line.isBackground) SpicyLyricsPresentation.BACKGROUND_ALPHA else .85f } else 1.0f
                val focusedAlpha = if (isSpicy) .4f else if (line.isBackground) 0.50f else 0.30f
                val targetAlpha = if (isLineSelected) {
                    if (line.isBackground) 0.85f else activeAlpha
                } else if (mouseHover && hovered && !isActiveLine) {
                    if (isSpicy) activeAlpha else 0.55f
                } else if (!isSynced) {
                    0.85f
                } else if (isActiveLine || (line.isBackground && isAutoScrollEnabled && !isSpicy)) {
                    // While following playback a background line only shows beside its lead line.
                    // During a manual scroll every one is visible, so unsung ones dim like the rest.
                    activeAlpha
                } else if (isSpicy) {
                    // Spicy's line opacity times its text alpha: sung .497 x .85, upcoming .51 x .5.
                    if (hasStarted) com.auralis.music.ui.lyrics.renderers.SpicyLyricsMotion.SUNG_LINE_ALPHA
                        else com.auralis.music.ui.lyrics.renderers.SpicyLyricsMotion.UPCOMING_LINE_ALPHA
                } else if (isAutoScrollEnabled && displayedCurrentLineIndex >= 0) {
                    when (abs(index - displayedCurrentLineIndex)) {
                        0 -> focusedAlpha
                        1 -> 0.20f
                        2 -> 0.20f
                        3 -> 0.15f
                        4 -> 0.10f
                        else -> 0.08f
                    }
                } else inactiveAlpha

                val animatedAlpha by animateFloatAsState(targetAlpha,
                    if (isSpicy) tween(200, easing = CubicBezierEasing(.61f, 1f, .88f, 1f)) else tween(250), label = "expLineAlpha")
                val lineColor = expressiveAccent.copy(alpha = if (line.isBackground && !isSpicy) minOf(focusedAlpha, animatedAlpha)
                    else if (line.isBackground && isSpicy && hasStarted && !isActiveLine) .497f * SpicyLyricsPresentation.BACKGROUND_ALPHA
                    else animatedAlpha)

                val resolvedLineText = remember(line.text, line.words) {
                    val raw = if (line.isBackground) line.text.removePrefix("(").removeSuffix(")") else line.text
                    val words = line.words
                    if (!words.isNullOrEmpty()) {
                        val wordConcat = buildString {
                            for (i in words.indices) {
                                val w = words[i]
                                append(w.word)
                                if (i < words.size - 1 && !w.word.endsWith(" ") && !w.word.endsWith("-")) {
                                    val nextW = words[i + 1]
                                    if (!nextW.word.startsWith(" ") &&
                                        !com.auralis.music.data.parser.WordTiming.isSameWordAcrossNoSpace(w.word, w.word, nextW.word) &&
                                        !com.auralis.music.data.parser.WordTiming.isCjk(w.word) &&
                                        !com.auralis.music.data.parser.WordTiming.isCjk(nextW.word)
                                    ) {
                                        append(" ")
                                    }
                                }
                            }
                        }.trim().let { if (line.isBackground) it.removePrefix("(").removeSuffix(")") else it }

                        // The line text carries the written word boundaries. Timed syllable
                        // fragments must not add spaces inside a word (e.g. Hyster + ical).
                        if (wordConcat.isNotBlank() && raw.isBlank()) {
                            wordConcat
                        } else {
                            raw
                        }
                    } else {
                        raw
                    }
                }
                val mainText = resolvedLineText

                val effectiveFontSize = when {
                    line.isBackground -> (lyricsTextSize * if (isSpicy) SpicyLyricsPresentation.BACKGROUND_SIZE else .70f).sp
                    !isSynced -> (22f * (lyricsTextSize / 34f)).sp
                    else -> lyricsTextSize.sp
                }
                val effectiveFontWeight = if (!isSynced) FontWeight.SemiBold else FontWeight.Bold
                val effectiveLineHeight = if (isSpicy) {
                    (effectiveFontSize.value * SpicyLyricsPresentation.LINE_HEIGHT * lyricsLineSpacing / 1.3f).sp
                } else if (line.isBackground) {
                    (effectiveFontSize.value * lyricsLineSpacing).sp
                } else if (!isSynced) {
                    (effectiveFontSize.value * lyricsLineSpacing).sp
                } else {
                    (effectiveFontSize.value * lyricsLineSpacing).sp
                }

                val lyricStyle = TextStyle(
                    fontSize = effectiveFontSize,
                    fontWeight = effectiveFontWeight,
                    fontStyle = if (line.isBackground) FontStyle.Italic else FontStyle.Normal,
                    lineHeight = effectiveLineHeight,
                    letterSpacing = if (isSpicy) 0.sp else if (!isSynced) (-0.3).sp else (-0.5).sp,
                    textAlign = agentTextAlign,
                    fontFamily = MaterialTheme.typography.bodyLarge.fontFamily,
                    platformStyle = noFontPaddingStyle(),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                )

                PlayerLyricsContent(line.copy(text = mainText), syncType, isSynced, isActiveLine,
                    currentPositionState, lyricStyle, lineColor, expressiveAccent, focusedAlpha,
                    agentTextAlign, agentAlignment, lyricsLineSpacing, nextLineTime)

                LocalLyricsUi.current.romanizedLine(line.text, (if (isActiveLine) expressiveAccent else lineColor).copy(alpha = 0.65f), 13.sp, agentTextAlign, Modifier
                )

                line.translatedText?.let { trans ->
                    Text(
                        text = trans,
                        fontSize = 13.sp,
                        fontStyle = FontStyle.Italic,
                        color = expressiveAccent.copy(alpha = 0.55f),
                        textAlign = agentTextAlign,
                        fontWeight = FontWeight.Normal,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }

        if (line.isBackground) {
            androidx.compose.animation.AnimatedVisibility(
                visible = bgVisible,
                enter = fadeIn(tween(durationMillis = 250, delayMillis = 100)),
                exit = fadeOut(tween(250))
            ) {
                LineContent()
            }
        } else {
            LineContent()
        }
    }
}

/** Word-level lyrics canvas: MetroLyrics' per-letter progress. */
@Composable
fun ExperimentalWordLevelLyrics(
    mainText: String,
    words: List<ExperimentalWordTimestamp>,
    isActiveLine: Boolean,
    currentPositionState: State<Long>,
    lyricStyle: TextStyle,
    lineColor: Color,
    expressiveAccent: Color,
    isBackground: Boolean,
    focusedAlpha: Float,
    alignment: TextAlign
) {
    val glyphMotion = LocalLyricsGlyphMotion.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val (effectiveWords, effectiveToOriginalIdx) = remember(words) {
        words to words.indices.toList()
    }

    val graphemeClusters = remember(mainText) { mainText.toGraphemeClusters() }
    val clusterCount = graphemeClusters.size

    val clusterCharOffsets = remember(mainText, graphemeClusters) {
        IntArray(clusterCount).also { offsets ->
            var charOffset = 0
            graphemeClusters.forEachIndexed { i, cluster ->
                offsets[i] = charOffset
                charOffset += cluster.length
            }
        }
    }

    val shapedTimedRanges = remember(mainText, effectiveWords, isBackground) {
        mapShapedTimedRanges(mainText, effectiveWords, isBackground)
    }

    val charToWordData = remember(mainText, effectiveWords, isBackground, graphemeClusters, clusterCharOffsets) {
        val wordIdxMap = IntArray(clusterCount) { -1 }
        val charInWordMap = IntArray(clusterCount)
        val wordLenMap = IntArray(clusterCount) { 1 }
        var currentPos = 0
        var clCursor = 0
        effectiveWords.forEachIndexed { wordIdx, word ->
            val rawWordText = word.text.let {
                if (isBackground) {
                    var t = it
                    if (wordIdx == 0) t = t.removePrefix("(")
                    if (wordIdx == effectiveWords.size - 1) t = t.removeSuffix(")")
                    t
                } else it
            }
            val trimmedWord = rawWordText.trim()
            val indexInMain = mainText.indexOf(trimmedWord, currentPos).takeIf { it != -1 }
                ?: mainText.indexOf(rawWordText, currentPos)
            if (indexInMain != -1) {
                val matchLen = if (mainText.startsWith(rawWordText, indexInMain)) rawWordText.length else trimmedWord.length
                val wordEndInMain = indexInMain + matchLen
                while (clCursor < clusterCount && clusterCharOffsets[clCursor] < indexInMain) {
                    clCursor++
                }
                val wordClusterIndices = mutableListOf<Int>()
                while (clCursor < clusterCount && clusterCharOffsets[clCursor] < wordEndInMain) {
                    wordClusterIndices.add(clCursor)
                    clCursor++
                }
                val wordClusterLen = wordClusterIndices.size
                wordClusterIndices.forEachIndexed { posInWord, clIdx ->
                    wordIdxMap[clIdx] = wordIdx
                    charInWordMap[clIdx] = posInWord
                    wordLenMap[clIdx] = wordClusterLen
                }
                if (clCursor < clusterCount && clusterCharOffsets[clCursor] == wordEndInMain &&
                    wordEndInMain < mainText.length && mainText[wordEndInMain] == ' '
                ) {
                    val spaceClIdx = clCursor
                    wordIdxMap[spaceClIdx] = wordIdx
                    charInWordMap[spaceClIdx] = wordClusterLen
                    wordLenMap[spaceClIdx] = wordClusterLen + 1
                    clCursor++
                }
                currentPos = if (clCursor < clusterCount) clusterCharOffsets[clCursor] else wordEndInMain
            }
        }
        Triple(wordIdxMap, charInWordMap, wordLenMap)
    }

    val hyphenGroupData = remember(effectiveWords) {
        val map = mutableMapOf<Int, HyphenGroupWord>()
        var currentGroup = mutableListOf<Int>()
        effectiveWords.forEachIndexed { wordIdx, word ->
            currentGroup.add(wordIdx)
            if (!word.text.endsWith("-")) {
                if (currentGroup.size > 1) {
                    val groupSize = currentGroup.size
                    val groupStartMs = (effectiveWords[currentGroup.first()].startTime * 1000).toLong()
                    val groupEndMs = word.endTime?.let { (it * 1000).toLong() }
                    if (groupEndMs != null) {
                        currentGroup.forEachIndexed { pos, idx ->
                            map[idx] = HyphenGroupWord(pos, groupSize, pos == groupSize - 1, groupStartMs, groupEndMs)
                        }
                    }
                }
                currentGroup = mutableListOf()
            }
        }
        map
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val maxWidthPx = constraints.maxWidth
        val layoutResult = remember(mainText, maxWidthPx, lyricStyle) {
            textMeasurer.measure(
                text = mainText,
                style = lyricStyle,
                constraints = Constraints(minWidth = maxWidthPx, maxWidth = maxWidthPx),
                softWrap = true
            )
        }

        val letterLayouts = remember(mainText, lyricStyle) {
            graphemeClusters.map { cluster -> textMeasurer.measure(cluster, lyricStyle) }
        }

        val drawAsShapedRun = remember(mainText) { mainText.containsRtl() || mainText.requiresWholeRunShaping() }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { layoutResult.size.height.toDp() })
        ) {
            if (mainText.isEmpty() || layoutResult.layoutInput.text.text != mainText) return@Canvas
            // Reading the clock in the draw phase invalidates only this Canvas, not the
            // text measurement or surrounding LazyColumn on every playback tick.
            val smoothPosition = currentPositionState.value
            if (!isActiveLine) {
                drawText(layoutResult, color = lineColor)
            } else {
                if (drawAsShapedRun) {
                    val wordFactors = effectiveWords.map { word ->
                        val wStartMs = (word.startTime * 1000).toLong()
                        val wEndMs = word.endTime?.let { (it * 1000).toLong() }
                        val isWordSung = experimentalWordIsComplete(word, smoothPosition)
                        val isWordActive = wEndMs != null && smoothPosition in wStartMs until wEndMs
                        val sungFactor = experimentalWordProgress(word, smoothPosition)
                        Triple(sungFactor, isWordSung, isWordActive)
                    }

                    drawText(layoutResult, color = lineColor.copy(alpha = focusedAlpha))

                    effectiveWords.indices.forEach { wIdx ->
                        val (sungFactor, isWordSung, isWordActive) = wordFactors[wIdx]
                        val range = shapedTimedRanges[wIdx]
                        if (range != null) {
                            // Shape the entire visible word once. A fragment can begin inside a
                            // conjunct, where measuring only its substring returns the whole glyph.
                            val bounds = layoutResult.getPathForRange(range.visibleStart, range.visibleEnd).getBounds()
                            if (bounds.isEmpty) return@forEach
                            val wordLeft = bounds.left - 2f
                            val wordRight = bounds.right + 2f
                            val top = bounds.top - 2f
                            val bottom = bounds.bottom + 2f
                            if (isWordSung || isWordActive && sungFactor > 0f) {
                                val (from, to) = shapedFragmentSweep(range, sungFactor, isWordSung)
                                val width = wordRight - wordLeft
                                val rtl = mainText.substring(range.visibleStart, range.visibleEnd).containsRtl()
                                val left = if (rtl) wordRight - width * to else wordLeft + width * from
                                val right = if (rtl) wordRight - width * from else wordLeft + width * to
                                if (right > left) {
                                    clipRect(left = left, top = top, right = right, bottom = bottom) {
                                        drawText(layoutResult, color = expressiveAccent)
                                    }
                                    if (isWordActive && !isWordSung) {
                                        val edgeWidth = 7.dp.toPx().coerceAtMost(right - left)
                                        val edgeLeft = if (rtl) left else right - edgeWidth
                                        val edgeRight = if (rtl) left + edgeWidth else right
                                        clipRect(left = edgeLeft, top = top, right = edgeRight, bottom = bottom) {
                                            drawText(layoutResult, color = Color.White.copy(alpha = 0.45f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    return@Canvas
                }

                // MetroLyrics: per-letter progress with wobble, nudge and hyphen-group crescendo.
                val (wordIdxMap, charInWordMap, wordLenMap) = charToWordData
                val wordFactors = effectiveWords.map { word ->
                    val isWordSung = experimentalWordIsComplete(word, smoothPosition)
                    val sungFactor = experimentalWordProgress(word, smoothPosition)
                    Triple(sungFactor, word, isWordSung)
                }

                val wordWobbles = FloatArray(words.size)
                words.forEachIndexed { wordIdx, word ->
                    val startMs = (word.startTime * 1000).toLong()
                    val timeSinceStart = (smoothPosition - startMs).toFloat()
                    wordWobbles[wordIdx] = experimentalTokenPulse(timeSinceStart)
                }

                val lineCurrentPushes = FloatArray(layoutResult.lineCount)
                val lineTotalPushes = FloatArray(layoutResult.lineCount)
                val allWordsSung = effectiveWords.all { experimentalWordIsComplete(it, smoothPosition) }

                for (i in 0 until clusterCount) {
                    val charOffset = clusterCharOffsets[i]
                    val lineIdx = layoutResult.getLineForOffset(charOffset)
                    val wordIdx = wordIdxMap[i]
                    val originalWordIdx = if (wordIdx != -1) effectiveToOriginalIdx[wordIdx] else -1

                    val (sungFactor, wordItem, isWordSung) = if (wordIdx != -1) wordFactors[wordIdx] else Triple(0f, null, false)
                    val wobble = if (originalWordIdx != -1) wordWobbles[originalWordIdx] else 0f

                    var crescendoDeltaX = 0f
                    val groupWord = if (wordIdx != -1) hyphenGroupData[wordIdx] else null
                    if (groupWord != null) {
                        val p = sungFactor
                        val timeSinceEnd = (smoothPosition - groupWord.groupEndMs).toFloat()
                        val exitDuration = 600f
                        val pOut = (timeSinceEnd / exitDuration).coerceIn(0f, 1f)
                        val peakScale = 0.06f
                        val decay = 2.5f
                        val freq = 10.0f
                        val baseScalePerSegment = 0.012f
                        if (pOut > 0f) {
                            val baseAtEnd = groupWord.pos * baseScalePerSegment
                            val totalAtEnd = baseAtEnd + peakScale
                            crescendoDeltaX = totalAtEnd * exp(-decay * pOut) * cos(freq * pOut * PI.toFloat()) * (1f - pOut)
                        } else if (groupWord.isLast) {
                            val base = groupWord.pos * baseScalePerSegment
                            val springPart = peakScale * (1f - exp(-decay * p) * cos(freq * p * PI.toFloat()) * (1f - p))
                            crescendoDeltaX = base + springPart
                        } else {
                            val boost = if (p > 0f) 0.02f * (1f - p) else 0f
                            crescendoDeltaX = (groupWord.pos * baseScalePerSegment) + boost
                        }
                    }

                    val charLp = if (wordItem != null) {
                        experimentalCharacterProgress(
                            wordItem,
                            smoothPosition,
                            charInWordMap[i],
                            wordLenMap[i]
                        )
                    } else 0f

                    val nudgeScale = if (wordItem != null && !isWordSung && sungFactor > 0f) {
                        experimentalCharacterNudge(charLp)
                    } else 0f

                    val charScaleX = 1f + (wobble * 0.025f) + crescendoDeltaX + (nudgeScale * 0.3f)
                    val charBounds = layoutResult.getBoundingBox(charOffset)
                    lineTotalPushes[lineIdx] += charBounds.width * (charScaleX - 1f)
                }

                for (i in 0 until clusterCount) {
                    val charOffset = clusterCharOffsets[i]
                    val lineIdx = layoutResult.getLineForOffset(charOffset)
                    val charBounds = layoutResult.getBoundingBox(charOffset)
                    val wordIdx = wordIdxMap[i]
                    val originalWordIdx = if (wordIdx != -1) effectiveToOriginalIdx[wordIdx] else -1

                    val alignShift = when (alignment) {
                        TextAlign.Center -> -lineTotalPushes[lineIdx] / 2f
                        TextAlign.Right -> -lineTotalPushes[lineIdx]
                        else -> 0f
                    }

                    val (sungFactor, wordItem, isWordSung) = if (wordIdx != -1) wordFactors[wordIdx] else Triple(0f, null, false)
                    val wobble = if (originalWordIdx != -1) wordWobbles[originalWordIdx] else 0f
                    val wobbleX = wobble * 0.025f
                    val wobbleY = wobble * 0.015f

                    val charLp = if (wordItem != null) {
                        experimentalCharacterProgress(
                            wordItem,
                            smoothPosition,
                            charInWordMap[i],
                            wordLenMap[i]
                        )
                    } else 0f

                    var crescendoDeltaX = 0f
                    var crescendoDeltaY = 0f
                    val groupWord = if (wordIdx != -1) hyphenGroupData[wordIdx] else null
                    if (groupWord != null) {
                        val p = sungFactor
                        val timeSinceEnd = (smoothPosition - groupWord.groupEndMs).toFloat()
                        val exitDuration = 600f
                        val pOut = (timeSinceEnd / exitDuration).coerceIn(0f, 1f)
                        val peakScale = 0.06f
                        val decay = 3.5f
                        val freq = 5.0f
                        val baseScalePerSegment = 0.012f
                        if (pOut > 0f) {
                            val baseAtEnd = groupWord.pos * baseScalePerSegment
                            val totalAtEnd = baseAtEnd + peakScale
                            val springOut = totalAtEnd * exp(-decay * pOut) * cos(freq * pOut * PI.toFloat()) * (1f - pOut)
                            crescendoDeltaX = springOut
                            crescendoDeltaY = springOut
                        } else if (groupWord.isLast) {
                            val base = groupWord.pos * baseScalePerSegment
                            val springPart = peakScale * (1f - exp(-decay * p) * cos(freq * p * PI.toFloat()) * (1f - p))
                            crescendoDeltaX = base + springPart
                            crescendoDeltaY = base + springPart
                        } else {
                            val boost = if (p > 0f) 0.02f * (1f - p) else 0f
                            val base = (groupWord.pos * baseScalePerSegment) + boost
                            crescendoDeltaX = base
                            crescendoDeltaY = base
                        }
                    }

                    val nudgeScale = if (wordItem != null && !isWordSung && sungFactor > 0f) {
                        experimentalCharacterNudge(charLp)
                    } else 0f

                    val charScaleX = 1f + wobbleX + crescendoDeltaX + nudgeScale * 0.3f
                    val charScaleY = 1f + wobbleY + crescendoDeltaY + nudgeScale

                    withTransform({
                        var waveOffset = 0f
                        if (groupWord != null) {
                            val wallTime = System.currentTimeMillis()
                            val adjSmoothPos = smoothPosition
                            val timeInGroup = (adjSmoothPos - groupWord.groupStartMs).toFloat()
                            val timeToGroupEnd = (groupWord.groupEndMs - adjSmoothPos).toFloat()
                            val waveFade = (timeInGroup / 200f).coerceIn(0f, 1f) * (timeToGroupEnd / 200f).coerceIn(0f, 1f)
                            if (waveFade > 0.01f) {
                                val waveSpeed = 0.006f
                                val waveHeight = 3.24f
                                val phaseOffset = i * 0.4f
                                waveOffset = sin(wallTime * waveSpeed + phaseOffset) * waveHeight * waveFade
                            }
                        }

                        translate(
                            left = charBounds.left + if (glyphMotion) alignShift + lineCurrentPushes[lineIdx] else 0f,
                            top = charBounds.top + if (glyphMotion) waveOffset else 0f
                        )
                        if (glyphMotion && wordIdx != -1) {
                            scale(
                                charScaleX,
                                charScaleY,
                                pivot = Offset(charBounds.width / 2f, charBounds.height)
                            )
                        }
                    }) {
                        val baseAlpha = if (isWordSung || charLp > 0.99f) 1f else focusedAlpha
                        val charAlpha = if (wordIdx == -1) (if (allWordsSung) 1f else focusedAlpha) else baseAlpha
                        drawText(letterLayouts[i], color = expressiveAccent.copy(alpha = charAlpha))
                        if (!isWordSung && charLp > 0f && charLp < 1f) {
                            val fXL = charBounds.width * charLp
                            clipRect(left = 0f, top = 0f, right = fXL, bottom = charBounds.height) {
                                drawText(letterLayouts[i], color = expressiveAccent)
                            }
                        }
                    }
                    lineCurrentPushes[lineIdx] += charBounds.width * (charScaleX - 1f)
                }
            }
        }
    }
}

/** Shared lyric ink and motion, used by the player and the native notch's offscreen surface. */
@Composable
fun PlayerLyricsContent(
    line: LyricLine, syncType: SyncType, isSynced: Boolean, isActiveLine: Boolean,
    currentPositionState: State<Long>, lyricStyle: TextStyle, lineColor: Color,
    expressiveAccent: Color, focusedAlpha: Float,
    agentTextAlign: TextAlign, agentAlignment: Alignment.Horizontal,
    lyricsLineSpacing: Float, nextLineTime: Long? = null
) {
    val animationMode = com.auralis.music.domain.model.LyricsAnimationMode.fromDisplayName(LocalAppearanceSettings.current.lyricsAnimation)
    val mainText = line.text
    val genuineWords = remember(line, syncType) { resolveExperimentalWordTimestamps(line, syncType) }
    val presentationWords = remember(genuineWords) { presentationWordTimestamps(genuineWords.orEmpty()) }
    if (isSynced && (animationMode == com.auralis.music.domain.model.LyricsAnimationMode.SPICY_LYRICS) && mainText.isNotBlank()) {
        com.auralis.music.ui.lyrics.renderers.SpicyLyricsLine(
            line = line.copy(text = mainText),
            words = if (syncType == SyncType.RICHSYNC) line.words else null,
            positionMs = currentPositionState, style = lyricStyle,
            nextLineTime = nextLineTime,
            isActive = isActiveLine, modifier = Modifier.fillMaxWidth(), inactiveColor = lineColor)
    } else if (isSynced && isActiveLine && mainText.isNotBlank() &&
        animationMode == com.auralis.music.domain.model.LyricsAnimationMode.FLUID) {
        // Auralis (Fluid), the phone's renderer: a feathered sweep, lifted words, glow on held notes.
        com.auralis.music.ui.lyrics.renderers.FluidLyricLine(
            line = line.copy(text = mainText),
            words = if (syncType == SyncType.RICHSYNC) line.words else null,
            positionMs = currentPositionState,
            style = lyricStyle,
            isActive = true,
            modifier = Modifier.fillMaxWidth()
        )
    } else if (isSynced && isActiveLine && mainText.isNotBlank() &&
        animationMode == com.auralis.music.domain.model.LyricsAnimationMode.APPLE_MUSIC_V2) {
        // Apple Music (Letter by Letter), the phone's renderer: each letter brightens in turn.
        com.auralis.music.ui.lyrics.renderers.AppleMusicLyricsLine(
            isV2 = true,
            line = line.copy(text = mainText),
            nextLineTime = line.effectiveEndTime,
            words = if (syncType == SyncType.RICHSYNC) line.words else null,
            isActive = true,
            effectivePlaybackPosition = currentPositionState.value,
            lineColor = lineColor,
            accentColor = expressiveAccent,
            textAlign = agentTextAlign,
            alignment = agentAlignment,
            fontSizeSp = lyricStyle.fontSize.value,
            lineSpacingMultiplier = lyricsLineSpacing,
            fontFamily = lyricStyle.fontFamily
        )
    } else if (isSynced && isActiveLine && genuineWords != null && mainText.isNotBlank()) {
        ExperimentalWordLevelLyrics(
            mainText = mainText,
            words = presentationWords,
            isActiveLine = isActiveLine,
            currentPositionState = currentPositionState,
            lyricStyle = lyricStyle,
            lineColor = lineColor,
            expressiveAccent = expressiveAccent,
            isBackground = line.isBackground,
            focusedAlpha = focusedAlpha,
            alignment = agentTextAlign
        )
    } else {
        Text(
            text = mainText,
            style = lyricStyle.copy(color = if (isActiveLine) expressiveAccent else lineColor),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

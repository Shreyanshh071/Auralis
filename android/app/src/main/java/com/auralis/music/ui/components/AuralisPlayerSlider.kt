/**
 * Squiggly slider style (SquigglySlider) adapted from vivimusic (GPL-3.0).
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 * Adapted for Auralis under GNU General Public License v3.0
 */

package com.auralis.music.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import com.auralis.music.ui.player.LocalPlayerSignal
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Multi-Mode Player Slider Engine:
 * 1. "Default": Thick solid pill bar with vertical divider playhead, symmetric gap, and endpoint dot.
 * 2. "Wavy": Native AOSP Cubic Bézier sinusoidal wave with circular thumb, seamless clipping, and pause flattening.
 * 3. "Slim": Continuous ultra-sleek minimalist rounded bar without protruding thumb.
 * 4. "Squiggly": Native AOSP Material You squiggly waveform with capsule divider playhead.
 */
@Composable
fun AuralisPlayerSlider(
    value: Float, // 0f..1f
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    isPlaying: Boolean,
    currentPosMs: Long,
    totalDurationMs: Long,
    modifier: Modifier = Modifier,
    sliderStyle: String = "Wavy",
    activeTrackColor: Color = Color.White,
    inactiveTrackColor: Color = Color.White.copy(alpha = 0.28f),
    thumbColor: Color = Color.White,
    textColor: Color = Color.White.copy(alpha = 0.65f),
    /** Timestamps under the track; off for decorative previews (e.g. the style picker). */
    showTimestamps: Boolean = true
) {
    val view = LocalView.current
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(value) }
    // The gesture handler below lives for the slider's whole life (pointerInput(Unit)), so it
    // must read the latest callbacks. Captured directly, it kept the first song's lambdas, which
    // scaled the drag by that song's length: seeks landed wrong and overshot into the next song.
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)

    val effectiveProgress = if (isDragging) dragProgress else value.coerceIn(0f, 1f)

    val normalizedStyle = remember(sliderStyle) {
        when (sliderStyle) {
            "Squiggly Waveform", "Squiggly" -> "Squiggly"
            "Thin Line", "Slim" -> "Slim"
            "Wavy", "Neon Glow" -> "Wavy"
            else -> "Default"
        }
    }

    val isWaveStyle = normalizedStyle == "Wavy" || normalizedStyle == "Squiggly"

    // Wave phase is derived from the shared frame clock, not from a per-instance animator.
    // Player, Lyrics and Queue each host their own slider in the same spot, and a tab switch
    // shows two at once while one fades. Per-instance phases started at composition, so the
    // overlap drew two out-of-step waves (a thick, doubled line) and every reopened panel
    // restarted its wave. Every instance reads the same frame time, so they stay on one crest.
    // Advances only while playing; paused, the wave flattens (amplitude 0) where it stopped.
    var waveFrameNanos by remember { mutableLongStateOf(0L) }
    if (isWaveStyle) {
        LaunchedEffect(isPlaying) {
            if (!isPlaying) return@LaunchedEffect
            while (true) {
                withFrameNanos { waveFrameNanos = it }
            }
        }
    }

    // Wave amplitude animation: flattens to 0.dp when paused, balanced 2.8.dp when playing
    val targetAmplitude = if (!isWaveStyle || !isPlaying) {
        0.dp
    } else {
        2.8.dp
    }
    val animatedAmplitude by animateDpAsState(
        targetValue = targetAmplitude,
        animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
        label = "amplitudeAnim"
    )

    // Animated thumb dimensions
    val animatedThumbRadius by animateDpAsState(
        targetValue = if (isDragging) 10.5.dp else 8.5.dp,
        animationSpec = tween(durationMillis = 150),
        label = "thumbRadiusAnim"
    )


    val cachedWavePath = remember { Path() }
    val cachedInactiveWavePath = remember { Path() }
    val cachedActiveDefaultPath = remember { Path() }
    val cachedInactiveDefaultPath = remember { Path() }

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        // ── INTERACTIVE CANVAS SLIDER TRACK ──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat()
                        if (width <= 0f) return@awaitEachGesture
                        val pointerId = down.id
                        val touchSlop = viewConfiguration.touchSlop
                        var dragStarted = false

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break

                            if (!change.pressed) {
                                // Finger released
                                if (!dragStarted) {
                                    // Discrete tap confirmed
                                    val tapProgress = (change.position.x / width).coerceIn(0f, 1f)
                                    dragProgress = tapProgress
                                    latestOnValueChange(tapProgress)
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    change.consume()
                                    latestOnValueChangeFinished()
                                } else {
                                    change.consume()
                                    isDragging = false
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    latestOnValueChangeFinished()
                                }
                                break
                            }

                            val deltaX = change.position.x - down.position.x
                            val deltaY = change.position.y - down.position.y

                            if (!dragStarted) {
                                // If gesture is primarily vertical (e.g., pulling modal down or scrolling), do not intercept!
                                if (kotlin.math.abs(deltaY) > touchSlop && kotlin.math.abs(deltaY) > kotlin.math.abs(deltaX)) {
                                    break
                                }
                                if (kotlin.math.abs(deltaX) > touchSlop) {
                                    dragStarted = true
                                    isDragging = true
                                    val progress = (change.position.x / width).coerceIn(0f, 1f)
                                    dragProgress = progress
                                    latestOnValueChange(progress)
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    change.consume()
                                }
                            } else {
                                val newProgress = (change.position.x / width).coerceIn(0f, 1f)
                                if (newProgress != dragProgress) {
                                    dragProgress = newProgress
                                    latestOnValueChange(newProgress)
                                }
                                change.consume()
                            }
                        }

                        if (dragStarted && isDragging) {
                            isDragging = false
                            latestOnValueChangeFinished()
                        }
                    }
                }
        ) {
            Canvas(
                modifier = Modifier.matchParentSize()
            ) {
                val width = size.width
                val height = size.height
                val centerY = height / 2f

                when (normalizedStyle) {
                    "Default" -> {
                        // ── 1. DEFAULT STYLE (Thick bars + vertical divider line + gap + endpoint dot) ──
                        val trackHeightPx = with(density) { 14.dp.toPx() }
                        val r = trackHeightPx / 2f
                        val gapPx = with(density) { 6.dp.toPx() }
                        val startX = r
                        val endX = width - r
                        val trackWidth = (endX - startX).coerceAtLeast(1f)
                        val thumbX = (startX + trackWidth * effectiveProgress).coerceIn(startX, endX)

                        // Inactive Track (Right) with straight cut on left and rounded right cap
                        val inactiveLeft = (thumbX + gapPx).coerceAtMost(endX + r)
                        if (inactiveLeft < endX) {
                            cachedInactiveDefaultPath.reset()
                            cachedInactiveDefaultPath.moveTo(inactiveLeft, centerY - r)
                            cachedInactiveDefaultPath.lineTo(endX, centerY - r)
                            cachedInactiveDefaultPath.arcTo(
                                rect = Rect(endX - r, centerY - r, endX + r, centerY + r),
                                startAngleDegrees = -90f,
                                sweepAngleDegrees = 180f,
                                forceMoveTo = false
                            )
                            cachedInactiveDefaultPath.lineTo(inactiveLeft, centerY + r)
                            cachedInactiveDefaultPath.close()
                            drawPath(cachedInactiveDefaultPath, inactiveTrackColor)
                        }

                        // Endpoint Accent Dot at far right inside the inactive track
                        drawCircle(
                            color = activeTrackColor,
                            radius = with(density) { 2.5.dp.toPx() },
                            center = Offset(endX, centerY)
                        )

                        // Active Track (Left) with rounded left cap and straight cut on right
                        val activeRight = (thumbX - gapPx).coerceAtLeast(startX - r)
                        if (activeRight > startX) {
                            cachedActiveDefaultPath.reset()
                            cachedActiveDefaultPath.moveTo(activeRight, centerY - r)
                            cachedActiveDefaultPath.lineTo(startX, centerY - r)
                            cachedActiveDefaultPath.arcTo(
                                rect = Rect(startX - r, centerY - r, startX + r, centerY + r),
                                startAngleDegrees = -90f,
                                sweepAngleDegrees = -180f,
                                forceMoveTo = false
                            )
                            cachedActiveDefaultPath.lineTo(activeRight, centerY + r)
                            cachedActiveDefaultPath.close()
                            drawPath(cachedActiveDefaultPath, activeTrackColor)
                        } else if (activeRight >= startX - r) {
                            drawCircle(
                                color = activeTrackColor,
                                radius = r,
                                center = Offset(startX, centerY)
                            )
                        }

                        // Vertical Playhead Thumb Line
                        val pillWidthPx = with(density) { (if (isDragging) 4.dp else 3.dp).toPx() }
                        val pillHeightPx = with(density) { (if (isDragging) 36.dp else 32.dp).toPx() }
                        val pillRadiusPx = pillWidthPx / 2f
                        drawRoundRect(
                            color = thumbColor,
                            topLeft = Offset(thumbX - pillRadiusPx, centerY - pillHeightPx / 2f),
                            size = Size(pillWidthPx, pillHeightPx),
                            cornerRadius = CornerRadius(pillRadiusPx, pillRadiusPx)
                        )
                    }

                    "Wavy" -> {
                        // ── 2. WAVY STYLE (Silky Wave + 8.5dp Circle Thumb + 3dp Accent Dot) ──
                        val strokePx = with(density) { 5.dp.toPx() }
                        val r = strokePx / 2f
                        val startX = r
                        val endX = width - r
                        val trackWidth = (endX - startX).coerceAtLeast(1f)
                        val thumbX = (startX + trackWidth * effectiveProgress).coerceIn(startX, endX)
                        val ampPx = with(density) { animatedAmplitude.toPx() }
                        val waveLengthPx = with(density) { 40.dp.toPx() }
                        val radiusPx = with(density) { animatedThumbRadius.toPx() }
                        val gapPx = with(density) { 8.dp.toPx() }

                        // Inactive Track (Thick Straight Line starting after a clean gap from the thumb dot)
                        val inactiveStart = (thumbX + radiusPx + gapPx).coerceAtMost(endX)
                        if (inactiveStart < endX) {
                            drawLine(
                                color = inactiveTrackColor,
                                start = Offset(inactiveStart, centerY),
                                end = Offset(endX, centerY),
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        }

                        // Endpoint Accent Dot at Far-Right
                        drawCircle(
                            color = activeTrackColor,
                            radius = with(density) { 3.dp.toPx() },
                            center = Offset(endX, centerY)
                        )

                        // Active Track (Smooth Continuous Wave with organic envelope curve into the thumb)
                        if (thumbX > startX) {
                            if (ampPx > 0.2f) {
                                val totalSpan = (thumbX - startX).coerceAtLeast(1f)
                                val endTransitionLength = (waveLengthPx * 0.9f).coerceAtMost(totalSpan * 0.6f).coerceAtLeast(1f)
                                val startAngle = -wavyPhaseFraction(waveFrameNanos) * (2 * PI).toFloat()
                                val startY = centerY + sin(startAngle) * ampPx

                                cachedWavePath.reset()
                                cachedWavePath.moveTo(startX, startY)

                                var currentX = startX
                                val step = WAVE_STEP_PX
                                while (currentX <= thumbX) {
                                    val distFromStart = currentX - startX
                                    val distFromEnd = thumbX - currentX

                                    val endEnvelope = if (distFromEnd < endTransitionLength) {
                                        val v = (distFromEnd / endTransitionLength).coerceIn(0f, 1f)
                                        0.5f * (1f - kotlin.math.cos(v * PI.toFloat()))
                                    } else 1.0f

                                    val angle = (distFromStart / waveLengthPx) * (2 * PI).toFloat() + startAngle
                                    val y = centerY + sin(angle) * ampPx * endEnvelope
                                    cachedWavePath.lineTo(currentX, y)
                                    currentX += step
                                }
                                cachedWavePath.lineTo(thumbX, centerY)

                                drawPath(
                                    path = cachedWavePath,
                                    color = activeTrackColor,
                                    style = Stroke(
                                        width = strokePx,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round
                                    )
                                )
                            } else {
                                drawLine(
                                    color = activeTrackColor,
                                    start = Offset(startX, centerY),
                                    end = Offset(thumbX, centerY),
                                    strokeWidth = strokePx,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        // 8.5dp Circle Thumb with subtle shadow
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.25f),
                            radius = radiusPx + with(density) { 1.5.dp.toPx() },
                            center = Offset(thumbX, centerY + with(density) { 0.8.dp.toPx() })
                        )
                        drawCircle(
                            color = thumbColor,
                            radius = radiusPx,
                            center = Offset(thumbX, centerY)
                        )
                    }

                    "Slim" -> {
                        // ── 3. SLIM STYLE (Continuous thin rounded bar without protruding thumb) ──
                        val strokePx = with(density) { 5.5.dp.toPx() }
                        val r = strokePx / 2f
                        val startX = r
                        val endX = width - r
                        val trackWidth = (endX - startX).coerceAtLeast(1f)
                        val thumbX = (startX + trackWidth * effectiveProgress).coerceIn(startX, endX)

                        // Inactive Track (Right)
                        if (thumbX < endX) {
                            drawLine(
                                color = inactiveTrackColor,
                                start = Offset(thumbX, centerY),
                                end = Offset(endX, centerY),
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        }

                        // Active Track (Left)
                        if (thumbX > startX) {
                            drawLine(
                                color = activeTrackColor,
                                start = Offset(startX, centerY),
                                end = Offset(thumbX, centerY),
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    "Squiggly" -> {
                        // ── 4. SQUIGGLY STYLE — adapted SquigglySlider, value for value (see file header) ──
                        // Pixel-based like the original: 80px wavelength, 6px amplitude, drifting 24px/s
                        // (squigglyPhasePx), height fading linearly over 1.5 wavelengths centred on the
                        // playhead so the wave is half-height at the bar and seeps flat just past it.
                        val strokePx = with(density) { 5.dp.toPx() }
                        val r = strokePx / 2f
                        val startX = r
                        val endX = width - r
                        val trackWidth = (endX - startX).coerceAtLeast(1f)
                        val thumbX = (startX + trackWidth * effectiveProgress).coerceIn(startX, endX)

                        val waveLength = SQUIGGLY_WAVELENGTH_PX
                        val lineAmplitude = SQUIGGLY_AMPLITUDE_PX
                        val heightFraction = (animatedAmplitude.value / 2.8f).coerceIn(0f, 1f)
                        val transitionLength = 1.5f * waveLength
                        val phaseOffset = squigglyPhasePx(waveFrameNanos)

                        fun waveY(x: Float): Float {
                            val coeff = ((thumbX + transitionLength / 2f - x) / transitionLength).coerceIn(0f, 1f)
                            val cycle = (x + phaseOffset + waveLength / 2f) / waveLength
                            return centerY + kotlin.math.cos(cycle * 2f * PI.toFloat()) * lineAmplitude * heightFraction * coeff
                        }
                        val waveStroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)

                        // Inactive (grey) part: continues the same wave past the bar, then flat.
                        if (thumbX < endX) {
                            cachedInactiveWavePath.reset()
                            cachedInactiveWavePath.moveTo(thumbX, waveY(thumbX))
                            val flatFrom = (thumbX + transitionLength / 2f).coerceAtMost(endX)
                            var x = thumbX
                            while (x < flatFrom) {
                                x = (x + WAVE_STEP_PX).coerceAtMost(flatFrom)
                                cachedInactiveWavePath.lineTo(x, waveY(x))
                            }
                            cachedInactiveWavePath.lineTo(endX, centerY)
                            drawPath(cachedInactiveWavePath, inactiveTrackColor, style = waveStroke)
                        }

                        // Active (played) part: the wave up to the bar.
                        if (thumbX > startX) {
                            cachedWavePath.reset()
                            cachedWavePath.moveTo(startX, waveY(startX))
                            var x = startX
                            while (x < thumbX) {
                                x = (x + WAVE_STEP_PX).coerceAtMost(thumbX)
                                cachedWavePath.lineTo(x, waveY(x))
                            }
                            drawPath(cachedWavePath, activeTrackColor, style = waveStroke)
                        }

                        // Vertical bar playhead: 5dp wide, spanning ±(amplitude + stroke).
                        val barHalfHeight = lineAmplitude + strokePx + if (isDragging) with(density) { 2.dp.toPx() } else 0f
                        drawLine(
                            color = thumbColor,
                            start = Offset(thumbX, centerY - barHalfHeight),
                            end = Offset(thumbX, centerY + barHalfHeight),
                            strokeWidth = with(density) { 5.dp.toPx() },
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }

        if (showTimestamps) {
        Spacer(modifier = Modifier.height(2.dp))

        // ── TIMESTAMPS ROW ──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Text(
                modifier = Modifier.align(Alignment.CenterStart),
                text = formatDuration(currentPosMs),
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            val codec = LocalPlayerSignal.current?.value?.codec
            if (codec == "FLAC" || codec == "ALAC") {
                Row(
                    modifier = Modifier.matchParentSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Canvas(Modifier.size(16.dp, 10.dp)) {
                        val w = size.width
                        val h = size.height
                        val waves = Path()
                        repeat(3) { i ->
                            val x = w * (.05f + .18f * i)
                            waves.moveTo(x, h * .55f)
                            waves.cubicTo(x + w * .22f, -h, x + w * .24f, h * 1.9f, x + w * .54f, h * .45f)
                        }
                        drawPath(waves, textColor, style = Stroke(1.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Lossless", color = textColor, style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp, maxLines = 1)
                }
            }
            Text(
                modifier = Modifier.align(Alignment.CenterEnd),
                text = formatDuration(totalDurationMs),
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
        }
    }
}

private fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%d:%02d", minutes, seconds)
}

// Wave paths are rebuilt every frame while playing. A point every pixel (~1000 per bar) made
// stroking the path cost ~5.5ms of the render thread per frame, most of a 144 Hz frame. On 80-100px
// waves a point every 6px strays from the curve by ~0.1px.
private const val WAVE_STEP_PX = 6f

// SquigglySlider constants (raw pixels, as in the original; see file header).
private const val SQUIGGLY_WAVELENGTH_PX = 80f
private const val SQUIGGLY_AMPLITUDE_PX = 6f
private const val SQUIGGLY_PHASE_SPEED_PX = 24f

// Wavy: one Bézier cycle every 1.5s. Squiggly: drifts 24px/s, wrapping each wavelength.
private const val WAVY_CYCLE_NANOS = 1_500_000_000L
private const val SQUIGGLY_CYCLE_NANOS = (SQUIGGLY_WAVELENGTH_PX / SQUIGGLY_PHASE_SPEED_PX * 1_000_000_000L).toLong()

// Modulo on the Long first: frame times are ~1e13ns, past Float precision.
private fun wavyPhaseFraction(frameNanos: Long): Float =
    (frameNanos % WAVY_CYCLE_NANOS).toFloat() / WAVY_CYCLE_NANOS

private fun squigglyPhasePx(frameNanos: Long): Float =
    (frameNanos % SQUIGGLY_CYCLE_NANOS).toFloat() / SQUIGGLY_CYCLE_NANOS * SQUIGGLY_WAVELENGTH_PX

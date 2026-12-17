/**
 * Squiggly slider style (SquigglySlider) adapted from vivimusic (GPL-3.0).
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 * Adapted for Auralis under GNU General Public License v3.0
 */

package com.auralis.music.ui.components

import androidx.compose.ui.Alignment

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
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
fun AuralisSlider(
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
    showTimestamps: Boolean = true,
    /** Light feedback on tap, drag start and release (the phone's haptic tick). */
    onTick: () -> Unit = {},
    /** The glass (Slim) capsule's thickness at rest and while hovered or dragged. */
    slimThicknessRest: androidx.compose.ui.unit.Dp = 12.dp,
    slimThicknessHover: androidx.compose.ui.unit.Dp = 18.dp,
    slimTrackSurface: (@Composable (androidx.compose.ui.unit.Dp) -> Unit)? = null,
    /** Optional per-frame value reader evaluated only in the Draw phase (zero recompositions). */
    valueProvider: (() -> Float)? = null
) {
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    val hoverInteraction = remember { MutableInteractionSource() }
    val isHovered by hoverInteraction.collectIsHoveredAsState()
    val slimThickness by animateDpAsState(
        // The glass capsule thickens while hovered or dragged.
        if (isHovered || isDragging) slimThicknessHover else slimThicknessRest,
        tween(180), label = "slimHoverThickness"
    )
    var dragProgress by remember { mutableFloatStateOf(value) }
    val changeValue by rememberUpdatedState(onValueChange)
    val finishChange by rememberUpdatedState(onValueChangeFinished)
    val tick by rememberUpdatedState(onTick)

    fun currentProgress(): Float = if (isDragging) dragProgress else (valueProvider?.invoke() ?: value).coerceIn(0f, 1f)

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
                .hoverable(hoverInteraction)
                // The hand cursor while over the seek bar, like every other control.
                .handCursor(hoverInteraction)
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
                                    changeValue(tapProgress)
                                    tick()
                                    change.consume()
                                    finishChange()
                                } else {
                                    change.consume()
                                    isDragging = false
                                    tick()
                                    finishChange()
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
                                    changeValue(progress)
                                    tick()
                                    change.consume()
                                }
                            } else {
                                val newProgress = (change.position.x / width).coerceIn(0f, 1f)
                                if (newProgress != dragProgress) {
                                    dragProgress = newProgress
                                    changeValue(newProgress)
                                }
                                change.consume()
                            }
                        }

                        if (dragStarted && isDragging) {
                            isDragging = false
                            finishChange()
                        }
                    }
                }
        ) {
            if (normalizedStyle == "Slim" && slimTrackSurface != null) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                    slimTrackSurface(slimThickness)
                }
            }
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
                        val thumbX = (startX + trackWidth * currentProgress()).coerceIn(startX, endX)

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
                        val thumbX = (startX + trackWidth * currentProgress()).coerceIn(startX, endX)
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
                                val step = 1.0f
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
                        // ── 3. SLIM STYLE: a glass capsule. A translucent track with a bright hairline
                        // rim and a soft top sheen; the played part is a solid fill inside it. ──
                        val heightPx = with(density) { slimThickness.toPx() }
                        val radius = heightPx / 2f
                        val top = centerY - radius
                        val trackWidth = width.coerceAtLeast(1f)
                        val playedX = (trackWidth * currentProgress()).coerceIn(0f, trackWidth)
                        val capsule = androidx.compose.ui.geometry.RoundRect(0f, top, trackWidth, top + heightPx,
                            androidx.compose.ui.geometry.CornerRadius(radius))
                        cachedInactiveDefaultPath.reset()
                        cachedInactiveDefaultPath.addRoundRect(capsule)
                        // Frosted track: an even light white (the reference's look), whatever the theme's inactive colour.
                        if (slimTrackSurface == null) drawPath(cachedInactiveDefaultPath, color = Color.White.copy(alpha = 0.24f))
                        if (playedX > 0f) clipPath(cachedInactiveDefaultPath) {
                            drawRect(activeTrackColor, topLeft = Offset(0f, top),
                                size = androidx.compose.ui.geometry.Size(playedX, heightPx))
                        }
                        if (slimTrackSurface == null) drawPath(cachedInactiveDefaultPath, color = Color.White.copy(alpha = 0.16f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 1.dp.toPx() }))
                    }

                    "Squiggly" -> {
                        // ── 4. SQUIGGLY STYLE — adapted SquigglySlider, value for value (see file header) ──
                        // Use a 48dp wavelength on desktop to preserve the phone's relaxed wave shape.
                        // Use logical spacing on desktop; height fades over 1.5 wavelengths centred on the
                        // playhead so the wave is half-height at the bar and seeps flat just past it.
                        val strokePx = with(density) { 5.dp.toPx() }
                        val r = strokePx / 2f
                        val startX = r
                        val endX = width - r
                        val trackWidth = (endX - startX).coerceAtLeast(1f)
                        val thumbX = (startX + trackWidth * currentProgress()).coerceIn(startX, endX)

                        val waveLength = with(density) { 48.dp.toPx() }
                        val lineAmplitude = SQUIGGLY_AMPLITUDE_PX
                        val heightFraction = (animatedAmplitude.value / 2.8f).coerceIn(0f, 1f)
                        val transitionLength = 1.5f * waveLength
                        val phaseOffset = squigglyPhaseFraction(waveFrameNanos) * waveLength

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
                                x = (x + 1f).coerceAtMost(flatFrom)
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
                                x = (x + 1f).coerceAtMost(thumbX)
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatDuration(currentPosMs),
                style = MaterialTheme.typography.labelSmall,
                color = textColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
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

// Preserve the existing wave height and the phone's 80px / 24px-per-second cycle.
private const val SQUIGGLY_AMPLITUDE_PX = 3f

// Wavy: one Bézier cycle every 1.5s. Squiggly: drifts 24px/s, wrapping each wavelength.
private const val WAVY_CYCLE_NANOS = 1_500_000_000L
private const val SQUIGGLY_CYCLE_NANOS = 3_333_333_333L

// Modulo on the Long first: frame times are ~1e13ns, past Float precision.
private fun wavyPhaseFraction(frameNanos: Long): Float =
    (frameNanos % WAVY_CYCLE_NANOS).toFloat() / WAVY_CYCLE_NANOS

private fun squigglyPhaseFraction(frameNanos: Long): Float =
    (frameNanos % SQUIGGLY_CYCLE_NANOS).toFloat() / SQUIGGLY_CYCLE_NANOS

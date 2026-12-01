package dev.sonder.mobile.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.sin

private const val TWO_PI = (2.0 * PI).toFloat()

/**
 * Pure geometry and wave math for Material 3 Expressive wavy linear progress indicators.
 */
internal object WavyProgressGeometry {
    /** Wave travel speed in radians per second (~0.85 wavelengths/sec). */
    const val WAVE_SPEED_RAD_PER_SEC = TWO_PI * 0.85f

    fun clampFraction(value: Float): Float =
        if (value.isNaN()) 0f else value.coerceIn(0f, 1f)

    fun lerp(start: Float, stop: Float, fraction: Float): Float =
        start + (stop - start) * fraction

    fun advanceWavePhase(phaseRad: Float, dtSeconds: Float): Float {
        if (dtSeconds <= 0f) return phaseRad
        val next = (phaseRad + WAVE_SPEED_RAD_PER_SEC * dtSeconds) % TWO_PI
        return if (next < 0f) next + TWO_PI else next
    }

    fun xToFraction(xPx: Float, widthPx: Float, horizontalInsetPx: Float): Float {
        val usableWidth = (widthPx - 2f * horizontalInsetPx).coerceAtLeast(1f)
        return ((xPx - horizontalInsetPx) / usableWidth).coerceIn(0f, 1f)
    }

    fun waveY(
        centerY: Float,
        dxFromStartPx: Float,
        wavelengthPx: Float,
        amplitudePx: Float,
        phaseRad: Float,
    ): Float {
        if (amplitudePx <= 0f || wavelengthPx <= 0f) return centerY
        val angle = TWO_PI * (dxFromStartPx / wavelengthPx) - phaseRad
        return centerY + amplitudePx * sin(angle)
    }

    data class TrackLayout(
        val startX: Float,
        val endX: Float,
        val indicatorX: Float,
        val activeEndX: Float,
        val inactiveStartX: Float,
        val effectiveAmplitudePx: Float,
        val hasActiveSegment: Boolean,
        val hasInactiveSegment: Boolean,
    )

    fun computeTrackLayout(
        widthPx: Float,
        fraction: Float,
        strokePx: Float,
        gapPx: Float,
        wavelengthPx: Float,
        amplitudePx: Float,
        thumbHalfWidthPx: Float = 0f,
        thumbVisibility: Float = 0f,
    ): TrackLayout {
        val clamped = clampFraction(fraction)
        val clampedThumb = thumbVisibility.coerceIn(0f, 1f)
        val strokeRadius = strokePx * 0.5f
        val horizontalInset = maxOf(strokeRadius, thumbHalfWidthPx)
        val startX = horizontalInset
        val endX = (widthPx - horizontalInset).coerceAtLeast(startX)
        val usableWidth = (endX - startX).coerceAtLeast(0f)
        val indicatorX = startX + usableWidth * clamped

        // Idle active/inactive endpoints with 4dp visual gap between round caps.
        val idleActiveEndX = indicatorX
        val idleActiveLength = (idleActiveEndX - startX).coerceAtLeast(0f)
        val idleGapScale = if (strokePx > 0f) (idleActiveLength / strokePx).coerceIn(0f, 1f) else 1f
        val idleInactiveStartX = idleActiveEndX + (strokePx + gapPx) * idleGapScale

        // Thumb-expanded active/inactive endpoints with 4dp gap on both sides of the pill.
        val thumbActiveEndX = (indicatorX - thumbHalfWidthPx - gapPx - strokeRadius).coerceAtLeast(startX)
        val thumbInactiveStartX = indicatorX + thumbHalfWidthPx + gapPx + strokeRadius

        val activeEndX = lerp(idleActiveEndX, thumbActiveEndX, clampedThumb)
        val inactiveStartX = lerp(idleInactiveStartX, thumbInactiveStartX, clampedThumb)

        val activeLength = (activeEndX - startX).coerceAtLeast(0f)
        val hasActive = clamped > 0.001f && activeLength > 0.5f
        val hasInactive = inactiveStartX < endX - 0.5f

        val envelope = if (wavelengthPx > 0f) {
            (activeLength / (wavelengthPx * 0.4f)).coerceIn(0f, 1f)
        } else {
            1f
        }

        return TrackLayout(
            startX = startX,
            endX = endX,
            indicatorX = indicatorX,
            activeEndX = activeEndX,
            inactiveStartX = inactiveStartX,
            effectiveAmplitudePx = amplitudePx * envelope,
            hasActiveSegment = hasActive,
            hasInactiveSegment = hasInactive,
        )
    }
}

/**
 * Interactive Material 3 Expressive wavy linear seek bar for [NowPlayingSheet].
 *
 * Displays a traveling sine wave while playing that flattens smoothly when paused or when
 * reduced motion is active, a 4dp gap before the inactive track, a 4dp stop-indicator dot at
 * the far right end, and a clean vertical pill thumb during tap/drag scrubbing.
 */
@Composable
fun WavySeekBar(
    fraction: Float,
    isPlaying: Boolean,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onScrubbingChange: ((isScrubbing: Boolean, fraction: Float) -> Unit)? = null,
    activeColor: Color = SonderTokens.Ink,
    inactiveColor: Color = SonderTokens.SoftActive,
    thumbColor: Color = SonderTokens.Ink,
    wavelength: Dp = 38.dp,
    waveAmplitude: Dp = 3.dp,
    strokeWidth: Dp = 4.dp,
    trackGap: Dp = 4.dp,
) {
    val reduced = rememberReducedMotion()
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(WavyProgressGeometry.clampFraction(fraction)) }

    val currentOnSeek by rememberUpdatedState(onSeekFraction)
    val currentOnScrubbingChange by rememberUpdatedState(onScrubbingChange)

    val displayedFraction = if (isDragging) dragFraction else WavyProgressGeometry.clampFraction(fraction)

    val animatedAmplitude by animateDpAsState(
        targetValue = if (isPlaying && !reduced) waveAmplitude else 0.dp,
        animationSpec = if (reduced) snap() else tween(durationMillis = 320),
        label = "wavySeekAmplitude",
    )
    val thumbVisibility by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = if (reduced) {
            snap()
        } else {
            spring(
                dampingRatio = SonderTokens.SpringDampingRatio,
                stiffness = SonderTokens.SpringStiffness * 4f,
            )
        },
        label = "wavySeekThumb",
    )

    val wavePhase = rememberWavePhase(isPlaying = isPlaying, reducedMotion = reduced)
    val wavePath = remember { Path() }

    val thumbWidth = 4.dp
    val thumbMaxHeight = 24.dp

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(displayedFraction, 0f..1f)
                setProgress { target ->
                    val clamped = WavyProgressGeometry.clampFraction(target)
                    currentOnSeek(clamped)
                    true
                }
            }
            .pointerInput(strokeWidth, thumbWidth) {
                val insetPx = maxOf(strokeWidth.toPx() * 0.5f, thumbWidth.toPx() * 0.5f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val widthPx = size.width.toFloat()
                    var latest = WavyProgressGeometry.xToFraction(down.position.x, widthPx, insetPx)
                    isDragging = true
                    dragFraction = latest
                    currentOnScrubbingChange?.invoke(true, latest)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            isDragging = false
                            currentOnScrubbingChange?.invoke(false, latest)
                            break
                        }
                        if (!change.pressed) {
                            change.consume()
                            latest = WavyProgressGeometry.xToFraction(change.position.x, widthPx, insetPx)
                            dragFraction = latest
                            isDragging = false
                            currentOnSeek(latest)
                            currentOnScrubbingChange?.invoke(false, latest)
                            break
                        }
                        change.consume()
                        latest = WavyProgressGeometry.xToFraction(change.position.x, widthPx, insetPx)
                        dragFraction = latest
                        currentOnScrubbingChange?.invoke(true, latest)
                    }
                }
            },
    ) {
        val strokePx = strokeWidth.toPx()
        val thumbHalfWidthPx = thumbWidth.toPx() * 0.5f
        val layout = WavyProgressGeometry.computeTrackLayout(
            widthPx = size.width,
            fraction = displayedFraction,
            strokePx = strokePx,
            gapPx = trackGap.toPx(),
            wavelengthPx = wavelength.toPx(),
            amplitudePx = animatedAmplitude.toPx(),
            thumbHalfWidthPx = thumbHalfWidthPx,
            thumbVisibility = thumbVisibility,
        )

        drawWavyTrack(
            layout = layout,
            strokePx = strokePx,
            wavelengthPx = wavelength.toPx(),
            wavePhase = wavePhase,
            activeColor = activeColor,
            inactiveColor = inactiveColor,
            stopIndicatorRadiusPx = strokePx * 0.5f,
            wavePath = wavePath,
        )

        if (thumbVisibility > 0.02f) {
            val pillHeight = WavyProgressGeometry.lerp(strokePx, thumbMaxHeight.toPx(), thumbVisibility)
            val pillWidth = thumbWidth.toPx()
            val centerY = size.height * 0.5f
            drawRoundRect(
                color = thumbColor.copy(alpha = thumbVisibility.coerceIn(0f, 1f)),
                topLeft = Offset(layout.indicatorX - pillWidth * 0.5f, centerY - pillHeight * 0.5f),
                size = Size(pillWidth, pillHeight),
                cornerRadius = CornerRadius(pillWidth * 0.5f, pillWidth * 0.5f),
            )
        }
    }
}

/**
 * Compact non-interactive Material 3 Expressive wavy linear progress indicator for [MiniPlayerBar].
 */
@Composable
fun WavyLinearProgress(
    progress: Float,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = SonderTokens.Ink,
    inactiveColor: Color = SonderTokens.SoftActive,
    wavelength: Dp = 32.dp,
    waveAmplitude: Dp = 1.8.dp,
    strokeWidth: Dp = 2.5.dp,
    trackGap: Dp = 4.dp,
) {
    val reduced = rememberReducedMotion()
    val clamped = WavyProgressGeometry.clampFraction(progress)

    val animatedAmplitude by animateDpAsState(
        targetValue = if (isPlaying && !reduced) waveAmplitude else 0.dp,
        animationSpec = if (reduced) snap() else tween(durationMillis = 320),
        label = "wavyLinearAmplitude",
    )

    val wavePhase = rememberWavePhase(isPlaying = isPlaying, reducedMotion = reduced)
    val wavePath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f)
            },
    ) {
        val strokePx = strokeWidth.toPx()
        val layout = WavyProgressGeometry.computeTrackLayout(
            widthPx = size.width,
            fraction = clamped,
            strokePx = strokePx,
            gapPx = trackGap.toPx(),
            wavelengthPx = wavelength.toPx(),
            amplitudePx = animatedAmplitude.toPx(),
        )

        drawWavyTrack(
            layout = layout,
            strokePx = strokePx,
            wavelengthPx = wavelength.toPx(),
            wavePhase = wavePhase,
            activeColor = activeColor,
            inactiveColor = inactiveColor,
            stopIndicatorRadiusPx = strokePx * 0.5f,
            wavePath = wavePath,
        )
    }
}

@Composable
private fun rememberWavePhase(isPlaying: Boolean, reducedMotion: Boolean): Float {
    var wavePhase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, reducedMotion) {
        if (!isPlaying || reducedMotion) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now
                wavePhase = WavyProgressGeometry.advanceWavePhase(wavePhase, dt)
            }
        }
    }
    return wavePhase
}

private fun DrawScope.drawWavyTrack(
    layout: WavyProgressGeometry.TrackLayout,
    strokePx: Float,
    wavelengthPx: Float,
    wavePhase: Float,
    activeColor: Color,
    inactiveColor: Color,
    stopIndicatorRadiusPx: Float,
    wavePath: Path,
) {
    val centerY = size.height * 0.5f

    if (layout.hasInactiveSegment) {
        drawLine(
            color = inactiveColor,
            start = Offset(layout.inactiveStartX, centerY),
            end = Offset(layout.endX, centerY),
            strokeWidth = strokePx,
            cap = StrokeCap.Round,
        )
    }

    if (layout.hasActiveSegment) {
        if (layout.effectiveAmplitudePx <= 0.05f) {
            drawLine(
                color = activeColor,
                start = Offset(layout.startX, centerY),
                end = Offset(layout.activeEndX, centerY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        } else {
            wavePath.reset()
            val startX = layout.startX
            val endX = layout.activeEndX
            val stepPx = 2f.coerceAtLeast((endX - startX) / 240f)
            wavePath.moveTo(
                startX,
                WavyProgressGeometry.waveY(
                    centerY = centerY,
                    dxFromStartPx = 0f,
                    wavelengthPx = wavelengthPx,
                    amplitudePx = layout.effectiveAmplitudePx,
                    phaseRad = wavePhase,
                ),
            )
            var x = startX + stepPx
            while (x < endX) {
                wavePath.lineTo(
                    x,
                    WavyProgressGeometry.waveY(
                        centerY = centerY,
                        dxFromStartPx = x - startX,
                        wavelengthPx = wavelengthPx,
                        amplitudePx = layout.effectiveAmplitudePx,
                        phaseRad = wavePhase,
                    ),
                )
                x += stepPx
            }
            wavePath.lineTo(
                endX,
                WavyProgressGeometry.waveY(
                    centerY = centerY,
                    dxFromStartPx = endX - startX,
                    wavelengthPx = wavelengthPx,
                    amplitudePx = layout.effectiveAmplitudePx,
                    phaseRad = wavePhase,
                ),
            )
            drawPath(
                path = wavePath,
                color = activeColor,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }

    // M3 Expressive signature stop-indicator dot at the far right end of the track.
    drawCircle(
        color = activeColor,
        radius = stopIndicatorRadiusPx,
        center = Offset(layout.endX, centerY),
    )
}

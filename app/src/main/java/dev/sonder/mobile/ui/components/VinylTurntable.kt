package dev.sonder.mobile.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion

/**
 * Tactile vinyl turntable (`VinylDisc` + hydraulic `Tonearm`) with optional Cover-only display
 * matching Sonder Desktop's `CoverStyle`. Respects Android reduced motion.
 */
@Composable
fun VinylTurntable(
    artUrl: String?,
    isPlaying: Boolean,
    progress: Float,
    showVinyl: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()

    if (!showVinyl) {
        Box(
            modifier = modifier
                .fillMaxWidth(0.84f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(18.dp))
                .background(SonderTokens.Soft)
                .border(1.dp, SonderTokens.Hairline, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (artUrl != null) {
                AsyncImage(
                    model = artUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        return
    }

    var angleDeg by remember { mutableFloatStateOf(0f) }
    var velocityDegPerSec by remember { mutableFloatStateOf(0f) }

    // Smooth angular velocity spin-up / spin-down inertia (33.3 RPM = ~200 deg/s).
    LaunchedEffect(isPlaying, reduced) {
        if (reduced) {
            velocityDegPerSec = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val targetVel = if (isPlaying) 90f else 0f
                    val rate = if (isPlaying) 2.4f else 3.2f
                    velocityDegPerSec += (targetVel - velocityDegPerSec) * (dt * rate).coerceAtMost(1f)
                    if (velocityDegPerSec > 0.05f) {
                        angleDeg = (angleDeg + velocityDegPerSec * dt) % 360f
                    }
                }
                lastNanos = now
            }
            if (!isPlaying && velocityDegPerSec <= 0.05f) break
        }
    }

    val targetArmAngle = if (isPlaying) {
        4f + progress.coerceIn(0f, 1f) * 20f
    } else {
        -24f
    }
    val armAngle by animateFloatAsState(
        targetValue = targetArmAngle,
        animationSpec = if (reduced) {
            snap()
        } else {
            spring(
                dampingRatio = SonderTokens.SpringDampingRatio,
                stiffness = SonderTokens.SpringStiffness,
            )
        },
        label = "tonearmCue",
    )

    Box(
        modifier = modifier
            .fillMaxWidth(0.88f)
            .aspectRatio(1f),
        contentAlignment = Alignment.Center,
    ) {
        // Spinning VinylDisc + center album art label
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
                .rotate(if (reduced) 0f else angleDeg),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)

                // Disc body
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to Color(0xFF141418),
                        0.72f to Color(0xFF0A0A0D),
                        0.96f to Color(0xFF16161B),
                        1.0f to Color(0xFF282830),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )

                // Concentric micro-grooves
                val grooveStart = radius * 0.42f
                val grooveEnd = radius * 0.94f
                val grooves = 26
                for (i in 0..grooves) {
                    val t = i.toFloat() / grooves
                    val r = grooveStart + (grooveEnd - grooveStart) * t
                    drawCircle(
                        color = Color.White.copy(alpha = if (i % 4 == 0) 0.065f else 0.03f),
                        radius = r,
                        center = center,
                        style = Stroke(width = 1f),
                    )
                }

                // Optical anisotropic specular reflection band
                drawCircle(
                    brush = Brush.sweepGradient(
                        0.00f to Color.Transparent,
                        0.08f to Color.White.copy(alpha = 0.09f),
                        0.16f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.58f to Color.White.copy(alpha = 0.08f),
                        0.66f to Color.Transparent,
                        1.00f to Color.Transparent,
                        center = center,
                    ),
                    radius = radius * 0.94f,
                    center = center,
                )
            }

            // Center album label
            Box(
                modifier = Modifier
                    .fillMaxSize(0.40f)
                    .clip(CircleShape)
                    .background(SonderTokens.Soft)
                    .border(1.5.dp, SonderTokens.Hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (artUrl != null) {
                    AsyncImage(
                        model = artUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Spindle hole
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(SonderTokens.Canvas)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                )
            }
        }

        // Hydraulic Tonearm overlay anchored to top-right
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.88f, size.height * 0.14f)
            // Pivot base
            drawCircle(
                color = Color(0xFF2B2B33),
                radius = size.minDimension * 0.055f,
                center = pivot,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.22f),
                radius = size.minDimension * 0.055f,
                center = pivot,
                style = Stroke(width = 1.5f),
            )

            rotate(degrees = armAngle, pivot = pivot) {
                val elbow = Offset(pivot.x - size.width * 0.06f, pivot.y + size.height * 0.42f)
                val tip = Offset(elbow.x - size.width * 0.10f, elbow.y + size.height * 0.10f)
                drawLine(
                    color = Color(0xFFD0D0DA),
                    start = pivot,
                    end = elbow,
                    strokeWidth = 6f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFFE6E6EE),
                    start = elbow,
                    end = tip,
                    strokeWidth = 8f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

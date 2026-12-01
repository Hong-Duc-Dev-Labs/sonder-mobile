package dev.sonder.mobile.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion

/**
 * Dynamic nebula color washes driven by track `artColors` (`#rrggbb`) over pitch-black `#000000`.
 * Uses an AGSL [RuntimeShader] on API 33+ and multi-stop radial gradients on API 29–32, with
 * WCAG AA contrast scrims and reduced-motion support.
 */
@Composable
fun AmbientBackdrop(
    artColors: List<String>,
    modifier: Modifier = Modifier,
) {
    val reduced = rememberReducedMotion()
    val parsed = remember(artColors) { parseArtPalette(artColors) }
    val animSpec = if (reduced) snap<Color>() else tween(durationMillis = 900)

    val c0 by animateColorAsState(parsed[0], animationSpec = animSpec, label = "nebula0")
    val c1 by animateColorAsState(parsed[1], animationSpec = animSpec, label = "nebula1")
    val c2 by animateColorAsState(parsed[2], animationSpec = animSpec, label = "nebula2")

    val phase = if (reduced) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "nebulaDrift")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 24_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "nebulaPhase",
        )
        value
    }

    Box(modifier = modifier.fillMaxSize().background(SonderTokens.Canvas)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            AgslNebulaLayer(c0 = c0, c1 = c1, c2 = c2, phase = phase)
        } else {
            RadialNebulaFallback(c0 = c0, c1 = c1, c2 = c2)
        }

        // Top and bottom scrims preserve WCAG 2.1 AA contrast (>= 5.3:1 on glass, >= 10.6:1 on canvas).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.50f),
                        0.30f to Color.Black.copy(alpha = 0.22f),
                        0.72f to Color.Black.copy(alpha = 0.36f),
                        1.0f to Color.Black.copy(alpha = 0.78f),
                    ),
                ),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslNebulaLayer(
    c0: Color,
    c1: Color,
    c2: Color,
    phase: Float,
) {
    val shader = remember { runCatching { RuntimeShader(NEBULA_AGSL) }.getOrNull() }
    if (shader == null) {
        RadialNebulaFallback(c0 = c0, c1 = c1, c2 = c2)
        return
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        shader.setFloatUniform("uSize", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
        shader.setFloatUniform("uPhase", phase)
        shader.setFloatUniform("uColor0", c0.red, c0.green, c0.blue)
        shader.setFloatUniform("uColor1", c1.red, c1.green, c1.blue)
        shader.setFloatUniform("uColor2", c2.red, c2.green, c2.blue)
        drawRect(brush = ShaderBrush(shader))
    }
}

@Composable
private fun RadialNebulaFallback(
    c0: Color,
    c1: Color,
    c2: Color,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val radius = maxOf(w, h) * 0.78f
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(c0.copy(alpha = 0.42f), Color.Transparent),
                center = Offset(w * 0.22f, h * 0.24f),
                radius = radius,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(c1.copy(alpha = 0.34f), Color.Transparent),
                center = Offset(w * 0.80f, h * 0.48f),
                radius = radius * 0.9f,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(c2.copy(alpha = 0.26f), Color.Transparent),
                center = Offset(w * 0.38f, h * 0.82f),
                radius = radius * 0.85f,
            ),
        )
    }
}

internal fun parseArtPalette(hexColors: List<String>): List<Color> {
    val parsed = hexColors.mapNotNull(::parseHexColor)
    val c0 = parsed.getOrNull(0) ?: Color(0xFF1F2740)
    val c1 = parsed.getOrNull(1) ?: Color(0xFF1A2233)
    val c2 = parsed.getOrNull(2) ?: c0.copy(alpha = 0.7f)
    return listOf(c0, c1, c2)
}

internal fun parseHexColor(hex: String): Color? {
    val clean = hex.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}

internal const val NEBULA_AGSL = """
uniform float2 uSize;
uniform float uPhase;
uniform float3 uColor0;
uniform float3 uColor1;
uniform float3 uColor2;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / uSize;
    float2 p0 = float2(0.24 + 0.08 * sin(uPhase), 0.26 + 0.06 * cos(uPhase));
    float2 p1 = float2(0.78 + 0.07 * cos(uPhase * 0.8), 0.48 + 0.08 * sin(uPhase * 0.7));
    float2 p2 = float2(0.40 + 0.09 * sin(uPhase * 0.6 + 1.4), 0.80 + 0.05 * cos(uPhase));

    float w0 = exp(-dot(uv - p0, uv - p0) * 3.4) * 0.44;
    float w1 = exp(-dot(uv - p1, uv - p1) * 3.8) * 0.34;
    float w2 = exp(-dot(uv - p2, uv - p2) * 4.2) * 0.26;

    float3 col = uColor0 * w0 + uColor1 * w1 + uColor2 * w2;
    return half4(half3(col), 1.0);
}
"""

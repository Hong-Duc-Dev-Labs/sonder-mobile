package dev.sonder.mobile.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.rememberReducedMotion
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

internal const val IDLE_FOG_HEX = "#2b2a3a"
private const val FOG_FADE_SECONDS = 0.7f

data class FogColors(
    val deep: Color,
    val fog: Color,
)

/**
 * Port of Desktop's `createBassPulseState()` (`app/src/lib/fog.ts`):
 * rapid attack (k = 18) and gentle decay (k = 6) for subtle volumetric breathing while playing.
 */
internal class BassPulseState {
    var current: Float = 0f
        private set

    fun step(dtSeconds: Float, playing: Boolean, timeMs: Float): Float {
        var target = 0f
        if (playing) {
            val safeMs = timeMs.coerceAtLeast(0f)
            val beatPhase = (safeMs % 500f) / 500f
            val kick = (1f - beatPhase * 3.5f).coerceAtLeast(0f).let { it * it }
            val sub = 0.15f + 0.12f * sin(safeMs * 0.005f)
            target = (kick * 0.78f + sub).coerceIn(0f, 1f)
        }
        val k = if (target > current) 18f else 6f
        current += (target - current) * (k * dtSeconds.coerceAtLeast(0f)).coerceAtMost(1f)
        return current
    }
}

/**
 * Volumetric Fog Backdrop ported from Sonder Desktop (`FogBackdrop.svelte` + `fog.ts`):
 * - 5-octave FBM noise + domain warping + cloud bank + glinting dust specks via AGSL (API 33+)
 * - Radial fallback on API 29-32 or if shader compilation fails
 * - 700ms cubic-eased crossfade between track tints
 * - Smooth speed ramp-down & idle loop sleep when paused or when reduced motion is enabled
 */
@Composable
fun AmbientBackdrop(
    artColors: List<String>,
    modifier: Modifier = Modifier,
    isPlaying: Boolean = true,
    still: Boolean = false,
    strength: Float = 0.45f,
) {
    val reduced = rememberReducedMotion()
    val tintHex = remember(artColors) {
        artColors.firstOrNull { isValidHexColor(it) } ?: IDLE_FOG_HEX
    }
    val targetColors = remember(tintHex) { fogColors(tintHex) }

    var previousColors by remember { mutableStateOf(targetColors) }
    var currentTargetColors by remember { mutableStateOf(targetColors) }
    var mixProgress by remember { mutableFloatStateOf(1f) }
    var activeDeep by remember { mutableStateOf(targetColors.deep) }
    var activeFog by remember { mutableStateOf(targetColors.fog) }

    var drift by remember { mutableFloatStateOf(Random.nextFloat() * 50f) }
    var speed by remember { mutableFloatStateOf(if (isPlaying && !still && !reduced) 1f else 0f) }
    var playClockMs by remember { mutableFloatStateOf(0f) }
    var bassLevel by remember { mutableFloatStateOf(0f) }
    val bassPulse = remember { BassPulseState() }

    LaunchedEffect(targetColors, reduced) {
        if (targetColors != currentTargetColors) {
            if (reduced) {
                previousColors = targetColors
                currentTargetColors = targetColors
                mixProgress = 1f
                activeDeep = targetColors.deep
                activeFog = targetColors.fog
            } else {
                previousColors = FogColors(deep = activeDeep, fog = activeFog)
                currentTargetColors = targetColors
                mixProgress = 0f
            }
        }
    }

    LaunchedEffect(isPlaying, still, reduced, targetColors) {
        val frozen = still || reduced
        if (frozen) {
            speed = 0f
            bassLevel = 0f
            mixProgress = 1f
            activeDeep = currentTargetColors.deep
            activeFog = currentTargetColors.fog
            return@LaunchedEffect
        }

        var lastNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNanos = now

                val targetSpeed = if (isPlaying) 1f else 0f
                speed += (targetSpeed - speed) * (2.5f * dt).coerceAtMost(1f)
                if (abs(targetSpeed - speed) < 0.005f) {
                    speed = targetSpeed
                }
                drift += speed * dt

                if (isPlaying) {
                    playClockMs += dt * 1000f
                }
                bassLevel = bassPulse.step(dt, isPlaying, playClockMs)

                if (mixProgress < 1f) {
                    mixProgress = (mixProgress + dt / FOG_FADE_SECONDS).coerceAtMost(1f)
                }
                val k = cubicEaseOut(mixProgress)
                activeDeep = lerpColor(previousColors.deep, currentTargetColors.deep, k)
                activeFog = lerpColor(previousColors.fog, currentTargetColors.fog, k)
            }

            if (!isPlaying && mixProgress >= 1f && speed == 0f && bassLevel < 0.002f) {
                bassLevel = 0f
                break
            }
        }
    }

    val clampedStrength = strength.coerceIn(0f, 1f)

    Box(modifier = modifier.fillMaxSize().background(SonderTokens.Canvas)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = clampedStrength },
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                AgslFogLayer(
                    deepProvider = { activeDeep },
                    fogProvider = { activeFog },
                    timeProvider = { drift },
                    bassProvider = { bassLevel },
                )
            } else {
                RadialFogFallback(
                    deepProvider = { activeDeep },
                    fogProvider = { activeFog },
                )
            }

            // Desktop `.fog-vignette` radial & bottom grounding scrim.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            0.40f to Color.Transparent,
                            0.90f to Color(0xFF0B0B0D).copy(alpha = 0.45f),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.60f to Color.Transparent,
                            1.00f to Color(0xFF0B0B0D).copy(alpha = 0.50f),
                        ),
                    ),
            )
        }

        // Subtle WCAG 2.1 AA contrast scrims for foreground typography and glass chrome.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.42f),
                        0.28f to Color.Black.copy(alpha = 0.16f),
                        0.74f to Color.Black.copy(alpha = 0.28f),
                        1.0f to Color.Black.copy(alpha = 0.68f),
                    ),
                ),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AgslFogLayer(
    deepProvider: () -> Color,
    fogProvider: () -> Color,
    timeProvider: () -> Float,
    bassProvider: () -> Float,
) {
    val shader = remember { runCatching { RuntimeShader(FOG_AGSL) }.getOrNull() }
    if (shader == null) {
        RadialFogFallback(deepProvider = deepProvider, fogProvider = fogProvider)
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val deep = deepProvider()
        val fog = fogProvider()
        shader.setFloatUniform("uTime", timeProvider())
        shader.setFloatUniform("uBass", bassProvider().coerceIn(0f, 1f))
        shader.setFloatUniform("uDeep", deep.red, deep.green, deep.blue, 1f)
        shader.setFloatUniform("uFog", fog.red, fog.green, fog.blue, 1f)
        shader.setFloatUniform(
            "uResolution",
            size.width.coerceAtLeast(1f),
            size.height.coerceAtLeast(1f),
        )
        drawRect(brush = brush)
    }
}

@Composable
private fun RadialFogFallback(
    deepProvider: () -> Color,
    fogProvider: () -> Color,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val deep = deepProvider()
        val fog = fogProvider()
        val w = size.width
        val h = size.height
        val radius = maxOf(w, h) * 0.80f
        drawRect(color = deep)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(fog.copy(alpha = 0.55f), Color.Transparent),
                center = Offset(w * 0.28f, h * 0.34f),
                radius = radius,
            ),
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(fog.copy(alpha = 0.42f), Color.Transparent),
                center = Offset(w * 0.78f, h * 0.54f),
                radius = radius * 0.85f,
            ),
        )
    }
}

internal fun cubicEaseOut(t: Float): Float {
    val clamped = t.coerceIn(0f, 1f)
    val inv = 1f - clamped
    return 1f - inv * inv * inv
}

private fun lerpColor(a: Color, b: Color, t: Float): Color = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)

internal fun hexToRgb(hex: String): FloatArray {
    val clean = hex.removePrefix("#").trim()
    if (clean.length == 6) {
        val num = clean.toLongOrNull(16)
        if (num != null) {
            return floatArrayOf(
                ((num shr 16) and 0xFF) / 255f,
                ((num shr 8) and 0xFF) / 255f,
                (num and 0xFF) / 255f,
            )
        }
    }
    if (clean.length == 3) {
        val r = "${clean[0]}${clean[0]}".toIntOrNull(16)
        val g = "${clean[1]}${clean[1]}".toIntOrNull(16)
        val b = "${clean[2]}${clean[2]}".toIntOrNull(16)
        if (r != null && g != null && b != null) {
            return floatArrayOf(r / 255f, g / 255f, b / 255f)
        }
    }
    return floatArrayOf(0.2f, 0.2f, 0.25f)
}

internal fun rgbToHsv(r: Float, g: Float, b: Float): FloatArray {
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    val v = max
    if (max == 0f) return floatArrayOf(0f, 0f, 0f)
    val s = d / max
    if (d == 0f) return floatArrayOf(0f, 0f, v)

    val h = when (max) {
        r -> ((g - b) / d + (if (g < b) 6f else 0f)) * 60f
        g -> ((b - r) / d + 2f) * 60f
        else -> ((r - g) / d + 4f) * 60f
    }
    return floatArrayOf(h, s, v)
}

internal fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray {
    val normH = ((h % 360f) + 360f) % 360f
    val c = v * s
    val x = c * (1f - abs((normH / 60f) % 2f - 1f))
    var r = 0f
    var g = 0f
    var b = 0f

    when {
        normH < 60f -> {
            r = c
            g = x
        }
        normH < 120f -> {
            r = x
            g = c
        }
        normH < 180f -> {
            g = c
            b = x
        }
        normH < 240f -> {
            g = x
            b = c
        }
        normH < 300f -> {
            r = x
            b = c
        }
        else -> {
            r = c
            b = x
        }
    }

    val m = v - c
    return floatArrayOf(r + m, g + m, b + m)
}

/**
 * Port of Desktop's `fogColors(tintHex)` (`app/src/lib/fog.ts`):
 * - `deep`: Rich dark background (`v = 0.30`).
 * - `fog`: Billowing illuminated cloud layer (`s * 0.6`, `v = 0.72`).
 */
fun fogColors(tintHex: String = IDLE_FOG_HEX): FogColors {
    val effectiveHex = tintHex.ifBlank { IDLE_FOG_HEX }
    val rgb = hexToRgb(effectiveHex)
    val hsv = rgbToHsv(rgb[0], rgb[1], rgb[2])
    val h = hsv[0]
    var s = hsv[1]

    if (s > 0.12f) {
        s = (s * 1.3f).coerceIn(0.6f, 0.85f)
    }

    val deepRgb = hsvToRgb(h, s, 0.30f)
    val fogRgb = hsvToRgb(h, s * 0.6f, 0.72f)

    return FogColors(
        deep = Color(deepRgb[0], deepRgb[1], deepRgb[2], 1f),
        fog = Color(fogRgb[0], fogRgb[1], fogRgb[2], 1f),
    )
}

internal fun isValidHexColor(hex: String): Boolean {
    val clean = hex.trim().removePrefix("#")
    return (clean.length == 6 || clean.length == 3) && clean.toLongOrNull(16) != null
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

internal const val FOG_AGSL = """
uniform float uTime;
uniform float uBass;
uniform float4 uDeep;
uniform float4 uFog;
uniform float2 uResolution;

float hash(float2 p) {
    float3 p3 = fract(p.xyx * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash(i);
    float b = hash(i + float2(1.0, 0.0));
    float c = hash(i + float2(0.0, 1.0));
    float d = hash(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(float2 p) {
    float v = 0.0;
    float amp = 0.5;
    for (int i = 0; i < 5; i++) {
        v += amp * noise(p);
        p = p * 2.03 + float2(1.7, 9.2);
        amp *= 0.5;
    }
    return v;
}

half4 main(float2 fragCoord) {
    float2 size = max(uResolution, float2(1.0, 1.0));
    float2 pos = float2(fragCoord.x, size.y - fragCoord.y);
    float2 uv = pos / size;
    float2 p = pos / size.y * 2.4;
    float t = uTime;
    float2 rise = float2(0.0, t * 0.1);

    float2 q = float2(
        fbm(p + rise + float2(0.0, t * 0.04)),
        fbm(p + rise + float2(5.2, 1.3) - float2(t * 0.05, 0.0))
    );
    float f = fbm(p + rise + 0.9 * q);
    float bank = fbm(p * 0.45 + rise * 0.6 + float2(3.7, 0.0));
    float cloud = smoothstep(0.3 - 0.06 * uBass, 0.78, f) * (0.45 + 0.75 * smoothstep(0.3, 0.65, bank));

    float m = smoothstep(-0.1, 0.4, uv.y) * (1.0 - 0.5 * smoothstep(0.65, 1.0, uv.y));
    float3 c = mix(uDeep.rgb, uFog.rgb, min(cloud * m * (0.85 + 0.35 * uBass), 1.0));

    float g = length((uv - float2(0.5, 0.42)) * float2(1.0, 1.25));
    c *= 1.08 - 0.45 * smoothstep(0.2, 0.85, g);

    float cell = max(size.y / 22.0, 1.0);
    float2 sp = (pos + float2(0.0, t * cell * 0.9)) / cell;
    float2 id = floor(sp);
    float h = hash(id + float2(3.1, 7.7));
    if (h > 0.93) {
        float2 at = float2(hash(id + float2(1.3, 2.9)), hash(id + float2(8.1, 4.3))) * 0.8 + 0.1;
        float d = length((fract(sp) - at) * cell) / max(cell * 0.05, 0.7);
        float glint = 0.5 + 0.5 * sin(t * (1.5 + 2.0 * h) + h * 40.0);
        c += float3(0.75, 0.82, 1.0) * exp(-d * d) * glint * (0.25 + 0.3 * m);
    }

    c = clamp(c, 0.0, 1.0);
    return half4(half3(c), 1.0);
}
"""

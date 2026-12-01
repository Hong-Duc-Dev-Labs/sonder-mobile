package dev.sonder.mobile.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.sonder.mobile.ui.components.hsvToRgb
import dev.sonder.mobile.ui.components.parseHexColor
import dev.sonder.mobile.ui.components.rgbToHsv
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private val BaseSurfaceLow = Color(0xFF0B0B0E)
private val BaseSurface = Color(0xFF101014)
private val BaseSurfaceHigh = Color(0xFF17171C)
private val BaseSurfaceHighest = Color(0xFF202026)

private val BaseOutline = Color(0xFF3A3A44)
private val BaseOutlineVariant = Color(0xFF23232B)

private val BaseSecondaryContainer = Color(0xFF162B20)
private val BaseOnSecondaryContainer = Color(0xFFC8F7DC)
private val BaseTertiaryContainer = Color(0xFF2E250B)
private val BaseOnTertiaryContainer = Color(0xFFFCE8A6)
private val BaseErrorContainer = Color(0xFF3E1412)
private val BaseOnErrorContainer = Color(0xFFFFDAD6)

/**
 * Builds Sonder's dark Material 3 [ColorScheme] anchored on `#000000` Atmospheric Cosmic Glass,
 * optionally deriving a restrained, WCAG-AA-compliant tonal accent from the playing track's [artColors].
 */
fun buildSonderColorScheme(artColors: List<String> = emptyList()): ColorScheme {
    val parsedAccent = artColors.firstNotNullOfOrNull { parseHexColor(it) }
    val hsv = parsedAccent?.let { rgbToHsv(it.red, it.green, it.blue) }

    val primary: Color
    val primaryContainer: Color
    val onPrimaryContainer: Color
    val secondaryContainer: Color
    val onSecondaryContainer: Color
    val surfaceLow: Color
    val surfaceContainer: Color
    val surfaceHigh: Color
    val surfaceHighest: Color

    if (hsv != null && hsv[1] > 0.08f) {
        val hue = hsv[0]
        val sat = hsv[1]
        primary = ensureHighContrastAccent(
            hue = hue,
            saturation = sat.coerceIn(0.14f, 0.34f),
            minContrastOnDark = 10.0f,
            background = SonderTokens.Canvas,
        )
        val pContainerRgb = hsvToRgb(hue, sat.coerceIn(0.24f, 0.42f), 0.24f)
        primaryContainer = Color(pContainerRgb[0], pContainerRgb[1], pContainerRgb[2], 1f)

        val onPContainerRgb = hsvToRgb(hue, sat.coerceIn(0.10f, 0.22f), 0.96f)
        onPrimaryContainer = Color(onPContainerRgb[0], onPContainerRgb[1], onPContainerRgb[2], 1f)

        val secContainerRgb = hsvToRgb(hue, sat.coerceIn(0.12f, 0.24f), 0.19f)
        secondaryContainer = Color(secContainerRgb[0], secContainerRgb[1], secContainerRgb[2], 1f)
        onSecondaryContainer = SonderTokens.Ink

        surfaceLow = tintSurface(BaseSurfaceLow, hue, 0.08f, 0.04f)
        surfaceContainer = tintSurface(BaseSurface, hue, 0.10f, 0.05f)
        surfaceHigh = tintSurface(BaseSurfaceHigh, hue, 0.12f, 0.06f)
        surfaceHighest = tintSurface(BaseSurfaceHighest, hue, 0.14f, 0.07f)
    } else {
        primary = SonderTokens.Ink
        primaryContainer = Color(0xFF282830)
        onPrimaryContainer = SonderTokens.Ink
        secondaryContainer = BaseSecondaryContainer
        onSecondaryContainer = BaseOnSecondaryContainer
        surfaceLow = BaseSurfaceLow
        surfaceContainer = BaseSurface
        surfaceHigh = BaseSurfaceHigh
        surfaceHighest = BaseSurfaceHighest
    }

    return darkColorScheme(
        primary = primary,
        onPrimary = SonderTokens.Canvas,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = SonderTokens.Ok,
        onSecondary = SonderTokens.Canvas,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = SonderTokens.Warn,
        onTertiary = SonderTokens.Canvas,
        tertiaryContainer = BaseTertiaryContainer,
        onTertiaryContainer = BaseOnTertiaryContainer,
        background = SonderTokens.Canvas,
        onBackground = SonderTokens.Ink,
        surface = SonderTokens.Canvas,
        onSurface = SonderTokens.Ink,
        surfaceVariant = BaseSurfaceHigh,
        onSurfaceVariant = SonderTokens.Ink2,
        surfaceTint = primary,
        surfaceDim = SonderTokens.Canvas,
        surfaceBright = surfaceHighest,
        surfaceContainerLowest = SonderTokens.Canvas,
        surfaceContainerLow = surfaceLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHighest,
        outline = BaseOutline,
        outlineVariant = BaseOutlineVariant,
        error = SonderTokens.Error,
        onError = SonderTokens.Canvas,
        errorContainer = BaseErrorContainer,
        onErrorContainer = BaseOnErrorContainer,
    )
}

private fun ensureHighContrastAccent(
    hue: Float,
    saturation: Float,
    minContrastOnDark: Float,
    background: Color,
): Color {
    var value = 0.94f
    var sat = saturation
    repeat(6) {
        val rgb = hsvToRgb(hue, sat, value)
        val candidate = Color(rgb[0], rgb[1], rgb[2], 1f)
        if (contrastRatio(candidate, background) >= minContrastOnDark) {
            return candidate
        }
        value = (value + 0.02f).coerceAtMost(1f)
        sat = (sat * 0.80f).coerceAtLeast(0.06f)
    }
    return SonderTokens.Ink
}

private fun tintSurface(base: Color, hue: Float, sat: Float, weight: Float): Color {
    val rgb = hsvToRgb(hue, sat, 0.25f)
    return Color(
        red = base.red * (1f - weight) + rgb[0] * weight,
        green = base.green * (1f - weight) + rgb[1] * weight,
        blue = base.blue * (1f - weight) + rgb[2] * weight,
        alpha = 1f,
    )
}

/** WCAG 2.1 relative luminance for sRGB [Color]. */
fun relativeLuminance(color: Color): Float {
    fun linearize(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f else ((channel + 0.055f) / 1.055f).pow(2.4f)

    return 0.2126f * linearize(color.red) +
        0.7152f * linearize(color.green) +
        0.0722f * linearize(color.blue)
}

/** WCAG 2.1 contrast ratio between [foreground] and [background] (1.0f..21.0f). */
fun contrastRatio(foreground: Color, background: Color): Float {
    val l1 = relativeLuminance(foreground)
    val l2 = relativeLuminance(background)
    val bright = max(l1, l2)
    val dark = min(l1, l2)
    return (bright + 0.05f) / (dark + 0.05f)
}

val SonderShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SonderTheme(
    artColors: List<String> = emptyList(),
    content: @Composable () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val targetScheme = remember(artColors) { buildSonderColorScheme(artColors) }
    val colorSpec = if (reduced) snap<Color>() else tween<Color>(durationMillis = 450)

    val primary by animateColorAsState(targetScheme.primary, colorSpec, label = "themePrimary")
    val primaryContainer by animateColorAsState(targetScheme.primaryContainer, colorSpec, label = "themePrimaryContainer")
    val onPrimaryContainer by animateColorAsState(targetScheme.onPrimaryContainer, colorSpec, label = "themeOnPrimaryContainer")
    val secondaryContainer by animateColorAsState(targetScheme.secondaryContainer, colorSpec, label = "themeSecondaryContainer")
    val surfaceLow by animateColorAsState(targetScheme.surfaceContainerLow, colorSpec, label = "themeSurfaceLow")
    val surfaceContainer by animateColorAsState(targetScheme.surfaceContainer, colorSpec, label = "themeSurfaceContainer")
    val surfaceHigh by animateColorAsState(targetScheme.surfaceContainerHigh, colorSpec, label = "themeSurfaceHigh")
    val surfaceHighest by animateColorAsState(targetScheme.surfaceContainerHighest, colorSpec, label = "themeSurfaceHighest")

    val animatedScheme = targetScheme.copy(
        primary = primary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondaryContainer = secondaryContainer,
        surfaceTint = primary,
        surfaceContainerLow = surfaceLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHighest,
    )

    MaterialTheme(
        colorScheme = animatedScheme,
        shapes = SonderShapes,
        typography = SonderTypography,
        content = content,
    )
}

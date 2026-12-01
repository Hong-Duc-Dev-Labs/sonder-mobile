package dev.sonder.mobile.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val SonderColorScheme = darkColorScheme(
    primary = SonderTokens.Ink,
    onPrimary = SonderTokens.Canvas,
    primaryContainer = SonderTokens.SoftActive,
    onPrimaryContainer = SonderTokens.Ink,
    secondary = SonderTokens.Ok,
    onSecondary = SonderTokens.Canvas,
    secondaryContainer = Color.White.copy(alpha = 0.14f),
    onSecondaryContainer = SonderTokens.Ink,
    tertiary = SonderTokens.Warn,
    onTertiary = SonderTokens.Canvas,
    background = SonderTokens.Canvas,
    onBackground = SonderTokens.Ink,
    surface = SonderTokens.Canvas,
    onSurface = SonderTokens.Ink,
    surfaceVariant = SonderTokens.GlassTint,
    onSurfaceVariant = SonderTokens.Ink2,
    surfaceContainerLowest = SonderTokens.Canvas,
    surfaceContainerLow = Color(0xFF0B0B0E),
    surfaceContainer = Color(0xFF101014),
    surfaceContainerHigh = Color(0xFF17171C),
    surfaceContainerHighest = Color(0xFF202026),
    outline = SonderTokens.Hairline,
    outlineVariant = SonderTokens.Hairline,
    error = SonderTokens.Error,
    onError = SonderTokens.Canvas,
)

val SonderShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SonderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SonderColorScheme,
        shapes = SonderShapes,
        typography = SonderTypography,
        content = content,
    )
}

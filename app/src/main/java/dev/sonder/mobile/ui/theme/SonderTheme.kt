package dev.sonder.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val SonderColorScheme = darkColorScheme(
    primary = SonderTokens.Ink,
    onPrimary = SonderTokens.Canvas,
    secondary = SonderTokens.Ok,
    onSecondary = SonderTokens.Canvas,
    tertiary = SonderTokens.Warn,
    background = SonderTokens.Canvas,
    onBackground = SonderTokens.Ink,
    surface = SonderTokens.Canvas,
    onSurface = SonderTokens.Ink,
    surfaceVariant = SonderTokens.GlassTint,
    onSurfaceVariant = SonderTokens.Ink2,
    outline = SonderTokens.Hairline,
    error = SonderTokens.Error,
    onError = SonderTokens.Canvas,
)

@Composable
fun SonderTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SonderColorScheme,
        typography = SonderTypography,
        content = content,
    )
}

package dev.sonder.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SonderThemeTest {
    @Test
    fun defaultAndMonochromePalettesUseCosmicGlassTokens() {
        val base = buildSonderColorScheme(emptyList())
        assertEquals(SonderTokens.Canvas, base.background)
        assertEquals(SonderTokens.Canvas, base.surface)
        assertEquals(SonderTokens.Ink, base.primary)
        assertEquals(SonderTokens.Canvas, base.onPrimary)

        val gray = buildSonderColorScheme(listOf("#7A7A7A"))
        assertEquals(SonderTokens.Ink, gray.primary)
    }

    @Test
    fun dynamicArtAccentMaintainsWcagAaContrastAcrossExtremePalettes() {
        val palettes = listOf(
            listOf("#000080"), // deep navy
            listOf("#FFE600"), // bright yellow
            listOf("#E6194B"), // crimson
            listOf("#00E5FF"), // electric cyan
            listOf("#3B2416"), // dark brown
            listOf("#8E44AD"), // purple
            listOf("#1DB954"), // emerald
        )

        for (palette in palettes) {
            val scheme = buildSonderColorScheme(palette)
            assertTrue(
                "primary vs onPrimary contrast failed for $palette",
                contrastRatio(scheme.primary, scheme.onPrimary) >= 4.5f,
            )
            assertTrue(
                "primary vs surfaceContainer contrast failed for $palette",
                contrastRatio(scheme.primary, scheme.surfaceContainer) >= 4.5f,
            )
            assertTrue(
                "onPrimaryContainer vs primaryContainer contrast failed for $palette",
                contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f,
            )
            assertTrue(
                "onSecondaryContainer vs secondaryContainer contrast failed for $palette",
                contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5f,
            )
            assertTrue(
                "onTertiaryContainer vs tertiaryContainer contrast failed for $palette",
                contrastRatio(scheme.onTertiaryContainer, scheme.tertiaryContainer) >= 4.5f,
            )
            assertTrue(
                "onErrorContainer vs errorContainer contrast failed for $palette",
                contrastRatio(scheme.onErrorContainer, scheme.errorContainer) >= 4.5f,
            )
            assertTrue(
                "onSurface vs surfaceContainerHighest contrast failed for $palette",
                contrastRatio(scheme.onSurface, scheme.surfaceContainerHighest) >= 4.5f,
            )
            assertTrue(
                "onSurfaceVariant vs surfaceContainerHighest contrast failed for $palette",
                contrastRatio(scheme.onSurfaceVariant, scheme.surfaceContainerHighest) >= 4.5f,
            )
        }
    }

    @Test
    fun contrastRatioMatchesKnownBlackWhiteBounds() {
        assertEquals(21f, contrastRatio(Color.White, Color.Black), 0.05f)
        assertEquals(1f, contrastRatio(Color.Black, Color.Black), 0.01f)
    }
}

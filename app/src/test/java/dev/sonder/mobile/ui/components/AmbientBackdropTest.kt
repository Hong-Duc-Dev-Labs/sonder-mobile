package dev.sonder.mobile.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmbientBackdropTest {
    @Test
    fun parsesRrggbbHexColorsAndFallsBackSafely() {
        assertEquals(Color(0xFF1A2B3C), parseHexColor("#1a2b3c"))
        assertEquals(Color(0xFFFF8A80), parseHexColor("ff8a80"))
        assertNull(parseHexColor("not-a-color"))
        assertNull(parseHexColor("#123"))

        val palette = parseArtPalette(listOf("#112233", "#445566"))
        assertEquals(3, palette.size)
        assertEquals(Color(0xFF112233), palette[0])
        assertEquals(Color(0xFF445566), palette[1])

        val fallback = parseArtPalette(emptyList())
        assertEquals(3, fallback.size)
    }
}

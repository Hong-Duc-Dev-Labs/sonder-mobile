package dev.sonder.mobile.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientBackdropTest {
    @Test
    fun fogAgslHasNoUnsupportedHalfFloatSuffixOrGlslGlobals() {
        val halfFloatSuffix = Regex("""\b\d+(?:\.\d+)?h\b""")
        assertFalse(
            "AGSL does not accept 'h' float suffixes",
            halfFloatSuffix.containsMatchIn(FOG_AGSL),
        )
        assertFalse("AGSL must not use gl_FragCoord", FOG_AGSL.contains("gl_FragCoord"))
        assertFalse("AGSL must not use gl_FragColor", FOG_AGSL.contains("gl_FragColor"))
        assertTrue("AGSL must define half4 main(float2 fragCoord)", FOG_AGSL.contains("half4 main(float2 fragCoord)"))
    }

    @Test
    fun fogColorsPortMatchesDesktopHsvBalance() {
        val idle = fogColors(IDLE_FOG_HEX)
        val idleDeepHsv = rgbToHsv(idle.deep.red, idle.deep.green, idle.deep.blue)
        val idleFogHsv = rgbToHsv(idle.fog.red, idle.fog.green, idle.fog.blue)
        assertEquals(0.30f, idleDeepHsv[2], 0.01f)
        assertEquals(0.72f, idleFogHsv[2], 0.01f)
        assertEquals(idleDeepHsv[1] * 0.6f, idleFogHsv[1], 0.01f)

        // Saturated tint (#FF3366) expands saturation into [0.60, 0.85] for deep and 0.6x for fog.
        val vivid = fogColors("#ff3366")
        val vividDeepHsv = rgbToHsv(vivid.deep.red, vivid.deep.green, vivid.deep.blue)
        val vividFogHsv = rgbToHsv(vivid.fog.red, vivid.fog.green, vivid.fog.blue)
        assertEquals(0.85f, vividDeepHsv[1], 0.01f)
        assertEquals(0.30f, vividDeepHsv[2], 0.01f)
        assertEquals(0.85f * 0.6f, vividFogHsv[1], 0.01f)
        assertEquals(0.72f, vividFogHsv[2], 0.01f)

        // Blank input falls back to idle tint.
        assertEquals(idle, fogColors(""))
    }

    @Test
    fun bassPulseStateAttacksWhenPlayingAndDecaysWhenPaused() {
        val state = BassPulseState()
        val attacked = state.step(dtSeconds = 0.1f, playing = true, timeMs = 10f)
        assertTrue("Expected positive bass pulse while playing", attacked > 0.1f)

        var decayed = attacked
        repeat(40) {
            decayed = state.step(dtSeconds = 0.05f, playing = false, timeMs = 0f)
        }
        assertTrue("Expected bass pulse to decay near 0 when paused", decayed < 0.01f)
    }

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

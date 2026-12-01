package dev.sonder.mobile.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class WavyProgressBarTest {
    @Test
    fun clampFractionHandlesBoundsAndNaN() {
        assertEquals(0f, WavyProgressGeometry.clampFraction(Float.NaN), 1e-5f)
        assertEquals(0f, WavyProgressGeometry.clampFraction(-0.25f), 1e-5f)
        assertEquals(0.42f, WavyProgressGeometry.clampFraction(0.42f), 1e-5f)
        assertEquals(1f, WavyProgressGeometry.clampFraction(1.5f), 1e-5f)
    }

    @Test
    fun xToFractionMapsInsetBoundsAccurately() {
        val width = 420f
        val inset = 10f
        assertEquals(0f, WavyProgressGeometry.xToFraction(0f, width, inset), 1e-5f)
        assertEquals(0f, WavyProgressGeometry.xToFraction(10f, width, inset), 1e-5f)
        assertEquals(0.5f, WavyProgressGeometry.xToFraction(210f, width, inset), 1e-5f)
        assertEquals(1f, WavyProgressGeometry.xToFraction(410f, width, inset), 1e-5f)
        assertEquals(1f, WavyProgressGeometry.xToFraction(500f, width, inset), 1e-5f)
    }

    @Test
    fun trackLayoutMaintainsVisualGapAndHandlesEndpoints() {
        val stroke = 8f
        val gap = 8f
        val mid = WavyProgressGeometry.computeTrackLayout(
            widthPx = 400f,
            fraction = 0.5f,
            strokePx = stroke,
            gapPx = gap,
            wavelengthPx = 80f,
            amplitudePx = 6f,
        )
        assertTrue(mid.hasActiveSegment)
        assertTrue(mid.hasInactiveSegment)
        val visualGap = (mid.inactiveStartX - stroke * 0.5f) - (mid.activeEndX + stroke * 0.5f)
        assertEquals(gap, visualGap, 0.01f)
        assertEquals(6f, mid.effectiveAmplitudePx, 0.01f)

        val zero = WavyProgressGeometry.computeTrackLayout(
            widthPx = 400f,
            fraction = 0f,
            strokePx = stroke,
            gapPx = gap,
            wavelengthPx = 80f,
            amplitudePx = 6f,
        )
        assertFalse(zero.hasActiveSegment)
        assertTrue(zero.hasInactiveSegment)

        val full = WavyProgressGeometry.computeTrackLayout(
            widthPx = 400f,
            fraction = 1f,
            strokePx = stroke,
            gapPx = gap,
            wavelengthPx = 80f,
            amplitudePx = 6f,
        )
        assertTrue(full.hasActiveSegment)
        assertFalse(full.hasInactiveSegment)
    }

    @Test
    fun trackLayoutExpandsGapSymmetricallyForDragThumb() {
        val stroke = 8f
        val gap = 8f
        val thumbHalf = 4f
        val layout = WavyProgressGeometry.computeTrackLayout(
            widthPx = 400f,
            fraction = 0.5f,
            strokePx = stroke,
            gapPx = gap,
            wavelengthPx = 80f,
            amplitudePx = 6f,
            thumbHalfWidthPx = thumbHalf,
            thumbVisibility = 1f,
        )
        val leftVisualGap = (layout.indicatorX - thumbHalf) - (layout.activeEndX + stroke * 0.5f)
        val rightVisualGap = (layout.inactiveStartX - stroke * 0.5f) - (layout.indicatorX + thumbHalf)
        assertEquals(gap, leftVisualGap, 0.01f)
        assertEquals(gap, rightVisualGap, 0.01f)
    }

    @Test
    fun waveYIsFlatWhenAmplitudeZeroAndPeriodicByWavelength() {
        assertEquals(20f, WavyProgressGeometry.waveY(20f, 35f, 80f, 0f, 1.2f), 1e-5f)
        val y0 = WavyProgressGeometry.waveY(20f, 12f, 80f, 6f, 0.5f)
        val y1 = WavyProgressGeometry.waveY(20f, 92f, 80f, 6f, 0.5f)
        assertEquals(y0, y1, 1e-4f)

        val advanced = WavyProgressGeometry.advanceWavePhase(0f, 0.5f)
        assertTrue(advanced > 0f && advanced < (2.0 * PI).toFloat())
    }
}

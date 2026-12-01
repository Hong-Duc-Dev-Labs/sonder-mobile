package dev.sonder.mobile.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SonderMotionTest {
    @Test
    fun tabSlideDirectionReflectsOrdinalOrder() {
        assertEquals(1, tabSlideDirection(fromOrdinal = 0, toOrdinal = 1))
        assertEquals(1, tabSlideDirection(fromOrdinal = 1, toOrdinal = 3))
        assertEquals(-1, tabSlideDirection(fromOrdinal = 2, toOrdinal = 0))
        assertEquals(-1, tabSlideDirection(fromOrdinal = 3, toOrdinal = 2))
        assertEquals(0, tabSlideDirection(fromOrdinal = 1, toOrdinal = 1))
        assertEquals(0, tabSlideDirection(fromOrdinal = null, toOrdinal = 1))
        assertEquals(0, tabSlideDirection(fromOrdinal = 1, toOrdinal = null))
    }

    @Test
    fun navAndTabMotionConstantsUseSmoothNonOvershootingSprings() {
        assertTrue(SonderMotion.NavPillSpatialDamping in 0.8f..1.0f)
        assertTrue(SonderMotion.NavPillSpatialStiffness >= 300f)
        assertTrue(SonderMotion.NavPillColorStiffness >= SonderMotion.NavPillSpatialStiffness)
        assertTrue(SonderMotion.TabSpatialDamping in 0.8f..1.0f)
        assertTrue(SonderMotion.TabSpatialStiffness >= 300f)
        assertTrue(SonderMotion.TabFadeInDurationMs > 0)
        assertTrue(SonderMotion.TabFadeOutDurationMs in 1..SonderMotion.TabFadeInDurationMs)
        assertTrue(SonderMotion.TabSlideDistanceDp > 0f)
    }
}

package dev.sonder.mobile.ui.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import dev.sonder.mobile.ui.theme.SonderTokens
import dev.sonder.mobile.ui.theme.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCarouselLayoutTest {

    @Test
    fun computeMetrics_clampsZeroAndNegativeWidthsSafely() {
        val zero = HomeCarouselLayout.computeMetrics(0f)
        val negative = HomeCarouselLayout.computeMetrics(-120f)
        val minimum = HomeCarouselLayout.computeMetrics(240f)

        assertEquals(minimum, zero)
        assertEquals(minimum, negative)
        assertTrue(zero.heroMaxItemWidthDp >= 200f)
        assertTrue(zero.heroHeightDp >= 196f)
        assertTrue(zero.shelfPreferredItemWidthDp >= 48f)
        assertTrue(zero.shelfHeightDp >= 48f)
    }

    @Test
    fun computeMetrics_scalesAcrossPhoneLandscapeAndTablet() {
        val phone = HomeCarouselLayout.computeMetrics(390f)
        val landscape = HomeCarouselLayout.computeMetrics(680f)
        val tablet = HomeCarouselLayout.computeMetrics(1024f)

        assertTrue(phone.heroMaxItemWidthDp < landscape.heroMaxItemWidthDp)
        assertTrue(landscape.heroMaxItemWidthDp < tablet.heroMaxItemWidthDp)

        assertTrue(phone.shelfPreferredItemWidthDp < landscape.shelfPreferredItemWidthDp)
        assertTrue(landscape.shelfPreferredItemWidthDp < tablet.shelfPreferredItemWidthDp)

        // Hero leaves flanking space on phone portrait for peek items.
        assertTrue(390f - phone.heroMaxItemWidthDp >= 70f)
    }

    @Test
    fun shouldRenderCarousel_handlesZeroOneTwoAndManyItems() {
        assertFalse(HomeCarouselLayout.shouldRenderCarousel(0))
        assertTrue(HomeCarouselLayout.shouldRenderCarousel(1))
        assertTrue(HomeCarouselLayout.shouldRenderCarousel(2))
        assertTrue(HomeCarouselLayout.shouldRenderCarousel(25))
    }

    @Test
    fun metadataAlpha_hidesPeekSliversAndShowsFocusedItems() {
        assertEquals(1f, HomeCarouselLayout.metadataAlpha(0f, 0f), 0.001f)
        assertEquals(0f, HomeCarouselLayout.metadataAlpha(100f, 300f), 0.001f)
        assertEquals(0f, HomeCarouselLayout.metadataAlpha(165f, 300f), 0.001f)
        assertEquals(0.5f, HomeCarouselLayout.metadataAlpha(202.5f, 300f), 0.02f)
        assertEquals(1f, HomeCarouselLayout.metadataAlpha(240f, 300f), 0.001f)
        assertEquals(1f, HomeCarouselLayout.metadataAlpha(300f, 300f), 0.001f)
    }

    @Test
    fun bottomScrim_meetsWcagAaContrastOverBrightAlbumArt() {
        val worstCaseBackground = Color.Black.copy(alpha = 0.88f).compositeOver(Color.White)
        assertTrue(contrastRatio(SonderTokens.Ink, worstCaseBackground) >= 5.3f)
        assertTrue(contrastRatio(SonderTokens.Ink2, worstCaseBackground) >= 5.3f)
    }
}

package dev.sonder.mobile.ui.components

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomContentPaddingTest {
    @Test
    fun compactFloatingToolbarWithMiniPlayerReservesMorePaddingThanWithout() {
        val withoutMiniPlayer = computeBottomContentPadding(
            useNavigationRail = false,
            showFloatingToolbar = true,
            hasMiniPlayer = false,
        )
        val withMiniPlayer = computeBottomContentPadding(
            useNavigationRail = false,
            showFloatingToolbar = true,
            hasMiniPlayer = true,
        )
        assertTrue(withMiniPlayer > withoutMiniPlayer)
        assertEquals(108.dp, withoutMiniPlayer)
        assertEquals(184.dp, withMiniPlayer)
    }

    @Test
    fun navigationRailOrHiddenToolbarUsesCompactBasePadding() {
        assertEquals(
            32.dp,
            computeBottomContentPadding(
                useNavigationRail = true,
                showFloatingToolbar = false,
                hasMiniPlayer = true,
            ),
        )
        assertEquals(
            32.dp,
            computeBottomContentPadding(
                useNavigationRail = false,
                showFloatingToolbar = false,
                hasMiniPlayer = true,
            ),
        )
    }
}

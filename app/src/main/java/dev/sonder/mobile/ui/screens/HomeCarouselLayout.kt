package dev.sonder.mobile.ui.screens

/**
 * Adaptive sizing and label visibility rules for Material 3 Carousels on [HomeScreen].
 */
data class HomeCarouselMetrics(
    val heroMaxItemWidthDp: Float,
    val heroHeightDp: Float,
    val shelfPreferredItemWidthDp: Float,
    val shelfHeightDp: Float,
    val horizontalPaddingDp: Float,
    val itemSpacingDp: Float,
)

object HomeCarouselLayout {
    fun computeMetrics(availableWidthDp: Float): HomeCarouselMetrics {
        val safeWidth = availableWidthDp.coerceAtLeast(240f)
        val horizontalPadding = 18f
        val itemSpacing = 12f

        // Hero spotlight leaves room for flanking peek items on phones and caps width on tablets.
        val heroMaxWidth = when {
            safeWidth < 600f -> (safeWidth - 76f).coerceIn(200f, 320f)
            safeWidth < 840f -> 352f
            else -> 392f
        }
        val heroHeight = when {
            safeWidth < 600f -> (heroMaxWidth * 0.78f).coerceIn(196f, 248f)
            safeWidth < 840f -> 264f
            else -> 280f
        }

        // Multi-browse shelf uses square-proportioned album cards scaling across phone and tablet.
        val shelfPreferredWidth = when {
            safeWidth < 600f -> 168f
            safeWidth < 840f -> 192f
            else -> 212f
        }

        return HomeCarouselMetrics(
            heroMaxItemWidthDp = heroMaxWidth,
            heroHeightDp = heroHeight,
            shelfPreferredItemWidthDp = shelfPreferredWidth,
            shelfHeightDp = shelfPreferredWidth,
            horizontalPaddingDp = horizontalPadding,
            itemSpacingDp = itemSpacing,
        )
    }

    /**
     * Fades overlay metadata out on narrow peek slivers while keeping focused items crisp.
     */
    fun metadataAlpha(currentSizePx: Float, maxSizePx: Float): Float {
        if (maxSizePx <= 0f) return 1f
        val ratio = currentSizePx / maxSizePx
        return ((ratio - 0.55f) / 0.25f).coerceIn(0f, 1f)
    }

    fun shouldRenderCarousel(itemCount: Int): Boolean = itemCount > 0
}

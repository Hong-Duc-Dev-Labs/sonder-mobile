package dev.sonder.mobile.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * M3 Expressive motion constants & helpers for navigation and tab transitions.
 */
object SonderMotion {
    const val NavPillSpatialDamping: Float = 0.85f
    const val NavPillSpatialStiffness: Float = Spring.StiffnessMediumLow
    const val NavPillColorStiffness: Float = Spring.StiffnessMedium

    const val TabSpatialDamping: Float = 0.9f
    const val TabSpatialStiffness: Float = Spring.StiffnessMediumLow
    const val TabFadeInDurationMs: Int = 180
    const val TabFadeOutDurationMs: Int = 110
    const val TabSlideDistanceDp: Float = 18f

    const val MorphSpatialDamping: Float = Spring.DampingRatioNoBouncy
    const val MorphSpatialStiffness: Float = Spring.StiffnessMediumLow
}

/**
 * Returns +1 when navigating to a higher-index tab, -1 for a lower-index tab,
 * or 0 when either endpoint is not a root tab or both are equal.
 */
fun tabSlideDirection(fromOrdinal: Int?, toOrdinal: Int?): Int {
    if (fromOrdinal == null || toOrdinal == null || fromOrdinal == toOrdinal) return 0
    return if (toOrdinal > fromOrdinal) 1 else -1
}

/**
 * Mirrors Desktop's `reducedMotion()` (`app/src/lib/motion.ts`) by checking Android's
 * system `ANIMATOR_DURATION_SCALE == 0f`.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { isReducedMotionEnabled(context) }
}

fun isReducedMotionEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f
}.getOrDefault(false)

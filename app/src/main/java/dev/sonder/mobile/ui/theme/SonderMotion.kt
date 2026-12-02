package dev.sonder.mobile.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalContext

/**
 * M3 Expressive motion constants & helpers for navigation, tab, and morph transitions.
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

    @OptIn(ExperimentalSharedTransitionApi::class)
    fun morphBoundsTransform(reducedMotion: Boolean): BoundsTransform = BoundsTransform { _, _ ->
        if (reducedMotion) {
            snap()
        } else {
            spring(
                dampingRatio = MorphSpatialDamping,
                stiffness = MorphSpatialStiffness,
            )
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

val LocalIsRootOverlayVisible = compositionLocalOf { true }

/**
 * Attaches a Compose `sharedElement` transition when both [LocalSharedTransitionScope] and
 * [LocalNavAnimatedVisibilityScope] are present and reduced motion is disabled.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sonderSharedElement(
    key: Any,
    zIndexInOverlay: Float = 0f,
): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val animScope = LocalNavAnimatedVisibilityScope.current
    val reduced = rememberReducedMotion()
    if (sharedScope != null && animScope != null && !reduced) {
        with(sharedScope) {
            this@composed.sharedElement(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = animScope,
                boundsTransform = SonderMotion.morphBoundsTransform(reducedMotion = false),
                zIndexInOverlay = zIndexInOverlay,
            )
        }
    } else {
        this
    }
}

/**
 * Attaches a Compose `sharedBounds` container-transform morph when both
 * [LocalSharedTransitionScope] and [LocalNavAnimatedVisibilityScope] are present
 * and reduced motion is disabled.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sonderSharedBounds(
    key: Any,
    zIndexInOverlay: Float = 0f,
): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val animScope = LocalNavAnimatedVisibilityScope.current
    val reduced = rememberReducedMotion()
    if (sharedScope != null && animScope != null && !reduced) {
        with(sharedScope) {
            this@composed.sharedBounds(
                sharedContentState = rememberSharedContentState(key = key),
                animatedVisibilityScope = animScope,
                boundsTransform = SonderMotion.morphBoundsTransform(reducedMotion = false),
                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                zIndexInOverlay = zIndexInOverlay,
            )
        }
    } else {
        this
    }
}

/**
 * Attaches a caller-managed `sharedElement` for retained containers (like [RetainedRootTabs])
 * that stay composed underneath detail overlays while toggling [visible].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
fun Modifier.sonderCallerManagedSharedElement(
    key: Any,
    visible: Boolean,
    zIndexInOverlay: Float = 0f,
): Modifier = composed {
    val sharedScope = LocalSharedTransitionScope.current
    val reduced = rememberReducedMotion()
    if (sharedScope != null && !reduced) {
        with(sharedScope) {
            this@composed.sharedElementWithCallerManagedVisibility(
                sharedContentState = rememberSharedContentState(key = key),
                visible = visible,
                boundsTransform = SonderMotion.morphBoundsTransform(reducedMotion = false),
                zIndexInOverlay = zIndexInOverlay,
            )
        }
    } else {
        this
    }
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

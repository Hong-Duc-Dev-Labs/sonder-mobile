package dev.sonder.mobile.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Design tokens ported directly from Sonder Desktop's DESIGN.md (Atmospheric Cosmic Glass).
 */
object SonderTokens {
    val Canvas = Color(0xFF000000)
    val Ink = Color(0xFFF4F4F6)
    val Ink2 = Color(0xFFB8B8C0)
    val Ink3 = Color(0xFF8F8F99)

    val Ok = Color(0xFF6FCF97)
    val Warn = Color(0xFFF2C94C)
    val Error = Color(0xFFFF8A80)

    val Soft = Color.White.copy(alpha = 0.06f)
    val SoftHover = Color.White.copy(alpha = 0.10f)
    val SoftActive = Color.White.copy(alpha = 0.16f)
    val Hairline = Color.White.copy(alpha = 0.08f)
    val GlassTint = Color(0xFF101013).copy(alpha = 0.80f)

    /** Spring motion constants from DESIGN.md (zeta = 0.58, omega = 10 rad/s). */
    const val SpringDampingRatio = 0.58f
    const val SpringStiffness = 100f // omega^2 = 10^2
}

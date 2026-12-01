package dev.sonder.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.sonder.mobile.R

/** Primary UI font: Momo Trust Sans (full Latin + Vietnamese .ttf). */
val MomoTrustSansFamily = FontFamily(
    Font(R.font.momo_trust_sans_regular, FontWeight.Normal),
    Font(R.font.momo_trust_sans_regular, FontWeight.Medium),
    Font(R.font.momo_trust_sans_regular, FontWeight.SemiBold),
    Font(R.font.momo_trust_sans_regular, FontWeight.Bold),
)

/** Editorial script font for wordmark and greetings: Momo Signature (full Latin + Vietnamese .ttf). */
val MomoSignatureFamily = FontFamily(
    Font(R.font.momo_signature_regular, FontWeight.Normal),
)

/**
 * Dedicated tabular-numeral sans-serif font for seekbars, timers, sample rates, and bit depths
 * (matching app/src/app.css:60-62 since Momo Trust Sans lacks OpenType `tnum`).
 */
val SonderFiguresFont = FontFamily.SansSerif

val SonderFiguresStyle = TextStyle(
    fontFamily = SonderFiguresFont,
    fontFeatureSettings = "tnum",
)

val SonderTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = MomoSignatureFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        color = SonderTokens.Ink,
    ),
    headlineMedium = TextStyle(
        fontFamily = MomoTrustSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        color = SonderTokens.Ink,
    ),
    titleLarge = TextStyle(
        fontFamily = MomoTrustSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        color = SonderTokens.Ink,
    ),
    titleMedium = TextStyle(
        fontFamily = MomoTrustSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = SonderTokens.Ink,
    ),
    bodyMedium = TextStyle(
        fontFamily = MomoTrustSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = SonderTokens.Ink,
    ),
    bodySmall = TextStyle(
        fontFamily = MomoTrustSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        color = SonderTokens.Ink2,
    ),
    labelSmall = TextStyle(
        fontFamily = MomoTrustSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        color = SonderTokens.Ink3,
    ),
)

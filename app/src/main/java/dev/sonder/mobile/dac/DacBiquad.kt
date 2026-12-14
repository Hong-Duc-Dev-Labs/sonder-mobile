package dev.sonder.mobile.dac

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
) {
    companion object {
        val BYPASS = BiquadCoeffs(b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0)
    }
}

data class CxQuantizedCoeffs(
    val gainShift: Int,
    val b0: Int,
    val b1: Int,
    val b2: Int,
    val negA1: Int,
    val negA2: Int,
)

/**
 * Pure RBJ biquad design plus the fixed-point coefficient formats used by the supported
 * hardware DSP engines. No Android dependencies, so it is unit-testable on the JVM.
 */
object DacBiquad {

    private const val Q2_30_SCALE = 1_073_741_824.0 // 2^30
    private const val Q5_27_SCALE = 134_217_728.0 // 2^27
    private const val Q2_30_MIN = -2.0
    private const val Q2_30_MAX = Int.MAX_VALUE / Q2_30_SCALE

    fun compute(band: DacEqBand, sampleRate: Int): BiquadCoeffs {
        if (!band.enabled) return BiquadCoeffs.BYPASS
        val fs = sampleRate.coerceAtLeast(8_000).toDouble()
        val fc = band.frequencyHz.toDouble().coerceIn(5.0, fs * 0.49)
        val q = band.q.coerceIn(0.05, 128.0)

        val w0 = 2.0 * PI * fc / fs
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * q)
        val aAmp = 10.0.pow(band.gainDb / 40.0)

        val rawB0: Double
        val rawB1: Double
        val rawB2: Double
        val rawA0: Double
        val rawA1: Double
        val rawA2: Double

        when (band.filterType) {
            DacFilterType.PEAK -> {
                rawB0 = 1.0 + alpha * aAmp
                rawB1 = -2.0 * cosW
                rawB2 = 1.0 - alpha * aAmp
                rawA0 = 1.0 + alpha / aAmp
                rawA1 = -2.0 * cosW
                rawA2 = 1.0 - alpha / aAmp
            }
            DacFilterType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(aAmp) * alpha
                val ap1 = aAmp + 1.0
                val am1 = aAmp - 1.0
                rawB0 = aAmp * (ap1 - am1 * cosW + twoSqrtAAlpha)
                rawB1 = 2.0 * aAmp * (am1 - ap1 * cosW)
                rawB2 = aAmp * (ap1 - am1 * cosW - twoSqrtAAlpha)
                rawA0 = ap1 + am1 * cosW + twoSqrtAAlpha
                rawA1 = -2.0 * (am1 + ap1 * cosW)
                rawA2 = ap1 + am1 * cosW - twoSqrtAAlpha
            }
            DacFilterType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(aAmp) * alpha
                val ap1 = aAmp + 1.0
                val am1 = aAmp - 1.0
                rawB0 = aAmp * (ap1 + am1 * cosW + twoSqrtAAlpha)
                rawB1 = -2.0 * aAmp * (am1 + ap1 * cosW)
                rawB2 = aAmp * (ap1 + am1 * cosW - twoSqrtAAlpha)
                rawA0 = ap1 - am1 * cosW + twoSqrtAAlpha
                rawA1 = 2.0 * (am1 - ap1 * cosW)
                rawA2 = ap1 - am1 * cosW - twoSqrtAAlpha
            }
            DacFilterType.LOW_PASS -> {
                rawB0 = (1.0 - cosW) / 2.0
                rawB1 = 1.0 - cosW
                rawB2 = (1.0 - cosW) / 2.0
                rawA0 = 1.0 + alpha
                rawA1 = -2.0 * cosW
                rawA2 = 1.0 - alpha
            }
            DacFilterType.HIGH_PASS -> {
                rawB0 = (1.0 + cosW) / 2.0
                rawB1 = -(1.0 + cosW)
                rawB2 = (1.0 + cosW) / 2.0
                rawA0 = 1.0 + alpha
                rawA1 = -2.0 * cosW
                rawA2 = 1.0 - alpha
            }
        }

        return BiquadCoeffs(
            b0 = rawB0 / rawA0,
            b1 = rawB1 / rawA0,
            b2 = rawB2 / rawA0,
            a1 = rawA1 / rawA0,
            a2 = rawA2 / rawA0,
        )
    }

    fun isRepresentableInQ2_30(coeffs: BiquadCoeffs): Boolean {
        // Check the words as they are actually transmitted: [b0, b1, b2, -a1, -a2].
        val values = doubleArrayOf(coeffs.b0, coeffs.b1, coeffs.b2, -coeffs.a1, -coeffs.a2)
        return values.all { it.isFinite() && it in Q2_30_MIN..Q2_30_MAX }
    }

    /**
     * CB / TTGK wire format carries five signed Q2.30 words with no gain-shift field. When the
     * ideal biquad overflows (typically a high shelf above ~+9 dB), the gain is scaled down
     * until every word fits so the DAC receives a valid filter of the same type instead of
     * independently saturated words that would change the response shape.
     */
    fun computeForCbQ2_30(band: DacEqBand, sampleRate: Int): BiquadCoeffs {
        if (!band.enabled) return BiquadCoeffs.BYPASS
        if (!band.gainDb.isFinite()) return BiquadCoeffs.BYPASS
        val direct = compute(band, sampleRate)
        if (isRepresentableInQ2_30(direct)) return direct

        var lo = 0.0
        var hi = 1.0
        var best = compute(band.copy(gainDb = 0.0), sampleRate)
        repeat(40) {
            val mid = (lo + hi) / 2.0
            val candidate = compute(band.copy(gainDb = mid * band.gainDb), sampleRate)
            if (isRepresentableInQ2_30(candidate)) {
                best = candidate
                lo = mid
            } else {
                hi = mid
            }
        }
        return best
    }

    /** CB / TTGK order: [b0, b1, b2, -a1, -a2]. */
    fun quantizeCbQ2_30(coeffs: BiquadCoeffs): IntArray = intArrayOf(
        toQ2_30(coeffs.b0),
        toQ2_30(coeffs.b1),
        toQ2_30(coeffs.b2),
        toQ2_30(-coeffs.a1),
        toQ2_30(-coeffs.a2),
    )

    /** GM55 order: [b0, b2, -a1, b1, -a2]. */
    fun quantizeQ5_27(coeffs: BiquadCoeffs): IntArray = intArrayOf(
        toQ5_27(coeffs.b0),
        toQ5_27(coeffs.b2),
        toQ5_27(-coeffs.a1),
        toQ5_27(coeffs.b1),
        toQ5_27(-coeffs.a2),
    )

    private fun toQ5_27(value: Double): Int {
        if (!value.isFinite()) return 0
        val scaled = value * Q5_27_SCALE
        if (!scaled.isFinite()) return 0
        return scaled.roundToInt()
    }

    /**
     * CX31993 uses 24-bit words and a per-band gain shift so small-Q coefficient sets keep
     * resolution. [CxQuantizedCoeffs.gainShift] is written back as `shift + 2` by the driver.
     */
    fun quantizeCx31993(coeffs: BiquadCoeffs): CxQuantizedCoeffs {
        val raw = doubleArrayOf(coeffs.b0, coeffs.b1, coeffs.b2, -coeffs.a1, -coeffs.a2)
        val maxAbs = raw.maxOf { abs(it) }.coerceAtLeast(1e-12)
        var chosenShift = 0
        for (shift in 0..8) {
            chosenShift = shift
            val scale = (1 shl (22 - shift)).toDouble()
            if (maxAbs * scale < 8_388_607.0) break
        }
        val scale = (1 shl (22 - chosenShift)).toDouble()
        fun clamp24(value: Double): Int = value.roundToInt().coerceIn(-8_388_608, 8_388_607)
        return CxQuantizedCoeffs(
            gainShift = chosenShift,
            b0 = clamp24(coeffs.b0 * scale),
            b1 = clamp24(coeffs.b1 * scale),
            b2 = clamp24(coeffs.b2 * scale),
            negA1 = clamp24(-coeffs.a1 * scale),
            negA2 = clamp24(-coeffs.a2 * scale),
        )
    }

    private fun toQ2_30(value: Double): Int {
        if (!value.isFinite()) return 0
        val scaled = value * Q2_30_SCALE
        if (!scaled.isFinite()) return 0
        return scaled.roundToInt()
    }
}

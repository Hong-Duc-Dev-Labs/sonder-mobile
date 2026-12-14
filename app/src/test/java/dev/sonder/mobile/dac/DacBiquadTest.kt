package dev.sonder.mobile.dac

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DacBiquadTest {

    private fun band(
        frequency: Int = 1_000,
        gain: Double = 0.0,
        q: Double = 1.0,
        type: DacFilterType = DacFilterType.PEAK,
        enabled: Boolean = true,
    ) = DacEqBand(
        index = 0,
        frequencyHz = frequency,
        gainDb = gain,
        q = q,
        filterType = type,
        enabled = enabled,
    )

    @Test
    fun designsRbjPeakingFilter() {
        val coefficients = DacBiquad.compute(band(gain = 6.0), sampleRate = 96_000)

        assertEquals(1.022519896323, coefficients.b0, 1e-9)
        assertEquals(-1.950560546420, coefficients.b1, 1e-9)
        assertEquals(0.932225910920, coefficients.b2, 1e-9)
        assertEquals(-1.950560546420, coefficients.a1, 1e-9)
        assertEquals(0.954745807242, coefficients.a2, 1e-9)
    }

    @Test
    fun disabledBandBecomesBypass() {
        val coefficients = DacBiquad.compute(band(gain = 6.0, enabled = false), sampleRate = 96_000)

        assertEquals(BiquadCoeffs.BYPASS, coefficients)
    }

    @Test
    fun quantizesCbAsSignedQ2_30InHardwareOrder() {
        val coefficients = DacBiquad.compute(band(gain = 6.0), sampleRate = 96_000)
        val words = DacBiquad.quantizeCbQ2_30(coefficients)

        assertEquals(1_097_922_379, words[0])
        assertEquals(-2_094_398_439, words[1])
        assertEquals(1_000_969_950, words[2])
        assertEquals(2_094_398_439, words[3])
        assertEquals(-1_025_150_505, words[4])
    }

    @Test
    fun scalesGainDownWhenIdealBiquadOverflowsQ2_30() {
        val overflowing = band(frequency = 8_000, gain = 12.0, type = DacFilterType.HIGH_SHELF)
        val ideal = DacBiquad.compute(overflowing, sampleRate = 96_000)
        assertFalse(DacBiquad.isRepresentableInQ2_30(ideal))

        val fitted = DacBiquad.computeForCbQ2_30(overflowing, sampleRate = 96_000)
        assertTrue(DacBiquad.isRepresentableInQ2_30(fitted))
        assertNotEquals(ideal.b1, fitted.b1, 1e-6)
        assertTrue(kotlin.math.abs(fitted.b0) < kotlin.math.abs(ideal.b0))
    }

    @Test
    fun q2_30RangeCheckUsesTransmittedNegatedAWords() {
        val boundary = BiquadCoeffs(b0 = 0.5, b1 = 0.0, b2 = 0.0, a1 = -2.0, a2 = 0.0)
        // a1 = -2 is representable, but the wire word -a1 = +2 is not.
        assertFalse(DacBiquad.isRepresentableInQ2_30(boundary))
    }

    @Test
    fun q5_27QuantizerGuardsNonFiniteCoefficients() {
        val words = DacBiquad.quantizeQ5_27(
            BiquadCoeffs(b0 = Double.NaN, b1 = Double.POSITIVE_INFINITY, b2 = 0.0, a1 = 0.0, a2 = 0.0),
        )

        assertEquals(0, words[0])
        assertEquals(0, words[3])
        assertEquals(0, words[1])
    }

    @Test
    fun quantizesGm55AsQ5_27InHardwareOrder() {
        val coefficients = DacBiquad.compute(band(gain = 6.0), sampleRate = 96_000)
        val words = DacBiquad.quantizeQ5_27(coefficients)

        assertEquals(137_240_297, words[0])
        assertEquals(125_121_244, words[1])
        assertEquals(261_799_805, words[2])
        assertEquals(-261_799_805, words[3])
        assertEquals(-128_143_813, words[4])
    }

    @Test
    fun cxQuantizerKeepsCoefficientsInSigned24BitRange() {
        val coefficients = DacBiquad.compute(
            band(frequency = 8_000, gain = 12.0, type = DacFilterType.HIGH_SHELF),
            sampleRate = 48_000,
        )
        val quantized = DacBiquad.quantizeCx31993(coefficients)

        assertTrue(quantized.gainShift in 0..8)
        listOf(quantized.b0, quantized.b1, quantized.b2, quantized.negA1, quantized.negA2).forEach {
            assertTrue(it in -8_388_608..8_388_607)
        }
    }
}

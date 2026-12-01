package dev.sonder.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sonder_mobile_core.CrossfeedPresetKind
import uniffi.sonder_mobile_core.PeqBandKind
import uniffi.sonder_mobile_core.ReplayGainMode

class DspAndAutoEqTest {
    @Test
    fun dspSettingsActiveCheckAndUniffiMapping() {
        val idle = DspSettings()
        assertFalse(idle.isEffectivelyActive())

        val enabledNoStages = DspSettings(enabled = true)
        assertFalse(enabledNoStages.isEffectivelyActive())

        val active = DspSettings(
            enabled = true,
            peqEnabled = true,
            peqPreampDb = -5.5,
            peqBands = (1..12).map {
                DspPeqBand(
                    kind = DspBandKind.LowShelf,
                    freqHz = 100.0 * it,
                    gainDb = 30.0, // clamped to 24.0
                    q = 0.01, // clamped to 0.1
                )
            },
            crossfeedEnabled = true,
            crossfeedPreset = DspCrossfeedPreset.JanMeier,
            replayGainMode = DspReplayGainMode.Album,
            replayGainPreampDb = 1.5,
        )
        assertTrue(active.isEffectivelyActive())

        val uniffi = active.toUniffi()
        assertTrue(uniffi.enabled)
        assertEquals(DspSettings.MAX_PEQ_BANDS, uniffi.peqBands.size)
        assertEquals(PeqBandKind.LOW_SHELF, uniffi.peqBands.first().kind)
        assertEquals(24.0, uniffi.peqBands.first().gainDb, 1e-6)
        assertEquals(0.1, uniffi.peqBands.first().q, 1e-6)
        assertEquals(CrossfeedPresetKind.JAN_MEIER, uniffi.crossfeedPreset)
        assertEquals(ReplayGainMode.ALBUM, uniffi.replayGainMode)
    }

    @Test
    fun autoEqIndexParsesAndRanksSearchResults() {
        val indexText = """
            # AutoEQ Results
            - [Sennheiser HD 600](./Rtings/over-ear/Sennheiser%20HD%20600) by Rtings
            - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990 on GRAS 43AG-7
            - [Moondrop Aria](./crinacle/in-ear/Moondrop%20Aria) by crinacle
        """.trimIndent()

        val entries = AutoEqIndex.parseIndex(indexText)
        assertEquals(3, entries.size)

        val results = AutoEqIndex.search(entries, "hd600", limit = 10)
        assertEquals(2, results.size)
        // oratory1990 ranks ahead of Rtings
        assertEquals("oratory1990", results[0].source)
        assertEquals("GRAS 43AG-7", results[0].rig)
        assertEquals(
            "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/oratory1990/over-ear/Sennheiser%20HD%20600/Sennheiser%20HD%20600%20ParametricEQ.txt",
            results[0].parametricEqUrl(),
        )
    }
}

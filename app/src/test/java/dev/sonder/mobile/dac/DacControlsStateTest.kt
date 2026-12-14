package dev.sonder.mobile.dac

import dev.sonder.mobile.playback.DspBandKind
import dev.sonder.mobile.playback.DspPeqBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DacControlsStateTest {

    private val device = DacUsbDeviceDescriptor(
        deviceKey = "13058:17382",
        vendorId = 0x3302,
        productId = 0x43E6,
        productName = "EPZ TP35 Pro",
        manufacturerName = "EPZ",
        hasHidInterface = true,
        hasAudioInterface = true,
    )

    private val capabilities = DacCapabilities(
        maxBands = 3,
        minGainDb = -12.0,
        maxGainDb = 12.0,
        sampleRate = 96_000,
        hasGlobalGain = true,
        hasDacFilter = true,
        dacFilterOptions = CbDacDriver.DAC_FILTER_OPTIONS,
        hasWorkMode = true,
        workModeOptions = CbDacDriver.WORK_MODE_OPTIONS,
        hasOutputMode = true,
        outputModeOptions = CbDacDriver.OUTPUT_MODE_OPTIONS,
        hasVolume = true,
        maxVolume = 100,
        hasChannelBalance = true,
        channelBalanceMax = 12,
        hasLedControl = false,
        isReadable = true,
    )

    private fun readyState(): DacControlsUiState = DacControlsState.ready(
        device = device,
        profile = testCbProfile,
        capabilities = capabilities,
        deviceState = DacDeviceState(
            firmwareVersion = "1.0.0",
            bands = flatDacBands(3),
            globalGainDb = 1.0,
            dacFilterIndex = 2,
            workModeIndex = 1,
            outputModeIndex = 0,
            volume = 55,
            channelBalance = -2,
        ),
    )

    @Test
    fun readyStateExposesDetectedValuesAndClearsBusy() {
        val state = readyState()

        assertEquals(DacConnectionStatus.Ready, state.status)
        assertFalse(state.busy)
        assertFalse(state.dirty)
        assertEquals("1.0.0", state.firmwareVersion)
        assertEquals(3, state.bands.size)
        assertEquals(1.0, state.globalGainDb, 1e-9)
        assertEquals(2, state.dacFilterIndex)
        assertEquals(55, state.volume)
        assertEquals(-2, state.channelBalance)
        assertTrue(state.canApply)
    }

    @Test
    fun bandEditsClampToCapabilitiesAndMarkDirty() {
        val state = readyState()
        val edited = DacControlsState.updateBand(
            state,
            state.bands[0].copy(frequencyHz = 40_000, gainDb = 40.0, q = 40.0),
        )

        assertEquals(20_000, edited.bands[0].frequencyHz)
        assertEquals(12.0, edited.bands[0].gainDb, 1e-9)
        assertEquals(16.0, edited.bands[0].q, 1e-9)
        assertTrue(edited.dirty)

        val outOfRange = DacControlsState.updateBand(state, state.bands[0].copy(index = 9))
        assertEquals(state, outOfRange)
    }

    @Test
    fun unsupportedControlsIgnoreInput() {
        val readonly = DacControlsState.ready(
            device = device,
            profile = testCbProfile,
            capabilities = capabilities.copy(
                hasVolume = false,
                hasLedControl = false,
                hasChannelBalance = false,
                hasDacFilter = false,
            ),
            deviceState = DacDeviceState(bands = flatDacBands(3)),
        )

        assertEquals(readonly, DacControlsState.setVolume(readonly, 90))
        assertEquals(readonly, DacControlsState.setChannelBalance(readonly, 5))
        assertEquals(readonly, DacControlsState.setLedMode(readonly, 1))
        assertEquals(readonly, DacControlsState.setDacFilter(readonly, 4))
    }

    @Test
    fun writeOnlyDeviceShowsLastPersistedSnapshot() {
        val snapshot = DacSnapshot(
            deviceKey = device.deviceKey,
            profileId = "generic_cx31993",
            bands = listOf(
                DacStoredBand(0, 60, 2.5, 0.8, DacFilterType.LOW_SHELF.name),
                DacStoredBand(1, 1_000, 0.0, 1.0),
            ),
            globalGainDb = 0.0,
            volume = 70,
        )

        val state = DacControlsState.ready(
            device = device,
            profile = testCbProfile,
            capabilities = capabilities.copy(maxBands = 2, isReadable = false, hasGlobalGain = false),
            deviceState = DacDeviceState(bands = flatDacBands(2)),
            snapshot = snapshot,
        )

        assertEquals(2, state.bands.size)
        assertEquals(60, state.bands[0].frequencyHz)
        assertEquals(2.5, state.bands[0].gainDb, 1e-9)
        assertEquals(DacFilterType.LOW_SHELF, state.bands[0].filterType)
        assertEquals(70, state.volume)
    }

    @Test
    fun importMapsSonderPeqIntoHardwareSlots() {
        val state = readyState()
        val imported = DacControlsState.importDspBands(
            state,
            listOf(
                DspPeqBand(kind = DspBandKind.Notch, freqHz = 1_200.0, gainDb = -3.5, q = 2.0),
                DspPeqBand(kind = DspBandKind.HighShelf, freqHz = 8_000.0, gainDb = 4.0, q = 0.7),
            ),
            notice = "imported",
        )

        assertEquals(3, imported.bands.size)
        assertEquals(DacFilterType.PEAK, imported.bands[0].filterType)
        assertEquals(-3.5, imported.bands[0].gainDb, 1e-9)
        assertEquals(DacFilterType.HIGH_SHELF, imported.bands[1].filterType)
        assertEquals(0.0, imported.bands[2].gainDb, 1e-9)
        assertTrue(imported.dirty)
        assertEquals("imported", imported.notice)
    }

    @Test
    fun readableDevicePrefersLiveVolumeOverStaleSnapshot() {
        val staleSnapshot = DacSnapshot(
            deviceKey = device.deviceKey,
            profileId = testCbProfile.id,
            volume = 5,
            channelBalance = -9,
            ledMode = 0,
        )
        val liveState = DacDeviceState(
            bands = flatDacBands(3),
            volume = 80,
            channelBalance = 4,
            ledMode = 1,
            hardwareVolumeAvailable = true,
            ledAvailable = true,
        )

        val state = DacControlsState.ready(
            device = device,
            profile = testCbProfile,
            capabilities = capabilities,
            deviceState = liveState,
            snapshot = staleSnapshot,
        )

        // Apply would otherwise push the stale volume back to the dongle.
        assertEquals(80, state.volume)
        assertEquals(4, state.channelBalance)
        assertEquals(1, state.ledMode)
    }

    @Test
    fun unsupportedFilterTypesCoerceToPeak() {
        val limited = capabilities.copy(
            supportedFilters = listOf(DacFilterType.PEAK, DacFilterType.LOW_SHELF),
        )
        val state = readyState().let { DacControlsState.withCapabilities(it, limited) }

        val edited = DacControlsState.updateBand(
            state,
            state.bands[0].copy(filterType = DacFilterType.HIGH_PASS),
        )
        assertEquals(DacFilterType.PEAK, edited.bands[0].filterType)

        val imported = DacControlsState.importDspBands(
            state,
            listOf(DspPeqBand(kind = DspBandKind.HighShelf, freqHz = 6_000.0, gainDb = 3.0, q = 0.7)),
        )
        assertEquals(DacFilterType.PEAK, imported.bands[0].filterType)
    }

    @Test
    fun disconnectAndFailureKeepDeviceContextButStopInteraction() {
        val state = readyState()
        val busy = DacControlsState.busy(state, busy = true)
        assertFalse(busy.canApply)

        val failed = DacControlsState.failed(busy, "write failed")
        assertEquals(DacConnectionStatus.Ready, failed.status)
        assertFalse(failed.busy)
        assertEquals("write failed", failed.error)

        val disconnected = DacControlsState.disconnected(failed, "DAC unplugged")
        assertEquals(DacConnectionStatus.Disconnected, disconnected.status)
        assertFalse(disconnected.busy)
        assertFalse(disconnected.permissionNeeded)
        assertEquals(device, disconnected.device)
    }

    @Test
    fun snapshotRoundTripPreservesAppliedValues() {
        val state = readyState()
        val snapshot = state.toSnapshot(nowMs = 1_700_000_000_000L)
        assertNotNull(snapshot)

        val restored = DacControlsState.ready(
            device = device,
            profile = testCbProfile,
            capabilities = capabilities.copy(isReadable = false),
            deviceState = DacDeviceState(bands = flatDacBands(3)),
            snapshot = snapshot,
        )

        assertEquals(state.globalGainDb, restored.globalGainDb, 1e-9)
        assertEquals(state.volume, restored.volume)
        assertEquals(state.channelBalance, restored.channelBalance)
        assertEquals(state.bands[0].frequencyHz, restored.bands[0].frequencyHz)
    }

    @Test
    fun unknownDeviceProducesNoSnapshot() {
        assertNull(DacControlsState.noDevice().toSnapshot(nowMs = 0L))
    }
}

package dev.sonder.mobile.dac

import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

enum class DacConnectionStatus {
    NoDevice,
    PermissionRequired,
    Connecting,
    Ready,
    Unsupported,
    Disconnected,
    Error,
}

/**
 * UI/controller state for the advanced DAC screen. All mutations go through the pure helpers in
 * [DacControlsState] so the behaviour is unit-testable without Android or a real dongle.
 */
data class DacControlsUiState(
    val status: DacConnectionStatus = DacConnectionStatus.NoDevice,
    val device: DacUsbDeviceDescriptor? = null,
    val profile: DacProfile? = null,
    val capabilities: DacCapabilities? = null,
    val firmwareVersion: String? = null,
    val diagnosticNote: String? = null,
    val bands: List<DacEqBand> = emptyList(),
    val globalGainDb: Double = 0.0,
    val dacFilterIndex: Int = 1,
    val workModeIndex: Int = 0,
    val outputModeIndex: Int = 0,
    val volume: Int = 0,
    val channelBalance: Int = 0,
    val ledMode: Int = 0,
    val dirty: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val permissionNeeded: Boolean = false,
) {
    val isInteractive: Boolean
        get() = status == DacConnectionStatus.Ready && !busy

    val canApply: Boolean
        get() = isInteractive && capabilities != null && bands.isNotEmpty()

    val isReadOnlyDevice: Boolean
        get() = status == DacConnectionStatus.Unsupported || capabilities?.isReadable == false
}

object DacControlsState {

    fun noDevice(): DacControlsUiState = DacControlsUiState()

    fun permissionRequired(device: DacUsbDeviceDescriptor, profile: DacProfile?): DacControlsUiState =
        DacControlsUiState(
            status = DacConnectionStatus.PermissionRequired,
            device = device,
            profile = profile,
            permissionNeeded = true,
        )

    fun unsupported(device: DacUsbDeviceDescriptor): DacControlsUiState = DacControlsUiState(
        status = DacConnectionStatus.Unsupported,
        device = device,
        error = null,
    )

    fun connecting(device: DacUsbDeviceDescriptor, profile: DacProfile?): DacControlsUiState =
        DacControlsUiState(
            status = DacConnectionStatus.Connecting,
            device = device,
            profile = profile,
            busy = true,
        )

    /**
     * Builds the ready state from a driver read. When the driver cannot read (CX31993/GM55)
     * or the persisted snapshot holds values the device did not return, [snapshot] fills the UI.
     */
    fun ready(
        device: DacUsbDeviceDescriptor,
        profile: DacProfile,
        capabilities: DacCapabilities,
        deviceState: DacDeviceState,
        snapshot: DacSnapshot? = null,
    ): DacControlsUiState {
        val bandCount = capabilities.maxBands.coerceAtLeast(1)
        val readBands = deviceState.bands
            .take(bandCount)
            .mapIndexed { index, band -> band.copy(index = index).clamped(gainRange = capabilities.gainRange()) }
        val storedBands = snapshot?.bands
            ?.take(bandCount)
            ?.mapIndexed { index, band -> band.toDacBand(index).clamped(gainRange = capabilities.gainRange()) }
            .orEmpty()

        val bands = when {
            capabilities.isReadable && readBands.size == bandCount -> readBands
            storedBands.size == bandCount -> storedBands
            else -> flatDacBands(bandCount)
        }

        return DacControlsUiState(
            status = DacConnectionStatus.Ready,
            device = device,
            profile = profile,
            capabilities = capabilities,
            firmwareVersion = deviceState.firmwareVersion,
            diagnosticNote = deviceState.diagnosticNote,
            bands = bands,
            globalGainDb = pickGain(deviceState, snapshot, capabilities),
            dacFilterIndex = deviceState.dacFilterIndex.coerceIn(1, 5),
            workModeIndex = deviceState.workModeIndex.coerceIn(0, capabilities.workModeRange()),
            outputModeIndex = deviceState.outputModeIndex.coerceIn(0, 1),
            // Live hardware state always wins on a readable DAC: a stale snapshot must never
            // push the old volume back to the dongle on Apply.
            volume = (if (capabilities.isReadable) deviceState.volume else snapshot?.volume ?: deviceState.volume)
                .coerceIn(0, capabilities.maxVolume),
            channelBalance = (
                if (capabilities.isReadable) deviceState.channelBalance
                else snapshot?.channelBalance ?: deviceState.channelBalance
                ).coerceIn(-capabilities.channelBalanceMax, capabilities.channelBalanceMax),
            ledMode = (
                if (capabilities.isReadable) deviceState.ledMode
                else snapshot?.ledMode ?: deviceState.ledMode
                ).coerceIn(0, capabilities.ledRange()),
        )
    }

    fun updateBand(state: DacControlsUiState, band: DacEqBand): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        val index = band.index
        if (index !in state.bands.indices) return state
        val normalized = band.copy(index = index)
            .withSupportedFilter(capabilities)
            .clamped(gainRange = capabilities.gainRange())
        val next = state.bands.toMutableList()
        next[index] = normalized
        return state.copy(bands = next, dirty = true, error = null, notice = null)
    }

    fun setGlobalGain(state: DacControlsUiState, gainDb: Double): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        val rounded = (gainDb * 2.0).roundToInt() / 2.0
        return state.copy(
            globalGainDb = rounded.coerceIn(capabilities.globalGainRange.start, capabilities.globalGainRange.endInclusive),
            dirty = true,
            error = null,
            notice = null,
        )
    }

    fun setDacFilter(state: DacControlsUiState, index: Int): DacControlsUiState =
        if (state.capabilities?.hasDacFilter != true) state
        else state.copy(dacFilterIndex = index.coerceIn(1, 5), dirty = true, error = null, notice = null)

    fun setWorkMode(state: DacControlsUiState, index: Int): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        if (!capabilities.hasWorkMode) return state
        return state.copy(
            workModeIndex = index.coerceIn(0, capabilities.workModeRange()),
            dirty = true,
            error = null,
            notice = null,
        )
    }

    fun setOutputMode(state: DacControlsUiState, index: Int): DacControlsUiState =
        if (state.capabilities?.hasOutputMode != true) state
        else state.copy(outputModeIndex = index.coerceIn(0, 1), dirty = true, error = null, notice = null)

    fun setVolume(state: DacControlsUiState, volume: Int): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        if (!capabilities.hasVolume) return state
        return state.copy(
            volume = volume.coerceIn(0, capabilities.maxVolume),
            dirty = true,
            error = null,
            notice = null,
        )
    }

    fun setChannelBalance(state: DacControlsUiState, balance: Int): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        if (!capabilities.hasChannelBalance) return state
        return state.copy(
            channelBalance = balance.coerceIn(-capabilities.channelBalanceMax, capabilities.channelBalanceMax),
            dirty = true,
            error = null,
            notice = null,
        )
    }

    fun setLedMode(state: DacControlsUiState, mode: Int): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        if (!capabilities.hasLedControl) return state
        return state.copy(
            ledMode = mode.coerceIn(0, capabilities.ledRange()),
            dirty = true,
            error = null,
            notice = null,
        )
    }

    fun importDspBands(
        state: DacControlsUiState,
        dspBands: List<dev.sonder.mobile.playback.DspPeqBand>,
        notice: String? = null,
    ): DacControlsUiState {
        val capabilities = state.capabilities ?: return state
        if (dspBands.isEmpty()) return state
        val imported = dspBandsToDacBands(dspBands, capabilities.maxBands)
            .mapIndexed { index, band ->
                band.copy(index = index)
                    .withSupportedFilter(capabilities)
                    .clamped(gainRange = capabilities.gainRange())
            }
        return state.copy(
            bands = imported,
            dirty = true,
            error = null,
            notice = notice,
        )
    }

    fun busy(state: DacControlsUiState, busy: Boolean, clearMessages: Boolean = true): DacControlsUiState =
        state.copy(
            busy = busy,
            error = if (clearMessages) null else state.error,
            notice = if (clearMessages) null else state.notice,
        )

    fun applied(state: DacControlsUiState, notice: String): DacControlsUiState =
        state.copy(busy = false, dirty = false, error = null, notice = notice)

    fun failed(state: DacControlsUiState, message: String): DacControlsUiState =
        state.copy(busy = false, error = message)

    fun disconnected(state: DacControlsUiState, message: String): DacControlsUiState =
        state.copy(
            status = DacConnectionStatus.Disconnected,
            busy = false,
            permissionNeeded = false,
            error = message,
        )

    fun withCapabilities(state: DacControlsUiState, capabilities: DacCapabilities): DacControlsUiState =
        state.copy(
            capabilities = capabilities,
            bands = state.bands.map { it.clamped(gainRange = capabilities.gainRange()) },
            globalGainDb = state.globalGainDb.coerceIn(
                capabilities.globalGainRange.start,
                capabilities.globalGainRange.endInclusive,
            ),
        )

    private fun DacCapabilities.gainRange(): ClosedFloatingPointRange<Double> =
        minGainDb.coerceAtMost(maxGainDb)..maxGainDb.coerceAtLeast(minGainDb)

    private fun DacCapabilities.workModeRange(): Int = workModeOptions.maxOfOrNull { it.id } ?: 1

    private fun DacCapabilities.ledRange(): Int = ledOptions.maxOfOrNull { it.id } ?: 1

    /**
     * Hardware DSPs only implement a subset of biquad topologies; a band carrying an
     * unsupported shape would be sent with a mismatched filter code, so fall back to peaking.
     */
    private fun DacEqBand.withSupportedFilter(capabilities: DacCapabilities): DacEqBand =
        if (capabilities.supportedFilters.isEmpty() || filterType in capabilities.supportedFilters) this
        else copy(filterType = DacFilterType.PEAK)

    private fun pickGain(
        deviceState: DacDeviceState,
        snapshot: DacSnapshot?,
        capabilities: DacCapabilities,
    ): Double {
        val gain = if (capabilities.isReadable) deviceState.globalGainDb else snapshot?.globalGainDb ?: 0.0
        return gain.coerceIn(capabilities.globalGainRange.start, capabilities.globalGainRange.endInclusive)
    }
}

@Serializable
data class DacStoredBand(
    val index: Int = 0,
    val frequencyHz: Int = 1_000,
    val gainDb: Double = 0.0,
    val q: Double = 1.0,
    val filterType: String = DacFilterType.PEAK.name,
    val enabled: Boolean = true,
) {
    fun toDacBand(index: Int = this.index): DacEqBand = DacEqBand(
        index = index,
        frequencyHz = frequencyHz,
        gainDb = gainDb,
        q = q,
        filterType = DacFilterType.entries.firstOrNull { it.name == filterType } ?: DacFilterType.PEAK,
        enabled = enabled,
    )

    companion object {
        fun from(band: DacEqBand): DacStoredBand = DacStoredBand(
            index = band.index,
            frequencyHz = band.frequencyHz,
            gainDb = band.gainDb,
            q = band.q,
            filterType = band.filterType.name,
            enabled = band.enabled,
        )
    }
}

/** Persisted last-applied configuration, keyed by USB VID:PID in the DataStore. */
@Serializable
data class DacSnapshot(
    val deviceKey: String,
    val profileId: String,
    val bands: List<DacStoredBand> = emptyList(),
    val globalGainDb: Double = 0.0,
    val dacFilterIndex: Int = 1,
    val workModeIndex: Int = 0,
    val outputModeIndex: Int = 0,
    val volume: Int = 0,
    val channelBalance: Int = 0,
    val ledMode: Int = 0,
    val updatedAtMs: Long = 0L,
)

fun DacControlsUiState.toSnapshot(nowMs: Long): DacSnapshot? {
    val device = device ?: return null
    val profile = profile ?: return null
    return DacSnapshot(
        deviceKey = device.deviceKey,
        profileId = profile.id,
        bands = bands.map(DacStoredBand::from),
        globalGainDb = globalGainDb,
        dacFilterIndex = dacFilterIndex,
        workModeIndex = workModeIndex,
        outputModeIndex = outputModeIndex,
        volume = volume,
        channelBalance = channelBalance,
        ledMode = ledMode,
        updatedAtMs = nowMs,
    )
}

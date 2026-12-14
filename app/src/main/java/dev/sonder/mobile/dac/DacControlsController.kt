package dev.sonder.mobile.dac

import android.content.Context
import android.hardware.usb.UsbDevice
import dev.sonder.mobile.R
import dev.sonder.mobile.playback.DspPeqBand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the vendor HID session for the DAC screen: discovery, permission, driver lifecycle and
 * write operations. Every device operation is serialised on [ioMutex]; failures close the
 * transport instead of leaving a half-claimed interface behind.
 *
 * A separate [UsbDeviceConnection] is used for vendor reports. Only the HID interface is
 * claimed, so playback's USB Host Direct stream (its own fd, audio interfaces) is unaffected.
 */
class DacControlsController(context: Context) {
    private val appContext = context.applicationContext
    private val gateway = DacUsbGateway(appContext)
    private val registry = DacProfileRegistry()
    private val snapshots = DacSnapshotStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioMutex = Mutex()

    private val _state = MutableStateFlow(DacControlsUiState())
    val state: StateFlow<DacControlsUiState> = _state.asStateFlow()

    private var activeDevice: UsbDevice? = null
    private var activeTransport: DacTransport? = null
    private var activeDriver: DacDriver? = null
    private var activeProfile: DacProfile? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        gateway.registerCallbacks(
            onTopologyChanged = { refresh() },
            onPermissionResult = { granted ->
                if (granted) {
                    refresh()
                } else {
                    _state.value = DacControlsState.failed(
                        _state.value,
                        appContext.getString(R.string.dac_error_permission_denied),
                    )
                }
            },
        )
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        gateway.unregisterCallbacks()
        closeTransportLocked()
        scope.cancel()
    }

    fun refresh() {
        if (!started) return
        scope.launch { ioMutex.withLock { reloadLocked() } }
    }

    fun requestPermission() {
        val device = activeDevice ?: gateway.findDacDevice() ?: run {
            refresh()
            return
        }
        activeDevice = device
        gateway.requestPermission(device)
    }

    fun applyToDevice() {
        if (!started) return
        scope.launch {
            ioMutex.withLock {
                val ui = _state.value
                val transport = activeTransport
                val driver = activeDriver
                val profile = activeProfile
                val capabilities = ui.capabilities
                if (ui.status != DacConnectionStatus.Ready || transport == null || driver == null ||
                    profile == null || capabilities == null
                ) {
                    return@withLock
                }

                _state.value = DacControlsState.busy(ui, busy = true)
                val bandWrite = runCatching {
                    driver.writeBands(transport, profile, ui.bands, ui.globalGainDb)
                }.getOrDefault(false)
                if (!bandWrite) {
                    _state.value = DacControlsState.failed(
                        _state.value,
                        appContext.getString(R.string.dac_error_write_failed),
                    )
                    return@withLock
                }

                var extrasOk = true
                if (capabilities.hasDacFilter) {
                    extrasOk = extrasOk && runCatching {
                        driver.setDacFilter(transport, profile, ui.dacFilterIndex)
                    }.getOrDefault(false)
                }
                if (capabilities.hasWorkMode) {
                    extrasOk = extrasOk && runCatching {
                        driver.setWorkMode(transport, profile, ui.workModeIndex)
                    }.getOrDefault(false)
                }
                if (capabilities.hasOutputMode) {
                    extrasOk = extrasOk && runCatching {
                        driver.setOutputMode(transport, profile, ui.outputModeIndex)
                    }.getOrDefault(false)
                }
                if (capabilities.hasVolume) {
                    extrasOk = extrasOk && runCatching {
                        driver.setVolume(transport, profile, ui.volume)
                    }.getOrDefault(false)
                }
                if (capabilities.hasChannelBalance) {
                    extrasOk = extrasOk && runCatching {
                        driver.setChannelBalance(transport, profile, ui.channelBalance)
                    }.getOrDefault(false)
                }
                if (capabilities.hasLedControl) {
                    extrasOk = extrasOk && runCatching {
                        driver.setLedMode(transport, profile, ui.ledMode)
                    }.getOrDefault(false)
                }

                _state.value = if (extrasOk) {
                    DacControlsState.applied(_state.value, appContext.getString(R.string.dac_notice_applied))
                } else {
                    DacControlsState.failed(
                        _state.value,
                        appContext.getString(R.string.dac_error_partial_write),
                    )
                }
                persistSnapshot()
            }
        }
    }

    fun saveToFlash() {
        if (!started) return
        scope.launch {
            ioMutex.withLock {
                val ui = _state.value
                val transport = activeTransport
                val driver = activeDriver
                val profile = activeProfile
                if (ui.status != DacConnectionStatus.Ready || transport == null || driver == null ||
                    profile == null || ui.capabilities?.supportsFlashSave != true
                ) {
                    return@withLock
                }
                _state.value = DacControlsState.busy(ui, busy = true)
                val saved = runCatching { driver.saveToFlash(transport, profile) }.getOrDefault(false)
                _state.value = if (saved) {
                    DacControlsState.applied(_state.value, appContext.getString(R.string.dac_notice_saved))
                } else {
                    DacControlsState.failed(
                        _state.value,
                        appContext.getString(R.string.dac_error_flash_failed),
                    )
                }
                persistSnapshot()
            }
        }
    }

    fun resetEqualizer() {
        if (!started) return
        scope.launch {
            ioMutex.withLock {
                val ui = _state.value
                val transport = activeTransport
                val driver = activeDriver
                val profile = activeProfile
                if (ui.status != DacConnectionStatus.Ready || transport == null || driver == null ||
                    profile == null
                ) {
                    return@withLock
                }
                _state.value = DacControlsState.busy(ui, busy = true)
                val reset = runCatching { driver.resetEq(transport, profile) }.getOrDefault(false)
                if (!reset) {
                    _state.value = DacControlsState.failed(
                        _state.value,
                        appContext.getString(R.string.dac_error_reset_failed),
                    )
                    return@withLock
                }
                reloadLocked()
                _state.value = _state.value.copy(notice = appContext.getString(R.string.dac_notice_reset))
                persistSnapshot()
            }
        }
    }

    fun importSonderPeq(dspBands: List<DspPeqBand>) {
        _state.value = DacControlsState.importDspBands(_state.value, dspBands)
    }

    fun updateBand(band: DacEqBand) {
        _state.value = DacControlsState.updateBand(_state.value, band)
    }

    fun setGlobalGain(gainDb: Double) {
        _state.value = DacControlsState.setGlobalGain(_state.value, gainDb)
    }

    fun setDacFilter(index: Int) {
        _state.value = DacControlsState.setDacFilter(_state.value, index)
    }

    fun setWorkMode(index: Int) {
        _state.value = DacControlsState.setWorkMode(_state.value, index)
    }

    fun setOutputMode(index: Int) {
        _state.value = DacControlsState.setOutputMode(_state.value, index)
    }

    fun setVolume(volume: Int) {
        _state.value = DacControlsState.setVolume(_state.value, volume)
    }

    fun setChannelBalance(balance: Int) {
        _state.value = DacControlsState.setChannelBalance(_state.value, balance)
    }

    fun setLedMode(mode: Int) {
        _state.value = DacControlsState.setLedMode(_state.value, mode)
    }

    private suspend fun reloadLocked() {
        closeTransportLocked()
        val device = gateway.findDacDevice()
        if (device == null) {
            activeDevice = null
            _state.value = DacControlsState.noDevice()
            return
        }
        activeDevice = device
        val descriptor = gateway.describe(device)
        val profile = registry.match(descriptor)
        if (!gateway.hasPermission(device)) {
            _state.value = DacControlsState.permissionRequired(descriptor, profile)
            return
        }
        if (profile == null) {
            _state.value = DacControlsState.unsupported(descriptor)
            return
        }

        _state.value = DacControlsState.connecting(descriptor, profile)
        val snapshot = runCatching { snapshots.snapshot(descriptor.deviceKey) }
            .getOrNull()
            ?.takeIf { it.profileId == profile.id }
        val driver = DacDriverFactory.create(profile.family)
        val transport = withContext(Dispatchers.IO) {
            gateway.openTransport(device, reportSizeFor(profile))
        }
        if (transport == null) {
            _state.value = DacControlsState.connecting(descriptor, profile).copy(
                status = DacConnectionStatus.Error,
                busy = false,
                error = appContext.getString(R.string.dac_error_open_transport),
            )
            return
        }

        val deviceState = runCatching { driver.readState(transport, profile) }.getOrNull()
        if (deviceState == null) {
            runCatching { transport.close() }
            _state.value = DacControlsState.connecting(descriptor, profile).copy(
                status = DacConnectionStatus.Error,
                busy = false,
                error = appContext.getString(R.string.dac_error_protocol_unreadable),
            )
            return
        }

        activeTransport = transport
        activeDriver = driver
        activeProfile = profile
        _state.value = DacControlsState.ready(
            device = descriptor,
            profile = profile,
            capabilities = driver.capabilities(profile, deviceState),
            deviceState = deviceState,
            snapshot = snapshot,
        )
    }

    private suspend fun persistSnapshot() {
        val snapshot = _state.value.toSnapshot(System.currentTimeMillis()) ?: return
        runCatching { snapshots.save(snapshot) }
    }

    private fun closeTransportLocked() {
        runCatching { activeTransport?.close() }
        activeTransport = null
        activeDriver = null
        activeProfile = null
    }

    private fun reportSizeFor(profile: DacProfile): Int = when (profile.family) {
        DacProtocolFamily.CB -> CbDacDriver.REPORT_SIZE
        DacProtocolFamily.KT02H20, DacProtocolFamily.KT0231H -> 11
        DacProtocolFamily.CX31993 -> Cx31993DacDriver.PACKET_SIZE
        DacProtocolFamily.GM55 -> Gm55DacDriver.PACKET_SIZE
    }
}

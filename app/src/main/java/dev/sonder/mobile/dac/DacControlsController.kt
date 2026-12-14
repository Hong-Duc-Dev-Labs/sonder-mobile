package dev.sonder.mobile.dac

import android.content.Context
import android.hardware.usb.UsbDevice
import android.util.Log
import dev.sonder.mobile.R
import dev.sonder.mobile.playback.DspPeqBand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Owns the vendor HID session for the DAC screen: discovery, permission, driver lifecycle and
 * write operations. Every device operation is serialised on [ioMutex]; a transport is always
 * closed off the Main thread and uncancellably, so USB fds are never released mid-transfer.
 *
 * A separate [UsbDeviceConnection] is used for vendor reports. Only the HID interface is
 * claimed, so playback's USB Host Direct stream (its own fd, audio interfaces) is unaffected.
 */
class DacControlsController(context: Context) {
    private val appContext = context.applicationContext
    private val gateway = DacUsbGateway(appContext)
    private val registry = DacProfileRegistry()
    private val snapshots = DacSnapshotStore(appContext)
    private var scope = newScope()

    // Outlives stop() so a transport closed during teardown still finishes releasing its fd.
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
        if (!scope.isActive) scope = newScope()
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
        // Hand the transport to the cleanup scope: stop() runs on Main and must not block on IO,
        // while scope.cancel() below would also cancel a close launched from it.
        val transport = detachTransport()
        if (transport != null) {
            cleanupScope.launch { transport.close() }
        }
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
                val transport = activeTransport ?: return@withLock
                val driver = activeDriver ?: return@withLock
                val profile = activeProfile ?: return@withLock
                val capabilities = ui.capabilities ?: return@withLock
                if (ui.status != DacConnectionStatus.Ready) return@withLock

                _state.value = DacControlsState.busy(ui, busy = true)
                val bandWrite = guarded { driver.writeBands(transport, profile, ui.bands, ui.globalGainDb) }
                    ?: false
                if (!bandWrite) {
                    failWrite(transport, R.string.dac_error_write_failed)
                    return@withLock
                }

                var extrasOk = true
                if (capabilities.hasDacFilter) {
                    extrasOk = guarded { driver.setDacFilter(transport, profile, ui.dacFilterIndex) } == true && extrasOk
                }
                if (capabilities.hasWorkMode) {
                    extrasOk = guarded { driver.setWorkMode(transport, profile, ui.workModeIndex) } == true && extrasOk
                }
                if (capabilities.hasOutputMode) {
                    extrasOk = guarded { driver.setOutputMode(transport, profile, ui.outputModeIndex) } == true && extrasOk
                }
                if (capabilities.hasVolume) {
                    extrasOk = guarded { driver.setVolume(transport, profile, ui.volume) } == true && extrasOk
                }
                if (capabilities.hasChannelBalance) {
                    extrasOk = guarded { driver.setChannelBalance(transport, profile, ui.channelBalance) } == true &&
                        extrasOk
                }
                if (capabilities.hasLedControl) {
                    extrasOk = guarded { driver.setLedMode(transport, profile, ui.ledMode) } == true && extrasOk
                }

                if (extrasOk) {
                    _state.value = DacControlsState.applied(
                        _state.value,
                        appContext.getString(R.string.dac_notice_applied),
                    )
                    persistSnapshot()
                } else {
                    // Keep the edits dirty: a failed output option means the session is not a
                    // clean apply, and the stored snapshot must not claim it succeeded.
                    failWrite(transport, R.string.dac_error_partial_write)
                }
            }
        }
    }

    fun saveToFlash() {
        if (!started) return
        scope.launch {
            ioMutex.withLock {
                val ui = _state.value
                val transport = activeTransport ?: return@withLock
                val driver = activeDriver ?: return@withLock
                val profile = activeProfile ?: return@withLock
                if (ui.status != DacConnectionStatus.Ready ||
                    ui.capabilities?.supportsFlashSave != true
                ) {
                    return@withLock
                }
                if (ui.dirty) {
                    // Flashing would persist the DAC's old RAM curve while DataStore records the
                    // unapplied UI values as if they had been written.
                    _state.value = DacControlsState.failed(
                        ui,
                        appContext.getString(R.string.dac_error_apply_first),
                    )
                    return@withLock
                }

                _state.value = DacControlsState.busy(ui, busy = true)
                val saved = guarded { driver.saveToFlash(transport, profile) } ?: false
                if (saved) {
                    _state.value = DacControlsState.applied(
                        _state.value,
                        appContext.getString(R.string.dac_notice_saved),
                    )
                    persistSnapshot()
                } else {
                    failWrite(transport, R.string.dac_error_flash_failed)
                }
            }
        }
    }

    fun resetEqualizer() {
        if (!started) return
        scope.launch {
            ioMutex.withLock {
                val ui = _state.value
                val transport = activeTransport ?: return@withLock
                val driver = activeDriver ?: return@withLock
                val profile = activeProfile ?: return@withLock
                if (ui.status != DacConnectionStatus.Ready) return@withLock

                _state.value = DacControlsState.busy(ui, busy = true)
                val reset = guarded { driver.resetEq(transport, profile) } ?: false
                if (!reset) {
                    failWrite(transport, R.string.dac_error_reset_failed)
                    return@withLock
                }
                // Write-only DSPs reload their snapshot on reconnect; drop the old curve first so
                // reloadLocked() shows flat bands instead of resurrecting the pre-reset values.
                val deviceKey = _state.value.device?.deviceKey
                if (deviceKey != null) guarded { snapshots.clear(deviceKey) }
                reloadLocked()
                _state.value = _state.value.copy(notice = appContext.getString(R.string.dac_notice_reset))
            }
        }
    }

    fun importSonderPeq(dspBands: List<DspPeqBand>) {
        val maxBands = _state.value.capabilities?.maxBands ?: dspBands.size
        val notice = appContext.getString(
            R.string.dac_notice_imported,
            minOf(dspBands.size, maxBands),
        )
        _state.value = DacControlsState.importDspBands(_state.value, dspBands, notice)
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
        val snapshot = guarded { snapshots.snapshot(descriptor.deviceKey) }
            ?.takeIf { it.profileId == profile.id }
        val driver = DacDriverFactory.create(profile.family)
        currentCoroutineContext().ensureActive()
        // Opening must not be cancellable half-way: with a plain withContext the result is
        // discarded when the scope is cancelled during openDevice(), leaking the claimed
        // interface. Owning the transport first lets the check below close it deterministically.
        val transport = withContext(NonCancellable + Dispatchers.IO) {
            gateway.openTransport(device, reportSizeFor(profile))
        }

        // If the scope was cancelled while opening, nothing else owns the claimed interface.
        if (!currentCoroutineContext().isActive) {
            if (transport != null) {
                withContext(NonCancellable + Dispatchers.IO) { transport.close() }
            }
            currentCoroutineContext().ensureActive()
        }

        if (transport == null) {
            _state.value = DacControlsState.connecting(descriptor, profile).copy(
                status = DacConnectionStatus.Error,
                busy = false,
                error = appContext.getString(R.string.dac_error_open_transport),
            )
            return
        }

        // The transport is not in activeTransport yet, so every failure path below must close it.
        val deviceState = try {
            driver.readState(transport, profile)
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { transport.close() }
            if (failure is CancellationException) throw failure
            if (failure !is Exception) throw failure
            Log.w(TAG, "DAC readState failed: ${failure.message}")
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
        guarded { snapshots.save(snapshot) }
    }

    private fun failWrite(transport: DacTransport, messageRes: Int) {
        val stillAttached = activeDevice?.let { device ->
            gateway.findDacDevice()?.deviceId == device.deviceId
        } == true
        _state.value = if (transport.isConnected && stillAttached) {
            DacControlsState.failed(_state.value, appContext.getString(messageRes))
        } else {
            DacControlsState.disconnected(
                _state.value,
                appContext.getString(R.string.dac_error_disconnected),
            )
        }
    }

    private suspend fun closeTransportLocked() {
        val transport = detachTransport()
        if (transport != null) {
            withContext(NonCancellable + Dispatchers.IO) { transport.close() }
        }
    }

    private fun detachTransport(): DacTransport? {
        val transport = activeTransport ?: return null
        activeTransport = null
        activeDriver = null
        activeProfile = null
        return transport
    }

    /**
     * Runs a suspend block, turning driver failures into null but never swallowing
     * [CancellationException]: cancellation must still tear the session down.
     */
    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w(TAG, "DAC operation failed: ${error.message}")
        null
    }

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private companion object {
        private const val TAG = "SonderDac"
    }

    private fun reportSizeFor(profile: DacProfile): Int = when (profile.family) {
        DacProtocolFamily.CB -> CbDacDriver.REPORT_SIZE
        DacProtocolFamily.KT02H20, DacProtocolFamily.KT0231H -> 11
        DacProtocolFamily.CX31993 -> Cx31993DacDriver.PACKET_SIZE
        DacProtocolFamily.GM55 -> Gm55DacDriver.PACKET_SIZE
    }
}

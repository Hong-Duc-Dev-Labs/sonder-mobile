package dev.sonder.mobile.dac

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * USB HID transport for DAC vendor commands.
 *
 * Prefers interrupt IN/OUT endpoints of the vendor HID interface; falls back to EP0
 * SET_REPORT/GET_REPORT when the interface cannot be claimed (force-detach refused or the
 * descriptor exposes no interrupt pipes). Audio interfaces are never touched, so an active
 * USB Host Direct isochronous stream on its own file descriptor keeps working.
 */
internal class UsbHidDacTransport(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface?,
    private val inEndpoint: UsbEndpoint?,
    private val outEndpoint: UsbEndpoint?,
    private val interfaceNumber: Int,
    override val reportSize: Int,
) : DacTransport {

    private val ioMutex = Mutex()

    @Volatile
    private var open = true

    @Volatile
    private var lastReportId = 0

    override val isConnected: Boolean
        get() = open

    override suspend fun send(data: ByteArray, timeoutMs: Int): Boolean = ioMutex.withLock {
        sendLocked(data, timeoutMs)
    }

    override suspend fun receive(expectedSize: Int, timeoutMs: Int): ByteArray? = ioMutex.withLock {
        receiveLocked(expectedSize, timeoutMs)
    }

    override suspend fun transceive(
        request: ByteArray,
        expectedSize: Int,
        timeoutMs: Int,
    ): ByteArray? = ioMutex.withLock {
        if (!sendLocked(request, timeoutMs)) return@withLock null
        receiveLocked(expectedSize, timeoutMs)
    }

    private suspend fun sendLocked(data: ByteArray, timeoutMs: Int): Boolean {
        if (!open) return false
        return withContext(Dispatchers.IO) {
            runCatching {
                val reportId = data.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                lastReportId = reportId
                // Interrupt OUT transfers need a full report; EP0 SET_REPORT must keep the exact
                // driver packet length or firmware that validates the report size STALLs.
                val frame = if (outEndpoint != null) {
                    val targetSize = maxOf(reportSize, outEndpoint.maxPacketSize, data.size)
                    if (data.size == targetSize) data else data.copyOf(targetSize)
                } else {
                    data
                }
                val written = if (outEndpoint != null) {
                    connection.bulkTransfer(outEndpoint, frame, frame.size, timeoutMs)
                } else {
                    connection.controlTransfer(
                        USB_DIRECTION_HOST_TO_DEVICE or USB_TYPE_CLASS or USB_RECIPIENT_INTERFACE,
                        HID_SET_REPORT,
                        (HID_REPORT_TYPE_OUTPUT shl 8) or reportId,
                        interfaceNumber,
                        frame,
                        frame.size,
                        timeoutMs,
                    )
                }
                written >= 0
            }.getOrElse { error ->
                Log.w(TAG, "send failed: ${error.message}")
                false
            }
        }
    }

    private suspend fun receiveLocked(expectedSize: Int, timeoutMs: Int): ByteArray? {
        if (!open) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bufferSize = maxOf(expectedSize, reportSize, inEndpoint?.maxPacketSize ?: 0, 64)
                val buffer = ByteArray(bufferSize)
                val read = if (inEndpoint != null) {
                    connection.bulkTransfer(inEndpoint, buffer, buffer.size, timeoutMs)
                } else {
                    connection.controlTransfer(
                        USB_DIRECTION_DEVICE_TO_HOST or USB_TYPE_CLASS or USB_RECIPIENT_INTERFACE,
                        HID_GET_REPORT,
                        (HID_REPORT_TYPE_INPUT shl 8) or lastReportId,
                        interfaceNumber,
                        buffer,
                        buffer.size,
                        timeoutMs,
                    )
                }
                if (read > 0) buffer.copyOf(read) else null
            }.getOrElse { error ->
                Log.w(TAG, "receive failed: ${error.message}")
                null
            }
        }
    }

    /**
     * Closes the interface and device connection while holding the IO mutex, so a transfer can
     * never be in flight on a released fd. Runs uncancellably: cleanup must finish even when the
     * caller's scope is being torn down.
     */
    override suspend fun close() {
        withContext(NonCancellable) {
            ioMutex.withLock {
                if (!open) return@withLock
                open = false
                withContext(Dispatchers.IO) {
                    usbInterface?.let { runCatching { connection.releaseInterface(it) } }
                    runCatching { connection.close() }
                }
            }
        }
    }

    companion object {
        private const val TAG = "SonderDacUsb"
        private const val HID_SET_REPORT = 0x09
        private const val HID_GET_REPORT = 0x01
        private const val HID_REPORT_TYPE_INPUT = 1
        private const val HID_REPORT_TYPE_OUTPUT = 2
        private const val USB_DIRECTION_HOST_TO_DEVICE = 0x00
        private const val USB_DIRECTION_DEVICE_TO_HOST = 0x80
        private const val USB_TYPE_CLASS = 0x20
        private const val USB_RECIPIENT_INTERFACE = 0x01

        fun open(
            usbManager: UsbManager,
            device: UsbDevice,
            reportSize: Int,
        ): UsbHidDacTransport? {
            val connection = usbManager.openDevice(device) ?: run {
                Log.w(TAG, "openDevice failed for ${device.deviceName}")
                return null
            }

            val hidInterfaces = (0 until device.interfaceCount)
                .map { device.getInterface(it) }
                .filter { it.interfaceClass == UsbConstants.USB_CLASS_HID }

            val ranked = hidInterfaces
                .mapNotNull { intf ->
                    val endpoints = interruptEndpoints(intf)
                    val summary = runCatching {
                        readReportDescriptor(connection, intf.id)?.let(HidReportDescriptor::scan)
                    }.getOrNull()
                    // Consumer-control interfaces carry inline media/volume keys wired to usbhid.
                    // Claiming one detaches the kernel driver from the user's buttons and would
                    // send 0x4B DSP frames to a device that does not understand them.
                    val consumerOnly = summary?.hasConsumerPage == true && summary.hasVendorPage != true
                    if (consumerOnly) return@mapNotNull null

                    val endpointScore = when {
                        endpoints.first != null && endpoints.second != null -> 4
                        endpoints.first != null -> 2
                        endpoints.second != null -> 1
                        else -> 0
                    }
                    val descriptorScore = when {
                        summary?.hasVendorPage == true -> 20
                        summary != null -> 5
                        else -> 0
                    }
                    RankedInterface(intf, endpoints.first, endpoints.second, endpointScore + descriptorScore)
                }
                .sortedByDescending { it.score }

            for (candidate in ranked) {
                if (!connection.claimInterface(candidate.intf, true)) continue
                runCatching { connection.setInterface(candidate.intf) }
                Log.i(
                    TAG,
                    "Claimed HID interface ${candidate.intf.id} in=${candidate.inEndpoint != null} " +
                        "out=${candidate.outEndpoint != null}",
                )
                return UsbHidDacTransport(
                    connection = connection,
                    usbInterface = candidate.intf,
                    inEndpoint = candidate.inEndpoint,
                    outEndpoint = candidate.outEndpoint,
                    interfaceNumber = candidate.intf.id,
                    reportSize = maxOf(
                        reportSize,
                        candidate.inEndpoint?.maxPacketSize ?: 0,
                        candidate.outEndpoint?.maxPacketSize ?: 0,
                    ),
                )
            }

            val fallbackInterface = ranked.firstOrNull()?.intf
            if (fallbackInterface != null) {
                Log.i(TAG, "Falling back to EP0 HID reports on interface ${fallbackInterface.id}")
                return UsbHidDacTransport(
                    connection = connection,
                    usbInterface = null,
                    inEndpoint = null,
                    outEndpoint = null,
                    interfaceNumber = fallbackInterface.id,
                    reportSize = reportSize,
                )
            }

            runCatching { connection.close() }
            return null
        }

        private fun interruptEndpoints(intf: UsbInterface): Pair<UsbEndpoint?, UsbEndpoint?> {
            var inbound: UsbEndpoint? = null
            var outbound: UsbEndpoint? = null
            for (i in 0 until intf.endpointCount) {
                val endpoint = intf.getEndpoint(i)
                if (endpoint.type != UsbConstants.USB_ENDPOINT_XFER_INT) continue
                if (endpoint.direction == UsbConstants.USB_DIR_IN) {
                    inbound = endpoint
                } else {
                    outbound = endpoint
                }
            }
            return inbound to outbound
        }

        private fun readReportDescriptor(connection: UsbDeviceConnection, interfaceId: Int): ByteArray? {
            val buffer = ByteArray(512)
            val direct = connection.controlTransfer(0x81, 0x06, 0x2200, interfaceId, buffer, buffer.size, 800)
            if (direct > 0) return buffer.copyOf(direct)

            val hidDescriptor = ByteArray(16)
            val hidLength = connection.controlTransfer(
                0x81,
                0x06,
                0x2100,
                interfaceId,
                hidDescriptor,
                hidDescriptor.size,
                800,
            )
            if (hidLength >= 9 && (hidDescriptor[6].toInt() and 0xFF) == 0x22) {
                val reportLength = ((hidDescriptor[8].toInt() and 0xFF) shl 8) or
                    (hidDescriptor[7].toInt() and 0xFF)
                if (reportLength in 1..2048) {
                    val exact = ByteArray(reportLength)
                    val read = connection.controlTransfer(
                        0x81,
                        0x06,
                        0x2200,
                        interfaceId,
                        exact,
                        exact.size,
                        800,
                    )
                    if (read > 0) return exact.copyOf(read)
                }
            }
            return null
        }

        private data class RankedInterface(
            val intf: UsbInterface,
            val inEndpoint: UsbEndpoint?,
            val outEndpoint: UsbEndpoint?,
            val score: Int,
        )
    }
}

/**
 * USB Host plumbing for the DAC screen: device discovery, permission prompts and hot-plug
 * notifications. Only UAC audio devices are considered, because vendor DSP commands always
 * accompany an audio function on the same composite device.
 */
class DacUsbGateway(private val context: Context) {
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private var receiver: BroadcastReceiver? = null
    private var topologyCallback: (() -> Unit)? = null
    private var permissionCallback: ((Boolean) -> Unit)? = null

    fun registerCallbacks(
        onTopologyChanged: () -> Unit,
        onPermissionResult: (Boolean) -> Unit,
    ) {
        unregisterCallbacks()
        topologyCallback = onTopologyChanged
        permissionCallback = onPermissionResult

        val rx = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                when (intent?.action) {
                    ACTION_DAC_PERMISSION -> {
                        val extra = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        // Android 12+ may withhold the extra (immutable PendingIntent), so the
                        // authoritative answer is whether the manager grants access right now.
                        val device = intent.usbDeviceExtra() ?: findDacDevice()
                        val granted = extra || device?.let(::hasPermission) == true
                        permissionCallback?.invoke(granted)
                    }
                    UsbManager.ACTION_USB_DEVICE_ATTACHED,
                    UsbManager.ACTION_USB_DEVICE_DETACHED,
                    -> topologyCallback?.invoke()
                }
            }
        }
        receiver = rx
        val filter = IntentFilter().apply {
            addAction(ACTION_DAC_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, rx, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun unregisterCallbacks() {
        val rx = receiver ?: return
        runCatching { context.unregisterReceiver(rx) }
        receiver = null
        topologyCallback = null
        permissionCallback = null
    }

    /**
     * Prefers composite audio+HID devices: a hub or USB microphone can expose a UAC interface
     * too, and picking whichever came first in the device map shadowed the actual dongle.
     */
    fun findDacDevice(): UsbDevice? {
        val audioDevices = usbManager
            ?.deviceList
            ?.values
            ?.filter(::hasAudioInterface)
            ?: return null
        return audioDevices.firstOrNull(::hasHidInterface)
            ?: audioDevices.minByOrNull { it.deviceId }
    }

    fun hasPermission(device: UsbDevice): Boolean = usbManager?.hasPermission(device) == true

    fun requestPermission(device: UsbDevice): Boolean {
        val manager = usbManager ?: return false
        if (manager.hasPermission(device)) {
            permissionCallback?.invoke(true)
            return true
        }
        val intent = Intent(ACTION_DAC_PERMISSION).setPackage(context.packageName)
        // FLAG_MUTABLE is required on Android 12+ so UsbManager can attach its result extras.
        val immutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_IMMUTABLE
        }
        val pending = PendingIntent.getBroadcast(
            context,
            device.deviceId,
            intent,
            immutableFlag or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.requestPermission(device, pending)
        return true
    }

    fun describe(device: UsbDevice, productName: String? = null): DacUsbDeviceDescriptor {
        val name = productName?.takeIf { it.isNotBlank() }
            ?: device.productName?.takeIf { it.isNotBlank() }
        return DacUsbDeviceDescriptor(
            deviceKey = "${device.vendorId}:${device.productId}",
            vendorId = device.vendorId,
            productId = device.productId,
            productName = name,
            manufacturerName = device.manufacturerName,
            hasHidInterface = (0 until device.interfaceCount).any {
                device.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_HID
            },
            hasAudioInterface = hasAudioInterface(device),
        )
    }

    fun openTransport(device: UsbDevice, reportSize: Int): DacTransport? {
        val manager = usbManager ?: return null
        if (!manager.hasPermission(device)) return null
        return UsbHidDacTransport.open(manager, device, reportSize)
    }

    private fun hasHidInterface(device: UsbDevice): Boolean {
        for (index in 0 until device.interfaceCount) {
            if (device.getInterface(index).interfaceClass == UsbConstants.USB_CLASS_HID) return true
        }
        return false
    }

    private fun hasAudioInterface(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        for (index in 0 until device.interfaceCount) {
            if (device.getInterface(index).interfaceClass == UsbConstants.USB_CLASS_AUDIO) return true
        }
        return false
    }

    companion object {
        private const val ACTION_DAC_PERMISSION = "dev.sonder.mobile.DAC_USB_PERMISSION"
    }
}

@Suppress("DEPRECATION")
private fun Intent.usbDeviceExtra(): UsbDevice? = if (Build.VERSION.SDK_INT >= 33) {
    getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
} else {
    getParcelableExtra(UsbManager.EXTRA_DEVICE)
}

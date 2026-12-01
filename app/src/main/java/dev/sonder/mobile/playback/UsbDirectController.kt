package dev.sonder.mobile.playback

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log
import androidx.core.content.ContextCompat

data class UsbAudioDacInfo(
    val device: UsbDevice,
    val displayName: String,
    val hasPermission: Boolean,
)

class UsbDirectSession internal constructor(
    private val connection: UsbDeviceConnection,
    private val controlInterface: UsbInterface?,
    private val streamInterface: UsbInterface,
    val altSetting: UacAltSetting,
    val deviceName: String,
    val sampleRate: Int,
) {
    val fd: Int get() = connection.fileDescriptor
    val uacLabel: String get() = if (altSetting.uacVersion == UacVersion.UAC2) "UAC2" else "UAC1"
    val bitDepth: Int get() = altSetting.bitResolution
    val subslotSize: Int get() = altSetting.subslotSize
    val isUac2: Boolean get() = altSetting.uacVersion == UacVersion.UAC2

    fun close() {
        runCatching { connection.releaseInterface(streamInterface) }
        if (controlInterface != null && controlInterface.id != streamInterface.id) {
            runCatching { connection.releaseInterface(controlInterface) }
        }
        runCatching { connection.close() }
    }
}

/**
 * Discovers USB Audio Class (UAC1/UAC2) DACs via [UsbManager], manages Android 14+ compatible
 * USB Host permissions, negotiates UAC1/UAC2 alt-settings and sample rates, and provides a
 * claimed [UsbDirectSession] fd for native `usbdevfs` isochronous streaming.
 */
class UsbDirectController(private val context: Context) {
    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private var receiver: BroadcastReceiver? = null
    private var permissionCallback: ((Boolean) -> Unit)? = null
    private var topologyCallback: (() -> Unit)? = null

    fun registerCallbacks(
        onTopologyChanged: () -> Unit,
        onPermissionResult: (Boolean) -> Unit,
    ) {
        unregisterCallbacks()
        topologyCallback = onTopologyChanged
        permissionCallback = onPermissionResult

        val rx = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    ACTION_USB_PERMISSION -> {
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                            (findAudioDac()?.hasPermission == true)
                        permissionCallback?.invoke(granted)
                    }
                    UsbManager.ACTION_USB_DEVICE_ATTACHED,
                    UsbManager.ACTION_USB_DEVICE_DETACHED,
                    -> {
                        topologyCallback?.invoke()
                    }
                }
            }
        }
        receiver = rx

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(context, rx, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun unregisterCallbacks() {
        val rx = receiver ?: return
        runCatching { context.unregisterReceiver(rx) }
        receiver = null
        permissionCallback = null
        topologyCallback = null
    }

    fun findAudioDac(): UsbAudioDacInfo? {
        val mgr = usbManager ?: return null
        val device = mgr.deviceList.values.firstOrNull(::isUsbAudioDevice) ?: return null
        val name = device.productName?.takeIf { it.isNotBlank() }
            ?: device.manufacturerName?.takeIf { it.isNotBlank() }
            ?: "USB DAC (${device.vendorId}:${device.productId})"
        return UsbAudioDacInfo(
            device = device,
            displayName = name,
            hasPermission = mgr.hasPermission(device),
        )
    }

    fun requestPermission(): Boolean {
        val mgr = usbManager ?: return false
        val dac = findAudioDac() ?: return false
        if (dac.hasPermission) {
            permissionCallback?.invoke(true)
            return true
        }
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        mgr.requestPermission(dac.device, pi)
        return true
    }

    fun openSession(
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
    ): UsbDirectSession? {
        val mgr = usbManager ?: run {
            Log.w(TAG, "openSession: UsbManager unavailable")
            return null
        }
        val dac = findAudioDac() ?: run {
            Log.w(TAG, "openSession: no USB audio DAC attached")
            return null
        }
        if (!mgr.hasPermission(dac.device)) {
            Log.w(TAG, "openSession: missing USB permission for ${dac.displayName}")
            return null
        }

        val connection = mgr.openDevice(dac.device) ?: run {
            Log.e(TAG, "openSession: UsbManager.openDevice returned null for ${dac.displayName}")
            return null
        }
        var claimedControl: UsbInterface? = null
        var claimedStream: UsbInterface? = null

        try {
            val raw = connection.rawDescriptors ?: throw IllegalStateException("Missing USB raw descriptors")
            val parsed = UacDescriptorParser.parse(raw)
                ?: throw IllegalStateException("Unsupported or non-UAC descriptor (${raw.size} bytes)")

            val alt = UacDescriptorParser.selectBestAltSetting(parsed, sampleRate, bitDepth, channels)
                ?: throw IllegalStateException("No compatible PCM alt-setting for ${sampleRate}Hz/${bitDepth}bit/${channels}ch")

            val controlIf = findInterface(dac.device, parsed.controlInterfaceNumber, 0)
            val streamIf = findInterface(dac.device, alt.interfaceNumber, alt.alternateSetting)
                ?: throw IllegalStateException("Streaming interface ${alt.interfaceNumber} alt ${alt.alternateSetting} not found")

            if (controlIf != null && controlIf.id != streamIf.id) {
                if (!connection.claimInterface(controlIf, true)) {
                    throw IllegalStateException("Failed to claim AudioControl interface ${controlIf.id}")
                }
                claimedControl = controlIf
            }

            if (!connection.claimInterface(streamIf, true)) {
                throw IllegalStateException("Failed to claim AudioStreaming interface ${streamIf.id}")
            }
            claimedStream = streamIf

            if (!connection.setInterface(streamIf)) {
                throw IllegalStateException("Failed to set alt-setting ${alt.alternateSetting} on if=${streamIf.id}")
            }

            val rateSetOk = configureSampleRate(
                connection = connection,
                parsed = parsed,
                alt = alt,
                sampleRate = sampleRate,
            )
            if (!rateSetOk) {
                throw IllegalStateException("DAC rejected sample rate $sampleRate Hz (uac=${alt.uacVersion}, clockId=${alt.clockSourceId})")
            }

            Log.i(
                TAG,
                "openSession OK: ${dac.displayName} ${alt.uacVersion} if=${alt.interfaceNumber} alt=${alt.alternateSetting} " +
                    "ep=0x${alt.endpoint.address.toString(16)} maxPkt=${alt.endpoint.maxPacketSize} interval=${alt.endpoint.interval} " +
                    "${sampleRate}Hz/${alt.bitResolution}bit(subslot=${alt.subslotSize})",
            )
            return UsbDirectSession(
                connection = connection,
                controlInterface = claimedControl,
                streamInterface = claimedStream,
                altSetting = alt,
                deviceName = dac.displayName,
                sampleRate = sampleRate,
            )
        } catch (t: Throwable) {
            Log.e(TAG, "openSession failed for ${dac.displayName} (${sampleRate}Hz/${bitDepth}bit): ${t.message}", t)
            claimedStream?.let { runCatching { connection.releaseInterface(it) } }
            claimedControl?.let { runCatching { connection.releaseInterface(it) } }
            runCatching { connection.close() }
            return null
        }
    }

    private fun configureSampleRate(
        connection: UsbDeviceConnection,
        parsed: UacParsedDevice,
        alt: UacAltSetting,
        sampleRate: Int,
    ): Boolean {
        return when (alt.uacVersion) {
            UacVersion.UAC1 -> {
                val payload = byteArrayOf(
                    (sampleRate and 0xFF).toByte(),
                    ((sampleRate ushr 8) and 0xFF).toByte(),
                    ((sampleRate ushr 16) and 0xFF).toByte(),
                )
                val res = connection.controlTransfer(
                    0x22, // Host-to-Device | Class | Endpoint
                    0x01, // SET_CUR
                    0x0100, // SAMPLING_FREQ_CONTROL << 8
                    alt.endpoint.address,
                    payload,
                    payload.size,
                    CONTROL_TIMEOUT_MS,
                )
                // Single-rate UAC1 DACs may not implement SET_CUR on endpoint
                res >= 0 || (!alt.endpoint.supportsSampleRateControl && alt.supportedSampleRates.size <= 1)
            }

            UacVersion.UAC2 -> {
                val clockId = alt.clockSourceId ?: parsed.clockSourceIds.firstOrNull() ?: return false
                val payload = byteArrayOf(
                    (sampleRate and 0xFF).toByte(),
                    ((sampleRate ushr 8) and 0xFF).toByte(),
                    ((sampleRate ushr 16) and 0xFF).toByte(),
                    ((sampleRate ushr 24) and 0xFF).toByte(),
                )
                val wIndex = (clockId shl 8) or parsed.controlInterfaceNumber
                val res = connection.controlTransfer(
                    0x21, // Host-to-Device | Class | Interface
                    0x01, // SET_CUR
                    0x0100, // CS_SAM_FREQ_CONTROL << 8
                    wIndex,
                    payload,
                    payload.size,
                    CONTROL_TIMEOUT_MS,
                )
                res >= 0
            }
        }
    }

    private fun findInterface(device: UsbDevice, interfaceNumber: Int, alternateSetting: Int): UsbInterface? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.id == interfaceNumber && intf.alternateSetting == alternateSetting) {
                return intf
            }
        }
        return null
    }

    private fun isUsbAudioDevice(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                return true
            }
        }
        return false
    }

    companion object {
        private const val TAG = "SonderUsbDirect"
        private const val ACTION_USB_PERMISSION = "dev.sonder.mobile.USB_PERMISSION"
        private const val CONTROL_TIMEOUT_MS = 1_000
    }
}

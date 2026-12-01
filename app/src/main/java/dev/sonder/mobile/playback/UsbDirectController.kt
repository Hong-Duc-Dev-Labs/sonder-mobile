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

class UsbHardwareVolumeControl internal constructor(
    private val connection: UsbDeviceConnection,
    private val controlInterfaceNumber: Int,
    val featureUnit: UacFeatureUnitInfo,
    val minDb256: Int,
    val maxDb256: Int,
    val resDb256: Int,
) {
    fun setVolume(volume: Float): Boolean {
        val db256 = UacVolumeMath.volumeToUacDb256(volume, minDb256, maxDb256, resDb256)
        val payload = byteArrayOf(
            (db256 and 0xFF).toByte(),
            ((db256 ushr 8) and 0xFF).toByte(),
        )
        val channels = if (featureUnit.masterSupportsVolume) {
            listOf(0)
        } else {
            featureUnit.channelsSupportingVolume
        }
        if (channels.isEmpty()) return false

        var allOk = true
        for (ch in channels) {
            val wValue = (UacDescriptorParser.FU_VOLUME_CONTROL shl 8) or (ch and 0xFF)
            val wIndex = ((featureUnit.unitId and 0xFF) shl 8) or (controlInterfaceNumber and 0xFF)
            val res = connection.controlTransfer(
                0x21, // Host-to-Device | Class | Interface
                0x01, // SET_CUR (UAC1 & UAC2)
                wValue,
                wIndex,
                payload,
                payload.size,
                1_000,
            )
            if (res < 0) {
                allOk = false
            }
        }
        return allOk
    }
}

class UsbDirectSession internal constructor(
    private val connection: UsbDeviceConnection,
    private val controlInterface: UsbInterface?,
    private val streamInterface: UsbInterface,
    val altSetting: UacAltSetting,
    val deviceName: String,
    val sampleRate: Int,
    private val hardwareVolume: UsbHardwareVolumeControl? = null,
) {
    val fd: Int get() = connection.fileDescriptor
    val uacLabel: String get() = if (altSetting.uacVersion == UacVersion.UAC2) "UAC2" else "UAC1"
    val bitDepth: Int get() = altSetting.bitResolution
    val subslotSize: Int get() = altSetting.subslotSize
    val isUac2: Boolean get() = altSetting.uacVersion == UacVersion.UAC2

    @Volatile
    var hardwareVolumeActive: Boolean = hardwareVolume != null
        private set

    fun setHardwareVolume(volume: Float): Boolean {
        val ctrl = hardwareVolume ?: return false
        if (!hardwareVolumeActive) return false
        val ok = ctrl.setVolume(volume)
        if (!ok) {
            hardwareVolumeActive = false
        }
        return ok
    }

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
        initialVolume: Float = 1.0f,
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

            val hwVol = probeHardwareVolume(connection, parsed)?.takeIf { ctrl ->
                ctrl.setVolume(initialVolume).also { ok ->
                    if (!ok) {
                        Log.w(TAG, "UAC Feature Unit unit=${ctrl.featureUnit.unitId} rejected SET_CUR; using digital volume fallback")
                    }
                }
            }

            Log.i(
                TAG,
                "openSession OK: ${dac.displayName} ${alt.uacVersion} if=${alt.interfaceNumber} alt=${alt.alternateSetting} " +
                    "ep=0x${alt.endpoint.address.toString(16)} maxPkt=${alt.endpoint.maxPacketSize} interval=${alt.endpoint.interval} " +
                    "${sampleRate}Hz/${alt.bitResolution}bit(subslot=${alt.subslotSize}) hwVol=${hwVol != null}",
            )
            return UsbDirectSession(
                connection = connection,
                controlInterface = claimedControl,
                streamInterface = claimedStream,
                altSetting = alt,
                deviceName = dac.displayName,
                sampleRate = sampleRate,
                hardwareVolume = hwVol,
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

    private fun probeHardwareVolume(
        connection: UsbDeviceConnection,
        parsed: UacParsedDevice,
    ): UsbHardwareVolumeControl? {
        val fu = parsed.selectVolumeFeatureUnit() ?: return null
        val probeChannel = if (fu.masterSupportsVolume) 0 else fu.channelsSupportingVolume.firstOrNull() ?: return null
        val wValue = (UacDescriptorParser.FU_VOLUME_CONTROL shl 8) or (probeChannel and 0xFF)
        val wIndex = ((fu.unitId and 0xFF) shl 8) or (parsed.controlInterfaceNumber and 0xFF)

        return when (fu.uacVersion) {
            UacVersion.UAC1 -> {
                val min = queryUac1Short(connection, 0x82, wValue, wIndex) ?: return null
                val max = queryUac1Short(connection, 0x83, wValue, wIndex) ?: return null
                val res = queryUac1Short(connection, 0x84, wValue, wIndex) ?: 256
                if (max <= min) return null
                Log.i(TAG, "UAC1 Feature Unit unit=${fu.unitId} ch=$probeChannel range=[$min..$max] res=$res (1/256 dB)")
                UsbHardwareVolumeControl(connection, parsed.controlInterfaceNumber, fu, min, max, res)
            }
            UacVersion.UAC2 -> {
                val buf = ByteArray(64)
                val read = connection.controlTransfer(
                    0xA1, // Device-to-Host | Class | Interface
                    0x02, // GET_RANGE
                    wValue,
                    wIndex,
                    buf,
                    buf.size,
                    CONTROL_TIMEOUT_MS,
                )
                if (read < 8) return null
                val numSubRanges = (buf[0].toInt() and 0xFF) or ((buf[1].toInt() and 0xFF) shl 8)
                if (numSubRanges < 1) return null
                val min = leSigned16(buf, 2)
                val max = leSigned16(buf, 4)
                val res = leSigned16(buf, 6)
                if (max <= min) return null
                Log.i(TAG, "UAC2 Feature Unit unit=${fu.unitId} ch=$probeChannel range=[$min..$max] res=$res (1/256 dB)")
                UsbHardwareVolumeControl(connection, parsed.controlInterfaceNumber, fu, min, max, res)
            }
        }
    }

    private fun queryUac1Short(
        connection: UsbDeviceConnection,
        request: Int,
        wValue: Int,
        wIndex: Int,
    ): Int? {
        val buf = ByteArray(2)
        val read = connection.controlTransfer(
            0xA1, // Device-to-Host | Class | Interface
            request,
            wValue,
            wIndex,
            buf,
            buf.size,
            CONTROL_TIMEOUT_MS,
        )
        return if (read >= 2) leSigned16(buf, 0) else null
    }

    private fun leSigned16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) or (buf[offset + 1].toInt() shl 8)).toShort().toInt()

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

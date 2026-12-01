package dev.sonder.mobile.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper

internal data class MixerCandidate(
    val index: Int,
    val sampleRate: Int,
    val bitDepth: Int?,
    val isBitPerfect: Boolean,
)

internal data class AudioOutputSnapshot(
    val outputs: List<AudioOutputDevice>,
    val activeOutput: AudioOutputDevice?,
)

internal fun shouldApplyPreferredMixerAttributes(candidate: MixerCandidate?): Boolean =
    candidate?.isBitPerfect == true

/**
 * Pure selection of the best mixer attribute candidate:
 * 1. Bit-perfect matching both sampleRate and bitDepth, then sampleRate, then first bit-perfect.
 * 2. Fallback (e.g. Samsung One UI where mixerBehaviors == 0): non-bit-perfect matching
 *    (sampleRate, bitDepth), then sampleRate, then highest available rate/depth.
 */
internal fun selectPreferredMixerCandidate(
    candidates: List<MixerCandidate>,
    trackSampleRate: Int,
    trackBitDepth: Int?,
): MixerCandidate? {
    if (candidates.isEmpty()) return null
    val bitPerfect = candidates.filter { it.isBitPerfect }
    if (bitPerfect.isNotEmpty()) {
        return bitPerfect.firstOrNull {
            it.sampleRate == trackSampleRate && (trackBitDepth == null || it.bitDepth == trackBitDepth)
        } ?: bitPerfect.firstOrNull {
            it.sampleRate == trackSampleRate
        } ?: bitPerfect.first()
    }

    return candidates.firstOrNull {
        it.sampleRate == trackSampleRate && (trackBitDepth == null || it.bitDepth == trackBitDepth)
    } ?: candidates.firstOrNull {
        it.sampleRate == trackSampleRate
    } ?: candidates.maxWithOrNull(
        compareBy<MixerCandidate> { it.sampleRate }.thenBy { it.bitDepth ?: 0 },
    )
}

/**
 * Pure resolution of the active output device given discovered outputs, an explicit user
 * selection (`selectedDeviceId`), and Android's system-routed device IDs (`routedDeviceIds`).
 */
internal fun resolveActiveOutput(
    outputs: List<AudioOutputDevice>,
    selectedDeviceId: Int?,
    routedDeviceIds: Set<Int>,
): AudioOutputDevice? {
    if (outputs.isEmpty()) return null
    if (selectedDeviceId != null) {
        outputs.firstOrNull { it.id == selectedDeviceId }?.let { return it }
    }
    return outputs.firstOrNull { it.id in routedDeviceIds }
        ?: outputs.firstOrNull { it.isUsbDac }
        ?: outputs.firstOrNull { it.type == AudioOutputType.BLUETOOTH }
        ?: outputs.firstOrNull { it.type == AudioOutputType.WIRED }
        ?: outputs.firstOrNull()
}

/**
 * Discovers audio output devices, observes hot-plug/unplug via [AudioDeviceCallback],
 * identifies the active routed output, and negotiates Android 14+ (API 34+) USB DAC
 * mixer attributes with truthful fallback for vendor HALs (e.g. Samsung One UI) that
 * do not expose `MIXER_BEHAVIOR_BIT_PERFECT`.
 */
class UsbBitPerfectHelper(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var deviceCallback: AudioDeviceCallback? = null

    private val mediaAudioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    fun registerDeviceCallback(onDevicesChanged: () -> Unit) {
        val manager = audioManager ?: return
        unregisterDeviceCallback()
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                onDevicesChanged()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                onDevicesChanged()
            }
        }
        deviceCallback = callback
        manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
    }

    fun unregisterDeviceCallback() {
        val callback = deviceCallback ?: return
        audioManager?.unregisterAudioDeviceCallback(callback)
        deviceCallback = null
    }

    fun findAudioDeviceInfo(deviceId: Int?): AudioDeviceInfo? {
        if (deviceId == null) return null
        val manager = audioManager ?: return null
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == deviceId }
    }

    internal fun discoverOutputs(selectedDeviceId: Int?): AudioOutputSnapshot {
        val manager = audioManager ?: return AudioOutputSnapshot(emptyList(), null)
        val rawDevices = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val routedIds = routedDeviceIds(manager)

        val mapped = rawDevices.mapNotNull { info ->
            val type = mapDeviceType(info.type) ?: return@mapNotNull null
            val isUsb = type == AudioOutputType.USB_DAC
            val supportsBitPerfect = if (isUsb && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    manager.getSupportedMixerAttributes(info).any {
                        it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                    }
                }.getOrDefault(false)
            } else {
                false
            }
            AudioOutputDevice(
                id = info.id,
                name = formatDeviceName(info, type),
                type = type,
                isUsbDac = isUsb,
                supportsBitPerfect = supportsBitPerfect,
                supportedSampleRates = info.sampleRates.distinct().sorted(),
                supportedBitDepths = info.encodings.toList().mapNotNull(::encodingBitDepth).distinct().sorted(),
                isDefaultRouted = info.id in routedIds,
            )
        }.sortedWith(
            compareByDescending<AudioOutputDevice> { it.isUsbDac }
                .thenByDescending { it.isDefaultRouted }
                .thenBy { it.type.ordinal }
                .thenBy { it.name },
        )

        val active = resolveActiveOutput(mapped, selectedDeviceId, routedIds)
        return AudioOutputSnapshot(outputs = mapped, activeOutput = active)
    }

    fun negotiateForTrack(
        sampleRate: Int,
        bitDepth: Int?,
        selectedDeviceId: Int? = null,
    ): UsbOutputStatus {
        val manager = audioManager ?: return UsbOutputStatus()
        val snapshot = discoverOutputs(selectedDeviceId)
        val active = snapshot.activeOutput ?: return UsbOutputStatus()
        val rawInfo = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.id == active.id }
            ?: return UsbOutputStatus(
                deviceName = active.name,
                isUsbDac = active.isUsbDac,
                bitPerfectActive = false,
                deviceId = active.id,
                outputType = active.type,
                supportedSampleRates = active.supportedSampleRates,
                supportedBitDepths = active.supportedBitDepths,
            )

        if (!active.isUsbDac) {
            return UsbOutputStatus(
                deviceName = active.name,
                isUsbDac = false,
                bitPerfectActive = false,
                deviceId = active.id,
                outputType = active.type,
                supportedSampleRates = active.supportedSampleRates,
                supportedBitDepths = active.supportedBitDepths,
            )
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return UsbOutputStatus(
                deviceName = active.name,
                isUsbDac = true,
                bitPerfectActive = false,
                negotiatedSampleRate = pickBestRate(active.supportedSampleRates, sampleRate),
                negotiatedBitDepth = pickBestDepth(active.supportedBitDepths, bitDepth),
                deviceId = active.id,
                outputType = active.type,
                supportedSampleRates = active.supportedSampleRates,
                supportedBitDepths = active.supportedBitDepths,
            )
        }

        return runCatching {
            val supported = manager.getSupportedMixerAttributes(rawInfo)
            val candidates = supported.mapIndexed { index, attr ->
                MixerCandidate(
                    index = index,
                    sampleRate = attr.format.sampleRate,
                    bitDepth = encodingBitDepth(attr.format.encoding),
                    isBitPerfect = attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT,
                )
            }
            val chosen = selectPreferredMixerCandidate(candidates, sampleRate, bitDepth)
            if (chosen == null) {
                runCatching { manager.clearPreferredMixerAttributes(mediaAudioAttributes, rawInfo) }
                return@runCatching UsbOutputStatus(
                    deviceName = active.name,
                    isUsbDac = true,
                    bitPerfectActive = false,
                    negotiatedSampleRate = pickBestRate(active.supportedSampleRates, sampleRate),
                    negotiatedBitDepth = pickBestDepth(active.supportedBitDepths, bitDepth),
                    deviceId = active.id,
                    outputType = active.type,
                    supportedSampleRates = active.supportedSampleRates,
                    supportedBitDepths = active.supportedBitDepths,
                    osMixerActive = true,
                )
            }

            val preferredAttr = supported[chosen.index]
            if (!shouldApplyPreferredMixerAttributes(chosen)) {
                // Only apply setPreferredMixerAttributes when MIXER_BEHAVIOR_BIT_PERFECT is available;
                // on vendor HALs (e.g. Samsung Exynos) MIXER_BEHAVIOR_DEFAULT triggers format=0x6 prepare failures.
                runCatching { manager.clearPreferredMixerAttributes(mediaAudioAttributes, rawInfo) }
                return@runCatching UsbOutputStatus(
                    deviceName = active.name,
                    isUsbDac = true,
                    bitPerfectActive = false,
                    negotiatedSampleRate = preferredAttr.format.sampleRate,
                    negotiatedBitDepth = encodingBitDepth(preferredAttr.format.encoding),
                    deviceId = active.id,
                    outputType = active.type,
                    supportedSampleRates = active.supportedSampleRates,
                    supportedBitDepths = active.supportedBitDepths,
                    osMixerActive = true,
                )
            }

            val applied = manager.setPreferredMixerAttributes(mediaAudioAttributes, rawInfo, preferredAttr)
            val bitPerfectActive = applied && chosen.isBitPerfect
            UsbOutputStatus(
                deviceName = active.name,
                isUsbDac = true,
                bitPerfectActive = bitPerfectActive,
                negotiatedSampleRate = preferredAttr.format.sampleRate,
                negotiatedBitDepth = encodingBitDepth(preferredAttr.format.encoding),
                deviceId = active.id,
                outputType = active.type,
                supportedSampleRates = active.supportedSampleRates,
                supportedBitDepths = active.supportedBitDepths,
                osMixerActive = !bitPerfectActive,
            )
        }.getOrElse {
            UsbOutputStatus(
                deviceName = active.name,
                isUsbDac = true,
                bitPerfectActive = false,
                negotiatedSampleRate = pickBestRate(active.supportedSampleRates, sampleRate),
                negotiatedBitDepth = pickBestDepth(active.supportedBitDepths, bitDepth),
                deviceId = active.id,
                outputType = active.type,
                supportedSampleRates = active.supportedSampleRates,
                supportedBitDepths = active.supportedBitDepths,
            )
        }
    }

    private fun routedDeviceIds(manager: AudioManager): Set<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return emptySet()
        return runCatching {
            manager.getAudioDevicesForAttributes(mediaAudioAttributes).map { it.id }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun mapDeviceType(type: Int): AudioOutputType? = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioOutputType.SPEAKER
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_LINE_ANALOG,
        AudioDeviceInfo.TYPE_LINE_DIGITAL,
        -> AudioOutputType.WIRED
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_HEARING_AID,
        -> AudioOutputType.BLUETOOTH
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        -> AudioOutputType.USB_DAC
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        -> AudioOutputType.HDMI
        else -> when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    type == AudioDeviceInfo.TYPE_HDMI_EARC) ->
                if (type == AudioDeviceInfo.TYPE_HDMI_EARC) AudioOutputType.HDMI else AudioOutputType.BLUETOOTH
            else -> null
        }
    }

    private fun formatDeviceName(info: AudioDeviceInfo, type: AudioOutputType): String {
        val product = info.productName?.toString()?.trim()?.takeIf { it.isNotBlank() }
        if (product != null && type != AudioOutputType.SPEAKER) return product
        return when (type) {
            AudioOutputType.SPEAKER -> "Device Speaker"
            AudioOutputType.WIRED -> "Wired Headphones"
            AudioOutputType.BLUETOOTH -> "Bluetooth Audio"
            AudioOutputType.USB_DAC -> "USB DAC"
            AudioOutputType.HDMI -> "HDMI Audio"
            AudioOutputType.OTHER -> product ?: "Audio Output"
        }
    }

    private fun pickBestRate(rates: List<Int>, targetRate: Int): Int? =
        rates.firstOrNull { it == targetRate } ?: rates.maxOrNull()

    private fun pickBestDepth(depths: List<Int>, targetDepth: Int?): Int? {
        if (targetDepth != null && targetDepth in depths) return targetDepth
        return depths.maxOrNull()
    }

    private fun encodingBitDepth(encoding: Int): Int? = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> 16
        AudioFormat.ENCODING_PCM_FLOAT -> 32
        else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            when (encoding) {
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                AudioFormat.ENCODING_PCM_32BIT -> 32
                else -> null
            }
        } else {
            null
        }
    }
}

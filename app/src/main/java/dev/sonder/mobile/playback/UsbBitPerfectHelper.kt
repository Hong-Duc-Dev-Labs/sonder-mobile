package dev.sonder.mobile.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build

/**
 * Negotiates Android 14+ (API 34+) USB DAC bit-perfect mixer attributes when a USB DAC is
 * attached, and reports truthful output status for Signal Path display.
 */
class UsbBitPerfectHelper(context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun negotiateForTrack(sampleRate: Int, bitDepth: Int?): UsbOutputStatus {
        val manager = audioManager ?: return UsbOutputStatus()
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val usbDevice = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        } ?: return UsbOutputStatus()

        val deviceName = usbDevice.productName?.toString()?.takeIf { it.isNotBlank() } ?: "USB DAC"

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return UsbOutputStatus(
                deviceName = deviceName,
                isUsbDac = true,
                bitPerfectActive = false,
            )
        }

        return runCatching {
            val supported = manager.getSupportedMixerAttributes(usbDevice)
            val bitPerfectAttrs = supported.filter {
                it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
            }
            if (bitPerfectAttrs.isEmpty()) {
                return@runCatching UsbOutputStatus(
                    deviceName = deviceName,
                    isUsbDac = true,
                    bitPerfectActive = false,
                )
            }

            val preferred = bitPerfectAttrs.firstOrNull {
                it.format.sampleRate == sampleRate &&
                    encodingMatchesBitDepth(it.format.encoding, bitDepth)
            } ?: bitPerfectAttrs.firstOrNull {
                it.format.sampleRate == sampleRate
            } ?: bitPerfectAttrs.first()

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()

            val applied = manager.setPreferredMixerAttributes(attrs, usbDevice, preferred)
            UsbOutputStatus(
                deviceName = deviceName,
                isUsbDac = true,
                bitPerfectActive = applied,
                negotiatedSampleRate = preferred.format.sampleRate,
                negotiatedBitDepth = encodingBitDepth(preferred.format.encoding),
            )
        }.getOrElse {
            UsbOutputStatus(
                deviceName = deviceName,
                isUsbDac = true,
                bitPerfectActive = false,
            )
        }
    }

    private fun encodingMatchesBitDepth(encoding: Int, bitDepth: Int?): Boolean {
        if (bitDepth == null) return true
        return encodingBitDepth(encoding) == bitDepth
    }

    private fun encodingBitDepth(encoding: Int): Int? = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> 16
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
        AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
        else -> null
    }
}

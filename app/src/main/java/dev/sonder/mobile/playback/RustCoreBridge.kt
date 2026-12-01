package dev.sonder.mobile.playback

import uniffi.sonder_mobile_core.LocalAudioMeta
import uniffi.sonder_mobile_core.RustAudioDecoder
import uniffi.sonder_mobile_core.UsbDirectAudioSink
import uniffi.sonder_mobile_core.probeAudioFd

/**
 * Safe bridge to the Rust `sonder_mobile_core` UniFFI library.
 *
 * Returns `false` / `null` gracefully when running in JVM unit tests where native
 * `.so` libraries are not loaded.
 */
object RustCoreBridge {
    val isAvailable: Boolean by lazy {
        runCatching {
            System.loadLibrary("sonder_mobile_core")
            true
        }.getOrDefault(false)
    }

    fun probeFd(fd: Int, extHint: String): LocalAudioMeta? {
        if (!isAvailable) return null
        return runCatching { probeAudioFd(fd, extHint) }.getOrNull()
    }

    fun openDecoderFd(fd: Int, extHint: String): RustAudioDecoder? {
        if (!isAvailable) return null
        return runCatching { RustAudioDecoder.openFd(fd, extHint) }.getOrNull()
    }

    fun openDecoderPath(path: String, extHint: String): RustAudioDecoder? {
        if (!isAvailable) return null
        return runCatching { RustAudioDecoder.openPath(path, extHint) }.getOrNull()
    }

    fun openUsbDirectSink(
        fd: Int,
        endpointAddress: Int,
        maxPacketSize: Int,
        interval: Int,
        isUac2: Boolean,
        sampleRate: Int,
        channels: Int,
        subslotSize: Int,
    ): UsbDirectAudioSink? {
        if (!isAvailable) return null
        return runCatching {
            UsbDirectAudioSink.open(
                fd = fd,
                endpointAddress = endpointAddress.toUByte(),
                maxPacketSize = maxPacketSize.toUShort(),
                interval = interval.toUByte(),
                isUac2 = isUac2,
                sampleRate = sampleRate.toUInt(),
                channels = channels.toUShort(),
                subslotSize = subslotSize.toUByte(),
            )
        }.getOrNull()
    }
}

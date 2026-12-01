package dev.sonder.mobile.playback

import android.util.Log
import uniffi.sonder_mobile_core.ApoParseResult
import uniffi.sonder_mobile_core.LocalAudioMeta
import uniffi.sonder_mobile_core.ProgressiveStreamControl
import uniffi.sonder_mobile_core.RustAudioDecoder
import uniffi.sonder_mobile_core.UsbDirectAudioSink
import uniffi.sonder_mobile_core.UsbDirectPlayer
import uniffi.sonder_mobile_core.exportEqualizerApo
import uniffi.sonder_mobile_core.parseEqualizerApo
import uniffi.sonder_mobile_core.probeAudioFd

/**
 * Safe bridge to the Rust `sonder_mobile_core` UniFFI library.
 *
 * Returns `false` / `null` gracefully when running in JVM unit tests where native
 * `.so` libraries are not loaded.
 */
object RustCoreBridge {
    private const val TAG = "SonderRustBridge"

    val isAvailable: Boolean by lazy {
        runCatching {
            System.loadLibrary("sonder_mobile_core")
            true
        }.getOrDefault(false)
    }

    fun probeFd(fd: Int, extHint: String): LocalAudioMeta? {
        if (!isAvailable) return null
        return runCatching { probeAudioFd(fd, extHint) }
            .onFailure { Log.w(TAG, "probeFd failed (ext=$extHint): ${it.message}", it) }
            .getOrNull()
    }

    fun openDecoderFd(fd: Int, extHint: String): RustAudioDecoder? {
        if (!isAvailable) return null
        return runCatching { RustAudioDecoder.openFd(fd, extHint) }
            .onFailure { Log.e(TAG, "openDecoderFd failed (ext=$extHint): ${it.message}", it) }
            .getOrNull()
    }

    fun openDecoderPath(path: String, extHint: String): RustAudioDecoder? {
        if (!isAvailable) return null
        return runCatching { RustAudioDecoder.openPath(path, extHint) }
            .onFailure { Log.e(TAG, "openDecoderPath failed (ext=$extHint): ${it.message}", it) }
            .getOrNull()
    }

    fun createProgressiveControl(contentLength: Long?): ProgressiveStreamControl? {
        if (!isAvailable) return null
        return runCatching {
            ProgressiveStreamControl(contentLength?.takeIf { it >= 0L }?.toULong())
        }.getOrNull()
    }

    fun openDecoderProgressivePath(
        path: String,
        extHint: String,
        control: ProgressiveStreamControl,
    ): RustAudioDecoder? {
        if (!isAvailable) return null
        return runCatching {
            RustAudioDecoder.openProgressivePath(path, extHint, control)
        }.getOrNull()
    }

    fun startUsbDirectPlayer(
        decoder: RustAudioDecoder,
        sink: UsbDirectAudioSink,
        targetBits: Int,
        initialPaused: Boolean,
        initialVolumeLinear: Float = 1.0f,
    ): UsbDirectPlayer? {
        if (!isAvailable) return null
        return runCatching {
            UsbDirectPlayer.start(
                decoder = decoder,
                sink = sink,
                targetBits = targetBits.toUInt(),
                initialPaused = initialPaused,
                initialVolumeLinear = initialVolumeLinear,
            )
        }.getOrNull()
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

    fun parseApoPreset(text: String): Pair<Double, List<DspPeqBand>>? {
        if (!isAvailable) return null
        val res: ApoParseResult = runCatching { parseEqualizerApo(text) }.getOrNull() ?: return null
        return res.preampDb to res.bands.take(DspSettings.MAX_PEQ_BANDS).map {
            DspPeqBand(
                kind = DspBandKind.fromUniffi(it.kind),
                freqHz = it.freqHz,
                gainDb = it.gainDb,
                q = it.q,
                enabled = it.enabled,
            )
        }
    }

    fun exportApoPreset(preampDb: Double, bands: List<DspPeqBand>): String? {
        if (!isAvailable) return null
        return runCatching {
            exportEqualizerApo(preampDb, bands.map { it.toUniffi() })
        }.getOrNull()
    }
}

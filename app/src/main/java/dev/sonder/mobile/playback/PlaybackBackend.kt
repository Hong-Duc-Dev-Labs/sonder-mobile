package dev.sonder.mobile.playback

import dev.sonder.mobile.data.TrackDto
import kotlinx.coroutines.flow.StateFlow

enum class AudioOutputType {
    SPEAKER,
    WIRED,
    BLUETOOTH,
    USB_DAC,
    HDMI,
    OTHER,
}

data class AudioOutputDevice(
    val id: Int,
    val name: String,
    val type: AudioOutputType,
    val isUsbDac: Boolean = type == AudioOutputType.USB_DAC,
    val supportsBitPerfect: Boolean = false,
    val supportedSampleRates: List<Int> = emptyList(),
    val supportedBitDepths: List<Int> = emptyList(),
    val isDefaultRouted: Boolean = false,
)

data class UsbOutputStatus(
    val deviceName: String = "Device Speaker / Audio",
    val isUsbDac: Boolean = false,
    val bitPerfectActive: Boolean = false,
    val negotiatedSampleRate: Int? = null,
    val negotiatedBitDepth: Int? = null,
    val deviceId: Int? = null,
    val outputType: AudioOutputType = AudioOutputType.SPEAKER,
    val supportedSampleRates: List<Int> = emptyList(),
    val supportedBitDepths: List<Int> = emptyList(),
)

data class SignalPathStage(
    val title: String,
    val detail: String,
    val isLossless: Boolean,
)

data class SignalPathState(
    val isBitPerfect: Boolean = false,
    val isLossless: Boolean = false,
    val summary: String = "Idle",
    val stages: List<SignalPathStage> = emptyList(),
)

enum class RepeatModeSetting {
    Off,
    All,
    One,
}

data class PlaybackState(
    val queue: List<TrackDto> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: RepeatModeSetting = RepeatModeSetting.Off,
    val shuffleEnabled: Boolean = false,
    val errorMessage: String? = null,
    val signalPath: SignalPathState = SignalPathState(),
    val availableOutputs: List<AudioOutputDevice> = emptyList(),
    val selectedOutputId: Int? = null,
    val activeOutput: AudioOutputDevice? = null,
) {
    val currentTrack: TrackDto?
        get() = queue.getOrNull(currentIndex)
}

/**
 * Playback boundary. Implemented in v1 by Media3 ExoPlayer ([Media3PlaybackBackend]);
 * v2 can add a Rust/Oboe `UniFFI` backend for DSD & PEQ behind the same interface.
 */
interface PlaybackBackend {
    val state: StateFlow<PlaybackState>

    fun playQueue(
        tracks: List<TrackDto>,
        startIndex: Int,
        streamUrlOf: (Long) -> String,
        artUrlOf: (String?) -> String?,
    )

    fun play()
    fun pause()
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun next()
    fun previous()
    fun cycleRepeatMode()
    fun toggleShuffle()
    fun jumpToIndex(index: Int)
    fun removeFromQueue(index: Int)
    fun moveQueueItem(fromIndex: Int, toIndex: Int)
    fun selectAudioOutput(deviceId: Int?)
    fun stop()
    fun release()
}

/**
 * Pure computation of the truthful Signal Path for UI display and unit testing.
 */
fun computeSignalPath(
    track: TrackDto?,
    usbOutput: UsbOutputStatus,
    isLocalSource: Boolean = false,
): SignalPathState {
    if (track == null) return SignalPathState()
    if (track.isDsd) {
        return SignalPathState(
            isBitPerfect = false,
            isLossless = false,
            summary = "DSD not supported in v1",
            stages = listOf(
                SignalPathStage(
                    title = "Source",
                    detail = "${track.format.uppercase()} · ${formatRate(track.sampleRate)} (DSD)",
                    isLossless = false,
                ),
            ),
        )
    }

    val codecUpper = track.format.uppercase()
    val rateStr = formatRate(track.sampleRate)
    val depthStr = track.bitDepth?.let { "$it-bit" } ?: "PCM"
    val decodedOnServer = !isLocalSource && (
        track.format.equals("alac", ignoreCase = true) ||
            track.format.equals("aiff", ignoreCase = true)
        )

    val stages = buildList {
        add(
            SignalPathStage(
                title = "Source",
                detail = "$codecUpper · $rateStr / $depthStr · ${track.channels}ch",
                isLossless = true,
            ),
        )
        if (decodedOnServer) {
            add(
                SignalPathStage(
                    title = "Server Decode",
                    detail = "Lossless $codecUpper → PCM WAV ($rateStr / $depthStr)",
                    isLossless = true,
                ),
            )
        }
        add(
            SignalPathStage(
                title = "Transport",
                detail = if (isLocalSource) "Local Storage" else "Pinned-TLS LAN HTTPS",
                isLossless = true,
            ),
        )
        add(
            SignalPathStage(
                title = "Output",
                detail = formatOutputStageDetail(usbOutput),
                isLossless = usbOutput.bitPerfectActive,
            ),
        )
    }

    val bitPerfect = usbOutput.isUsbDac && usbOutput.bitPerfectActive
    val summary = when {
        bitPerfect -> "Bit-Perfect · $rateStr / $depthStr"
        isLocalSource -> "Lossless Local · $rateStr / $depthStr"
        else -> "Lossless Stream · $rateStr / $depthStr"
    }

    return SignalPathState(
        isBitPerfect = bitPerfect,
        isLossless = true,
        summary = summary,
        stages = stages,
    )
}

fun formatOutputStageDetail(usbOutput: UsbOutputStatus): String {
    val negotiatedSpec = buildList {
        usbOutput.negotiatedSampleRate?.let { add(formatRate(it)) }
        usbOutput.negotiatedBitDepth?.let { add("$it-bit") }
    }.joinToString(" / ")

    return when {
        usbOutput.isUsbDac && usbOutput.bitPerfectActive ->
            if (negotiatedSpec.isNotEmpty()) {
                "${usbOutput.deviceName} · USB Bit-Perfect ($negotiatedSpec)"
            } else {
                "${usbOutput.deviceName} · USB Bit-Perfect"
            }
        usbOutput.isUsbDac ->
            if (negotiatedSpec.isNotEmpty()) {
                "${usbOutput.deviceName} · USB DAC · Android OS Mixer ($negotiatedSpec)"
            } else {
                "${usbOutput.deviceName} · USB DAC · Android OS Mixer"
            }
        else ->
            "${usbOutput.deviceName} · Android OS Mixer"
    }
}

fun formatOutputCapabilities(device: AudioOutputDevice): String {
    val maxRate = device.supportedSampleRates.maxOrNull()?.let { "Up to ${formatRate(it)}" }
    val depths = device.supportedBitDepths.distinct().sorted().joinToString("/") { "$it-bit" }
        .takeIf { it.isNotEmpty() }
    val parts = buildList {
        if (device.isUsbDac) {
            add(if (device.supportsBitPerfect) "USB DAC · Bit-Perfect" else "USB DAC · OS Mixer")
        }
        maxRate?.let { add(it) }
        depths?.let { add(it) }
    }
    return parts.joinToString(" · ")
}

fun formatRate(rateHz: Int): String =
    if (rateHz >= 1000) {
        val khz = rateHz / 1000.0
        if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else "%.1f kHz".format(khz)
    } else {
        "$rateHz Hz"
    }

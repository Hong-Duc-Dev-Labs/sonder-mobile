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

enum class UsbVolumeMode {
    NONE,
    HARDWARE_UAC,
    DIGITAL_FALLBACK,
}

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
    val osMixerActive: Boolean = !bitPerfectActive,
    val isUsbDirect: Boolean = false,
    val uacLabel: String? = null,
    val usbVolumeMode: UsbVolumeMode = UsbVolumeMode.NONE,
    val usbVolumePercent: Int = 100,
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
    val usbDirectEnabled: Boolean = false,
    val usbDirectPermissionNeeded: Boolean = false,
    val usbDirectDacName: String? = null,
    val usbDirectActive: Boolean = false,
    val dspSettings: DspSettings = DspSettings(),
    val sleepTimer: SleepTimerState = SleepTimerState(),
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
    fun shuffleQueue() {}
    fun clearQueue() {}
    fun setSleepTimer(option: SleepTimerOption) {}
    fun updateTrackFavorite(trackId: Long, isFavorite: Boolean) {}
    fun selectAudioOutput(deviceId: Int?)
    fun setUsbDirectEnabled(enabled: Boolean) {}
    fun requestUsbDirectPermission() {}
    fun setDspSettings(settings: DspSettings) {}
    fun stop()
    fun release()
}

/**
 * Returns `true` when [streamUrl] points to local device storage (`content://` or `file://`).
 */
fun isLocalStreamUrl(streamUrl: String): Boolean =
    streamUrl.startsWith("content://", ignoreCase = true) ||
        streamUrl.startsWith("file://", ignoreCase = true)

/**
 * Returns `true` when [streamUrl] points to a remote HTTP/HTTPS stream (e.g. Sonder Desktop).
 */
fun isRemoteStreamUrl(streamUrl: String): Boolean =
    streamUrl.startsWith("https://", ignoreCase = true) ||
        streamUrl.startsWith("http://", ignoreCase = true)

/**
 * Pure routing check: returns `true` when [streamUrl] is a local URI or remote Desktop HTTP(S)
 * stream and [format] is handled natively by the Rust `sonder-decode` + `sonder-dsp` UniFFI backend.
 */
fun shouldUseRustBackend(
    streamUrl: String,
    format: String,
    rustAvailable: Boolean = RustCoreBridge.isAvailable,
): Boolean {
    if (!rustAvailable) return false
    if (!isLocalStreamUrl(streamUrl) && !isRemoteStreamUrl(streamUrl)) return false
    return format.trim().lowercase() in RUST_DECODED_FORMATS
}

private val RUST_DECODED_FORMATS = setOf(
    "dsf",
    "dff",
    "aiff",
    "aif",
    "aifc",
    "alac",
    "m4a",
    "flac",
    "wav",
)

/**
 * Pure computation of the truthful Signal Path for UI display and unit testing.
 */
fun computeSignalPath(
    track: TrackDto?,
    usbOutput: UsbOutputStatus,
    isLocalSource: Boolean = false,
    usingRustDecoder: Boolean = false,
    dspSettings: DspSettings = DspSettings(),
): SignalPathState {
    if (track == null) return SignalPathState()
    if (track.isDsd && !usingRustDecoder) {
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
    val depthStr = if (track.isDsd) "1-bit DSD" else track.bitDepth?.let { "$it-bit" } ?: "PCM"
    val decodedOnServer = !isLocalSource && !usingRustDecoder && (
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
        if (usingRustDecoder && track.isDsd) {
            add(
                SignalPathStage(
                    title = "Rust DSP",
                    detail = "DSD → PCM (176.4 kHz / 24-bit)",
                    isLossless = true,
                ),
            )
        } else if (usingRustDecoder) {
            add(
                SignalPathStage(
                    title = "Rust Decode",
                    detail = "sonder-decode ($codecUpper → PCM)",
                    isLossless = true,
                ),
            )
        } else if (decodedOnServer) {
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
                detail = when {
                    isLocalSource && usingRustDecoder -> "Local Storage (UniFFI)"
                    isLocalSource -> "Local Storage"
                    else -> "Pinned-TLS LAN HTTPS"
                },
                isLossless = true,
            ),
        )
        if (usingRustDecoder && dspSettings.isEffectivelyActive()) {
            if (dspSettings.isPeqActive) {
                val activeCount = dspSettings.peqBands.count { it.enabled }
                val label = dspSettings.peqPresetName?.let { "$it · " }.orEmpty()
                add(
                    SignalPathStage(
                        title = "DSP · PEQ",
                        detail = "${label}${activeCount} bands · Preamp ${"%.1f".format(dspSettings.peqPreampDb)} dB (64-bit float)",
                        isLossless = true,
                    ),
                )
            }
            if (dspSettings.isCrossfeedActive) {
                add(
                    SignalPathStage(
                        title = "DSP · Crossfeed",
                        detail = "${dspSettings.crossfeedPreset.label} (64-bit float)",
                        isLossless = true,
                    ),
                )
            }
            if (dspSettings.isReplayGainActive) {
                add(
                    SignalPathStage(
                        title = "DSP · ReplayGain",
                        detail = "${dspSettings.replayGainMode.label} mode · Preamp ${"%.1f".format(dspSettings.replayGainPreampDb)} dB",
                        isLossless = true,
                    ),
                )
            }
        }
        val digitalVolAttenuated = usbOutput.isUsbDirect &&
            usbOutput.usbVolumeMode == UsbVolumeMode.DIGITAL_FALLBACK &&
            usbOutput.usbVolumePercent < 100

        if (usbOutput.isUsbDirect && usbOutput.usbVolumeMode == UsbVolumeMode.HARDWARE_UAC) {
            add(
                SignalPathStage(
                    title = "USB Volume",
                    detail = "Hardware DAC UAC (${usbOutput.usbVolumePercent}% · Bit-Exact)",
                    isLossless = true,
                ),
            )
        } else if (digitalVolAttenuated) {
            add(
                SignalPathStage(
                    title = "USB Volume",
                    detail = "Digital Attenuation (${usbOutput.usbVolumePercent}% · 32-bit float ramp)",
                    isLossless = false,
                ),
            )
        }

        add(
            SignalPathStage(
                title = "Output",
                detail = formatOutputStageDetail(usbOutput),
                isLossless = usbOutput.bitPerfectActive && !digitalVolAttenuated,
            ),
        )
    }

    val dspActive = usingRustDecoder && dspSettings.isEffectivelyActive()
    val digitalVolAttenuated = usbOutput.isUsbDirect &&
        usbOutput.usbVolumeMode == UsbVolumeMode.DIGITAL_FALLBACK &&
        usbOutput.usbVolumePercent < 100
    val bitPerfect = usbOutput.isUsbDac && usbOutput.bitPerfectActive && !dspActive && !digitalVolAttenuated
    val uacTag = usbOutput.uacLabel?.takeIf { it.isNotBlank() } ?: "UAC"
    val summary = when {
        track.isDsd && bitPerfect && usbOutput.isUsbDirect ->
            "Bit-Perfect · USB Host Direct ($uacTag) · DSD → 176.4 kHz / 24-bit"
        track.isDsd && bitPerfect -> "Bit-Perfect · DSD → 176.4 kHz / 24-bit"
        track.isDsd && dspActive -> "Enhanced DSD → PCM · 176.4 kHz / 24-bit"
        track.isDsd -> "Lossless DSD → PCM · 176.4 kHz / 24-bit"
        bitPerfect && usbOutput.isUsbDirect -> {
            val outRateStr = usbOutput.negotiatedSampleRate?.let(::formatRate) ?: rateStr
            val outDepthStr = usbOutput.negotiatedBitDepth?.let { "$it-bit" } ?: depthStr
            "Bit-Perfect · USB Host Direct ($uacTag) · $outRateStr / $outDepthStr"
        }
        bitPerfect -> "Bit-Perfect · $rateStr / $depthStr"
        dspActive && usbOutput.isUsbDirect -> {
            val outRateStr = usbOutput.negotiatedSampleRate?.let(::formatRate) ?: rateStr
            val outDepthStr = usbOutput.negotiatedBitDepth?.let { "$it-bit" } ?: depthStr
            "Enhanced · USB Host Direct ($uacTag) · $outRateStr / $outDepthStr"
        }
        dspActive -> "Enhanced DSP · $rateStr / $depthStr"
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
        usbOutput.isUsbDac && usbOutput.bitPerfectActive && usbOutput.isUsbDirect -> {
            val uacTag = usbOutput.uacLabel?.takeIf { it.isNotBlank() } ?: "UAC"
            if (negotiatedSpec.isNotEmpty()) {
                "${usbOutput.deviceName} · USB Host Direct ($uacTag · $negotiatedSpec)"
            } else {
                "${usbOutput.deviceName} · USB Host Direct ($uacTag)"
            }
        }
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

/**
 * Shuffles [queue] while keeping the track at [currentIndex] at index 0.
 */
fun shuffleQueueKeepingCurrent(
    queue: List<TrackDto>,
    currentIndex: Int,
    random: kotlin.random.Random = kotlin.random.Random.Default,
): List<TrackDto> {
    if (queue.size <= 1 || currentIndex !in queue.indices) return queue
    val current = queue[currentIndex]
    val rest = queue.filterIndexed { idx, _ -> idx != currentIndex }.shuffled(random)
    return listOf(current) + rest
}

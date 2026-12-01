package dev.sonder.mobile.playback

/**
 * USB Audio Class specification version detected from interface protocol.
 */
enum class UacVersion {
    UAC1,
    UAC2,
}

/**
 * Isochronous endpoint synchronization type (`bmAttributes` bits 3..2).
 */
enum class UsbIsoSyncType {
    NONE,
    ASYNC,
    ADAPTIVE,
    SYNC,
}

data class UacEndpointInfo(
    val address: Int,
    val maxPacketSize: Int,
    val interval: Int,
    val bmAttributes: Int,
    val syncType: UsbIsoSyncType,
    val supportsSampleRateControl: Boolean = false,
)

data class UacAltSetting(
    val interfaceNumber: Int,
    val alternateSetting: Int,
    val uacVersion: UacVersion,
    val channels: Int,
    val subslotSize: Int,
    val bitResolution: Int,
    val isPcm: Boolean,
    val supportedSampleRates: List<Int>,
    val continuousMinRate: Int? = null,
    val continuousMaxRate: Int? = null,
    val terminalLinkId: Int? = null,
    val clockSourceId: Int? = null,
    val endpoint: UacEndpointInfo,
) {
    fun supportsSampleRate(rate: Int): Boolean {
        if (uacVersion == UacVersion.UAC2) return true // UAC2 rates come from Clock Source
        if (continuousMinRate != null && continuousMaxRate != null) {
            return rate in continuousMinRate..continuousMaxRate
        }
        return supportedSampleRates.isEmpty() || rate in supportedSampleRates
    }
}

data class UacFeatureUnitInfo(
    val unitId: Int,
    val sourceId: Int,
    val uacVersion: UacVersion,
    val masterSupportsVolume: Boolean,
    val channelsSupportingVolume: List<Int>,
) {
    val supportsVolume: Boolean
        get() = masterSupportsVolume || channelsSupportingVolume.isNotEmpty()
}

data class UacParsedDevice(
    val uacVersion: UacVersion,
    val controlInterfaceNumber: Int,
    val clockSourceIds: List<Int>,
    val terminalToClockSource: Map<Int, Int>,
    val streamingAltSettings: List<UacAltSetting>,
    val featureUnits: List<UacFeatureUnitInfo> = emptyList(),
    val preferredVolumeUnitId: Int? = null,
) {
    fun selectVolumeFeatureUnit(): UacFeatureUnitInfo? {
        val candidates = featureUnits.filter { it.supportsVolume }
        if (candidates.isEmpty()) return null
        return preferredVolumeUnitId?.let { id -> candidates.firstOrNull { it.unitId == id } }
            ?: candidates.first()
    }
}

/**
 * Pure Kotlin parser for raw USB configuration descriptors (`UsbDeviceConnection.rawDescriptors`)
 * supporting UAC1 (`bInterfaceProtocol = 0x00`) and UAC2 (`bInterfaceProtocol = 0x20`).
 */
object UacDescriptorParser {
    private const val USB_DT_INTERFACE = 0x04
    private const val USB_DT_ENDPOINT = 0x05
    private const val USB_DT_CS_INTERFACE = 0x24
    private const val USB_DT_CS_ENDPOINT = 0x25

    private const val USB_CLASS_AUDIO = 0x01
    private const val USB_SUBCLASS_AUDIOCONTROL = 0x01
    private const val USB_SUBCLASS_AUDIOSTREAMING = 0x02
    private const val UAC2_PROTOCOL = 0x20

    // AudioControl CS_INTERFACE subtypes
    private const val AC_INPUT_TERMINAL = 0x02
    private const val AC_OUTPUT_TERMINAL = 0x03
    private const val AC_FEATURE_UNIT = 0x06
    private const val AC_CLOCK_SOURCE = 0x0A
    private const val AC_CLOCK_SELECTOR = 0x0B

    private const val TERMINAL_USB_STREAMING = 0x0101
    const val FU_VOLUME_CONTROL = 0x02

    // AudioStreaming CS_INTERFACE subtypes
    private const val AS_GENERAL = 0x01
    private const val AS_FORMAT_TYPE = 0x02
    private const val FORMAT_TYPE_I = 0x01

    // CS_ENDPOINT subtype
    private const val EP_GENERAL = 0x01

    fun parse(rawDescriptors: ByteArray): UacParsedDevice? {
        if (rawDescriptors.size < 4) return null

        var controlInterfaceNumber: Int? = null
        var controlVersion = UacVersion.UAC1
        val clockSourceIds = mutableListOf<Int>()
        val clockSelectorFirstSource = mutableMapOf<Int, Int>()
        val terminalToClockSource = mutableMapOf<Int, Int>()
        val featureUnits = mutableListOf<UacFeatureUnitInfo>()
        val outputTerminalSources = mutableSetOf<Int>()
        val altSettings = mutableListOf<UacAltSetting>()

        // Current interface context
        var currentClass = 0
        var currentSubClass = 0
        var currentProtocol = 0
        var currentIfNumber = -1
        var currentAltSetting = 0

        // Pending AudioStreaming alt-setting fields
        var pendingTerminalLink: Int? = null
        var pendingIsPcm = false
        var pendingChannels = 0
        var pendingSubslotSize = 0
        var pendingBitResolution = 0
        var pendingDiscreteRates = emptyList<Int>()
        var pendingMinRate: Int? = null
        var pendingMaxRate: Int? = null
        var pendingEndpoint: UacEndpointInfo? = null

        fun flushPendingAltSetting() {
            val ep = pendingEndpoint
            if (currentClass == USB_CLASS_AUDIO &&
                currentSubClass == USB_SUBCLASS_AUDIOSTREAMING &&
                currentAltSetting > 0 &&
                ep != null &&
                pendingSubslotSize in 2..4 &&
                pendingChannels > 0
            ) {
                val ver = if (currentProtocol == UAC2_PROTOCOL) UacVersion.UAC2 else UacVersion.UAC1
                val rawClockEntity = pendingTerminalLink?.let { terminalToClockSource[it] }
                val resolvedClockId = when {
                    rawClockEntity == null -> clockSourceIds.firstOrNull()
                    rawClockEntity in clockSourceIds -> rawClockEntity
                    rawClockEntity in clockSelectorFirstSource -> {
                        val selTarget = clockSelectorFirstSource[rawClockEntity]
                        if (selTarget != null && selTarget in clockSourceIds) selTarget else clockSourceIds.firstOrNull()
                    }
                    else -> clockSourceIds.firstOrNull()
                }
                altSettings += UacAltSetting(
                    interfaceNumber = currentIfNumber,
                    alternateSetting = currentAltSetting,
                    uacVersion = ver,
                    channels = pendingChannels,
                    subslotSize = pendingSubslotSize,
                    bitResolution = pendingBitResolution.takeIf { it > 0 } ?: (pendingSubslotSize * 8),
                    isPcm = pendingIsPcm,
                    supportedSampleRates = pendingDiscreteRates,
                    continuousMinRate = pendingMinRate,
                    continuousMaxRate = pendingMaxRate,
                    terminalLinkId = pendingTerminalLink,
                    clockSourceId = if (ver == UacVersion.UAC2) resolvedClockId else null,
                    endpoint = ep,
                )
            }
            pendingTerminalLink = null
            pendingIsPcm = false
            pendingChannels = 0
            pendingSubslotSize = 0
            pendingBitResolution = 0
            pendingDiscreteRates = emptyList()
            pendingMinRate = null
            pendingMaxRate = null
            pendingEndpoint = null
        }

        var offset = 0
        while (offset + 1 < rawDescriptors.size) {
            val length = u8(rawDescriptors, offset)
            if (length < 2 || offset + length > rawDescriptors.size) break
            val type = u8(rawDescriptors, offset + 1)

            when (type) {
                USB_DT_INTERFACE -> if (length >= 9) {
                    flushPendingAltSetting()
                    currentIfNumber = u8(rawDescriptors, offset + 2)
                    currentAltSetting = u8(rawDescriptors, offset + 3)
                    currentClass = u8(rawDescriptors, offset + 5)
                    currentSubClass = u8(rawDescriptors, offset + 6)
                    currentProtocol = u8(rawDescriptors, offset + 7)
                    if (currentClass == USB_CLASS_AUDIO && currentSubClass == USB_SUBCLASS_AUDIOCONTROL) {
                        if (controlInterfaceNumber == null) {
                            controlInterfaceNumber = currentIfNumber
                            controlVersion = if (currentProtocol == UAC2_PROTOCOL) UacVersion.UAC2 else UacVersion.UAC1
                        }
                    }
                }

                USB_DT_CS_INTERFACE -> if (currentClass == USB_CLASS_AUDIO && length >= 3) {
                    val subtype = u8(rawDescriptors, offset + 2)
                    val isUac2 = currentProtocol == UAC2_PROTOCOL
                    when (currentSubClass) {
                        USB_SUBCLASS_AUDIOCONTROL -> when (subtype) {
                            AC_CLOCK_SOURCE -> if (isUac2 && length >= 8) {
                                val clockId = u8(rawDescriptors, offset + 3)
                                if (clockId !in clockSourceIds) {
                                    clockSourceIds += clockId
                                }
                            }
                            AC_INPUT_TERMINAL -> if (isUac2 && length >= 8) {
                                val termId = u8(rawDescriptors, offset + 3)
                                val clockSourceId = u8(rawDescriptors, offset + 7)
                                terminalToClockSource[termId] = clockSourceId
                            }
                            AC_OUTPUT_TERMINAL -> if (length >= 9) {
                                val terminalType = u16Le(rawDescriptors, offset + 4)
                                val sourceId = u8(rawDescriptors, offset + 7)
                                if (terminalType != TERMINAL_USB_STREAMING) {
                                    outputTerminalSources += sourceId
                                }
                            }
                            AC_FEATURE_UNIT -> {
                                val ver = if (isUac2) UacVersion.UAC2 else UacVersion.UAC1
                                if (isUac2 && length >= 10) {
                                    val unitId = u8(rawDescriptors, offset + 3)
                                    val sourceId = u8(rawDescriptors, offset + 4)
                                    val numControls = (length - 6) / 4
                                    var masterVol = false
                                    val chVol = mutableListOf<Int>()
                                    for (ch in 0 until numControls) {
                                        val ctrl = u32Le(rawDescriptors, offset + 5 + ch * 4)
                                        // UAC2 Volume Control bits 3..2: 0b11 = host programmable (0b10/0b11 writable)
                                        val hasVol = (ctrl and 0x08L) != 0L
                                        if (hasVol) {
                                            if (ch == 0) masterVol = true else chVol += ch
                                        }
                                    }
                                    featureUnits += UacFeatureUnitInfo(
                                        unitId = unitId,
                                        sourceId = sourceId,
                                        uacVersion = ver,
                                        masterSupportsVolume = masterVol,
                                        channelsSupportingVolume = chVol,
                                    )
                                } else if (!isUac2 && length >= 7) {
                                    val unitId = u8(rawDescriptors, offset + 3)
                                    val sourceId = u8(rawDescriptors, offset + 4)
                                    val controlSize = u8(rawDescriptors, offset + 5)
                                    if (controlSize in 1..4 && length >= 7 + controlSize) {
                                        val numControls = (length - 7) / controlSize
                                        var masterVol = false
                                        val chVol = mutableListOf<Int>()
                                        for (ch in 0 until numControls) {
                                            var ctrl = 0L
                                            for (b in 0 until controlSize) {
                                                ctrl = ctrl or (u8(rawDescriptors, offset + 6 + ch * controlSize + b).toLong() shl (b * 8))
                                            }
                                            if ((ctrl and FU_VOLUME_CONTROL.toLong()) != 0L) {
                                                if (ch == 0) masterVol = true else chVol += ch
                                            }
                                        }
                                        featureUnits += UacFeatureUnitInfo(
                                            unitId = unitId,
                                            sourceId = sourceId,
                                            uacVersion = ver,
                                            masterSupportsVolume = masterVol,
                                            channelsSupportingVolume = chVol,
                                        )
                                    }
                                }
                            }
                            AC_CLOCK_SELECTOR -> if (isUac2 && length >= 7) {
                                val selectorId = u8(rawDescriptors, offset + 3)
                                val nrInPins = u8(rawDescriptors, offset + 4)
                                if (nrInPins > 0 && length >= 6) {
                                    clockSelectorFirstSource[selectorId] = u8(rawDescriptors, offset + 5)
                                }
                            }
                        }

                        USB_SUBCLASS_AUDIOSTREAMING -> when (subtype) {
                            AS_GENERAL -> {
                                if (isUac2 && length >= 11) {
                                    pendingTerminalLink = u8(rawDescriptors, offset + 3)
                                    val formatType = u8(rawDescriptors, offset + 5)
                                    val bmFormats = u32Le(rawDescriptors, offset + 6)
                                    pendingIsPcm = formatType == FORMAT_TYPE_I && (bmFormats and 0x01L) != 0L
                                    pendingChannels = u8(rawDescriptors, offset + 10)
                                } else if (!isUac2 && length >= 7) {
                                    pendingTerminalLink = u8(rawDescriptors, offset + 3)
                                    val wFormatTag = u16Le(rawDescriptors, offset + 5)
                                    pendingIsPcm = wFormatTag == 0x0001
                                }
                            }

                            AS_FORMAT_TYPE -> if (length >= 6) {
                                val formatType = u8(rawDescriptors, offset + 3)
                                if (formatType == FORMAT_TYPE_I) {
                                    if (isUac2) {
                                        pendingSubslotSize = u8(rawDescriptors, offset + 4)
                                        pendingBitResolution = u8(rawDescriptors, offset + 5)
                                    } else if (length >= 8) {
                                        pendingChannels = u8(rawDescriptors, offset + 4)
                                        pendingSubslotSize = u8(rawDescriptors, offset + 5)
                                        pendingBitResolution = u8(rawDescriptors, offset + 6)
                                        val freqType = u8(rawDescriptors, offset + 7)
                                        if (freqType == 0 && length >= 14) {
                                            pendingMinRate = u24Le(rawDescriptors, offset + 8)
                                            pendingMaxRate = u24Le(rawDescriptors, offset + 11)
                                        } else if (freqType > 0) {
                                            val rates = ArrayList<Int>(freqType)
                                            for (i in 0 until freqType) {
                                                val pos = offset + 8 + i * 3
                                                if (pos + 2 < offset + length) {
                                                    rates += u24Le(rawDescriptors, pos)
                                                }
                                            }
                                            pendingDiscreteRates = rates
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                USB_DT_ENDPOINT -> if (
                    currentClass == USB_CLASS_AUDIO &&
                    currentSubClass == USB_SUBCLASS_AUDIOSTREAMING &&
                    length >= 7
                ) {
                    val addr = u8(rawDescriptors, offset + 2)
                    val bmAttr = u8(rawDescriptors, offset + 3)
                    val isOut = (addr and 0x80) == 0
                    val isIso = (bmAttr and 0x03) == 0x01
                    val usageType = (bmAttr ushr 4) and 0x03
                    // Data or implicit-feedback data OUT isochronous endpoint
                    if (isOut && isIso && usageType != 1) {
                        val rawMaxPkt = u16Le(rawDescriptors, offset + 4)
                        val baseMaxPkt = rawMaxPkt and 0x07FF
                        val txPerMicroframe = 1 + ((rawMaxPkt ushr 11) and 0x03)
                        val effectiveMaxPkt = baseMaxPkt * txPerMicroframe
                        val interval = u8(rawDescriptors, offset + 6).coerceAtLeast(1)
                        val syncType = when ((bmAttr ushr 2) and 0x03) {
                            1 -> UsbIsoSyncType.ASYNC
                            2 -> UsbIsoSyncType.ADAPTIVE
                            3 -> UsbIsoSyncType.SYNC
                            else -> UsbIsoSyncType.NONE
                        }
                        pendingEndpoint = UacEndpointInfo(
                            address = addr,
                            maxPacketSize = effectiveMaxPkt,
                            interval = interval,
                            bmAttributes = bmAttr,
                            syncType = syncType,
                        )
                    }
                }

                USB_DT_CS_ENDPOINT -> if (
                    currentClass == USB_CLASS_AUDIO &&
                    currentSubClass == USB_SUBCLASS_AUDIOSTREAMING &&
                    length >= 4
                ) {
                    val subtype = u8(rawDescriptors, offset + 2)
                    if (subtype == EP_GENERAL) {
                        val bmAttr = u8(rawDescriptors, offset + 3)
                        val ep = pendingEndpoint
                        if (ep != null) {
                            pendingEndpoint = ep.copy(supportsSampleRateControl = (bmAttr and 0x01) != 0)
                        }
                    }
                }
            }

            offset += length
        }
        flushPendingAltSetting()

        val ctrlIf = controlInterfaceNumber ?: return null
        if (altSettings.isEmpty()) return null

        val overallVersion = if (altSettings.any { it.uacVersion == UacVersion.UAC2 }) {
            UacVersion.UAC2
        } else {
            controlVersion
        }
        val preferredVolumeUnitId = featureUnits
            .firstOrNull { it.supportsVolume && it.unitId in outputTerminalSources }
            ?.unitId
            ?: featureUnits.firstOrNull { it.supportsVolume }?.unitId

        return UacParsedDevice(
            uacVersion = overallVersion,
            controlInterfaceNumber = ctrlIf,
            clockSourceIds = clockSourceIds,
            terminalToClockSource = terminalToClockSource,
            streamingAltSettings = altSettings,
            featureUnits = featureUnits,
            preferredVolumeUnitId = preferredVolumeUnitId,
        )
    }

    /**
     * Selects the best PCM streaming alt-setting for the requested [sampleRate], [bitDepth], and [channels].
     */
    fun selectBestAltSetting(
        device: UacParsedDevice,
        sampleRate: Int,
        bitDepth: Int,
        channels: Int,
    ): UacAltSetting? {
        val pcmCandidates = device.streamingAltSettings.filter { it.isPcm }
        if (pcmCandidates.isEmpty()) return null

        val channelMatched = pcmCandidates.filter { it.channels == channels }
            .ifEmpty { pcmCandidates }

        val rateMatched = channelMatched.filter { it.supportsSampleRate(sampleRate) }
            .ifEmpty { channelMatched }

        // Prefer exact bit-depth match, then higher bit-depth (no truncation), then highest available
        return rateMatched.sortedWith(
            compareByDescending<UacAltSetting> { it.bitResolution == bitDepth }
                .thenByDescending { it.bitResolution >= bitDepth }
                .thenBy { if (it.bitResolution >= bitDepth) it.bitResolution else -it.bitResolution }
                .thenByDescending { it.subslotSize }
                .thenByDescending { it.uacVersion == UacVersion.UAC2 },
        ).firstOrNull()
    }

    private fun u8(data: ByteArray, index: Int): Int = data[index].toInt() and 0xFF

    private fun u16Le(data: ByteArray, index: Int): Int =
        u8(data, index) or (u8(data, index + 1) shl 8)

    private fun u24Le(data: ByteArray, index: Int): Int =
        u8(data, index) or (u8(data, index + 1) shl 8) or (u8(data, index + 2) shl 16)

    private fun u32Le(data: ByteArray, index: Int): Long =
        u8(data, index).toLong() or
            (u8(data, index + 1).toLong() shl 8) or
            (u8(data, index + 2).toLong() shl 16) or
            (u8(data, index + 3).toLong() shl 24)
}

/**
 * Logarithmic perceptual volume mapping for UAC Feature Unit (`1/256 dB`) and
 * digital linear gain fallback (`0.0f..1.0f`).
 */
object UacVolumeMath {
    private const val MIN_DB = -80.0

    fun volumeToLinearGain(volume: Float): Float {
        val v = volume.coerceIn(0.0f, 1.0f)
        if (v <= 0.0f) return 0.0f
        if (v >= 1.0f) return 1.0f
        return v * v
    }

    fun volumeToDb(volume: Float): Double {
        val v = volume.coerceIn(0.0f, 1.0f)
        if (v <= 0.0f) return MIN_DB
        if (v >= 1.0f) return 0.0
        return (40.0 * kotlin.math.log10(v.toDouble())).coerceAtLeast(MIN_DB)
    }

    /**
     * Maps normalized [volume] (`0.0f..1.0f`) to a UAC `1/256 dB` value quantized to [resDb256]
     * within `[minDb256, maxDb256]`, capping 100% at `0 dB` when the DAC supports positive gain.
     */
    fun volumeToUacDb256(
        volume: Float,
        minDb256: Int,
        maxDb256: Int,
        resDb256: Int,
    ): Int {
        val effectiveMax = if (maxDb256 > 0 && minDb256 <= 0) 0 else maxDb256
        val v = volume.coerceIn(0.0f, 1.0f)
        if (v <= 0.0f) return minDb256
        if (v >= 1.0f) return effectiveMax

        val rawDb256 = kotlin.math.round(volumeToDb(v) * 256.0).toInt()
        val clamped = rawDb256.coerceIn(minDb256, effectiveMax)
        if (resDb256 <= 1) return clamped

        val steps = (clamped - minDb256) / resDb256
        return (minDb256 + steps * resDb256).coerceIn(minDb256, effectiveMax)
    }
}

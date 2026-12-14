package dev.sonder.mobile.dac

import dev.sonder.mobile.playback.DspBandKind
import dev.sonder.mobile.playback.DspPeqBand

/**
 * Vendor DSP families supported by Sonder's advanced USB DAC control layer.
 *
 * Only HID/EP0 families that are fully documented by Sonder's own wire-format
 * implementations are listed. Bluetooth-only families (FiiO GAIA, Bluetrum,
 * Moondrop RCSP, Qualcomm GAIA) and serial-only bridges are intentionally absent:
 * they require transports SonderMobile's USB Host Direct path does not own.
 */
enum class DacProtocolFamily(val displayName: String) {
    CB("CB / TTGK DSP"),
    KT02H20("KTMicro KT02H20"),
    KT0231H("KTMicro KT0231H"),
    CX31993("Conexant CX31993"),
    GM55("GM55 DSP"),
}

/** Channel-balance register encoding used by CB-family bridges. */
enum class DacBalanceEncoding {
    WALKPLAY_BE_MAP,
    Q8_8_LE_AT_5,
}

/** Biquad topologies shared by the supported hardware DSP engines. */
enum class DacFilterType(
    val label: String,
    val cbCode: Int,
    val ktCode: Int,
    val gm55Code: Int,
) {
    PEAK("Peak", cbCode = 2, ktCode = 0, gm55Code = 0),
    LOW_SHELF("Low Shelf", cbCode = 1, ktCode = 3, gm55Code = 1),
    HIGH_SHELF("High Shelf", cbCode = 3, ktCode = 4, gm55Code = 2),
    LOW_PASS("Low Pass", cbCode = 4, ktCode = 1, gm55Code = 0),
    HIGH_PASS("High Pass", cbCode = 5, ktCode = 2, gm55Code = 0),
    ;

    companion object {
        fun fromCbCode(code: Int): DacFilterType = entries.firstOrNull { it.cbCode == code } ?: PEAK

        fun fromKtCode(code: Int): DacFilterType = entries.firstOrNull { it.ktCode == code } ?: PEAK

        fun fromGm55Code(code: Int): DacFilterType = entries.firstOrNull { it.gm55Code == code } ?: PEAK

        /**
         * Maps Sonder's software PEQ topology onto the hardware engines. Band-pass and notch
         * have no hardware equivalent on these chips, so they degrade to a peaking band.
         */
        fun fromDspKind(kind: DspBandKind): DacFilterType = when (kind) {
            DspBandKind.Peak -> PEAK
            DspBandKind.LowShelf -> LOW_SHELF
            DspBandKind.HighShelf -> HIGH_SHELF
            DspBandKind.LowPass -> LOW_PASS
            DspBandKind.HighPass -> HIGH_PASS
            DspBandKind.BandPass, DspBandKind.Notch -> PEAK
        }
    }
}

/** A hardware biquad band as stored on the DAC. */
data class DacEqBand(
    val index: Int,
    val frequencyHz: Int,
    val gainDb: Double,
    val q: Double,
    val filterType: DacFilterType = DacFilterType.PEAK,
    val enabled: Boolean = true,
) {
    fun clamped(frequencyRange: IntRange = 20..20_000, gainRange: ClosedFloatingPointRange<Double> = -12.0..12.0): DacEqBand =
        copy(
            frequencyHz = frequencyHz.coerceIn(frequencyRange),
            gainDb = gainDb.coerceIn(gainRange),
            q = q.coerceIn(0.25, 16.0),
        )
}

/** Named enum-ish option exposed by a driver (DAC filter, gain level, LED mode, ...). */
data class DacNamedOption(val id: Int, val label: String)

/**
 * A hardware device family entry. [vendorId]/[productId] match the USB descriptor directly;
 * [nameAliases] covers dongles that share a generic VID/PID bridge and only expose a product name.
 */
data class DacProfile(
    val id: String,
    val brand: String,
    val model: String,
    val vendorId: Int,
    val productId: Int? = null,
    val nameAliases: List<String> = emptyList(),
    val family: DacProtocolFamily,
    val schemeNo: String? = null,
    val bandCount: Int = 8,
    val sampleRate: Int = 96_000,
    val minGainDb: Double = -12.0,
    val maxGainDb: Double = 12.0,
    val reportId: Int = 0x4B,
    val supportsDacFilter: Boolean = false,
    val compensate2X: Boolean? = null,
    val balanceEncoding: DacBalanceEncoding = DacBalanceEncoding.WALKPLAY_BE_MAP,
    val source: String = "catalog",
) {
    val displayName: String
        get() = if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model"

    /** CB stage/profile registers (DAC filter, gain level, amp class) only exist on these schemes. */
    val supportsCbStageControls: Boolean
        get() = family == DacProtocolFamily.CB && (
            supportsDacFilter ||
                schemeNo == "11" ||
                schemeNo == "16" ||
                schemeNo == "18" ||
                schemeNo == SCHEME_TANCHJIM_SPACE2
            )

    /** Tanchjim TTGK bridges encode signed gain as a single byte and need a post-commit write. */
    val isTanchjimTtgk: Boolean
        get() = schemeNo == SCHEME_TANCHJIM_STARGATE2 || schemeNo == SCHEME_TANCHJIM_SPACE2

    val isTanchjimSpace2: Boolean
        get() = schemeNo == SCHEME_TANCHJIM_SPACE2

    companion object {
        const val SCHEME_TANCHJIM_STARGATE2 = "tanchjim_stargate2"
        const val SCHEME_TANCHJIM_SPACE2 = "tanchjim_space2"
    }
}

/**
 * Controls a DAC exposes. Toggling capabilities never writes to the device; drivers derive
 * these from the matched profile and the last device state (post-probe).
 */
data class DacCapabilities(
    val maxBands: Int,
    val minGainDb: Double = -12.0,
    val maxGainDb: Double = 12.0,
    val minQ: Double = 0.25,
    val maxQ: Double = 16.0,
    val sampleRate: Int = 96_000,
    val supportedFilters: List<DacFilterType> = listOf(
        DacFilterType.PEAK,
        DacFilterType.LOW_SHELF,
        DacFilterType.HIGH_SHELF,
    ),
    val hasGlobalGain: Boolean = true,
    val globalGainRange: ClosedFloatingPointRange<Double> = -12.0..12.0,
    val hasDacFilter: Boolean = false,
    val dacFilterOptions: List<DacNamedOption> = emptyList(),
    val hasWorkMode: Boolean = false,
    val workModeOptions: List<DacNamedOption> = emptyList(),
    val hasOutputMode: Boolean = false,
    val outputModeOptions: List<DacNamedOption> = emptyList(),
    val hasVolume: Boolean = false,
    val maxVolume: Int = 100,
    val hasChannelBalance: Boolean = false,
    val channelBalanceMax: Int = 12,
    val hasLedControl: Boolean = false,
    val ledOptions: List<DacNamedOption> = emptyList(),
    val isReadable: Boolean = true,
    val supportsFlashSave: Boolean = true,
) {
    /** Controls this DAC does not implement; the screen maps them to localized labels. */
    fun unsupportedFeatures(): List<DacUnsupportedFeature> = buildList {
        if (!hasDacFilter) add(DacUnsupportedFeature.DacFilter)
        if (!hasWorkMode) add(DacUnsupportedFeature.GainLevel)
        if (!hasOutputMode) add(DacUnsupportedFeature.AmpClass)
        if (!hasVolume) add(DacUnsupportedFeature.Volume)
        if (!hasChannelBalance) add(DacUnsupportedFeature.ChannelBalance)
        if (!hasLedControl) add(DacUnsupportedFeature.LedMode)
    }
}

enum class DacUnsupportedFeature {
    DacFilter,
    GainLevel,
    AmpClass,
    Volume,
    ChannelBalance,
    LedMode,
}

/** Last-known state of a DAC's on-board configuration. */
data class DacDeviceState(
    val firmwareVersion: String? = null,
    val bands: List<DacEqBand> = emptyList(),
    val globalGainDb: Double = 0.0,
    val dacFilterIndex: Int = 1,
    val workModeIndex: Int = 0,
    val outputModeIndex: Int = 0,
    val volume: Int = 0,
    val maxVolume: Int = 100,
    val channelBalance: Int = 0,
    val ledMode: Int = 0,
    val hardwareVolumeAvailable: Boolean = false,
    val ledAvailable: Boolean = false,
    val diagnosticNote: String? = null,
)

/** USB-level facts about the attached device, independent of protocol support. */
data class DacUsbDeviceDescriptor(
    val deviceKey: String,
    val vendorId: Int,
    val productId: Int,
    val productName: String?,
    val manufacturerName: String?,
    val hasHidInterface: Boolean,
    val hasAudioInterface: Boolean,
) {
    val displayName: String
        get() = productName?.trim()?.takeIf { it.isNotEmpty() }
            ?: manufacturerName?.trim()?.takeIf { it.isNotEmpty() }
            ?: "USB DAC ${vendorId.toString(16).padStart(4, '0')}:${productId.toString(16).padStart(4, '0')}"
}

/** Flattens bands onto the DAC's band slots, keeping untouched slots flat. */
fun flatDacBands(count: Int): List<DacEqBand> {
    if (count <= 0) return emptyList()
    val step = if (count <= 1) 0.0 else 1.0 / (count - 1)
    return List(count) { index ->
        val t = index * step
        val freq = (20.0 * Math.pow(1000.0, t)).toInt().coerceIn(20, 20_000)
        DacEqBand(index = index, frequencyHz = freq, gainDb = 0.0, q = 1.0)
    }
}

/**
 * Maps Sonder's software PEQ onto hardware band slots. Extra software bands are dropped;
 * missing slots stay flat. Used by the "Copy Sonder PEQ" action in the DAC screen.
 */
fun dspBandsToDacBands(dspBands: List<DspPeqBand>, slotCount: Int): List<DacEqBand> {
    val flat = flatDacBands(slotCount)
    return flat.mapIndexed { index, slot ->
        val source = dspBands.getOrNull(index) ?: return@mapIndexed slot
        slot.copy(
            frequencyHz = source.freqHz.toInt().coerceIn(20, 20_000),
            gainDb = source.gainDb.coerceIn(-24.0, 24.0),
            q = source.q.coerceIn(0.1, 20.0),
            filterType = DacFilterType.fromDspKind(source.kind),
            enabled = source.enabled,
        )
    }
}

package dev.sonder.mobile.dac

import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * Conexant CX31993 9-band DSP (Report ID 0x01, 62-byte reports, 24-bit shifted coefficients).
 * The chip exposes no readable state, so the screen starts from the persisted/flat snapshot
 * and only offers write actions.
 */
class Cx31993DacDriver : DacDriver {
    override val family: DacProtocolFamily = DacProtocolFamily.CX31993
    override val displayName: String = "CX31993 9-band DSP (0x01)"

    override fun capabilities(profile: DacProfile, state: DacDeviceState?): DacCapabilities = DacCapabilities(
        maxBands = profile.bandCount.coerceIn(1, 9),
        minGainDb = -12.0,
        maxGainDb = 12.0,
        sampleRate = 48_000,
        supportedFilters = listOf(
            DacFilterType.PEAK,
            DacFilterType.LOW_SHELF,
            DacFilterType.HIGH_SHELF,
        ),
        hasGlobalGain = false,
        hasDacFilter = false,
        hasVolume = false,
        hasChannelBalance = false,
        hasLedControl = false,
        isReadable = false,
        supportsFlashSave = true,
    )

    override suspend fun readState(transport: DacTransport, profile: DacProfile): DacDeviceState = DacDeviceState(
        bands = flatDacBands(profile.bandCount.coerceIn(1, 9)),
        diagnosticNote = "Write-only DSP (no state read-back)",
    )

    override suspend fun writeBand(
        transport: DacTransport,
        profile: DacProfile,
        band: DacEqBand,
        globalGainDb: Double,
    ): Boolean = transport.send(buildBandPacket(band))

    override suspend fun writeBands(
        transport: DacTransport,
        profile: DacProfile,
        bands: List<DacEqBand>,
        globalGainDb: Double,
    ): Boolean {
        for (band in bands.take(profile.bandCount.coerceIn(1, 9))) {
            if (!writeBand(transport, profile, band, globalGainDb)) return false
            delay(10)
        }
        return true
    }

    override suspend fun saveToFlash(transport: DacTransport, profile: DacProfile): Boolean =
        transport.send(buildSavePacket())

    override suspend fun resetEq(transport: DacTransport, profile: DacProfile): Boolean =
        writeBands(transport, profile, flatDacBands(profile.bandCount.coerceIn(1, 9)), 0.0)

    internal fun buildBandPacket(band: DacEqBand, sampleRate: Int = 48_000): ByteArray {
        val coefficients = DacBiquad.compute(band, sampleRate)
        val quantized = DacBiquad.quantizeCx31993(coefficients)
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = 0x00
        DacBytePack.u16Le(packet, 2, 9)
        DacBytePack.u16Le(packet, 4, COMMAND_ID)
        DacBytePack.i32Le(packet, 6, MAGIC)
        DacBytePack.i32Le(packet, 10, OP_SET_COEFFICIENTS)
        packet[14] = SAMPLE_RATE_INDEX_48K.toByte()
        packet[15] = (band.index + 1).coerceIn(1, 9).toByte()
        packet[16] = (quantized.gainShift + 2).toByte()
        DacBytePack.i24Le(packet, 17, quantized.b0)
        DacBytePack.i24Le(packet, 20, quantized.b1)
        DacBytePack.i24Le(packet, 23, quantized.b2)
        DacBytePack.i24Le(packet, 26, quantized.negA1)
        DacBytePack.i24Le(packet, 29, quantized.negA2)
        return packet
    }

    internal fun buildSavePacket(): ByteArray {
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = 0x00
        DacBytePack.u16Le(packet, 2, 2)
        DacBytePack.u16Le(packet, 4, COMMAND_ID)
        DacBytePack.i32Le(packet, 6, MAGIC)
        DacBytePack.i32Le(packet, 10, OP_SAVE)
        return packet
    }

    companion object {
        const val REPORT_ID = 0x01
        const val PACKET_SIZE = 62

        private const val COMMAND_ID = 0x40
        private const val MAGIC = 0x8E4A0000.toInt()
        private const val OP_SET_COEFFICIENTS = 2
        private const val OP_SAVE = 3
        private const val SAMPLE_RATE_INDEX_48K = 4
    }
}

/**
 * GM55 10-band gaming DAC DSP (Report ID 0x02, 30-byte reports, Q5.27 coefficients).
 * Like CX31993 it has no read-back path; controls are write-only.
 */
class Gm55DacDriver : DacDriver {
    override val family: DacProtocolFamily = DacProtocolFamily.GM55
    override val displayName: String = "GM55 10-band DSP (0x02)"

    override fun capabilities(profile: DacProfile, state: DacDeviceState?): DacCapabilities = DacCapabilities(
        maxBands = 10,
        minGainDb = -12.0,
        maxGainDb = 12.0,
        sampleRate = 48_000,
        supportedFilters = listOf(
            DacFilterType.PEAK,
            DacFilterType.LOW_SHELF,
            DacFilterType.HIGH_SHELF,
        ),
        hasGlobalGain = false,
        hasDacFilter = false,
        hasVolume = false,
        hasChannelBalance = false,
        hasLedControl = false,
        isReadable = false,
        supportsFlashSave = true,
    )

    override suspend fun readState(transport: DacTransport, profile: DacProfile): DacDeviceState = DacDeviceState(
        bands = flatDacBands(10),
        diagnosticNote = "Write-only DSP (no state read-back)",
    )

    override suspend fun writeBand(
        transport: DacTransport,
        profile: DacProfile,
        band: DacEqBand,
        globalGainDb: Double,
    ): Boolean = transport.send(buildBandPacket(band))

    override suspend fun writeBands(
        transport: DacTransport,
        profile: DacProfile,
        bands: List<DacEqBand>,
        globalGainDb: Double,
    ): Boolean {
        for (band in bands.take(10)) {
            if (!writeBand(transport, profile, band, globalGainDb)) return false
            delay(8)
        }
        return true
    }

    override suspend fun saveToFlash(transport: DacTransport, profile: DacProfile): Boolean {
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = COMMAND_SAVE
        return transport.send(packet)
    }

    override suspend fun resetEq(transport: DacTransport, profile: DacProfile): Boolean =
        writeBands(transport, profile, flatDacBands(10), 0.0)

    internal fun buildBandPacket(band: DacEqBand): ByteArray {
        val coefficients = DacBiquad.compute(band, 48_000)
        val q27 = DacBiquad.quantizeQ5_27(coefficients)
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = COMMAND_WRITE_BAND
        packet[2] = band.index.coerceIn(0, 9).toByte()
        packet[3] = band.filterType.gm55Code.toByte()
        DacBytePack.u16Le(packet, 4, band.frequencyHz.coerceIn(10, 24_000))
        DacBytePack.u16Le(packet, 6, (band.q * 1000.0).roundToInt().coerceIn(250, 16_000))
        // Bypass coefficients for a disabled band must be paired with flat gain metadata.
        DacBytePack.u16Le(packet, 8, if (band.enabled) (band.gainDb * 100.0).roundToInt() else 0)
        var offset = 10
        for (coefficient in q27) {
            DacBytePack.i32Le(packet, offset, coefficient)
            offset += 4
        }
        return packet
    }

    companion object {
        const val REPORT_ID = 0x02
        const val PACKET_SIZE = 30

        private const val COMMAND_WRITE_BAND: Byte = 11
        private const val COMMAND_SAVE: Byte = 12
    }
}

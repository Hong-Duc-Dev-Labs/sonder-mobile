package dev.sonder.mobile.dac

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * KTMicro 5-band (KT02H20) and 6-band (KT0231H) HID DSP driver (Report ID 0x4B, 11-byte reports).
 *
 * Register-oriented: each band uses two registers (gain/frequency, then Q/topology) and the
 * driver refreshes RAM after the batch. Microphone gain and mono-mic modes are not exposed.
 */
class KtDacDriver(private val isSixBand: Boolean = false) : DacDriver {

    override val family: DacProtocolFamily =
        if (isSixBand) DacProtocolFamily.KT0231H else DacProtocolFamily.KT02H20

    override val displayName: String =
        if (isSixBand) "KT0231H 6-band DSP (0x4B)" else "KT02H20 5-band DSP (0x4B)"

    private val bandCount = if (isSixBand) 6 else 5

    override fun capabilities(profile: DacProfile, state: DacDeviceState?): DacCapabilities = DacCapabilities(
        maxBands = bandCount,
        minGainDb = -12.0,
        maxGainDb = 12.0,
        minQ = 0.25,
        maxQ = 16.0,
        sampleRate = 48_000,
        supportedFilters = listOf(
            DacFilterType.PEAK,
            DacFilterType.LOW_SHELF,
            DacFilterType.HIGH_SHELF,
            DacFilterType.LOW_PASS,
            DacFilterType.HIGH_PASS,
        ),
        hasGlobalGain = true,
        globalGainRange = -18.0..3.0,
        hasDacFilter = false,
        hasVolume = false,
        hasChannelBalance = false,
        hasLedControl = false,
        isReadable = true,
        supportsFlashSave = true,
    )

    override suspend fun readState(transport: DacTransport, profile: DacProfile): DacDeviceState {
        transport.drainInput()
        val sixBand = isSixBandProfile(profile)
        val presetReply = readRegister(transport, if (sixBand) REG_PRESET_KT0231H else REG_PRESET_KT02H20)
        val presetId = presetReply?.getOrNull(7)?.toInt()?.and(0xFF) ?: 0

        val gainReply = readRegister(
            transport,
            if (sixBand) REG_KT0231H_DAC_GAIN else REG_KT02H20_DAC_PGA,
        )
        val globalGainDb = if (gainReply != null && gainReply.size >= 9) {
            val raw = DacBytePack.getI16Le(gainReply, 7)
            if (sixBand) {
                (-raw / 10.0).coerceIn(-18.0, 3.0)
            } else {
                CHIP_DAC_DB.getOrNull(raw.coerceIn(1, CHIP_DAC_DB.lastIndex)) ?: 0.0
            }
        } else {
            0.0
        }

        val baseRegister = if (sixBand) BASE_REGISTER_KT0231H else BASE_REGISTER_KT02H20
        val compensate2X = usesCompensate2X(profile)
        val fallbackBands = flatDacBands(bandCount)
        val bands = fallbackBands.mapIndexed { index, fallback ->
            val gainReplyBand = readRegister(transport, baseRegister + index * 2)
            val shapeReply = readRegister(transport, baseRegister + index * 2 + 1)
            if (gainReplyBand != null && gainReplyBand.size >= 11 &&
                shapeReply != null && shapeReply.size >= 11
            ) {
                val gainRaw = DacBytePack.getI16Le(gainReplyBand, 7)
                val rawFrequency = DacBytePack.getU16Le(gainReplyBand, 9)
                val frequency = if (compensate2X) rawFrequency * 2 else rawFrequency
                val qRaw = DacBytePack.getU16Le(shapeReply, 7)
                val typeCode = shapeReply[9].toInt() and 0x07
                if (frequency in 10..24_000 && qRaw > 0) {
                    fallback.copy(
                        frequencyHz = frequency,
                        gainDb = (gainRaw / 10.0).coerceIn(-12.0, 12.0),
                        q = (qRaw / 1000.0).coerceIn(0.25, 16.0),
                        filterType = DacFilterType.fromKtCode(typeCode),
                    )
                } else {
                    fallback
                }
            } else {
                fallback
            }
        }

        return DacDeviceState(
            bands = bands,
            globalGainDb = globalGainDb,
            diagnosticNote = "Preset slot $presetId · ${bandCount}-band register EQ",
        )
    }

    override suspend fun writeBand(
        transport: DacTransport,
        profile: DacProfile,
        band: DacEqBand,
        globalGainDb: Double,
    ): Boolean {
        val sixBand = isSixBandProfile(profile)
        val baseRegister = if (sixBand) BASE_REGISTER_KT0231H else BASE_REGISTER_KT02H20
        val register = baseRegister + band.index.coerceIn(0, bandCount - 1) * 2
        val gainRaw = (band.gainDb * 10.0).roundToInt()
        val frequencyRaw = if (usesCompensate2X(profile)) band.frequencyHz / 2 else band.frequencyHz
        if (sendWriteRegister(transport, buildWriteRegister(register, gainRaw, frequencyRaw)) == null) {
            return false
        }
        val qRaw = (band.q * 1000.0).roundToInt().coerceIn(250, 16_000)
        val shapeWord = (band.filterType.ktCode and 0x07) or 0x08
        return sendWriteRegister(transport, buildWriteRegister(register + 1, qRaw, shapeWord)) != null
    }

    override suspend fun writeBands(
        transport: DacTransport,
        profile: DacProfile,
        bands: List<DacEqBand>,
        globalGainDb: Double,
    ): Boolean {
        if (!setGlobalGain(transport, profile, globalGainDb)) return false
        delay(8)
        for (band in bands.take(bandCount)) {
            if (!writeBand(transport, profile, band, globalGainDb)) return false
            delay(8)
        }
        if (!refreshEqRam(transport, profile)) return false
        val sixBand = isSixBandProfile(profile)
        val presetRegister = if (sixBand) REG_PRESET_KT0231H else REG_PRESET_KT02H20
        sendWriteRegister(transport, buildWriteRegister(presetRegister, 0, 0))
        return true
    }

    override suspend fun resetEq(transport: DacTransport, profile: DacProfile): Boolean {
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[5] = 'C'.code.toByte()
        return sendWriteRegister(transport, packet, timeoutMs = 600) != null
    }

    override suspend fun saveToFlash(transport: DacTransport, profile: DacProfile): Boolean {
        refreshEqRam(transport, profile)
        delay(20)
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[5] = 'S'.code.toByte()
        return sendWriteRegister(transport, packet, timeoutMs = 600) != null
    }

    override suspend fun setGlobalGain(transport: DacTransport, profile: DacProfile, gainDb: Double): Boolean {
        val sixBand = isSixBandProfile(profile)
        val register = if (sixBand) REG_KT0231H_DAC_GAIN else REG_KT02H20_DAC_PGA
        val value = if (sixBand) {
            (-gainDb * 10.0).roundToInt()
        } else {
            dacGainIndex(gainDb)
        }
        return sendWriteRegister(transport, buildWriteRegister(register, value, 0)) != null
    }

    private suspend fun refreshEqRam(transport: DacTransport, profile: DacProfile): Boolean {
        val register = if (isSixBandProfile(profile)) REFRESH_REG_KT0231H else REFRESH_REG_KT02H20
        return sendWriteRegister(transport, buildWriteRegister(register, 1, 0)) != null
    }

    private suspend fun readRegister(transport: DacTransport, register: Int): ByteArray? {
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = (register and 0xFF).toByte()
        packet[5] = 'R'.code.toByte()
        return transport.transceive(packet, expectedSize = REPLY_SIZE, timeoutMs = 450)
    }

    private suspend fun sendWriteRegister(
        transport: DacTransport,
        packet: ByteArray,
        timeoutMs: Int = 450,
    ): ByteArray? = transport.transceive(packet, expectedSize = REPLY_SIZE, timeoutMs = timeoutMs)

    internal fun buildWriteRegister(register: Int, low16: Int, high16: Int): ByteArray {
        val packet = ByteArray(PACKET_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = (register and 0xFF).toByte()
        packet[5] = 'W'.code.toByte()
        DacBytePack.u16Le(packet, 7, low16)
        DacBytePack.u16Le(packet, 9, high16)
        return packet
    }

    private fun isSixBandProfile(profile: DacProfile): Boolean =
        profile.schemeNo == "19" || profile.schemeNo == "23" || isSixBand

    private fun usesCompensate2X(profile: DacProfile): Boolean =
        profile.compensate2X ?: !isSixBandProfile(profile)

    private fun dacGainIndex(db: Double): Int {
        var bestIndex = 13
        var bestDiff = Double.MAX_VALUE
        for (i in 1 until CHIP_DAC_DB.size) {
            val diff = abs(CHIP_DAC_DB[i] - db)
            if (diff < bestDiff) {
                bestDiff = diff
                bestIndex = i
            }
        }
        return bestIndex
    }

    companion object {
        const val REPORT_ID = 0x4B
        private const val PACKET_SIZE = 11
        private const val REPLY_SIZE = 20

        private const val REG_PRESET_KT02H20 = 2
        private const val REG_PRESET_KT0231H = 22
        private const val REFRESH_REG_KT02H20 = 36
        private const val REFRESH_REG_KT0231H = 52
        private const val BASE_REGISTER_KT02H20 = 38
        private const val BASE_REGISTER_KT0231H = 53
        private const val REG_KT02H20_DAC_PGA = 59
        private const val REG_KT0231H_DAC_GAIN = 87

        private val CHIP_DAC_DB = doubleArrayOf(
            -99.0, -18.0, -16.5, -15.0, -13.5, -12.0, -10.5, -9.0,
            -7.5, -6.0, -4.5, -3.0, -1.5, 0.0, 1.5, 3.0,
        )
    }
}

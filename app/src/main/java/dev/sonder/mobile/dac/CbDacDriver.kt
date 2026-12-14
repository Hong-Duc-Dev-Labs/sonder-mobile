package dev.sonder.mobile.dac

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * CB / TTGK / WalkPlay vendor DSP driver (Report ID 0x4B, 64-byte HID reports).
 *
 * Writes biquads as five signed Q2.30 words plus per-band metadata, and reads the
 * firmware revision, PEQ slots, global gain, reconstruction filter, gain level,
 * amp class, channel balance and (on stage-register models) hardware volume and LED mode.
 *
 * Not implemented on purpose: NiceHCK fixed preset banks, 3D/surround, DRE, channel swap
 * and PEQ pre-gain probes. They need per-scheme tables this port does not ship.
 */
class CbDacDriver : DacDriver {
    override val family: DacProtocolFamily = DacProtocolFamily.CB
    override val displayName: String = "CB / TTGK DSP (0x4B)"

    override fun capabilities(profile: DacProfile, state: DacDeviceState?): DacCapabilities {
        val maxVolume = if (profile.brand.equals("TANCHJIM", ignoreCase = true)) 60 else 100
        val stage = profile.supportsCbStageControls
        return DacCapabilities(
            maxBands = profile.bandCount.coerceIn(1, 15),
            minGainDb = profile.minGainDb,
            maxGainDb = profile.maxGainDb,
            minQ = 0.25,
            maxQ = 16.0,
            sampleRate = profile.sampleRate,
            supportedFilters = listOf(
                DacFilterType.PEAK,
                DacFilterType.LOW_SHELF,
                DacFilterType.HIGH_SHELF,
                DacFilterType.LOW_PASS,
                DacFilterType.HIGH_PASS,
            ),
            hasGlobalGain = true,
            globalGainRange = profile.minGainDb..profile.maxGainDb,
            hasDacFilter = stage,
            dacFilterOptions = if (stage) DAC_FILTER_OPTIONS else emptyList(),
            hasWorkMode = stage,
            workModeOptions = if (stage) WORK_MODE_OPTIONS else emptyList(),
            hasOutputMode = stage,
            outputModeOptions = if (stage) OUTPUT_MODE_OPTIONS else emptyList(),
            hasVolume = profile.isTanchjimSpace2 || state?.hardwareVolumeAvailable == true,
            maxVolume = maxVolume,
            hasChannelBalance = true,
            channelBalanceMax = 12,
            hasLedControl = state?.ledAvailable == true,
            ledOptions = if (state?.ledAvailable == true) LED_OPTIONS else emptyList(),
            isReadable = true,
            supportsFlashSave = true,
        )
    }

    override suspend fun readState(transport: DacTransport, profile: DacProfile): DacDeviceState {
        transport.drainInput()

        // A dongle that matched a CB VID/name but runs different firmware answers nothing.
        // Fail on the first probe so the screen reports "protocol unreadable" instead of
        // waiting out ~17 timeouts and then showing fabricated flat state.
        val firmwareReply = query(transport, CMD_FW_VERSION, 0)
        if (!isValidReply(firmwareReply, CMD_FW_VERSION, 0)) {
            throw DacProtocolException("CB: firmware probe got no reply from ${profile.displayName}")
        }
        var validReplies = 1
        val firmware = parseFirmware(firmwareReply)

        val gainReply = query(transport, CMD_DAC_OFFSET, if (profile.isTanchjimTtgk) 2 else 1)
            .takeIf { isValidReply(it, CMD_DAC_OFFSET, 1) || isValidReply(it, CMD_DAC_OFFSET, 2) }
            .also { if (it != null) validReplies++ }
        val globalGainDb = gainReply?.let { buffer ->
            when {
                profile.isTanchjimTtgk && buffer.size >= 6 -> buffer[5].toInt().toDouble()
                buffer.size >= 6 -> DacBytePack.getI16Le(buffer, 4) / 256.0
                else -> 0.0
            }
        }?.coerceIn(-12.0, 12.0) ?: 0.0

        val filterIndex = query(transport, CMD_DAC_FILTER, 1)
            .takeIf { isValidReply(it, CMD_DAC_FILTER, 1) }
            .also { if (it != null) validReplies++ }
            ?.getOrNull(4)?.toInt()?.and(0xFF)
            ?.takeIf { it in 1..5 }
            ?: 1
        val workMode = query(transport, CMD_WORK_MODE, 1)
            .takeIf { isValidReply(it, CMD_WORK_MODE, 1) }
            .also { if (it != null) validReplies++ }
            ?.getOrNull(4)?.toInt()?.and(0xFF)?.coerceIn(0, 1)
            ?: 0
        val outputMode = query(transport, CMD_OUTPUT_MODE, 1)
            .takeIf { isValidReply(it, CMD_OUTPUT_MODE, 1) }
            .also { if (it != null) validReplies++ }
            ?.getOrNull(4)?.toInt()?.and(0xFF)?.coerceIn(0, 1)
            ?: 0

        val balanceQueryLength = if (profile.balanceEncoding == DacBalanceEncoding.Q8_8_LE_AT_5) 2 else 4
        val leftBalance = query(transport, CMD_CHANNEL_BALANCE, balanceQueryLength, byteArrayOf(0, 0))
            .takeIf { isValidReply(it, CMD_CHANNEL_BALANCE, balanceQueryLength) }
            .also { if (it != null) validReplies++ }
        val rightBalance = query(transport, CMD_CHANNEL_BALANCE, balanceQueryLength, byteArrayOf(1, 0))
            .takeIf { isValidReply(it, CMD_CHANNEL_BALANCE, balanceQueryLength) }
            .also { if (it != null) validReplies++ }
        val channelBalance = parseBalance(profile, leftBalance, rightBalance)

        val flat = flatDacBands(profile.bandCount)
        val bands = flat.mapIndexed { index, fallback ->
            val reply = query(transport, CMD_EQ_DATA, 0, byteArrayOf(0, index.toByte()))
                .takeIf { isValidReply(it, CMD_EQ_DATA, 24) && it != null && it.size > 36 }
                .also { if (it != null) validReplies++ }
            if (reply != null) {
                val frequency = DacBytePack.getU16Le(reply, 28)
                val qRaw = DacBytePack.getU16Le(reply, 30)
                val gainRaw = DacBytePack.getI16Le(reply, 32)
                if (frequency in 10..24_000 && qRaw > 0) {
                    fallback.copy(
                        frequencyHz = frequency,
                        gainDb = (gainRaw / 256.0).coerceIn(profile.minGainDb, profile.maxGainDb),
                        q = (qRaw / 256.0).coerceIn(0.25, 16.0),
                        filterType = DacFilterType.fromCbCode(reply[34].toInt() and 0xFF),
                    )
                } else {
                    fallback
                }
            } else {
                fallback
            }
        }

        var hardwareVolumeAvailable = profile.isTanchjimSpace2
        var volume = 0
        var ledAvailable = false
        var ledMode = 0
        var chipInfo: String? = null

        val chipReply = query(transport, CMD_CHIP_ID, 0)
        if (isValidReply(chipReply, CMD_CHIP_ID, minLength = 2)) {
            validReplies++
            val length = (chipReply!![3].toInt() and 0xFF).coerceIn(1, 8)
            if (4 + length <= chipReply.size) {
                chipInfo = "Chip " + (4 until 4 + length).joinToString("") { "%02X".format(chipReply[it]) }
            }
        }

        if (profile.isTanchjimSpace2 || profile.supportsCbStageControls) {
            val volumeReply = query(transport, CMD_HW_VOLUME, 1)
            if (isValidReply(volumeReply, CMD_HW_VOLUME, minLength = 1)) {
                validReplies++
                val value = volumeReply!![4].toInt() and 0xFF
                if (value in 0..100) {
                    hardwareVolumeAvailable = true
                    volume = value
                }
            }
            if (!profile.isTanchjimTtgk) {
                val ledReply = query(transport, CMD_DAC_LED, 1)
                if (isValidReply(ledReply, CMD_DAC_LED, minLength = 1)) {
                    validReplies++
                    val value = ledReply!![4].toInt() and 0xFF
                    if (value in 0..2) {
                        ledAvailable = true
                        ledMode = value
                    }
                }
            }
        }
        if (profile.isTanchjimSpace2) {
            hardwareVolumeAvailable = true
        }

        if (validReplies < 2) {
            throw DacProtocolException(
                "CB: ${profile.displayName} answered only the firmware probe ($validReplies reply)",
            )
        }

        val maxVolume = if (profile.brand.equals("TANCHJIM", ignoreCase = true)) 60 else 100
        return DacDeviceState(
            firmwareVersion = firmware,
            bands = bands,
            globalGainDb = globalGainDb,
            dacFilterIndex = filterIndex,
            workModeIndex = workMode,
            outputModeIndex = outputMode,
            volume = volume.coerceIn(0, maxVolume),
            maxVolume = maxVolume,
            channelBalance = channelBalance,
            ledMode = ledMode,
            hardwareVolumeAvailable = hardwareVolumeAvailable,
            ledAvailable = ledAvailable,
            diagnosticNote = chipInfo,
        )
    }

    override suspend fun writeBand(
        transport: DacTransport,
        profile: DacProfile,
        band: DacEqBand,
        globalGainDb: Double,
    ): Boolean {
        val sampleRate = profile.sampleRate.takeIf { it > 0 } ?: 96_000
        val coefficients = DacBiquad.computeForCbQ2_30(band, sampleRate)
        val q230 = DacBiquad.quantizeCbQ2_30(coefficients)

        val packet = ByteArray(REPORT_SIZE)
        packet[0] = REPORT_ID.toByte()
        packet[1] = 0x01
        packet[2] = CMD_EQ_DATA.toByte()
        packet[3] = 24
        packet[4] = 0x00
        packet[5] = (band.index and 0xFF).toByte()
        var offset = 8
        for (coefficient in q230) {
            DacBytePack.i32Le(packet, offset, coefficient)
            offset += 4
        }
        DacBytePack.u16Le(packet, 28, band.frequencyHz.coerceIn(10, 24_000))
        DacBytePack.u16Le(packet, 30, (band.q * 256.0).roundToInt().coerceIn(25, 16 * 256))
        // Disabled bands send bypass coefficients; their metadata must read back as flat gain,
        // otherwise a reconnect shows a bypassed band as an active 0 dB filter with old gain.
        DacBytePack.u16Le(packet, 32, if (band.enabled) (band.gainDb * 256.0).roundToInt() else 0)
        packet[34] = band.filterType.cbCode.toByte()
        packet[35] = (globalGainDb.roundToInt() and 0xFF).toByte()
        packet[36] = 0
        return transport.send(packet)
    }

    override suspend fun writeBands(
        transport: DacTransport,
        profile: DacProfile,
        bands: List<DacEqBand>,
        globalGainDb: Double,
    ): Boolean {
        if (!setGlobalGain(transport, profile, globalGainDb)) return false
        delay(50)
        for (band in bands.take(profile.bandCount)) {
            if (!writeBand(transport, profile, band, globalGainDb)) return false
            delay(50)
        }
        val refreshed = refreshEqRam(transport, profile)
        delay(50)
        return refreshed
    }

    override suspend fun resetEq(transport: DacTransport, profile: DacProfile): Boolean =
        transport.send(DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_RESET_EQ, 0x01, 0x04))

    override suspend fun saveToFlash(transport: DacTransport, profile: DacProfile): Boolean {
        if (!refreshEqRam(transport, profile)) return false
        delay(120)
        val saved = transport.send(DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_SAVE_FLASH, 0x00))
        if (saved && profile.isTanchjimSpace2) {
            delay(40)
            return transport.send(DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_POST_COMMIT, 0x00))
        }
        delay(80)
        return saved
    }

    override suspend fun setGlobalGain(transport: DacTransport, profile: DacProfile, gainDb: Double): Boolean {
        if (profile.isTanchjimTtgk) {
            val signedByte = gainDb.roundToInt().coerceIn(-12, 12) and 0xFF
            return transport.send(
                DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_DAC_OFFSET, 0x02, 0x00, signedByte),
            )
        }
        val packet = DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_DAC_OFFSET, 0x02)
        DacBytePack.u16Le(packet, 4, (gainDb.coerceIn(-12.0, 12.0) * 256.0).roundToInt())
        return transport.send(packet)
    }

    override suspend fun setDacFilter(transport: DacTransport, profile: DacProfile, filterIndex: Int): Boolean {
        if (!profile.supportsCbStageControls) return false
        return transport.send(
            DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_DAC_FILTER, 0x01, filterIndex.coerceIn(1, 5)),
        )
    }

    override suspend fun setWorkMode(transport: DacTransport, profile: DacProfile, modeIndex: Int): Boolean {
        if (!profile.supportsCbStageControls) return false
        return transport.send(
            DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_WORK_MODE, 0x01, modeIndex.coerceIn(0, 1)),
        )
    }

    override suspend fun setOutputMode(transport: DacTransport, profile: DacProfile, modeIndex: Int): Boolean {
        if (!profile.supportsCbStageControls) return false
        return transport.send(
            DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_OUTPUT_MODE, 0x01, modeIndex.coerceIn(0, 1)),
        )
    }

    override suspend fun setChannelBalance(transport: DacTransport, profile: DacProfile, balance: Int): Boolean {
        val clamped = balance.coerceIn(-12, 12)
        val leftSlider = if (clamped > 0) -clamped else 0
        val rightSlider = if (clamped < 0) clamped else 0
        val leftPacket: ByteArray
        val rightPacket: ByteArray
        if (profile.balanceEncoding == DacBalanceEncoding.Q8_8_LE_AT_5) {
            leftPacket = DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_CHANNEL_BALANCE, 0x04, 0x00)
            DacBytePack.u16Le(leftPacket, 5, leftSlider * 256)
            rightPacket = DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_CHANNEL_BALANCE, 0x04, 0x01)
            DacBytePack.u16Le(rightPacket, 5, rightSlider * 256)
        } else {
            leftPacket = DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_CHANNEL_BALANCE, 0x04, 0x00, 0x00)
            DacBytePack.u16Be(leftPacket, 6, deviceValueFromSlider(leftSlider))
            rightPacket = DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_CHANNEL_BALANCE, 0x04, 0x01, 0x00)
            DacBytePack.u16Be(rightPacket, 6, deviceValueFromSlider(rightSlider))
        }
        val leftOk = transport.send(leftPacket)
        delay(15)
        val rightOk = transport.send(rightPacket)
        return leftOk && rightOk
    }

    override suspend fun setVolume(transport: DacTransport, profile: DacProfile, volume: Int): Boolean {
        val maxVolume = if (profile.brand.equals("TANCHJIM", ignoreCase = true)) 60 else 100
        val ok = transport.send(
            DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_HW_VOLUME, 0x01, volume.coerceIn(0, maxVolume)),
        )
        if (ok && profile.isTanchjimSpace2) {
            delay(20)
            return transport.send(DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_POST_COMMIT, 0x00))
        }
        return ok
    }

    override suspend fun setLedMode(transport: DacTransport, profile: DacProfile, mode: Int): Boolean =
        transport.send(
            DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x01, CMD_DAC_LED, 0x01, mode.coerceIn(0, 2)),
        )

    private suspend fun refreshEqRam(transport: DacTransport, profile: DacProfile): Boolean =
        transport.send(
            DacBytePack.fixed(
                REPORT_SIZE,
                REPORT_ID,
                0x01,
                CMD_REFRESH_EQ,
                0x04,
                0x00,
                0x00,
                0xFF,
                0xFF,
            ),
        )

    private suspend fun query(
        transport: DacTransport,
        command: Int,
        length: Int,
        extra: ByteArray = byteArrayOf(),
    ): ByteArray? {
        val request = DacBytePack.fixed(REPORT_SIZE, REPORT_ID, 0x80, command, length)
        for (i in extra.indices) {
            if (4 + i < request.size) request[4 + i] = extra[i]
        }
        return transport.transceive(request, expectedSize = REPORT_SIZE, timeoutMs = 450)
    }

    private fun parseFirmware(reply: ByteArray?): String? {
        if (reply == null) return null
        val length = (reply.getOrNull(3)?.toInt() ?: 0) and 0xFF
        if (length !in 1..20 || 4 + length > reply.size) return null
        return reply.copyOfRange(4, 4 + length)
            .takeWhile { it != 0.toByte() }
            .toByteArray()
            .decodeToString()
            .trim()
            .ifEmpty { null }
    }

    private fun isValidReply(reply: ByteArray?, command: Int, minLength: Int): Boolean {
        if (reply == null || reply.size < 5) return false
        return (reply[0].toInt() and 0xFF) == REPORT_ID &&
            (reply[1].toInt() and 0xFF) == 0x80 &&
            (reply[2].toInt() and 0xFF) == command &&
            (reply[3].toInt() and 0xFF) >= minLength
    }

    private fun parseBalance(profile: DacProfile, leftReply: ByteArray?, rightReply: ByteArray?): Int {
        if (leftReply == null || rightReply == null) return 0
        if (profile.balanceEncoding == DacBalanceEncoding.Q8_8_LE_AT_5) {
            val leftDb = decodeQ8_8(leftReply)
            val rightDb = decodeQ8_8(rightReply)
            return if (leftDb < 0) abs(leftDb) else if (rightDb < 0) -abs(rightDb) else 0
        }
        val left = sliderFromDevice(DacBytePack.getU16Be(leftReply, 6))
        val right = sliderFromDevice(DacBytePack.getU16Be(rightReply, 6))
        return if (left < 0) abs(left) else if (right < 0) -abs(right) else 0
    }

    private fun decodeQ8_8(buffer: ByteArray): Int {
        if (buffer.size < 7) return 0
        val raw = if (buffer.size >= 8 && buffer[5] == 0.toByte() && buffer[6] == 0.toByte() &&
            buffer[7] != 0.toByte()
        ) {
            DacBytePack.getI16Le(buffer, 6)
        } else {
            DacBytePack.getI16Le(buffer, 5)
        }
        return (raw / 256.0).roundToInt()
    }

    companion object {
        const val REPORT_ID = 0x4B
        const val REPORT_SIZE = 64

        private const val CMD_SAVE_FLASH = 0x01
        private const val CMD_DAC_OFFSET = 0x03
        private const val CMD_POST_COMMIT = 0x04
        private const val CMD_RESET_EQ = 0x05
        private const val CMD_EQ_DATA = 0x09
        private const val CMD_REFRESH_EQ = 0x0A
        private const val CMD_FW_VERSION = 0x0C
        private const val CMD_CHIP_ID = 0x0E
        private const val CMD_DAC_FILTER = 0x11
        private const val CMD_CHANNEL_BALANCE = 0x16
        private const val CMD_DAC_LED = 0x18
        private const val CMD_WORK_MODE = 0x19
        private const val CMD_OUTPUT_MODE = 0x1D
        private const val CMD_HW_VOLUME = 0x85

        val DAC_FILTER_OPTIONS: List<DacNamedOption> = listOf(
            DacNamedOption(1, "FAST-LL · Steep, low latency"),
            DacNamedOption(2, "FAST-PC · Steep, phase compensated"),
            DacNamedOption(3, "SLOW-LL · Slow, low latency"),
            DacNamedOption(4, "SLOW-PC · Slow, phase compensated"),
            DacNamedOption(5, "NON-OS · Non oversampling"),
        )

        val WORK_MODE_OPTIONS: List<DacNamedOption> = listOf(
            DacNamedOption(0, "Low gain"),
            DacNamedOption(1, "High gain"),
        )

        val OUTPUT_MODE_OPTIONS: List<DacNamedOption> = listOf(
            DacNamedOption(0, "Class AB"),
            DacNamedOption(1, "Class H"),
        )

        val LED_OPTIONS: List<DacNamedOption> = listOf(
            DacNamedOption(0, "Off"),
            DacNamedOption(1, "On"),
        )

        /** Device-side attenuation codes for the CB channel-balance register (±12 slider steps). */
        private val POSITIVE_BALANCE_MAP = intArrayOf(
            0, 4170, 4180, 4189, 4198, 4208, 4217, 4226, 4236, 4245, 4254, 4264, 4273,
        )

        internal fun deviceValueFromSlider(sliderValue: Int): Int = when {
            sliderValue in -12..-1 -> (65_536 + sliderValue * 512) and 0xFFFF
            sliderValue in 1..12 -> POSITIVE_BALANCE_MAP[sliderValue]
            else -> 0
        }

        internal fun sliderFromDevice(deviceValue: Int): Int {
            val u16 = deviceValue and 0xFFFF
            POSITIVE_BALANCE_MAP.forEachIndexed { index, value ->
                if (index > 0 && value == u16) return index
            }
            for (slider in -12..-1) {
                if (((65_536 + slider * 512) and 0xFFFF) == u16) return slider
            }
            return 0
        }
    }
}

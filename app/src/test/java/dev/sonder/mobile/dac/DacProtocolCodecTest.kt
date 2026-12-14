package dev.sonder.mobile.dac

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DacProtocolCodecTest {

    private val band = DacEqBand(
        index = 2,
        frequencyHz = 1_000,
        gainDb = 6.0,
        q = 1.0,
        filterType = DacFilterType.PEAK,
    )

    @Test
    fun cbBandPacketEncodesMetadataAndQ2_30Coefficients() = runTest {
        val transport = FakeDacTransport()
        val driver = CbDacDriver()

        assertTrue(driver.writeBand(transport, testCbProfile, band, globalGainDb = -1.0))

        val packet = transport.sent.single()
        assertEquals(64, packet.size)
        assertEquals(0x4B, packet[0].toInt() and 0xFF)
        assertEquals(0x01, packet[1].toInt() and 0xFF)
        assertEquals(0x09, packet[2].toInt() and 0xFF)
        assertEquals(24, packet[3].toInt() and 0xFF)
        assertEquals(2, packet[5].toInt() and 0xFF)

        val expected = DacBiquad.quantizeCbQ2_30(
            DacBiquad.computeForCbQ2_30(band, testCbProfile.sampleRate),
        )
        expected.forEachIndexed { index, value ->
            val offset = 8 + index * 4
            val actual = (packet[offset].toInt() and 0xFF) or
                ((packet[offset + 1].toInt() and 0xFF) shl 8) or
                ((packet[offset + 2].toInt() and 0xFF) shl 16) or
                (packet[offset + 3].toInt() shl 24)
            assertEquals(value, actual)
        }

        assertEquals(1_000, DacBytePack.getU16Le(packet, 28))
        assertEquals(256, DacBytePack.getU16Le(packet, 30))
        assertEquals(1_536, DacBytePack.getU16Le(packet, 32))
        assertEquals(DacFilterType.PEAK.cbCode, packet[34].toInt() and 0xFF)
        assertEquals((-1 and 0xFF), packet[35].toInt() and 0xFF)
    }

    @Test
    fun cbStateReadDecodesFirmwareGainModesBalanceAndBands() = runTest {
        val transport = FakeDacTransport { request ->
            when (request[2].toInt() and 0xFF) {
                0x0C -> cbReply(0x0C, "1.2.3".toByteArray())
                0x03 -> cbReply(0x03, cbPayload(0x00, 0x80, 0x01)).apply { putU16Le(this, 4, 384) }
                0x11 -> cbReply(0x11, cbPayload(2))
                0x19 -> cbReply(0x19, cbPayload(1))
                0x1D -> cbReply(0x1D, cbPayload(0))
                0x16 -> {
                    val rightChannel = (request[4].toInt() and 0xFF) == 1
                    val reply = cbReply(0x16, cbPayload(0, 0, 0, 0))
                    putU16Be(
                        reply,
                        6,
                        if (rightChannel) CbDacDriver.deviceValueFromSlider(-1) else 0,
                    )
                    reply
                }
                0x09 -> {
                    val bandIndex = request[5].toInt() and 0xFF
                    if (bandIndex == 0) {
                        val reply = ByteArray(64)
                        reply[0] = 0x4B
                        reply[1] = 0x80.toByte()
                        reply[2] = 0x09
                        putU16Le(reply, 28, 1_000)
                        putU16Le(reply, 30, 256)
                        putU16Le(reply, 32, 512)
                        reply[34] = DacFilterType.PEAK.cbCode.toByte()
                        reply
                    } else {
                        null
                    }
                }
                0x0E -> cbReply(0x0E, cbPayload(0x12, 0x34, 0x56, 0x78))
                0x85 -> cbReply(0x85, cbPayload(42))
                0x18 -> cbReply(0x18, cbPayload(1))
                else -> null
            }
        }

        val state = CbDacDriver().readState(transport, testCbProfile)

        assertEquals("1.2.3", state.firmwareVersion)
        assertEquals(1.5, state.globalGainDb, 1e-9)
        assertEquals(2, state.dacFilterIndex)
        assertEquals(1, state.workModeIndex)
        assertEquals(0, state.outputModeIndex)
        assertEquals(-1, state.channelBalance)
        assertEquals(42, state.volume)
        assertEquals(1, state.ledMode)
        assertTrue(state.hardwareVolumeAvailable)
        assertTrue(state.ledAvailable)
        assertEquals("Chip 12345678", state.diagnosticNote)
        assertEquals(8, state.bands.size)
        assertEquals(1_000, state.bands[0].frequencyHz)
        assertEquals(2.0, state.bands[0].gainDb, 1e-9)
        assertEquals(1.0, state.bands[0].q, 1e-9)
        assertEquals(DacFilterType.PEAK, state.bands[0].filterType)
        // Missing slot replies fall back to flat defaults instead of corrupting state.
        assertEquals(0.0, state.bands[1].gainDb, 1e-9)
    }

    @Test
    fun cbChannelBalanceCodesRoundTripThroughSliderValues() {
        for (slider in -12..12) {
            assertEquals(slider, CbDacDriver.sliderFromDevice(CbDacDriver.deviceValueFromSlider(slider)))
        }
    }

    @Test
    fun tanchjimBalanceUsesQ8_8LittleEndianEncoding() = runTest {
        val profile = testCbProfile.copy(
            id = "tanchjim_test",
            brand = "TANCHJIM",
            balanceEncoding = DacBalanceEncoding.Q8_8_LE_AT_5,
        )
        val transport = FakeDacTransport()
        CbDacDriver().setChannelBalance(transport, profile, balance = -3)

        assertEquals(2, transport.sent.size)
        assertEquals(0, DacBytePack.getI16Le(transport.sent[0], 5))
        assertEquals(-768, DacBytePack.getI16Le(transport.sent[1], 5))
        assertEquals(0x01, transport.sent[1][4].toInt() and 0xFF)
    }

    @Test
    fun tanchjimBalanceReadDecodesQ8_8ReplyingChannel() = runTest {
        val profile = testCbProfile.copy(
            id = "tanchjim_test",
            brand = "TANCHJIM",
            balanceEncoding = DacBalanceEncoding.Q8_8_LE_AT_5,
        )
        val transport = FakeDacTransport { request ->
            when (request[2].toInt() and 0xFF) {
                0x16 -> {
                    val reply = cbReply(0x16, cbPayload(0, 0, 0))
                    if ((request[4].toInt() and 0xFF) == 1) {
                        putU16Le(reply, 5, i16(-768))
                    }
                    reply
                }
                else -> null
            }
        }

        val state = CbDacDriver().readState(transport, profile)

        assertEquals(-3, state.channelBalance)
    }

    @Test
    fun ktWriteRegisterUsesLetterCommandAndLittleEndianWords() {
        val packet = KtDacDriver(isSixBand = true).buildWriteRegister(87, -120, 0)

        assertEquals(11, packet.size)
        assertEquals(0x4B, packet[0].toInt() and 0xFF)
        assertEquals(87, packet[1].toInt() and 0xFF)
        assertEquals('W'.code, packet[5].toInt())
        assertEquals(-120, DacBytePack.getI16Le(packet, 7))
        assertEquals(0, DacBytePack.getU16Le(packet, 9))
    }

    @Test
    fun ktStateReadDecodesSixBandRegisters() = runTest {
        val transport = FakeDacTransport { request ->
            if (request[5].toInt() != 'R'.code) return@FakeDacTransport null
            val register = request[1].toInt() and 0xFF
            val reply = ByteArray(20)
            reply[0] = 0x4B
            when (register) {
                22 -> reply[7] = 3
                87 -> putU16Le(reply, 7, i16(10))
                53 -> {
                    putU16Le(reply, 7, i16(35))
                    putU16Le(reply, 9, 500)
                }
                54 -> {
                    putU16Le(reply, 7, 1_410)
                    reply[9] = 0
                }
                else -> return@FakeDacTransport null
            }
            reply
        }

        val state = KtDacDriver(isSixBand = true).readState(transport, testKtSixBandProfile)

        assertEquals(-1.0, state.globalGainDb, 1e-9)
        assertEquals(6, state.bands.size)
        assertEquals(500, state.bands[0].frequencyHz)
        assertEquals(3.5, state.bands[0].gainDb, 1e-9)
        assertEquals(1.41, state.bands[0].q, 1e-9)
        assertEquals(DacFilterType.PEAK, state.bands[0].filterType)
    }

    @Test
    fun ktSixBandGlobalGainUsesInvertedTenthDecibelWord() = runTest {
        val transport = FakeDacTransport { request -> ByteArray(20) }
        KtDacDriver(isSixBand = true).setGlobalGain(transport, testKtSixBandProfile, gainDb = -4.5)

        val packet = transport.requests.single()
        assertEquals(87, packet[1].toInt() and 0xFF)
        assertEquals(45, DacBytePack.getI16Le(packet, 7))
    }

    @Test
    fun cx31993BandPacketUsesShifted24BitCoefficients() {
        val driver = Cx31993DacDriver()
        val packet = driver.buildBandPacket(band)

        assertEquals(62, packet.size)
        assertEquals(0x01, packet[0].toInt() and 0xFF)
        assertEquals(9, DacBytePack.getU16Le(packet, 2))
        assertEquals(4, packet[14].toInt() and 0xFF)
        assertEquals(3, packet[15].toInt() and 0xFF)

        val quantized = DacBiquad.quantizeCx31993(DacBiquad.compute(band, 48_000))
        assertEquals(quantized.gainShift + 2, packet[16].toInt() and 0xFF)
        assertEquals(quantized.b0, readI24Le(packet, 17))
        assertEquals(quantized.b1, readI24Le(packet, 20))
        assertEquals(quantized.b2, readI24Le(packet, 23))
        assertEquals(quantized.negA1, readI24Le(packet, 26))
        assertEquals(quantized.negA2, readI24Le(packet, 29))
    }

    @Test
    fun gm55BandPacketCarriesMetadataAndQ5_27Coefficients() {
        val driver = Gm55DacDriver()
        val shelf = band.copy(index = 4, filterType = DacFilterType.LOW_SHELF, frequencyHz = 200)
        val packet = driver.buildBandPacket(shelf)

        assertEquals(30, packet.size)
        assertEquals(0x02, packet[0].toInt() and 0xFF)
        assertEquals(11, packet[1].toInt() and 0xFF)
        assertEquals(4, packet[2].toInt() and 0xFF)
        assertEquals(DacFilterType.LOW_SHELF.gm55Code, packet[3].toInt() and 0xFF)
        assertEquals(200, DacBytePack.getU16Le(packet, 4))
        assertEquals(1_000, DacBytePack.getU16Le(packet, 6))
        assertEquals(600, DacBytePack.getU16Le(packet, 8))

        val expected = DacBiquad.quantizeQ5_27(DacBiquad.compute(shelf, 48_000))
        expected.forEachIndexed { index, value ->
            val offset = 10 + index * 4
            val actual = (packet[offset].toInt() and 0xFF) or
                ((packet[offset + 1].toInt() and 0xFF) shl 8) or
                ((packet[offset + 2].toInt() and 0xFF) shl 16) or
                (packet[offset + 3].toInt() shl 24)
            assertEquals(value, actual)
        }
    }

    @Test
    fun writeOnlyDriversReportFlatBandsAndNoReadBack() = runTest {
        val profile = DacProfileRegistry().byId("generic_cx31993")
        assertNotNull(profile)
        val state = Cx31993DacDriver().readState(FakeDacTransport(), profile!!)

        assertEquals(9, state.bands.size)
        assertEquals("Write-only DSP (no state read-back)", state.diagnosticNote)
    }

    private fun readI24Le(buffer: ByteArray, offset: Int): Int {
        val raw = (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
            ((buffer[offset + 2].toInt() and 0xFF) shl 16)
        return if (raw and 0x800000 != 0) raw or -0x1000000 else raw
    }
}

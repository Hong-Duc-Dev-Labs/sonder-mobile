package dev.sonder.mobile.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UacDescriptorParserTest {
    @Test
    fun parsesUac1DiscreteSampleRatesAndIgnoresFeedbackInEndpoint() {
        val raw = bytesOf(
            // Device descriptor (18 bytes)
            18, 0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 64, 0x34, 0x12, 0x78, 0x56, 0x00, 0x01, 1, 2, 3, 1,
            // Config descriptor (9 bytes)
            9, 0x02, 0x00, 0x00, 2, 1, 0, 0x80, 50,
            // AudioControl interface (if=0, alt=0, class=1, subclass=1, proto=0)
            9, 0x04, 0, 0, 0, 0x01, 0x01, 0x00, 0,
            // AudioStreaming alt=0 (zero bandwidth)
            9, 0x04, 1, 0, 0, 0x01, 0x02, 0x00, 0,
            // AudioStreaming alt=1 (16-bit PCM, 44.1k & 48k)
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x00, 0,
            7, 0x24, 0x01, 1, 1, 0x01, 0x00, // AS_GENERAL: terminal=1, PCM (0x0001)
            14, 0x24, 0x02, 0x01, 2, 2, 16, 2, 0x44, 0xAC, 0x00, 0x80, 0xBB, 0x00, // FORMAT_TYPE_I: 2ch, 2B, 16b, [44100, 48000]
            7, 0x05, 0x01, 0x09, 0xC8, 0x00, 1, // EP 0x01 OUT, adaptive iso (0x09 = 0b00_00_10_01), maxPkt=200, interval=1
            7, 0x25, 0x01, 0x01, 0x00, 0x00, 0x00, // CS_ENDPOINT: sampling freq control supported
            // AudioStreaming alt=2 (24-bit PCM, 96k & 192k, async OUT + feedback IN)
            9, 0x04, 1, 2, 2, 0x01, 0x02, 0x00, 0,
            7, 0x24, 0x01, 1, 1, 0x01, 0x00,
            14, 0x24, 0x02, 0x01, 2, 3, 24, 2, 0x00, 0x77, 0x01, 0x00, 0xEE, 0x02, // [96000, 192000]
            7, 0x05, 0x01, 0x05, 0x80, 0x04, 1, // EP 0x01 OUT, async iso (0x05), maxPkt=1152
            7, 0x25, 0x01, 0x01, 0x00, 0x00, 0x00,
            7, 0x05, 0x81, 0x11, 0x04, 0x00, 4, // EP 0x81 IN feedback (must be ignored)
        )

        val parsed = UacDescriptorParser.parse(raw)
        assertNotNull(parsed)
        parsed!!
        assertEquals(UacVersion.UAC1, parsed.uacVersion)
        assertEquals(0, parsed.controlInterfaceNumber)
        assertEquals(2, parsed.streamingAltSettings.size)

        val alt1 = parsed.streamingAltSettings[0]
        assertEquals(1, alt1.alternateSetting)
        assertEquals(2, alt1.subslotSize)
        assertEquals(16, alt1.bitResolution)
        assertEquals(listOf(44_100, 48_000), alt1.supportedSampleRates)
        assertEquals(UsbIsoSyncType.ADAPTIVE, alt1.endpoint.syncType)
        assertTrue(alt1.endpoint.supportsSampleRateControl)

        val alt2 = parsed.streamingAltSettings[1]
        assertEquals(2, alt2.alternateSetting)
        assertEquals(3, alt2.subslotSize)
        assertEquals(24, alt2.bitResolution)
        assertEquals(listOf(96_000, 192_000), alt2.supportedSampleRates)
        assertEquals(0x01, alt2.endpoint.address)
        assertEquals(1152, alt2.endpoint.maxPacketSize)
        assertEquals(UsbIsoSyncType.ASYNC, alt2.endpoint.syncType)

        val picked = UacDescriptorParser.selectBestAltSetting(parsed, 96_000, 24, 2)
        assertEquals(2, picked?.alternateSetting)
    }

    @Test
    fun parsesUac1ContinuousRateRange() {
        val raw = bytesOf(
            9, 0x04, 0, 0, 0, 0x01, 0x01, 0x00, 0,
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x00, 0,
            7, 0x24, 0x01, 1, 1, 0x01, 0x00,
            14, 0x24, 0x02, 0x01, 2, 2, 16, 0, 0x44, 0xAC, 0x00, 0x00, 0x77, 0x01, // continuous 44100..96000
            7, 0x05, 0x02, 0x0D, 0x80, 0x01, 1, // EP 0x02 OUT, sync iso (0x0D)
        )

        val parsed = UacDescriptorParser.parse(raw)!!
        val alt = parsed.streamingAltSettings.single()
        assertEquals(44_100, alt.continuousMinRate)
        assertEquals(96_000, alt.continuousMaxRate)
        assertTrue(alt.supportsSampleRate(48_000))
        assertTrue(alt.supportsSampleRate(88_200))
        assertFalse(alt.supportsSampleRate(192_000))
        assertEquals(UsbIsoSyncType.SYNC, alt.endpoint.syncType)
    }

    @Test
    fun parsesUac2ClockSourceAndMultipleAltSettings() {
        val raw = bytesOf(
            // AudioControl UAC2 (if=0, proto=0x20)
            9, 0x04, 0, 0, 0, 0x01, 0x01, 0x20, 0,
            // Clock Source (id=41)
            8, 0x24, 0x0A, 41, 0x03, 0x07, 0x00, 0,
            // Input Terminal (id=1, USB Streaming 0x0101, assoc=0, bCSourceID=41)
            17, 0x24, 0x02, 1, 0x01, 0x01, 0x00, 41, 2, 0x03, 0x00, 0x00, 0x00, 0, 0x00, 0x00, 0,
            // AudioStreaming UAC2 alt=0
            9, 0x04, 1, 0, 0, 0x01, 0x02, 0x20, 0,
            // AudioStreaming UAC2 alt=1 (32-bit subslot, 24-bit resolution)
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x20, 0,
            16, 0x24, 0x01, 1, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00, 2, 0x03, 0x00, 0x00, 0x00, 0, // AS_GENERAL UAC2
            6, 0x24, 0x02, 0x01, 4, 24, // FORMAT_TYPE_I UAC2: subslot=4, bitRes=24
            7, 0x05, 0x03, 0x05, 0x08, 0x03, 1, // EP 0x03 OUT, async iso, maxPkt=776, interval=1
            // AudioStreaming UAC2 alt=2 (32-bit subslot, 32-bit resolution)
            9, 0x04, 1, 2, 1, 0x01, 0x02, 0x20, 0,
            16, 0x24, 0x01, 1, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00, 2, 0x03, 0x00, 0x00, 0x00, 0,
            6, 0x24, 0x02, 0x01, 4, 32,
            7, 0x05, 0x03, 0x05, 0x00, 0x04, 1, // maxPkt=1024
        )

        val parsed = UacDescriptorParser.parse(raw)!!
        assertEquals(UacVersion.UAC2, parsed.uacVersion)
        assertEquals(listOf(41), parsed.clockSourceIds)
        assertEquals(41, parsed.terminalToClockSource[1])
        assertEquals(2, parsed.streamingAltSettings.size)

        val alt24 = parsed.streamingAltSettings[0]
        assertEquals(UacVersion.UAC2, alt24.uacVersion)
        assertEquals(41, alt24.clockSourceId)
        assertEquals(4, alt24.subslotSize)
        assertEquals(24, alt24.bitResolution)
        assertEquals(776, alt24.endpoint.maxPacketSize)

        val picked24 = UacDescriptorParser.selectBestAltSetting(parsed, 384_000, 24, 2)
        assertEquals(1, picked24?.alternateSetting)

        val picked32 = UacDescriptorParser.selectBestAltSetting(parsed, 384_000, 32, 2)
        assertEquals(2, picked32?.alternateSetting)
    }

    @Test
    fun resolvesUac2ClockSelectorToClockSourceId() {
        val raw = bytesOf(
            // AudioControl UAC2 (if=0, proto=0x20)
            9, 0x04, 0, 0, 0, 0x01, 0x01, 0x20, 0,
            // CS_INTERFACE Clock Source (id=41)
            8, 0x24, 0x0A, 41, 0x03, 0x07, 0x00, 0,
            // CS_INTERFACE Clock Selector (id=40, nrInPins=1, baCSourceID[0]=41)
            7, 0x24, 0x0B, 40, 1, 41, 0,
            // CS_INTERFACE Input Terminal (termId=1, bCSourceID=40 -> Clock Selector)
            17, 0x24, 0x02, 1, 0x01, 0x01, 0, 40, 2, 0x03, 0x00, 0x00, 0x00, 0, 0, 0, 0,
            // AudioStreaming UAC2 alt=1 (if=1, alt=1)
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x20, 0,
            16, 0x24, 0x01, 1, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00, 2, 0x03, 0x00, 0x00, 0x00, 0,
            6, 0x24, 0x02, 0x01, 4, 24,
            7, 0x05, 0x01, 0x05, 0x08, 0x03, 1,
        )

        val parsed = UacDescriptorParser.parse(raw)!!
        assertEquals(listOf(41), parsed.clockSourceIds)
        val alt = parsed.streamingAltSettings.single()
        assertEquals(41, alt.clockSourceId)
    }

    @Test
    fun parsesUac1FeatureUnitAndPrefersOutputTerminalSource() {
        val raw = bytesOf(
            // AudioControl UAC1 (if=0, proto=0)
            9, 0x04, 0, 0, 0, 0x01, 0x01, 0x00, 0,
            // Mic Feature Unit (unitId=5, src=4, ctrlSize=1, master=0x03 (mute+vol))
            10, 0x24, 0x06, 5, 4, 1, 0x03, 0x00, 0x00, 0,
            // Mic Output Terminal (termId=6, wTerminalType=0x0101 USB Streaming, bSourceID=5)
            9, 0x24, 0x03, 6, 0x01, 0x01, 0x00, 5, 0,
            // Playback Feature Unit (unitId=10, src=1, ctrlSize=1, master=0x01 mute, ch1=0x02 vol, ch2=0x02 vol)
            10, 0x24, 0x06, 10, 1, 1, 0x01, 0x02, 0x02, 0,
            // Headphones Output Terminal (termId=3, wTerminalType=0x0302 Headphones, bSourceID=10)
            9, 0x24, 0x03, 3, 0x02, 0x03, 0x00, 10, 0,
            // AudioStreaming alt=1 (16-bit PCM)
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x00, 0,
            7, 0x24, 0x01, 1, 1, 0x01, 0x00,
            11, 0x24, 0x02, 0x01, 2, 2, 16, 1, 0x80, 0xBB, 0x00,
            7, 0x05, 0x01, 0x05, 0xC0, 0x00, 1,
        )

        val parsed = UacDescriptorParser.parse(raw)!!
        assertEquals(2, parsed.featureUnits.size)
        val fu = parsed.selectVolumeFeatureUnit()
        assertNotNull(fu)
        fu!!
        assertEquals(10, fu.unitId)
        assertEquals(UacVersion.UAC1, fu.uacVersion)
        assertFalse(fu.masterSupportsVolume)
        assertEquals(listOf(1, 2), fu.channelsSupportingVolume)
    }

    @Test
    fun parsesUac2FeatureUnitVolumeControls() {
        val raw = bytesOf(
            // AudioControl UAC2 (if=0, proto=0x20)
            9, 0x04, 0, 0, 0, 0x01, 0x01, 0x20, 0,
            8, 0x24, 0x0A, 41, 0x03, 0x07, 0x00, 0,
            17, 0x24, 0x02, 1, 0x01, 0x01, 0x00, 41, 2, 0x03, 0x00, 0x00, 0x00, 0, 0, 0, 0,
            // UAC2 Feature Unit (unitId=12, src=1, master=0x0F (mute+vol r/w), ch1=0x04 (read-only), ch2=0x0C (vol r/w))
            18, 0x24, 0x06, 12, 1,
            0x0F, 0x00, 0x00, 0x00,
            0x04, 0x00, 0x00, 0x00,
            0x0C, 0x00, 0x00, 0x00,
            0,
            // Headphones Output Terminal (termId=3, type=0x0302, bSourceID=12)
            12, 0x24, 0x03, 3, 0x02, 0x03, 0x00, 12, 41, 0x00, 0x00, 0,
            // AudioStreaming UAC2 alt=1
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x20, 0,
            16, 0x24, 0x01, 1, 0x00, 0x01, 0x01, 0x00, 0x00, 0x00, 2, 0x03, 0x00, 0x00, 0x00, 0,
            6, 0x24, 0x02, 0x01, 4, 24,
            7, 0x05, 0x01, 0x05, 0x08, 0x03, 1,
        )

        val parsed = UacDescriptorParser.parse(raw)!!
        val fu = parsed.selectVolumeFeatureUnit()!!
        assertEquals(12, fu.unitId)
        assertEquals(UacVersion.UAC2, fu.uacVersion)
        assertTrue(fu.masterSupportsVolume)
        assertEquals(listOf(2), fu.channelsSupportingVolume)
    }

    @Test
    fun mapsLogarithmicVolumeToDbAndLinearGain() {
        assertEquals(0.0f, UacVolumeMath.volumeToLinearGain(0.0f), 1e-6f)
        assertEquals(0.25f, UacVolumeMath.volumeToLinearGain(0.5f), 1e-6f)
        assertEquals(1.0f, UacVolumeMath.volumeToLinearGain(1.0f), 1e-6f)

        // UAC range -50 dB (-12800) to +6 dB (+1536), step 0.5 dB (128)
        // 100% caps at 0 dB (0) to avoid positive boost
        assertEquals(0, UacVolumeMath.volumeToUacDb256(1.0f, -12800, 1536, 128))
        assertEquals(-12800, UacVolumeMath.volumeToUacDb256(0.0f, -12800, 1536, 128))

        val halfDb256 = UacVolumeMath.volumeToUacDb256(0.5f, -12800, 1536, 128)
        // 40 * log10(0.5) ~= -12.04 dB -> ~ -3082 -> quantized to 128 step: -3200 (-12.5 dB) or -3072 (-12.0 dB)
        assertTrue(halfDb256 in -3200..-2944)
        assertEquals(0, (halfDb256 - (-12800)) % 128)
    }

    @Test
    fun handlesMalformedOrNonAudioDescriptorsGracefully() {
        assertNull(UacDescriptorParser.parse(byteArrayOf()))
        assertNull(UacDescriptorParser.parse(byteArrayOf(0, 0x04, 0, 0)))
        assertNull(UacDescriptorParser.parse(bytesOf(9, 0x04, 0, 0, 0, 0x08, 0x06, 0x50, 0))) // Mass Storage
    }

    private fun bytesOf(vararg values: Int): ByteArray =
        ByteArray(values.size) { i -> (values[i] and 0xFF).toByte() }
}

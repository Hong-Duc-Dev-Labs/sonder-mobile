package dev.sonder.mobile.playback

import dev.sonder.mobile.data.TrackDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalPathTest {
    private fun sampleTrack(format: String, isDsd: Boolean = false) = TrackDto(
        id = 1L,
        title = "Test",
        artist = "Artist",
        album = "Album",
        albumId = 1L,
        durationMs = 180_000L,
        format = format,
        sampleRate = 96_000,
        bitDepth = 24,
        channels = 2,
        isDsd = isDsd,
    )

    @Test
    fun usbDacBitPerfectReportsTrueBitPerfect() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "FiiO K7",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
            ),
        )
        assertTrue(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Bit-Perfect · 96 kHz / 24-bit", path.summary)
        val outputStage = path.stages.last()
        assertEquals("FiiO K7 · USB Bit-Perfect (96 kHz / 24-bit)", outputStage.detail)
        assertTrue(outputStage.isLossless)
    }

    @Test
    fun samsungNonBitPerfectUsbDacReportsTruthfulOsMixer() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "USB-Audio - TP35",
                isUsbDac = true,
                bitPerfectActive = false,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
            ),
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Lossless Stream · 96 kHz / 24-bit", path.summary)
        val outputStage = path.stages.last()
        assertEquals("USB-Audio - TP35 · USB DAC · Android OS Mixer (96 kHz / 24-bit)", outputStage.detail)
        assertFalse(outputStage.isLossless)
    }

    @Test
    fun aiffIncludesServerDecodeStage() {
        val path = computeSignalPath(
            track = sampleTrack("aiff"),
            usbOutput = UsbOutputStatus(),
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertTrue(path.stages.any { it.title == "Server Decode" })
    }

    @Test
    fun dsdTrackReportsUnsupportedInV1() {
        val path = computeSignalPath(
            track = sampleTrack("dsf", isDsd = true),
            usbOutput = UsbOutputStatus(isUsbDac = true, bitPerfectActive = true),
        )
        assertFalse(path.isBitPerfect)
        assertFalse(path.isLossless)
        assertEquals("DSD not supported in v1", path.summary)
    }

    @Test
    fun localSourceReportsLocalStorageTransportWithoutServerDecode() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(),
            isLocalSource = true,
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Lossless Local · 96 kHz / 24-bit", path.summary)
        val transport = path.stages.firstOrNull { it.title == "Transport" }
        assertEquals("Local Storage", transport?.detail)
        assertFalse(path.stages.any { it.title == "Server Decode" })
    }

    @Test
    fun selectPreferredMixerCandidatePrefersBitPerfectThenFallback() {
        val candidates = listOf(
            MixerCandidate(index = 0, sampleRate = 48_000, bitDepth = 16, isBitPerfect = false),
            MixerCandidate(index = 1, sampleRate = 96_000, bitDepth = 24, isBitPerfect = false),
            MixerCandidate(index = 2, sampleRate = 96_000, bitDepth = 24, isBitPerfect = true),
        )
        val picked = selectPreferredMixerCandidate(candidates, trackSampleRate = 96_000, trackBitDepth = 24)
        assertEquals(2, picked?.index)
        assertTrue(picked?.isBitPerfect == true)
        assertTrue(shouldApplyPreferredMixerAttributes(picked))

        val samsungCandidates = listOf(
            MixerCandidate(index = 0, sampleRate = 48_000, bitDepth = 16, isBitPerfect = false),
            MixerCandidate(index = 1, sampleRate = 96_000, bitDepth = 24, isBitPerfect = false),
            MixerCandidate(index = 2, sampleRate = 384_000, bitDepth = 32, isBitPerfect = false),
        )
        val fallbackPicked = selectPreferredMixerCandidate(
            samsungCandidates,
            trackSampleRate = 96_000,
            trackBitDepth = 24,
        )
        assertEquals(1, fallbackPicked?.index)
        assertFalse(fallbackPicked?.isBitPerfect == true)
        assertFalse(shouldApplyPreferredMixerAttributes(fallbackPicked))
        assertFalse(shouldApplyPreferredMixerAttributes(null))

        val highestFallback = selectPreferredMixerCandidate(
            samsungCandidates,
            trackSampleRate = 176_400,
            trackBitDepth = 24,
        )
        assertEquals(2, highestFallback?.index)
        assertNull(selectPreferredMixerCandidate(emptyList(), 48_000, 16))
    }

    @Test
    fun resolveActiveOutputRespectsExplicitSelectionAndSystemRouting() {
        val speaker = AudioOutputDevice(id = 1, name = "Device Speaker", type = AudioOutputType.SPEAKER)
        val usbDac = AudioOutputDevice(
            id = 2,
            name = "USB-Audio - TP35",
            type = AudioOutputType.USB_DAC,
            supportedSampleRates = listOf(44_100, 96_000, 384_000),
            supportedBitDepths = listOf(16, 24, 32),
        )
        val bt = AudioOutputDevice(id = 3, name = "Sony WH-1000XM5", type = AudioOutputType.BLUETOOTH)
        val outputs = listOf(usbDac, bt, speaker)

        assertEquals(bt, resolveActiveOutput(outputs, selectedDeviceId = null, routedDeviceIds = setOf(3)))
        assertEquals(speaker, resolveActiveOutput(outputs, selectedDeviceId = 1, routedDeviceIds = setOf(2)))
        assertEquals(usbDac, resolveActiveOutput(outputs, selectedDeviceId = 999, routedDeviceIds = setOf(2)))
        assertEquals(
            "USB DAC · OS Mixer · Up to 384 kHz · 16-bit/24-bit/32-bit",
            formatOutputCapabilities(usbDac),
        )
    }

    @Test
    fun rustDecoderDsdReportsLosslessDsdToPcm() {
        val path = computeSignalPath(
            track = sampleTrack("dsf", isDsd = true).copy(sampleRate = 2_822_400, bitDepth = 1),
            usbOutput = UsbOutputStatus(
                deviceName = "FiiO K7",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 176_400,
                negotiatedBitDepth = 24,
            ),
            isLocalSource = true,
            usingRustDecoder = true,
        )
        assertTrue(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Bit-Perfect · DSD → 176.4 kHz / 24-bit", path.summary)
        assertTrue(path.stages.any { it.title == "Rust DSP" && it.detail.contains("176.4 kHz") })
        assertEquals("Local Storage (UniFFI)", path.stages.first { it.title == "Transport" }.detail)
    }

    @Test
    fun rustDecoderAlacReportsRustDecodeWithoutServerDecode() {
        val path = computeSignalPath(
            track = sampleTrack("alac"),
            usbOutput = UsbOutputStatus(),
            isLocalSource = true,
            usingRustDecoder = true,
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertTrue(path.stages.any { it.title == "Rust Decode" })
        assertFalse(path.stages.any { it.title == "Server Decode" })
    }

    @Test
    fun usbHostDirectReportsBitPerfectUac2AndUac1() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
            ),
            isLocalSource = true,
            usingRustDecoder = true,
        )
        assertTrue(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Bit-Perfect · USB Host Direct (UAC2) · 96 kHz / 24-bit", path.summary)
        val outputStage = path.stages.last()
        assertEquals("TP35 · USB Host Direct (UAC2 · 96 kHz / 24-bit)", outputStage.detail)
        assertTrue(outputStage.isLossless)
    }

    @Test
    fun dspActiveOverridesBitPerfectAndReportsDspStages() {
        val dsp = DspSettings(
            enabled = true,
            peqEnabled = true,
            peqPreampDb = -4.0,
            peqBands = listOf(DspPeqBand(freqHz = 100.0, gainDb = 3.0, q = 0.71)),
            peqPresetName = "HD 600",
            crossfeedEnabled = true,
            crossfeedPreset = DspCrossfeedPreset.ChuMoy,
            replayGainMode = DspReplayGainMode.Track,
            replayGainPreampDb = 0.0,
        )
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
            ),
            isLocalSource = true,
            usingRustDecoder = true,
            dspSettings = dsp,
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Enhanced · USB Host Direct (UAC2) · 96 kHz / 24-bit", path.summary)
        assertTrue(path.stages.any { it.title == "DSP · PEQ" && it.detail.contains("HD 600") })
        assertTrue(path.stages.any { it.title == "DSP · Crossfeed" && it.detail.contains("Chu Moy") })
        assertTrue(path.stages.any { it.title == "DSP · ReplayGain" && it.detail.contains("Track") })
    }

    @Test
    fun desktopHttpsWithRustAndUsbDirectBitPerfectReportsPinnedTlsAndUsbHostDirect() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
            ),
            isLocalSource = false,
            usingRustDecoder = true,
        )
        assertTrue(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Bit-Perfect · USB Host Direct (UAC2) · 96 kHz / 24-bit", path.summary)
        assertEquals("Pinned-TLS LAN HTTPS", path.stages.first { it.title == "Transport" }.detail)
        assertTrue(path.stages.any { it.title == "Rust Decode" })
        assertFalse(path.stages.any { it.title == "Server Decode" })
        val outputStage = path.stages.last()
        assertEquals("TP35 · USB Host Direct (UAC2 · 96 kHz / 24-bit)", outputStage.detail)
        assertTrue(outputStage.isLossless)
    }

    @Test
    fun desktopHttpsWithRustAndDspAndUsbDirectReportsEnhanced() {
        val dsp = DspSettings(
            enabled = true,
            peqEnabled = true,
            peqPreampDb = -3.0,
            peqBands = listOf(DspPeqBand(freqHz = 100.0, gainDb = 2.0, q = 1.0)),
            crossfeedEnabled = true,
            crossfeedPreset = DspCrossfeedPreset.JanMeier,
        )
        val path = computeSignalPath(
            track = sampleTrack("alac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
            ),
            isLocalSource = false,
            usingRustDecoder = true,
            dspSettings = dsp,
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Enhanced · USB Host Direct (UAC2) · 96 kHz / 24-bit", path.summary)
        assertEquals("Pinned-TLS LAN HTTPS", path.stages.first { it.title == "Transport" }.detail)
        assertTrue(path.stages.any { it.title == "DSP · PEQ" })
        assertTrue(path.stages.any { it.title == "DSP · Crossfeed" })
    }

    @Test
    fun desktopHttpsWithRustAndOsMixerReportsLosslessStreamAndOsMixer() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "Device Speaker",
                isUsbDac = false,
                bitPerfectActive = false,
            ),
            isLocalSource = false,
            usingRustDecoder = true,
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        assertEquals("Lossless Stream · 96 kHz / 24-bit", path.summary)
        assertEquals("Pinned-TLS LAN HTTPS", path.stages.first { it.title == "Transport" }.detail)
        val outputStage = path.stages.last()
        assertEquals("Device Speaker · Android OS Mixer", outputStage.detail)
        assertFalse(outputStage.isLossless)
    }

    @Test
    fun usbDirectHardwareVolumeRemainsBitPerfectAndReportsStage() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
                usbVolumeMode = UsbVolumeMode.HARDWARE_UAC,
                usbVolumePercent = 60,
            ),
            isLocalSource = true,
            usingRustDecoder = true,
        )
        assertTrue(path.isBitPerfect)
        assertTrue(path.isLossless)
        val volStage = path.stages.firstOrNull { it.title == "USB Volume" }
        assertEquals("Hardware DAC UAC (60% · Bit-Exact)", volStage?.detail)
        assertTrue(volStage?.isLossless == true)
    }

    @Test
    fun usbDirectDigitalFallbackAttenuationMarksNonBitPerfectAndReportsStage() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
                usbVolumeMode = UsbVolumeMode.DIGITAL_FALLBACK,
                usbVolumePercent = 60,
            ),
            isLocalSource = true,
            usingRustDecoder = true,
        )
        assertFalse(path.isBitPerfect)
        assertTrue(path.isLossless)
        val volStage = path.stages.firstOrNull { it.title == "USB Volume" }
        assertEquals("Digital Attenuation (60% · 32-bit float ramp)", volStage?.detail)
        assertFalse(volStage?.isLossless == true)
    }

    @Test
    fun usbDirectDigitalFallbackAt100PercentRemainsBitPerfect() {
        val path = computeSignalPath(
            track = sampleTrack("flac"),
            usbOutput = UsbOutputStatus(
                deviceName = "TP35",
                isUsbDac = true,
                bitPerfectActive = true,
                negotiatedSampleRate = 96_000,
                negotiatedBitDepth = 24,
                outputType = AudioOutputType.USB_DAC,
                isUsbDirect = true,
                uacLabel = "UAC2",
                usbVolumeMode = UsbVolumeMode.DIGITAL_FALLBACK,
                usbVolumePercent = 100,
            ),
            isLocalSource = true,
            usingRustDecoder = true,
        )
        assertTrue(path.isBitPerfect)
        assertNull(path.stages.firstOrNull { it.title == "USB Volume" })
    }
}

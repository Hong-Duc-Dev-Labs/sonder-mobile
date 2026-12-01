package dev.sonder.mobile.playback

import dev.sonder.mobile.data.TrackDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}

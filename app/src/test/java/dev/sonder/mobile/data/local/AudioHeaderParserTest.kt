package dev.sonder.mobile.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class AudioHeaderParserTest {

    @Test
    fun parsesFlacStreamInfoHeader() {
        val flac = buildFlacHeader(
            sampleRate = 96_000,
            channels = 2,
            bitDepth = 24,
            totalSamples = 96_000L * 10L,
        )
        val info = AudioHeaderParser.parse(ByteArrayInputStream(flac), "flac")
        assertNotNull(info)
        assertEquals("flac", info!!.format)
        assertEquals(96_000, info.sampleRate)
        assertEquals(24, info.bitDepth)
        assertEquals(2, info.channels)
        assertEquals(10_000L, info.durationMs)
        assertFalse(info.isDsd)
    }

    @Test
    fun parsesWavFmtAndDataChunks() {
        val wav = buildWavHeader(
            sampleRate = 192_000,
            channels = 2,
            bitDepth = 24,
            dataBytes = 192_000 * 2 * 3 * 5,
        )
        val info = AudioHeaderParser.parse(ByteArrayInputStream(wav), "wav")
        assertNotNull(info)
        assertEquals("wav", info!!.format)
        assertEquals(192_000, info.sampleRate)
        assertEquals(24, info.bitDepth)
        assertEquals(2, info.channels)
        assertEquals(5_000L, info.durationMs)
        assertFalse(info.isDsd)
    }

    @Test
    fun parsesDsfHeaderAsDsd() {
        val dsf = ByteArray(80)
        "DSD ".toByteArray(Charsets.US_ASCII).copyInto(dsf, 0)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(dsf, 28)
        writeU32LE(dsf, 28 + 24, 2) // channels
        writeU32LE(dsf, 28 + 28, 2_822_400) // DSD64
        writeU32LE(dsf, 28 + 32, 1) // 1-bit
        writeU32LE(dsf, 28 + 40, 2_822_400) // 1 second

        val info = AudioHeaderParser.parse(ByteArrayInputStream(dsf), "dsf")
        assertNotNull(info)
        assertEquals("dsf", info!!.format)
        assertEquals(2_822_400, info.sampleRate)
        assertEquals(1, info.bitDepth)
        assertEquals(2, info.channels)
        assertTrue(info.isDsd)
    }

    @Test
    fun supportedExtensionFiltersKnownAudioFormats() {
        assertEquals("flac", AudioHeaderParser.supportedExtension("01 - Track.FLAC"))
        assertEquals("wav", AudioHeaderParser.supportedExtension("master.wav"))
        assertEquals("dsf", AudioHeaderParser.supportedExtension("sacd.dsf"))
        assertEquals("m4a", AudioHeaderParser.supportedExtension("alac.m4a"))
        assertNull(AudioHeaderParser.supportedExtension("cover.jpg"))
        assertNull(AudioHeaderParser.supportedExtension("lyrics.lrc"))
    }

    private fun buildFlacHeader(
        sampleRate: Int,
        channels: Int,
        bitDepth: Int,
        totalSamples: Long,
    ): ByteArray {
        val bytes = ByteArray(42)
        "fLaC".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
        bytes[4] = 0x80.toByte() // last block = true, type = 0 (STREAMINFO)
        bytes[5] = 0
        bytes[6] = 0
        bytes[7] = 34 // STREAMINFO length = 34

        val pos = 8
        bytes[pos + 10] = ((sampleRate ushr 12) and 0xFF).toByte()
        bytes[pos + 11] = ((sampleRate ushr 4) and 0xFF).toByte()
        val chBits = (channels - 1) and 0x07
        val bpsMinus1 = (bitDepth - 1) and 0x1F
        bytes[pos + 12] = (((sampleRate and 0x0F) shl 4) or (chBits shl 1) or ((bpsMinus1 ushr 4) and 0x01)).toByte()
        bytes[pos + 13] = (((bpsMinus1 and 0x0F) shl 4) or ((totalSamples ushr 32).toInt() and 0x0F)).toByte()
        bytes[pos + 14] = ((totalSamples ushr 24) and 0xFF).toByte()
        bytes[pos + 15] = ((totalSamples ushr 16) and 0xFF).toByte()
        bytes[pos + 16] = ((totalSamples ushr 8) and 0xFF).toByte()
        bytes[pos + 17] = (totalSamples and 0xFF).toByte()
        return bytes
    }

    private fun buildWavHeader(
        sampleRate: Int,
        channels: Int,
        bitDepth: Int,
        dataBytes: Int,
    ): ByteArray {
        val bytes = ByteArray(44)
        "RIFF".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
        writeU32LE(bytes, 4, 36 + dataBytes)
        "WAVE".toByteArray(Charsets.US_ASCII).copyInto(bytes, 8)
        "fmt ".toByteArray(Charsets.US_ASCII).copyInto(bytes, 12)
        writeU32LE(bytes, 16, 16) // fmt chunk size
        writeU16LE(bytes, 20, 1) // PCM
        writeU16LE(bytes, 22, channels)
        writeU32LE(bytes, 24, sampleRate)
        val blockAlign = channels * (bitDepth / 8)
        val byteRate = sampleRate * blockAlign
        writeU32LE(bytes, 28, byteRate)
        writeU16LE(bytes, 32, blockAlign)
        writeU16LE(bytes, 34, bitDepth)
        "data".toByteArray(Charsets.US_ASCII).copyInto(bytes, 36)
        writeU32LE(bytes, 40, dataBytes)
        return bytes
    }

    private fun writeU16LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun writeU32LE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}

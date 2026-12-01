package dev.sonder.mobile.data.local

import java.io.InputStream
import java.util.Locale

data class AudioHeaderInfo(
    val format: String,
    val sampleRate: Int,
    val bitDepth: Int?,
    val channels: Int,
    val durationMs: Long? = null,
    val isDsd: Boolean = false,
)

/**
 * Lightweight pure-Kotlin header parser for FLAC `STREAMINFO`, WAV `fmt `/`data` chunks,
 * and DSD (`DSF`/`DFF`) headers when Android `MediaMetadataRetriever` omits sample rate or bit depth.
 */
object AudioHeaderParser {
    private val SUPPORTED_EXTENSIONS = setOf(
        "flac", "wav", "m4a", "mp4", "alac", "mp3", "ogg", "opus", "aac", "aif", "aiff", "dsf", "dff",
    )

    fun supportedExtension(fileName: String): String? {
        val dot = fileName.lastIndexOf('.')
        if (dot < 0 || dot == fileName.lastIndex) return null
        val ext = fileName.substring(dot + 1).lowercase(Locale.ROOT)
        return ext.takeIf { it in SUPPORTED_EXTENSIONS }
    }

    fun parse(input: InputStream, extensionHint: String): AudioHeaderInfo? {
        val ext = extensionHint.lowercase(Locale.ROOT)
        val buffer = ByteArray(65536)
        var totalRead = 0
        while (totalRead < buffer.size) {
            val n = input.read(buffer, totalRead, buffer.size - totalRead)
            if (n <= 0) break
            totalRead += n
        }
        if (totalRead < 12) return null
        return parseBytes(buffer, totalRead, ext)
    }

    fun parseBytes(data: ByteArray, length: Int = data.size, extensionHint: String = ""): AudioHeaderInfo? {
        if (length < 12) return null
        var offset = 0

        // Skip optional leading ID3v2 tag (sometimes prepended to FLAC or WAV files).
        if (data[0] == 'I'.code.toByte() && data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte() && length >= 10) {
            val id3Size = ((data[6].toInt() and 0x7F) shl 21) or
                ((data[7].toInt() and 0x7F) shl 14) or
                ((data[8].toInt() and 0x7F) shl 7) or
                (data[9].toInt() and 0x7F)
            offset = 10 + id3Size
            if (offset + 12 > length) return null
        }

        return when {
            matchesAscii(data, offset, "fLaC") -> parseFlac(data, offset, length)
            matchesAscii(data, offset, "RIFF") && matchesAscii(data, offset + 8, "WAVE") ->
                parseWav(data, offset, length)
            matchesAscii(data, offset, "DSD ") -> parseDsf(data, offset, length)
            matchesAscii(data, offset, "FRM8") -> AudioHeaderInfo(
                format = "dff",
                sampleRate = 2_822_400,
                bitDepth = 1,
                channels = 2,
                isDsd = true,
            )
            else -> null
        }
    }

    private fun parseFlac(data: ByteArray, start: Int, length: Int): AudioHeaderInfo? {
        var pos = start + 4
        if (pos + 4 > length) return null

        while (pos + 4 <= length) {
            val header0 = data[pos].toInt() and 0xFF
            val isLast = (header0 and 0x80) != 0
            val blockType = header0 and 0x7F
            val blockSize = ((data[pos + 1].toInt() and 0xFF) shl 16) or
                ((data[pos + 2].toInt() and 0xFF) shl 8) or
                (data[pos + 3].toInt() and 0xFF)
            pos += 4

            if (blockType == 0 && blockSize >= 18 && pos + 18 <= length) {
                // STREAMINFO bytes 10..17 contain sampleRate (20b), channels-1 (3b), bps-1 (5b), totalSamples (36b).
                val b10 = data[pos + 10].toInt() and 0xFF
                val b11 = data[pos + 11].toInt() and 0xFF
                val b12 = data[pos + 12].toInt() and 0xFF
                val b13 = data[pos + 13].toInt() and 0xFF
                val b14 = data[pos + 14].toLong() and 0xFF
                val b15 = data[pos + 15].toLong() and 0xFF
                val b16 = data[pos + 16].toLong() and 0xFF
                val b17 = data[pos + 17].toLong() and 0xFF

                val sampleRate = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
                val channels = ((b12 ushr 1) and 0x07) + 1
                val bitDepth = (((b12 and 0x01) shl 4) or (b13 ushr 4)) + 1
                val totalSamples = ((b13.toLong() and 0x0F) shl 32) or
                    (b14 shl 24) or (b15 shl 16) or (b16 shl 8) or b17

                if (sampleRate <= 0) return null
                val durationMs = if (totalSamples > 0) (totalSamples * 1000L) / sampleRate else null
                return AudioHeaderInfo(
                    format = "flac",
                    sampleRate = sampleRate,
                    bitDepth = bitDepth,
                    channels = channels,
                    durationMs = durationMs,
                    isDsd = false,
                )
            }

            if (isLast) break
            pos += blockSize
        }
        return null
    }

    private fun parseWav(data: ByteArray, start: Int, length: Int): AudioHeaderInfo? {
        var pos = start + 12
        var sampleRate: Int? = null
        var channels: Int? = null
        var bitDepth: Int? = null
        var byteRate: Int? = null
        var dataSize: Long? = null

        while (pos + 8 <= length) {
            val chunkId = String(data, pos, 4, Charsets.US_ASCII)
            val chunkSize = readUInt32LE(data, pos + 4)
            pos += 8

            if (chunkId == "fmt " && chunkSize >= 16 && pos + 16 <= length) {
                channels = readUInt16LE(data, pos + 2)
                sampleRate = readUInt32LE(data, pos + 4).toInt()
                byteRate = readUInt32LE(data, pos + 8).toInt()
                bitDepth = readUInt16LE(data, pos + 14)
            } else if (chunkId == "data") {
                dataSize = chunkSize
                if (sampleRate != null) break
            }

            val paddedSize = chunkSize + (chunkSize and 1L)
            if (paddedSize < 0 || pos + paddedSize > Int.MAX_VALUE) break
            pos += paddedSize.toInt()
        }

        val sr = sampleRate?.takeIf { it > 0 } ?: return null
        val ch = channels?.takeIf { it > 0 } ?: 2
        val br = byteRate?.takeIf { it > 0 }
        val durationMs = if (dataSize != null && br != null) (dataSize * 1000L) / br else null
        return AudioHeaderInfo(
            format = "wav",
            sampleRate = sr,
            bitDepth = bitDepth?.takeIf { it > 0 },
            channels = ch,
            durationMs = durationMs,
            isDsd = false,
        )
    }

    private fun parseDsf(data: ByteArray, start: Int, length: Int): AudioHeaderInfo? {
        val fmtStart = start + 28
        if (fmtStart + 52 > length || !matchesAscii(data, fmtStart, "fmt ")) {
            return AudioHeaderInfo(format = "dsf", sampleRate = 2_822_400, bitDepth = 1, channels = 2, isDsd = true)
        }
        val channels = readUInt32LE(data, fmtStart + 24).toInt().coerceAtLeast(1)
        val sampleRate = readUInt32LE(data, fmtStart + 28).toInt().coerceAtLeast(2_822_400)
        val bitDepth = readUInt32LE(data, fmtStart + 32).toInt().coerceAtLeast(1)
        val sampleCount = readInt64LE(data, fmtStart + 40)
        val durationMs = if (sampleRate > 0 && sampleCount > 0) (sampleCount * 1000L) / sampleRate else null
        return AudioHeaderInfo(
            format = "dsf",
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
            durationMs = durationMs,
            isDsd = true,
        )
    }

    private fun matchesAscii(data: ByteArray, offset: Int, expected: String): Boolean {
        if (offset < 0 || offset + expected.length > data.size) return false
        for (i in expected.indices) {
            if (data[offset + i] != expected[i].code.toByte()) return false
        }
        return true
    }

    private fun readUInt16LE(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun readUInt32LE(data: ByteArray, offset: Int): Long =
        (data[offset].toLong() and 0xFF) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)

    private fun readInt64LE(data: ByteArray, offset: Int): Long =
        readUInt32LE(data, offset) or (readUInt32LE(data, offset + 4) shl 32)
}

package dev.sonder.mobile.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RustPlaybackPcmHelpersTest {
    @Test
    fun pcmBytesToFloatArrayDecodesLittleEndianFloat32Samples() {
        val expected = floatArrayOf(0.0f, 1.0f, -1.0f, 0.5f, -0.25f)
        val buffer = ByteBuffer.allocate(expected.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in expected) {
            buffer.putFloat(sample)
        }

        val decoded = pcmBytesToFloatArray(buffer.array())
        assertArrayEquals(expected, decoded, 0.0f)
    }

    @Test
    fun pcmBytesToFloatArrayHandlesEmptyAndTruncatedInput() {
        assertEquals(0, pcmBytesToFloatArray(ByteArray(0)).size)
        assertEquals(0, pcmBytesToFloatArray(byteArrayOf(0x01, 0x02, 0x03)).size)

        val single = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
        single.putFloat(0.75f)
        single.put(0x7F.toByte())
        single.put(0x7F.toByte())

        val decoded = pcmBytesToFloatArray(single.array())
        assertArrayEquals(floatArrayOf(0.75f), decoded, 0.0f)
    }

    @Test
    fun shouldAdvanceAfterEofRequiresNonZeroWrittenBytes() {
        assertFalse(shouldAdvanceAfterEof(0L))
        assertFalse(shouldAdvanceAfterEof(-1L))
        assertTrue(shouldAdvanceAfterEof(4L))
        assertTrue(shouldAdvanceAfterEof(16_384L))
    }
}

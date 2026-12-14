package dev.sonder.mobile.dac

/** Fake DAC transport recording writes and answering queries from a responder lambda. */
internal class FakeDacTransport(
    private val responder: (ByteArray) -> ByteArray? = { null },
) : DacTransport {
    override val isConnected: Boolean = true
    override val reportSize: Int = 64

    val sent: MutableList<ByteArray> = mutableListOf()
    val requests: MutableList<ByteArray> = mutableListOf()

    override suspend fun send(data: ByteArray, timeoutMs: Int): Boolean {
        sent += data.copyOf()
        return true
    }

    override suspend fun receive(expectedSize: Int, timeoutMs: Int): ByteArray? = null

    override suspend fun transceive(
        request: ByteArray,
        expectedSize: Int,
        timeoutMs: Int,
    ): ByteArray? {
        requests += request.copyOf()
        return responder(request)
    }

    override suspend fun close() = Unit
}

internal fun cbReply(command: Int, payload: ByteArray, size: Int = 64): ByteArray {
    val reply = ByteArray(size)
    reply[0] = 0x4B
    reply[1] = 0x80.toByte()
    reply[2] = command.toByte()
    reply[3] = payload.size.toByte()
    payload.copyInto(reply, destinationOffset = 4, endIndex = minOf(payload.size, size - 4))
    return reply
}

internal fun cbPayload(vararg bytes: Int): ByteArray = ByteArray(bytes.size) { bytes[it].toByte() }

internal fun putU16Le(buffer: ByteArray, offset: Int, value: Int) {
    buffer[offset] = (value and 0xFF).toByte()
    buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
}

internal fun putU16Be(buffer: ByteArray, offset: Int, value: Int) {
    buffer[offset] = ((value ushr 8) and 0xFF).toByte()
    buffer[offset + 1] = (value and 0xFF).toByte()
}

internal fun i16(value: Int): Int = value and 0xFFFF

internal val testCbProfile = DacProfile(
    id = "test_cb",
    brand = "EPZ",
    model = "TP35 Pro",
    vendorId = 0x3302,
    productId = 0x43E6,
    family = DacProtocolFamily.CB,
    schemeNo = "16",
    bandCount = 8,
    sampleRate = 96_000,
    supportsDacFilter = true,
)

/**
 * Replies to every CB query a full readState() issues. [readState] now fails fast on a silent
 * dongle, so codec tests need a complete, header-correct responder; individual tests override
 * only the field they assert on.
 */
internal fun cbResponder(
    firmware: String = "1.2.3",
    bandZeroFrequency: Int = 1_000,
    bandZeroGainRaw: Int = 512,
    bandZeroQ: Int = 256,
    rightBalanceMap: Int = 0,
    rightBalanceQ8_8: Int? = null,
): (ByteArray) -> ByteArray? = responder@{ request ->
    when (request[2].toInt() and 0xFF) {
        0x0C -> cbReply(0x0C, firmware.toByteArray())
        0x03 -> cbReply(0x03, cbPayload(0x00, 0x80, 0x01)).apply { putU16Le(this, 4, 384) }
        0x11 -> cbReply(0x11, cbPayload(2))
        0x19 -> cbReply(0x19, cbPayload(1))
        0x1D -> cbReply(0x1D, cbPayload(0))
        0x16 -> {
            val rightChannel = (request[4].toInt() and 0xFF) == 1
            val reply = cbReply(0x16, cbPayload(0, 0, 0, 0, 0, 0))
            if (rightBalanceQ8_8 != null) {
                if (rightChannel) putU16Le(reply, 5, i16(rightBalanceQ8_8))
            } else {
                putU16Be(reply, 6, if (rightChannel) rightBalanceMap else 0)
            }
            reply
        }
        0x09 -> {
            val bandIndex = request[5].toInt() and 0xFF
            if (bandIndex != 0) return@responder null
            ByteArray(64).apply {
                this[0] = 0x4B
                this[1] = 0x80.toByte()
                this[2] = 0x09
                this[3] = 24
                putU16Le(this, 28, bandZeroFrequency)
                putU16Le(this, 30, bandZeroQ)
                putU16Le(this, 32, bandZeroGainRaw)
                this[34] = DacFilterType.PEAK.cbCode.toByte()
            }
        }
        0x0E -> cbReply(0x0E, cbPayload(0x12, 0x34, 0x56, 0x78))
        0x85 -> cbReply(0x85, cbPayload(42))
        0x18 -> cbReply(0x18, cbPayload(1))
        else -> null
    }
}

internal val testKtSixBandProfile = DacProfile(
    id = "test_kt6",
    brand = "TINHIFI",
    model = "HUO",
    vendorId = 0x3302,
    productId = 0x233D,
    family = DacProtocolFamily.KT0231H,
    schemeNo = "19",
    bandCount = 6,
    sampleRate = 48_000,
)

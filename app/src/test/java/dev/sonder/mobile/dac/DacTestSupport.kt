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

    override fun close() = Unit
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

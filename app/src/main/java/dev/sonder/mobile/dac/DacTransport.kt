package dev.sonder.mobile.dac

/**
 * Platform-neutral handle to a DAC's vendor command channel (USB HID interrupt pipes or
 * EP0 control transfers). Implementations are owned by the control session and serialise IO.
 */
interface DacTransport {
    val isConnected: Boolean
    val reportSize: Int

    suspend fun send(data: ByteArray, timeoutMs: Int = 1_000): Boolean

    suspend fun receive(expectedSize: Int = reportSize, timeoutMs: Int = 1_000): ByteArray?

    suspend fun transceive(
        request: ByteArray,
        expectedSize: Int = reportSize,
        timeoutMs: Int = 1_000,
    ): ByteArray? {
        if (!send(request, timeoutMs)) return null
        return receive(expectedSize, timeoutMs)
    }

    /** Discards unsolicited frames (knob turns, stale replies) before a query sequence. */
    suspend fun drainInput(maxPackets: Int = 8) {
        repeat(maxPackets) {
            val packet = receive(timeoutMs = 40) ?: return
            if (packet.isEmpty()) return
        }
    }

    suspend fun close()
}

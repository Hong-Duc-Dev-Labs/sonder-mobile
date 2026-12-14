package dev.sonder.mobile.dac

/**
 * Standard template for a vendor DSP family. Drivers only encode/decode wire packets; they
 * never touch Android USB APIs, so every packet layout is unit-testable with a fake transport.
 */
interface DacDriver {
    val family: DacProtocolFamily
    val displayName: String

    /** [state] refines capabilities with values probed from the device (volume, LED, ...). */
    fun capabilities(profile: DacProfile, state: DacDeviceState? = null): DacCapabilities

    suspend fun readState(transport: DacTransport, profile: DacProfile): DacDeviceState

    suspend fun writeBand(
        transport: DacTransport,
        profile: DacProfile,
        band: DacEqBand,
        globalGainDb: Double,
    ): Boolean

    suspend fun writeBands(
        transport: DacTransport,
        profile: DacProfile,
        bands: List<DacEqBand>,
        globalGainDb: Double,
    ): Boolean

    suspend fun saveToFlash(transport: DacTransport, profile: DacProfile): Boolean

    suspend fun resetEq(transport: DacTransport, profile: DacProfile): Boolean

    suspend fun setGlobalGain(transport: DacTransport, profile: DacProfile, gainDb: Double): Boolean = false

    suspend fun setDacFilter(transport: DacTransport, profile: DacProfile, filterIndex: Int): Boolean = false

    suspend fun setWorkMode(transport: DacTransport, profile: DacProfile, modeIndex: Int): Boolean = false

    suspend fun setOutputMode(transport: DacTransport, profile: DacProfile, modeIndex: Int): Boolean = false

    suspend fun setVolume(transport: DacTransport, profile: DacProfile, volume: Int): Boolean = false

    suspend fun setChannelBalance(transport: DacTransport, profile: DacProfile, balance: Int): Boolean = false

    suspend fun setLedMode(transport: DacTransport, profile: DacProfile, mode: Int): Boolean = false
}

/** Thrown when a DAC claims a supported family but never answers the vendor protocol. */
class DacProtocolException(message: String) : IllegalStateException(message)

object DacDriverFactory {
    fun create(family: DacProtocolFamily): DacDriver = when (family) {
        DacProtocolFamily.CB -> CbDacDriver()
        DacProtocolFamily.KT02H20 -> KtDacDriver(isSixBand = false)
        DacProtocolFamily.KT0231H -> KtDacDriver(isSixBand = true)
        DacProtocolFamily.CX31993 -> Cx31993DacDriver()
        DacProtocolFamily.GM55 -> Gm55DacDriver()
    }
}

internal object DacBytePack {
    fun u16Le(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    fun u16Be(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = ((value ushr 8) and 0xFF).toByte()
        buffer[offset + 1] = (value and 0xFF).toByte()
    }

    fun i32Le(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buffer[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buffer[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    fun i24Le(buffer: ByteArray, offset: Int, value: Int) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buffer[offset + 2] = ((value ushr 16) and 0xFF).toByte()
    }

    fun getU16Le(buffer: ByteArray, offset: Int): Int {
        if (offset + 1 >= buffer.size) return 0
        return (buffer[offset].toInt() and 0xFF) or ((buffer[offset + 1].toInt() and 0xFF) shl 8)
    }

    fun getI16Le(buffer: ByteArray, offset: Int): Int {
        val raw = getU16Le(buffer, offset)
        return if (raw and 0x8000 != 0) raw or -0x10000 else raw
    }

    fun getU16Be(buffer: ByteArray, offset: Int): Int {
        if (offset + 1 >= buffer.size) return 0
        return ((buffer[offset].toInt() and 0xFF) shl 8) or (buffer[offset + 1].toInt() and 0xFF)
    }

    fun fixed(reportSize: Int, vararg prefix: Int): ByteArray {
        val out = ByteArray(reportSize)
        for (i in prefix.indices) {
            if (i >= out.size) break
            out[i] = (prefix[i] and 0xFF).toByte()
        }
        return out
    }
}

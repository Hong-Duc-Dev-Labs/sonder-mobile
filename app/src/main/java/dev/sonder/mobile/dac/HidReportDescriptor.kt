package dev.sonder.mobile.dac

/** Usage-page summary extracted from a HID report descriptor (vendor vs. consumer control). */
data class HidUsageSummary(
    val hasVendorPage: Boolean = false,
    val hasConsumerPage: Boolean = false,
)

/**
 * Minimal HID report-descriptor scanner: detects vendor-defined usage pages (0xFF00-0xFFFF) and
 * consumer-control pages (0x0C). Vendors put DSP control reports on the vendor interface; the
 * consumer interface is usually a wired-remote volume/adapter channel and must not be claimed.
 */
object HidReportDescriptor {
    private const val TYPE_GLOBAL = 1
    private const val TYPE_LOCAL = 2
    private const val TAG_USAGE_PAGE = 0

    fun scan(descriptor: ByteArray): HidUsageSummary {
        var index = 0
        var usagePage = 0
        var hasVendorPage = false
        var hasConsumerPage = false

        while (index < descriptor.size) {
            val prefix = descriptor[index].toInt() and 0xFF
            if (prefix == 0xFE) {
                // Long item: data size follows the prefix, then the item tag.
                if (index + 2 >= descriptor.size) break
                val dataSize = descriptor[index + 1].toInt() and 0xFF
                index += 3 + dataSize
                continue
            }
            val sizeCode = prefix and 0x03
            val itemSize = if (sizeCode == 3) 4 else sizeCode
            val type = (prefix shr 2) and 0x03
            val tag = (prefix shr 4) and 0x0F
            val data = readUnsignedLittleEndian(descriptor, index + 1, itemSize)

            if (type == TYPE_GLOBAL && tag == TAG_USAGE_PAGE) {
                usagePage = data
                if (usagePage in 0xFF00..0xFFFF) hasVendorPage = true
                if (usagePage == 0x0C) hasConsumerPage = true
            } else if (type == TYPE_LOCAL && tag == TAG_USAGE_PAGE && itemSize > 0) {
                // Local usage items are not page switches; ignore them.
            }

            index += 1 + itemSize
        }
        return HidUsageSummary(hasVendorPage = hasVendorPage, hasConsumerPage = hasConsumerPage)
    }

    private fun readUnsignedLittleEndian(buffer: ByteArray, offset: Int, size: Int): Int {
        var value = 0
        for (i in 0 until size.coerceAtMost(4)) {
            val position = offset + i
            if (position >= buffer.size) break
            value = value or ((buffer[position].toInt() and 0xFF) shl (8 * i))
        }
        return value
    }
}

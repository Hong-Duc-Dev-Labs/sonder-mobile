package dev.sonder.mobile.dac

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HidReportDescriptorTest {

    @Test
    fun detectsVendorDefinedUsagePage() {
        val descriptor = bytes(
            0x06, 0x00, 0xFF, // Usage Page (Vendor Defined 0xFF00)
            0x09, 0x01, // Usage (0x01)
            0xA1, 0x01, // Collection (Application)
            0x85, 0x4B, // Report ID 0x4B
            0x09, 0x02,
            0x15, 0x00,
            0x26, 0xFF, 0x00,
            0x75, 0x08,
            0x95, 0x40,
            0x91, 0x02, // Output
            0xC0,
        )

        val summary = HidReportDescriptor.scan(descriptor)
        assertTrue(summary.hasVendorPage)
        assertFalse(summary.hasConsumerPage)
    }

    @Test
    fun flagsConsumerControlInterfaceAsWiredRemote() {
        val descriptor = bytes(
            0x05, 0x0C, // Usage Page (Consumer)
            0x09, 0xE9, // Volume Increment
            0xA1, 0x01,
            0x15, 0x00,
            0x25, 0x01,
            0x75, 0x01,
            0x95, 0x01,
            0x09, 0xE9,
            0x81, 0x02,
            0xC0,
        )

        val summary = HidReportDescriptor.scan(descriptor)
        assertTrue(summary.hasConsumerPage)
        assertFalse(summary.hasVendorPage)
    }

    @Test
    fun skipsLongItemsWithoutMisreadingFollowingPages() {
        val descriptor = bytes(
            0xFE, 0x02, 0x10, 0xAA, 0xBB, // Long item, 2 data bytes
            0x06, 0x00, 0xFF, // Usage Page (Vendor Defined 0xFF00)
            0xA1, 0x01,
            0xC0,
        )

        val summary = HidReportDescriptor.scan(descriptor)
        assertTrue(summary.hasVendorPage)
    }

    @Test
    fun truncatedDescriptorsDoNotCrash() {
        val summary = HidReportDescriptor.scan(bytes(0x06, 0x00))
        assertFalse(summary.hasVendorPage)
        assertFalse(summary.hasConsumerPage)
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}

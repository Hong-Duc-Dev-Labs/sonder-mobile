package dev.sonder.mobile.dac

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DacProfileRegistryTest {

    private val registry = DacProfileRegistry()

    private fun descriptor(
        vendorId: Int,
        productId: Int,
        name: String? = null,
    ) = DacUsbDeviceDescriptor(
        deviceKey = "$vendorId:$productId",
        vendorId = vendorId,
        productId = productId,
        productName = name,
        manufacturerName = null,
        hasHidInterface = true,
        hasAudioInterface = true,
    )

    @Test
    fun matchesCuratedProfileByVidPid() {
        val profile = registry.match(descriptor(0x3302, 0x5076, "USB Audio"))

        assertNotNull(profile)
        assertEquals("epz_tp13", profile!!.id)
        assertEquals(DacProtocolFamily.CB, profile.family)
        assertEquals("11", profile.schemeNo)
    }

    @Test
    fun nameAliasWinsOverSharedWalkPlayVid() {
        // Same VID, no PID entry: only the product name identifies the KT02H20 bridge.
        val profile = registry.match(descriptor(0x3302, 0x2FF0, "TANCHJIM BUNNY DSP"))

        assertNotNull(profile)
        assertEquals("tanchjim_bunny_dsp", profile!!.id)
        assertEquals(DacProtocolFamily.KT02H20, profile.family)
        assertEquals(false, profile.compensate2X)
    }

    @Test
    fun unknownWalkPlayPidFallsBackToGenericCbProfile() {
        val profile = registry.match(descriptor(0x0762, 0x1234, "USB Audio"))

        assertNotNull(profile)
        assertEquals(DacProtocolFamily.CB, profile!!.family)
        assertEquals("vendor-heuristic", profile.source)
        assertEquals(10, profile.bandCount)
    }

    @Test
    fun nameHeuristicsCoverCx31993AndKt0231h() {
        val cx = registry.match(descriptor(0x1B3F, 0x2008, "CX31993 USB Audio"))
        assertEquals(DacProtocolFamily.CX31993, cx?.family)
        assertEquals(9, cx?.bandCount)

        val kt = registry.match(descriptor(0x1234, 0x5678, "KT0231H Hi-Res DAC"))
        assertEquals(DacProtocolFamily.KT0231H, kt?.family)
        assertEquals(6, kt?.bandCount)
        assertEquals(48_000, kt?.sampleRate)
    }

    @Test
    fun fiioAndUnknownVendorsStayUnsupported() {
        assertNull(registry.match(descriptor(0x2972, 0x0004, "FiiO KA17")))
        assertNull(registry.match(descriptor(0x1234, 0x0001, "Generic USB Audio")))
    }

    @Test
    fun profilesCoverEverySupportedFamily() {
        val families = DacProfileRegistry.DEFAULT_PROFILES.map { it.family }.toSet()
        assertTrue(families.containsAll(DacProtocolFamily.entries))
    }

    @Test
    fun normalizationIgnoresCaseSeparatorsAndSpaces() {
        assertEquals("tanchjim space ii", DacProfileRegistry.normalize(" TANCHJIM-SPACE   II "))
        assertEquals("chu2 dsp", DacProfileRegistry.normalize("CHU2_DSP"))
    }
}

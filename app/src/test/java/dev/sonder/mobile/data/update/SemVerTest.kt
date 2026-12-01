package dev.sonder.mobile.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerTest {

    @Test
    fun `parses standard and v-prefixed versions`() {
        assertEquals(SemVer(0, 1, 0), SemVer.parse("0.1.0"))
        assertEquals(SemVer(0, 1, 1), SemVer.parse("v0.1.1"))
        assertEquals(SemVer(1, 2, 3), SemVer.parse("V1.2.3+build.42"))
        assertEquals(SemVer(2, 0, 0), SemVer.parse("2.0"))
        assertNull(SemVer.parse("invalid"))
        assertNull(SemVer.parse(""))
    }

    @Test
    fun `compares multi-digit segments numerically`() {
        assertTrue(SemVer.isNewer("v0.1.1", "0.1.0"))
        assertTrue(SemVer.isNewer("0.2.0", "0.1.0"))
        assertTrue(SemVer.isNewer("0.10.0", "0.2.0"))
        assertTrue(SemVer.isNewer("1.0.0", "0.99.99"))
        assertFalse(SemVer.isNewer("0.1.0", "0.1.0"))
        assertFalse(SemVer.isNewer("v0.1.0", "0.1.1"))
    }

    @Test
    fun `handles pre-release precedence per SemVer 2_0_0`() {
        assertTrue(SemVer.isNewer("0.1.0", "0.1.0-beta.1"))
        assertFalse(SemVer.isNewer("0.1.0-beta.1", "0.1.0"))
        assertTrue(SemVer.isNewer("0.1.0-beta.2", "0.1.0-beta.1"))
        assertTrue(SemVer.isNewer("0.1.0-beta.10", "0.1.0-beta.2"))
        assertTrue(SemVer.isNewer("0.1.0-rc.1", "0.1.0-beta.99"))
        assertTrue(SemVer.isNewer("0.1.0-beta.1", "0.1.0-alpha.1"))
        assertTrue(SemVer.isNewer("0.2.0-alpha.1", "0.1.0"))
    }
}

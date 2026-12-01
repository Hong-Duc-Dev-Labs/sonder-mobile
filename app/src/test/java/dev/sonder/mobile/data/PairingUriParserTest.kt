package dev.sonder.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingUriParserTest {
    private val validFp = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

    @Test
    fun parsesValidPairingUri() {
        val uri = "sonder://pair?host=192.168.1.50&port=48210&code=abc_123-XYZ&fp=$validFp&name=Studio%20PC"
        val res = PairingUriParser.parse(uri).getOrThrow()
        assertEquals("192.168.1.50", res.host)
        assertEquals(48210, res.port)
        assertEquals("abc_123-XYZ", res.code)
        assertEquals(validFp, res.fingerprint)
        assertEquals("Studio PC", res.serverName)
    }

    @Test
    fun rejectsBadSchemePortAndFingerprint() {
        assertTrue(PairingUriParser.parse("https://pair?host=1.2.3.4&port=48210&code=x&fp=$validFp").isFailure)
        assertTrue(PairingUriParser.parse("sonder://pair?host=1.2.3.4&port=80&code=x&fp=$validFp").isFailure)
        assertTrue(PairingUriParser.parse("sonder://pair?host=1.2.3.4&port=48210&code=x&fp=nothex").isFailure)
        assertTrue(PairingUriParser.parse("sonder://pair?host=1.2.3.4&port=48210&fp=$validFp").isFailure)
    }
}

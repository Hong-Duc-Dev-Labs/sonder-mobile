package dev.sonder.mobile.data

import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertificateException

class PinnedTlsFactoryTest {

    @Test
    fun verifiesExactSpkiFingerprintAndRejectsMismatch() {
        val certA = HeldCertificate.Builder()
            .ecdsa256()
            .commonName("Sonder Local Server")
            .build()
        val certB = HeldCertificate.Builder()
            .ecdsa256()
            .commonName("Attacker Server")
            .build()

        val fpA = PinnedTlsFactory.spkiSha256(certA.certificate)
        assertEquals(64, fpA.length)
        assertTrue(PinnedTlsFactory.verifyCertificate(certA.certificate, fpA))
        assertTrue(PinnedTlsFactory.verifyCertificate(certA.certificate, fpA.uppercase()))
        assertFalse(PinnedTlsFactory.verifyCertificate(certB.certificate, fpA))

        val tm = PinnedTlsFactory.trustManager(fpA)
        tm.checkServerTrusted(arrayOf(certA.certificate), "ECDHE_ECDSA")

        var rejected = false
        try {
            tm.checkServerTrusted(arrayOf(certB.certificate), "ECDHE_ECDSA")
        } catch (_: CertificateException) {
            rejected = true
        }
        assertTrue("Mismatched certificate must throw CertificateException", rejected)
    }
}

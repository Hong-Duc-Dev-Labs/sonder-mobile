package dev.sonder.mobile.data

import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * SPKI SHA-256 certificate pinning for Sonder Desktop's self-signed TLS certificate.
 * Shared across [SonderApiClient], Coil image loader, and Media3 `OkHttpDataSource.Factory`.
 */
object PinnedTlsFactory {

    /** Computes lowercase hex SHA-256 of the certificate's DER SubjectPublicKeyInfo (SPKI). */
    fun spkiSha256(cert: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded)
        return digest.joinToString(separator = "") { "%02x".format(it) }
    }

    /** Constant-time verification of `cert`'s SPKI SHA-256 against `expectedHex`. */
    fun verifyCertificate(cert: X509Certificate, expectedHex: String): Boolean {
        val actual = hexToBytes(spkiSha256(cert)) ?: return false
        val expected = hexToBytes(expectedHex.trim().lowercase()) ?: return false
        return MessageDigest.isEqual(actual, expected)
    }

    fun trustManager(expectedSpkiSha256: String): X509TrustManager {
        val normalized = expectedSpkiSha256.trim().lowercase()
        return object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw CertificateException("Client certificates are not used")
            }

            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val leaf = chain?.firstOrNull()
                    ?: throw CertificateException("Empty server certificate chain")
                if (!verifyCertificate(leaf, normalized)) {
                    throw CertificateException("Server SPKI SHA-256 fingerprint mismatch")
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
    }

    fun hostnameVerifier(expectedSpkiSha256: String): HostnameVerifier {
        val normalized = expectedSpkiSha256.trim().lowercase()
        return HostnameVerifier { _, session ->
            val leaf = runCatching {
                session.peerCertificates.firstOrNull() as? X509Certificate
            }.getOrNull() ?: return@HostnameVerifier false
            verifyCertificate(leaf, normalized)
        }
    }

    /**
     * Builds an [OkHttpClient] pinned to `expectedSpkiSha256` with header-only Bearer auth
     * (never appending tokens to query strings).
     */
    fun buildPinnedClient(
        expectedSpkiSha256: String,
        bearerTokenProvider: () -> String? = { null },
    ): OkHttpClient {
        val tm = trustManager(expectedSpkiSha256)
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(tm), SecureRandom())
        }
        return OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, tm)
            .hostnameVerifier(hostnameVerifier(expectedSpkiSha256))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val token = bearerTokenProvider()?.takeIf { it.isNotBlank() }
                val request = if (token != null) {
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer $token")
                        .build()
                } else {
                    chain.request()
                }
                chain.proceed(request)
            }
            .build()
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length != 64) return null
        val out = ByteArray(32)
        for (i in 0 until 32) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}

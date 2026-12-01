package dev.sonder.mobile.data

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

data class PairingPayload(
    val host: String,
    val port: Int,
    val code: String,
    val fingerprint: String,
    val serverName: String,
)

/**
 * Parses `sonder://pair?host=<ip>&port=<port>&code=<secret>&fp=<sha256>&name=<name>` URIs
 * emitted by Sonder Desktop's QR generator.
 */
object PairingUriParser {
    private val hexRegex = Regex("^[0-9a-f]{64}$")

    fun parse(raw: String): Result<PairingPayload> {
        val trimmed = raw.trim()
        val uri = runCatching { URI(trimmed) }.getOrElse {
            return Result.failure(IllegalArgumentException("Malformed pairing URI"))
        }
        if (!uri.scheme.equals("sonder", ignoreCase = true) ||
            !uri.host.equals("pair", ignoreCase = true)
        ) {
            return Result.failure(IllegalArgumentException("Unsupported URI scheme or host"))
        }

        val query = uri.rawQuery.orEmpty()
        val params = query
            .split('&')
            .filter { it.isNotEmpty() }
            .associate { pair ->
                val idx = pair.indexOf('=')
                if (idx < 0) {
                    decode(pair) to ""
                } else {
                    decode(pair.substring(0, idx)) to decode(pair.substring(idx + 1))
                }
            }

        val host = params["host"]?.trim().orEmpty()
        if (host.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing host"))
        }
        val port = params["port"]?.toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("Missing or invalid port"))
        if (port !in 1024..65535) {
            return Result.failure(IllegalArgumentException("Port out of range: $port"))
        }
        val code = params["code"]?.trim().orEmpty()
        if (code.isEmpty()) {
            return Result.failure(IllegalArgumentException("Missing pairing code"))
        }
        val fp = params["fp"]?.trim()?.lowercase().orEmpty()
        if (!hexRegex.matches(fp)) {
            return Result.failure(IllegalArgumentException("Invalid SHA-256 fingerprint"))
        }
        val serverName = params["name"]?.trim().orEmpty().ifEmpty { host }

        return Result.success(
            PairingPayload(
                host = host,
                port = port,
                code = code,
                fingerprint = fp,
                serverName = serverName,
            ),
        )
    }

    private fun decode(s: String): String =
        URLDecoder.decode(s, StandardCharsets.UTF_8.name())
}

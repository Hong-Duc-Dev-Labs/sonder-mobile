package dev.sonder.mobile.data.local

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.security.MessageDigest
import java.util.Locale

/**
 * Extracts dominant vivid `#rrggbb` colors from album art using the same hue-bucket algorithm
 * as Sonder Desktop (`crates/sonder-library/src/art.rs::cover_colors`).
 */
object ArtColorExtractor {
    private const val MIN_CHROMA = 28
    private const val MIN_VALUE = 40
    private const val MIN_SHARE = 0.04f
    private const val HUE_BUCKETS = 12
    private const val MAX_COVER_COLORS = 4

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    fun extractCoverColorsFromBytes(imageBytes: ByteArray): List<String> {
        val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) ?: return emptyList()
        return try {
            val scaled = if (decoded.width == 32 && decoded.height == 32) {
                decoded
            } else {
                Bitmap.createScaledBitmap(decoded, 32, 32, true)
            }
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            if (scaled !== decoded) scaled.recycle()
            extractCoverColors(pixels)
        } finally {
            decoded.recycle()
        }
    }

    fun extractCoverColors(argbPixels: IntArray): List<String> {
        if (argbPixels.isEmpty()) return emptyList()
        val total = argbPixels.size.toFloat()
        val counts = IntArray(HUE_BUCKETS)
        val sumChroma = LongArray(HUE_BUCKETS)
        val sumR = LongArray(HUE_BUCKETS)
        val sumG = LongArray(HUE_BUCKETS)
        val sumB = LongArray(HUE_BUCKETS)

        for (argb in argbPixels) {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val chroma = max - min
            if (chroma < MIN_CHROMA || max < MIN_VALUE) continue

            val bucket = hueBucket(r, g, b, max, chroma)
            counts[bucket] += 1
            sumChroma[bucket] += chroma.toLong()
            sumR[bucket] += r.toLong()
            sumG[bucket] += g.toLong()
            sumB[bucket] += b.toLong()
        }

        return (0 until HUE_BUCKETS)
            .filter { counts[it] > 0 && counts[it] / total >= MIN_SHARE }
            .sortedByDescending { sumChroma[it] }
            .take(MAX_COVER_COLORS)
            .map { bucket ->
                val n = counts[bucket]
                val r = (sumR[bucket] / n).toInt().coerceIn(0, 255)
                val g = (sumG[bucket] / n).toInt().coerceIn(0, 255)
                val b = (sumB[bucket] / n).toInt().coerceIn(0, 255)
                "#%02x%02x%02x".format(Locale.ROOT, r, g, b)
            }
    }

    private fun hueBucket(r: Int, g: Int, b: Int, max: Int, chroma: Int): Int {
        val c = chroma.toFloat()
        val hue = when (max) {
            r -> (((g - b) / c) % 6f + 6f) % 6f
            g -> (b - r) / c + 2f
            else -> (r - g) / c + 4f
        }
        return ((hue / 6f) * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
    }
}

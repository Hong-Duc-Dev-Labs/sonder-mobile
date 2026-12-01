package dev.sonder.mobile.data.local

import java.util.Locale

data class AlbumIdentity(
    val groupKey: String,
    val title: String,
    val artist: String?,
)

/**
 * Album grouping heuristics aligned with Sonder Desktop (`crates/sonder-library/src/group.rs`).
 */
object AlbumGrouping {
    private const val SEP = '\u001f'
    private val DISC_SUFFIX_REGEX = Regex(
        """(?i)(?:\s*[-:,]?\s*(?:\(|\[)?(?:cd|disc|disk)\s*\d+(?:\s*(?:of|/)\s*\d+)?(?:\s*-\s*[^)\]]+)?(?:\)|])?)$""",
    )
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun stripDiscSuffix(title: String): String {
        val trimmed = title.trimEnd()
        val stripped = DISC_SUFFIX_REGEX.replace(trimmed, "").trimEnd()
        return stripped.ifEmpty { trimmed }
    }

    fun normalize(value: String): String =
        WHITESPACE_REGEX.replace(value.trim().lowercase(Locale.ROOT), " ")

    fun computeAlbumIdentity(
        albumTag: String?,
        albumArtistTag: String?,
        trackArtistTag: String?,
        folderKey: String,
        folderName: String?,
    ): AlbumIdentity {
        val cleanAlbum = albumTag?.trim()?.takeIf { it.isNotEmpty() }
        val cleanAlbumArtist = albumArtistTag?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTrackArtist = trackArtistTag?.trim()?.takeIf { it.isNotEmpty() }

        val title = if (cleanAlbum != null) {
            stripDiscSuffix(cleanAlbum)
        } else {
            folderName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Album"
        }

        val groupKey = if (cleanAlbum != null && cleanAlbumArtist != null) {
            "aa$SEP${normalize(cleanAlbumArtist)}$SEP${normalize(title)}"
        } else {
            "dir$SEP${normalize(title)}$SEP$folderKey"
        }

        return AlbumIdentity(
            groupKey = groupKey,
            title = title,
            artist = cleanAlbumArtist ?: cleanTrackArtist,
        )
    }

    fun computeArtistId(artistName: String): Long {
        val norm = normalize(artistName)
        var hash = -0x340d631b7bdddcdbL
        for (ch in norm) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return (hash and Long.MAX_VALUE).coerceAtLeast(1L)
    }
}

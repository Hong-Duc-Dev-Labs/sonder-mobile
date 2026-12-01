package dev.sonder.mobile.data.update

/**
 * Semantic Version (SemVer 2.0.0) parser and comparator.
 * Handles optional leading `v`/`V`, multi-digit numeric segments, pre-release identifiers,
 * and ignores build metadata (`+...`) during precedence comparison.
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: List<String> = emptyList(),
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)

        // A normal version has higher precedence than a pre-release version.
        if (preRelease.isEmpty() && other.preRelease.isEmpty()) return 0
        if (preRelease.isEmpty()) return 1
        if (other.preRelease.isEmpty()) return -1

        val maxLen = maxOf(preRelease.size, other.preRelease.size)
        for (i in 0 until maxLen) {
            val a = preRelease.getOrNull(i) ?: return -1
            val b = other.preRelease.getOrNull(i) ?: return 1

            val aNum = a.toLongOrNull()
            val bNum = b.toLongOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // Numeric identifiers always have lower precedence than non-numeric.
                bNum != null -> 1
                else -> a.compareTo(b)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        private val VERSION_REGEX = Regex(
            """^[vV]?(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$""",
        )

        fun parse(raw: String): SemVer? {
            val match = VERSION_REGEX.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val pre = match.groupValues[4]
                .takeIf { it.isNotEmpty() }
                ?.split('.')
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            return SemVer(major = major, minor = minor, patch = patch, preRelease = pre)
        }

        fun isNewer(candidate: String, current: String): Boolean {
            val candidateVer = parse(candidate) ?: return false
            val currentVer = parse(current) ?: return false
            return candidateVer > currentVer
        }
    }
}

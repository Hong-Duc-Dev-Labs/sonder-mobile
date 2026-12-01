package dev.sonder.mobile.data.local

data class DiscoveredAudioFile(
    val documentUri: String,
    val folderKey: String,
    val folderName: String,
    val fileName: String,
    val extension: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val lrcUri: String? = null,
)

data class ScanDiff(
    val toAdd: List<DiscoveredAudioFile>,
    val toUpdate: List<Pair<Long, DiscoveredAudioFile>>,
    val toRemoveIds: List<Long>,
    val unchangedCount: Int,
) {
    val changed: Boolean
        get() = toAdd.isNotEmpty() || toUpdate.isNotEmpty() || toRemoveIds.isNotEmpty()
}

/**
 * Pure incremental diff comparing indexed `(lastModified, sizeBytes)` signatures against
 * discovered files in a root folder.
 */
fun computeScanDiff(
    existing: List<TrackSignatureTuple>,
    discovered: List<DiscoveredAudioFile>,
): ScanDiff {
    val existingByUri = existing.associateBy { it.documentUri }
    val seenUris = HashSet<String>(discovered.size)

    val toAdd = mutableListOf<DiscoveredAudioFile>()
    val toUpdate = mutableListOf<Pair<Long, DiscoveredAudioFile>>()
    var unchanged = 0

    for (file in discovered) {
        seenUris.add(file.documentUri)
        val prev = existingByUri[file.documentUri]
        if (prev == null) {
            toAdd.add(file)
        } else if (prev.lastModified != file.lastModified || prev.sizeBytes != file.sizeBytes) {
            toUpdate.add(prev.id to file)
        } else {
            unchanged++
        }
    }

    val toRemoveIds = existing
        .filter { it.documentUri !in seenUris }
        .map { it.id }

    return ScanDiff(
        toAdd = toAdd,
        toUpdate = toUpdate,
        toRemoveIds = toRemoveIds,
        unchangedCount = unchanged,
    )
}

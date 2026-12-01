package dev.sonder.mobile.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScanDiffTest {

    @Test
    fun skipsUnchangedTracksUpdatesModifiedAddsNewAndRemovesDeleted() {
        val existing = listOf(
            TrackSignatureTuple(id = 1L, documentUri = "content://a/1.flac", lastModified = 100L, sizeBytes = 1000L, albumId = 10L),
            TrackSignatureTuple(id = 2L, documentUri = "content://a/2.flac", lastModified = 200L, sizeBytes = 2000L, albumId = 10L),
            TrackSignatureTuple(id = 3L, documentUri = "content://a/3.flac", lastModified = 300L, sizeBytes = 3000L, albumId = 10L),
        )

        val discovered = listOf(
            DiscoveredAudioFile(
                documentUri = "content://a/1.flac",
                folderKey = "a",
                folderName = "Album",
                fileName = "1.flac",
                extension = "flac",
                lastModified = 100L,
                sizeBytes = 1000L,
            ),
            DiscoveredAudioFile(
                documentUri = "content://a/2.flac",
                folderKey = "a",
                folderName = "Album",
                fileName = "2.flac",
                extension = "flac",
                lastModified = 250L, // modified
                sizeBytes = 2100L,
            ),
            DiscoveredAudioFile(
                documentUri = "content://a/4.wav",
                folderKey = "a",
                folderName = "Album",
                fileName = "4.wav",
                extension = "wav",
                lastModified = 400L,
                sizeBytes = 4000L,
            ),
        )

        val diff = computeScanDiff(existing, discovered)
        assertEquals(1, diff.unchangedCount)
        assertEquals(1, diff.toAdd.size)
        assertEquals("content://a/4.wav", diff.toAdd.first().documentUri)
        assertEquals(1, diff.toUpdate.size)
        assertEquals(2L, diff.toUpdate.first().first)
        assertEquals(listOf(3L), diff.toRemoveIds)
        assertTrue(diff.changed)
    }
}

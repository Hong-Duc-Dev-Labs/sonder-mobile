package dev.sonder.mobile.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLibraryGroupingAndSearchTest {

    @Test
    fun albumGroupingStripsDiscSuffixAndGroupsByAlbumArtist() {
        assertEquals("Kind of Blue", AlbumGrouping.stripDiscSuffix("Kind of Blue (Disc 2)"))
        assertEquals("The Wall", AlbumGrouping.stripDiscSuffix("The Wall [CD1]"))
        assertEquals("Live", AlbumGrouping.stripDiscSuffix("Live - Disc 1 of 2"))

        val disc1 = AlbumGrouping.computeAlbumIdentity(
            albumTag = "The Wall (Disc 1)",
            albumArtistTag = "Pink Floyd",
            trackArtistTag = "Pink Floyd",
            folderKey = "f1",
            folderName = "CD1",
        )
        val disc2 = AlbumGrouping.computeAlbumIdentity(
            albumTag = "The Wall (Disc 2)",
            albumArtistTag = "Pink Floyd",
            trackArtistTag = "Pink Floyd",
            folderKey = "f2",
            folderName = "CD2",
        )
        assertEquals("The Wall", disc1.title)
        assertEquals(disc1.groupKey, disc2.groupKey)
    }

    @Test
    fun albumGroupingSeparatesSameTitleWithoutAlbumArtistAcrossFolders() {
        val a = AlbumGrouping.computeAlbumIdentity("Greatest Hits", null, "Artist A", "folderA", "Hits A")
        val b = AlbumGrouping.computeAlbumIdentity("Greatest Hits", null, "Artist B", "folderB", "Hits B")
        assertNotEquals(a.groupKey, b.groupKey)
    }

    @Test
    fun ftsQueryTokenizesSafely() {
        assertEquals("miles* davis*", LocalLibraryRepository.buildFtsPrefixQuery("Miles, Davis!"))
    }

    @Test
    fun lrcParserParsesSyncedAndMultipleTimestamps() {
        val raw = """
            [ar:Miles Davis]
            [00:12.50]First line
            [00:25.00][01:10.25]Chorus line
        """.trimIndent()
        val parsed = LrcParser.parse(raw)
        assertNotNull(parsed)
        assertTrue(parsed!!.synced)
        assertEquals("Local .lrc", parsed.source)
        assertEquals(3, parsed.lines.size)
        assertEquals(12_500L, parsed.lines[0].startMs)
        assertEquals("First line", parsed.lines[0].text)
        assertEquals(25_000L, parsed.lines[1].startMs)
        assertEquals(70_250L, parsed.lines[2].startMs)
    }

    @Test
    fun artColorExtractorExtractsVividColorsAndSkipsGreyscale() {
        val red = 0xFFE03030.toInt()
        val grey = 0xFF808080.toInt()
        val pixels = IntArray(64) { if (it < 32) red else grey }
        val colors = ArtColorExtractor.extractCoverColors(pixels)
        assertEquals(listOf("#e03030"), colors)
    }

    @Test
    fun sourceModeResolutionFollowsAutoLocalAndDesktopRules() {
        assertEquals(
            ActiveLibrarySource.Desktop,
            resolveActiveLibrarySource(LibrarySourceMode.Auto, desktopConnected = true, desktopPaired = true, hasLocalTracks = true),
        )
        assertEquals(
            ActiveLibrarySource.Local,
            resolveActiveLibrarySource(LibrarySourceMode.Auto, desktopConnected = false, desktopPaired = true, hasLocalTracks = true),
        )
        assertEquals(
            ActiveLibrarySource.Local,
            resolveActiveLibrarySource(LibrarySourceMode.Local, desktopConnected = true, desktopPaired = true, hasLocalTracks = true),
        )
        assertEquals(
            ActiveLibrarySource.None,
            resolveActiveLibrarySource(LibrarySourceMode.Auto, desktopConnected = false, desktopPaired = false, hasLocalTracks = false),
        )
    }
}

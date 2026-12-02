package dev.sonder.mobile.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiResAudioTest {

    @Test
    fun standardCdAndLossyAreNotHiRes() {
        assertFalse(isHiResAudio(sampleRate = 44_100, bitDepth = 16, format = "flac"))
        assertFalse(isHiResAudio(sampleRate = 48_000, bitDepth = 16, format = "flac"))
        assertFalse(isHiResAudio(sampleRate = 44_100, bitDepth = null, format = "mp3"))
        assertFalse(isHiResAudio(sampleRate = 48_000, bitDepth = null, format = "opus"))
    }

    @Test
    fun highBitDepthOrSampleRateAbove48kOrDsdQualifiesAsHiRes() {
        // bitDepth > 16 at standard sample rates
        assertTrue(isHiResAudio(sampleRate = 44_100, bitDepth = 24, format = "flac"))
        assertTrue(isHiResAudio(sampleRate = 48_000, bitDepth = 24, format = "flac"))
        // sampleRate > 48_000 at 16-bit
        assertTrue(isHiResAudio(sampleRate = 88_200, bitDepth = 16, format = "wav"))
        assertTrue(isHiResAudio(sampleRate = 96_000, bitDepth = 24, format = "flac"))
        assertTrue(isHiResAudio(sampleRate = 192_000, bitDepth = 24, format = "flac"))
        // DSD formats and isDsd flag
        assertTrue(isHiResAudio(sampleRate = 2_822_400, bitDepth = 1, format = "dsf", isDsd = true))
        assertTrue(isHiResAudio(sampleRate = 44_100, bitDepth = null, format = "dsf", isDsd = false))
        assertTrue(isHiResAudio(sampleRate = 44_100, bitDepth = null, format = "DFF", isDsd = false))
        assertTrue(isHiResAudio(sampleRate = 44_100, bitDepth = null, format = "dsd", isDsd = false))
    }

    @Test
    fun trackDtoIsHiResMatchesDesktopRules() {
        val cdTrack = TrackDto(
            id = 1L,
            title = "CD Track",
            album = "Album",
            albumId = 10L,
            durationMs = 180_000L,
            format = "flac",
            sampleRate = 44_100,
            bitDepth = 16,
            channels = 2,
            isDsd = false,
        )
        assertFalse(cdTrack.isHiRes())

        val hiResTrack = cdTrack.copy(sampleRate = 96_000, bitDepth = 24)
        assertTrue(hiResTrack.isHiRes())

        val dsdTrack = cdTrack.copy(format = "dsf", sampleRate = 2_822_400, bitDepth = 1, isDsd = true)
        assertTrue(dsdTrack.isHiRes())

        // Nullable server isHiRes override: honors explicit true/false and falls back when null
        assertTrue(cdTrack.copy(isHiRes = true).isHiRes())
        assertFalse(hiResTrack.copy(isHiRes = false).isHiRes())
        assertFalse(dsdTrack.copy(isHiRes = false).isHiRes())
        assertTrue(hiResTrack.copy(isHiRes = null).isHiRes())
    }

    @Test
    fun albumDtoIsHiResAlbumSupportsFlagAndOptionalAudioFields() {
        val baseAlbum = AlbumDto(
            id = 1L,
            title = "Album",
            trackCount = 10,
            durationMs = 2_400_000L,
            addedAt = 1_700_000_000L,
        )
        assertFalse(baseAlbum.isHiResAlbum())
        assertTrue(baseAlbum.copy(isHiRes = true).isHiResAlbum())
        assertTrue(baseAlbum.copy(sampleRate = 96_000).isHiResAlbum())
        assertTrue(baseAlbum.copy(bitDepth = 24).isHiResAlbum())
        assertTrue(baseAlbum.copy(format = "dsf").isHiResAlbum())
        assertFalse(baseAlbum.copy(sampleRate = 44_100, bitDepth = 16, format = "flac").isHiResAlbum())
    }
}

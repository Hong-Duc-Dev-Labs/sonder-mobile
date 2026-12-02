package dev.sonder.mobile.data

import kotlinx.serialization.Serializable

@Serializable
data class PairRequest(
    val code: String,
    val deviceName: String,
)

@Serializable
data class PairResponse(
    val deviceId: String,
    val token: String,
    val serverName: String,
    val apiVersion: Int,
)

@Serializable
data class HealthDto(
    val serverName: String,
    val version: String,
    val apiVersion: Int,
    val dsdSupported: Boolean,
)

@Serializable
data class PageDto<T>(
    val items: List<T>,
    val total: Int,
    val limit: Int,
    val offset: Int,
)

@Serializable
data class TrackDto(
    val id: Long,
    val title: String,
    val artist: String? = null,
    val album: String,
    val albumId: Long,
    val trackNo: Int? = null,
    val discNo: Int? = null,
    val durationMs: Long,
    val format: String,
    val sampleRate: Int,
    val bitDepth: Int? = null,
    val channels: Int,
    val isDsd: Boolean,
    val artHash: String? = null,
    val artColors: List<String> = emptyList(),
    val isFavorite: Boolean = false,
    val rgTrackGain: Double? = null,
    val rgTrackPeak: Double? = null,
    val rgAlbumGain: Double? = null,
    val rgAlbumPeak: Double? = null,
    val isHiRes: Boolean? = null,
)

@Serializable
data class AlbumDto(
    val id: Long,
    val title: String,
    val artist: String? = null,
    val artistId: Long? = null,
    val year: Int? = null,
    val trackCount: Int,
    val durationMs: Long,
    val artHash: String? = null,
    val artColors: List<String> = emptyList(),
    val addedAt: Long,
    val isHiRes: Boolean = false,
    val sampleRate: Int? = null,
    val bitDepth: Int? = null,
    val format: String? = null,
)

/**
 * Hi-Res qualification aligned with Sonder Desktop (`app/src/lib/format.ts`):
 * bitDepth > 16, sampleRate > 48_000 Hz, or DSD (`isDsd` / `dsf` / `dff`).
 */
fun isHiResAudio(
    sampleRate: Int,
    bitDepth: Int?,
    format: String = "",
    isDsd: Boolean = false,
): Boolean {
    if (isDsd) return true
    if (format.equals("dsf", ignoreCase = true) ||
        format.equals("dff", ignoreCase = true) ||
        format.equals("dsd", ignoreCase = true)
    ) {
        return true
    }
    return (bitDepth ?: 0) > 16 || sampleRate > 48_000
}

fun TrackDto.isHiRes(): Boolean =
    isHiRes ?: isHiResAudio(sampleRate = sampleRate, bitDepth = bitDepth, format = format, isDsd = isDsd)

fun AlbumDto.isHiResAlbum(): Boolean =
    isHiRes || isHiResAudio(
        sampleRate = sampleRate ?: 0,
        bitDepth = bitDepth,
        format = format.orEmpty(),
    )

@Serializable
data class AlbumDetailDto(
    val album: AlbumDto,
    val tracks: List<TrackDto>,
)

@Serializable
data class ArtistDto(
    val id: Long,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val artHash: String? = null,
)

@Serializable
data class ArtistDetailDto(
    val artist: ArtistDto,
    val albums: List<AlbumDto>,
    val appearsOn: List<AlbumDto>,
    val tracks: List<TrackDto>,
)

@Serializable
data class PlaylistDto(
    val id: Long,
    val name: String,
    val itemCount: Int,
    val durationMs: Long,
    val artHash: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class PlaylistItemDto(
    val position: Int,
    val track: TrackDto,
)

@Serializable
data class PlaylistDetailDto(
    val playlist: PlaylistDto,
    val items: List<PlaylistItemDto>,
    val missing: Int,
)

@Serializable
data class HomeDto(
    val recentAlbums: List<AlbumDto>,
    val recentlyAddedAlbums: List<AlbumDto>,
    val favoriteTracks: List<TrackDto>,
    val playlists: List<PlaylistDto>,
)

@Serializable
data class SearchResultDto(
    val tracks: List<TrackDto>,
)

@Serializable
data class LyricsWordDto(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

@Serializable
data class LyricsLineDto(
    val startMs: Long,
    val text: String,
    val words: List<LyricsWordDto> = emptyList(),
)

@Serializable
data class LyricsDto(
    val source: String,
    val synced: Boolean,
    val instrumental: Boolean = false,
    val lines: List<LyricsLineDto>,
)

package dev.sonder.mobile.data

/**
 * Library data boundary. Implemented in v1 by [RemoteLibraryRepository]; v2 can add a
 * `LocalLibraryRepository` behind the same interface without rewriting UI screens.
 */
interface LibraryRepository {
    suspend fun home(): HomeDto
    suspend fun albums(limit: Int = 50, offset: Int = 0, sort: String = "artist"): PageDto<AlbumDto>
    suspend fun album(id: Long): AlbumDetailDto
    suspend fun artists(): List<ArtistDto>
    suspend fun artist(id: Long): ArtistDetailDto
    suspend fun tracks(limit: Int = 100, offset: Int = 0): PageDto<TrackDto>
    suspend fun playlists(): List<PlaylistDto>
    suspend fun playlist(id: Long): PlaylistDetailDto
    suspend fun favorites(): List<TrackDto>
    suspend fun search(query: String, limit: Int = 50): List<TrackDto>
    suspend fun lyrics(trackId: Long): LyricsDto?
    fun artUrl(hash: String?, full: Boolean = false): String?
    fun streamUrl(trackId: Long): String
}

class RemoteLibraryRepository(private val api: SonderApiClient) : LibraryRepository {
    override suspend fun home(): HomeDto = api.home()

    override suspend fun albums(limit: Int, offset: Int, sort: String): PageDto<AlbumDto> =
        api.albums(limit = limit, offset = offset, sort = sort)

    override suspend fun album(id: Long): AlbumDetailDto = api.album(id)

    override suspend fun artists(): List<ArtistDto> = api.artists()

    override suspend fun artist(id: Long): ArtistDetailDto = api.artist(id)

    override suspend fun tracks(limit: Int, offset: Int): PageDto<TrackDto> =
        api.tracks(limit = limit, offset = offset)

    override suspend fun playlists(): List<PlaylistDto> = api.playlists()

    override suspend fun playlist(id: Long): PlaylistDetailDto = api.playlist(id)

    override suspend fun favorites(): List<TrackDto> = api.favorites()

    override suspend fun search(query: String, limit: Int): List<TrackDto> =
        api.search(query = query, limit = limit).tracks

    override suspend fun lyrics(trackId: Long): LyricsDto? = api.lyrics(trackId)

    override fun artUrl(hash: String?, full: Boolean): String? = api.artUrl(hash, full)

    override fun streamUrl(trackId: Long): String = api.streamUrl(trackId)
}

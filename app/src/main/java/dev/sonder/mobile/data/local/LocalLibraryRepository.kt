package dev.sonder.mobile.data.local

import dev.sonder.mobile.data.AlbumDetailDto
import dev.sonder.mobile.data.AlbumDto
import dev.sonder.mobile.data.ArtistDetailDto
import dev.sonder.mobile.data.ArtistDto
import dev.sonder.mobile.data.HomeDto
import dev.sonder.mobile.data.LibraryRepository
import dev.sonder.mobile.data.LyricsDto
import dev.sonder.mobile.data.PageDto
import dev.sonder.mobile.data.PlaylistDetailDto
import dev.sonder.mobile.data.PlaylistDto
import dev.sonder.mobile.data.PlaylistItemDto
import dev.sonder.mobile.data.TrackDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ListeningStats(
    val totalPlays: Int = 0,
    val totalListeningMs: Long = 0L,
    val topTracks: List<TopTrackTuple> = emptyList(),
    val topArtists: List<TopArtistTuple> = emptyList(),
    val recentHistory: List<LocalPlayHistoryEntity> = emptyList(),
)

class LocalLibraryRepository(
    private val db: LocalLibraryDatabase,
    private val artCacheDir: File,
) : LibraryRepository {

    private val uriCache = ConcurrentHashMap<Long, String>()

    override suspend fun home(): HomeDto = withContext(Dispatchers.IO) {
        val recent = db.albumDao().getRecentPlayedAlbums(12).map { it.toDto() }
        val recentlyAdded = db.albumDao().getRecentlyAddedAlbums(12).map { it.toDto() }
        val favorites = db.trackDao().getFavorites().map { it.toDtoAndCache() }
        val playlists = playlists()
        HomeDto(
            recentAlbums = recent,
            recentlyAddedAlbums = recentlyAdded,
            favoriteTracks = favorites,
            playlists = playlists,
        )
    }

    override suspend fun albums(limit: Int, offset: Int, sort: String): PageDto<AlbumDto> =
        withContext(Dispatchers.IO) {
            val items = db.albumDao().getAlbumsPage(limit, offset, sort).map { it.toDto() }
            val total = db.albumDao().getAlbumCount()
            PageDto(items = items, total = total, limit = limit, offset = offset)
        }

    override suspend fun album(id: Long): AlbumDetailDto = withContext(Dispatchers.IO) {
        val summary = db.albumDao().getAlbumSummary(id)
            ?: throw NoSuchElementException("Local album $id not found")
        val tracks = db.trackDao().getTracksForAlbum(id).map { it.toDtoAndCache() }
        AlbumDetailDto(album = summary.toDto(), tracks = tracks)
    }

    override suspend fun artists(): List<ArtistDto> = withContext(Dispatchers.IO) {
        db.trackDao().getAllArtistsSummary().map { row ->
            ArtistDto(
                id = AlbumGrouping.computeArtistId(row.name),
                name = row.name,
                albumCount = row.albumCount,
                trackCount = row.trackCount,
                artHash = row.artHash,
            )
        }
    }

    override suspend fun artist(id: Long): ArtistDetailDto = withContext(Dispatchers.IO) {
        val allArtists = artists()
        val artistDto = allArtists.firstOrNull { it.id == id }
            ?: throw NoSuchElementException("Local artist $id not found")
        val tracks = db.trackDao().getTracksForArtist(artistDto.name).map { it.toDtoAndCache() }
        val albumIds = tracks.map { it.albumId }.distinct()
        val albums = albumIds.mapNotNull { albId -> db.albumDao().getAlbumSummary(albId)?.toDto() }
        ArtistDetailDto(
            artist = artistDto,
            albums = albums,
            appearsOn = emptyList(),
            tracks = tracks,
        )
    }

    override suspend fun tracks(limit: Int, offset: Int): PageDto<TrackDto> =
        withContext(Dispatchers.IO) {
            val items = db.trackDao().getTracksPage(limit, offset).map { it.toDtoAndCache() }
            val total = db.trackDao().getTrackCount()
            PageDto(items = items, total = total, limit = limit, offset = offset)
        }

    override suspend fun playlists(): List<PlaylistDto> = withContext(Dispatchers.IO) {
        db.playlistDao().getPlaylistsSummary().map { it.toDto() }
    }

    override suspend fun playlist(id: Long): PlaylistDetailDto = withContext(Dispatchers.IO) {
        val entity = db.playlistDao().getPlaylistById(id)
            ?: throw NoSuchElementException("Local playlist $id not found")
        val tracks = db.playlistDao().getPlaylistTracks(id).map { it.toDtoAndCache() }
        val totalDuration = tracks.sumOf { it.durationMs }
        val dto = PlaylistDto(
            id = entity.id,
            name = entity.name,
            itemCount = tracks.size,
            durationMs = totalDuration,
            artHash = tracks.firstOrNull { !it.artHash.isNullOrBlank() }?.artHash,
            createdAt = entity.createdAt,
            updatedAt = entity.updatedAt,
        )
        val items = tracks.mapIndexed { index, track ->
            PlaylistItemDto(position = index, track = track)
        }
        PlaylistDetailDto(playlist = dto, items = items, missing = 0)
    }

    suspend fun toggleFavorite(trackId: Long): Boolean = withContext(Dispatchers.IO) {
        val track = db.trackDao().getById(trackId) ?: return@withContext false
        val next = !track.isFavorite
        db.trackDao().setFavorite(trackId, next)
        next
    }

    suspend fun createPlaylist(name: String, trackIds: List<Long> = emptyList()): Long =
        withContext(Dispatchers.IO) {
            val trimmed = name.trim()
            require(trimmed.isNotEmpty()) { "Playlist name cannot be empty" }
            val now = System.currentTimeMillis()
            val playlistId = db.playlistDao().insertPlaylist(
                LocalPlaylistEntity(name = trimmed, createdAt = now, updatedAt = now),
            )
            trackIds.distinct().forEachIndexed { idx, trackId ->
                db.playlistDao().insertPlaylistTrack(
                    LocalPlaylistTrackEntity(
                        playlistId = playlistId,
                        trackId = trackId,
                        position = idx,
                        addedAt = now,
                    ),
                )
            }
            playlistId
        }

    suspend fun renamePlaylist(id: Long, name: String) = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Playlist name cannot be empty" }
        db.playlistDao().renamePlaylist(id, trimmed, System.currentTimeMillis())
    }

    suspend fun deletePlaylist(id: Long) = withContext(Dispatchers.IO) {
        db.playlistDao().deletePlaylist(id)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long) = withContext(Dispatchers.IO) {
        val nextPos = (db.playlistDao().getMaxPosition(playlistId) ?: -1) + 1
        val now = System.currentTimeMillis()
        db.playlistDao().insertPlaylistTrack(
            LocalPlaylistTrackEntity(
                playlistId = playlistId,
                trackId = trackId,
                position = nextPos,
                addedAt = now,
            ),
        )
        db.playlistDao().touchPlaylist(playlistId, now)
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) = withContext(Dispatchers.IO) {
        db.playlistDao().removePlaylistTrack(playlistId, trackId)
        db.playlistDao().touchPlaylist(playlistId, System.currentTimeMillis())
    }

    suspend fun recordPlayHistory(track: TrackDto, playedAt: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            db.playHistoryDao().insert(
                LocalPlayHistoryEntity(
                    trackId = track.id,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    artHash = track.artHash,
                    durationMs = track.durationMs,
                    playedAt = playedAt,
                ),
            )
        }

    suspend fun getListeningStats(historyLimit: Int = 50, topLimit: Int = 10): ListeningStats =
        withContext(Dispatchers.IO) {
            val dao = db.playHistoryDao()
            ListeningStats(
                totalPlays = dao.getTotalPlays(),
                totalListeningMs = dao.getTotalListeningMs(),
                topTracks = dao.getTopTracks(topLimit),
                topArtists = dao.getTopArtists(topLimit),
                recentHistory = dao.getRecentHistory(historyLimit),
            )
        }

    suspend fun clearPlayHistory() = withContext(Dispatchers.IO) {
        db.playHistoryDao().clearHistory()
    }

    suspend fun getTrackById(trackId: Long): TrackDto? = withContext(Dispatchers.IO) {
        db.trackDao().getById(trackId)?.toDtoAndCache()
    }

    override suspend fun favorites(): List<TrackDto> = withContext(Dispatchers.IO) {
        db.trackDao().getFavorites().map { it.toDtoAndCache() }
    }

    override suspend fun search(query: String, limit: Int): List<TrackDto> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@withContext emptyList()

            val ftsQuery = buildFtsPrefixQuery(trimmed)
            val ftsResults = if (ftsQuery != null) {
                runCatching { db.trackDao().searchFts(ftsQuery, limit) }.getOrNull()
            } else {
                null
            }

            val rows = if (!ftsResults.isNullOrEmpty()) {
                ftsResults
            } else {
                db.trackDao().searchLike("%$trimmed%", limit)
            }
            rows.map { it.toDtoAndCache() }
        }

    override suspend fun lyrics(trackId: Long): LyricsDto? = withContext(Dispatchers.IO) {
        val track = db.trackDao().getById(trackId) ?: return@withContext null
        LrcParser.parse(track.lyricsText)
    }

    override fun artUrl(hash: String?, full: Boolean): String? {
        if (hash.isNullOrBlank()) return null
        val file = File(artCacheDir, "$hash.jpg")
        return if (file.exists()) file.toURI().toString() else null
    }

    override fun streamUrl(trackId: Long): String {
        uriCache[trackId]?.let { return it }
        return runBlocking(Dispatchers.IO) {
            db.trackDao().getDocumentUri(trackId)?.also { uriCache[trackId] = it }.orEmpty()
        }
    }

    suspend fun markTrackPlayed(trackId: Long) = withContext(Dispatchers.IO) {
        db.trackDao().markPlayed(trackId, System.currentTimeMillis())
    }

    private fun LocalTrackEntity.toDtoAndCache(): TrackDto {
        uriCache[id] = documentUri
        return TrackDto(
            id = id,
            title = title,
            artist = artist,
            album = albumTitle,
            albumId = albumId,
            trackNo = trackNo,
            discNo = discNo,
            durationMs = durationMs,
            format = format,
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = channels,
            isDsd = isDsd,
            artHash = artHash,
            artColors = decodeArtColors(artColorsJson),
            isFavorite = isFavorite,
            rgTrackGain = rgTrackGain,
            rgTrackPeak = rgTrackPeak,
            rgAlbumGain = rgAlbumGain,
            rgAlbumPeak = rgAlbumPeak,
        )
    }

    private fun AlbumSummaryTuple.toDto(): AlbumDto = AlbumDto(
        id = id,
        title = title,
        artist = artist,
        artistId = artist?.let { AlbumGrouping.computeArtistId(it) },
        year = year,
        trackCount = trackCount,
        durationMs = durationMs,
        artHash = artHash,
        artColors = decodeArtColors(artColorsJson),
        addedAt = addedAt,
        isHiRes = isHiRes,
    )

    private fun PlaylistSummaryTuple.toDto(): PlaylistDto = PlaylistDto(
        id = id,
        name = name,
        itemCount = itemCount,
        durationMs = durationMs,
        artHash = artHash,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    private fun decodeArtColors(json: String): List<String> =
        runCatching { Json.decodeFromString<List<String>>(json) }.getOrDefault(emptyList())

    companion object {
        fun buildFtsPrefixQuery(raw: String): String? {
            val tokens = Regex("""[\p{L}\p{N}]+""")
                .findAll(raw)
                .map { "${it.value.lowercase(Locale.ROOT)}*" }
                .toList()
            return tokens.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
    }
}

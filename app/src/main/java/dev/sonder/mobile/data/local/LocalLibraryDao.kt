package dev.sonder.mobile.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class TrackSignatureTuple(
    val id: Long,
    val documentUri: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val albumId: Long,
)

data class AlbumSummaryTuple(
    val id: Long,
    val title: String,
    val artist: String?,
    val year: Int?,
    val artHash: String?,
    val artColorsJson: String,
    val addedAt: Long,
    val trackCount: Int,
    val durationMs: Long,
    val isHiRes: Boolean,
)

data class ArtistSummaryTuple(
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
    val artHash: String?,
)

@Dao
interface LocalRootDao {
    @Query("SELECT * FROM local_roots ORDER BY addedAt ASC")
    fun observeRoots(): Flow<List<LocalRootEntity>>

    @Query("SELECT * FROM local_roots ORDER BY addedAt ASC")
    suspend fun getRoots(): List<LocalRootEntity>

    @Query("SELECT * FROM local_roots WHERE treeUri = :treeUri LIMIT 1")
    suspend fun getRootByUri(treeUri: String): LocalRootEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(root: LocalRootEntity): Long

    @Query("DELETE FROM local_roots WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface LocalAlbumDao {
    @Query("SELECT * FROM local_albums WHERE groupKey = :groupKey LIMIT 1")
    suspend fun getByGroupKey(groupKey: String): LocalAlbumEntity?

    @Query(
        """
        SELECT a.id, a.title, a.artist, a.year, a.artHash, a.artColorsJson, a.addedAt,
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs,
               MAX(CASE WHEN t.isDsd = 1 OR LOWER(t.format) IN ('dsf', 'dff', 'dsd') OR COALESCE(t.bitDepth, 0) > 16 OR t.sampleRate > 48000 THEN 1 ELSE 0 END) AS isHiRes
        FROM local_albums a
        INNER JOIN local_tracks t ON t.albumId = a.id
        WHERE a.id = :id
        GROUP BY a.id
        LIMIT 1
        """,
    )
    suspend fun getAlbumSummary(id: Long): AlbumSummaryTuple?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(album: LocalAlbumEntity): Long

    @Update
    suspend fun update(album: LocalAlbumEntity)

    @Query(
        """
        SELECT a.id, a.title, a.artist, a.year, a.artHash, a.artColorsJson, a.addedAt,
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs,
               MAX(CASE WHEN t.isDsd = 1 OR LOWER(t.format) IN ('dsf', 'dff', 'dsd') OR COALESCE(t.bitDepth, 0) > 16 OR t.sampleRate > 48000 THEN 1 ELSE 0 END) AS isHiRes
        FROM local_albums a
        INNER JOIN local_tracks t ON t.albumId = a.id
        GROUP BY a.id
        ORDER BY
            CASE WHEN :sort = 'title' THEN LOWER(a.title) END ASC,
            CASE WHEN :sort = 'added' THEN -a.addedAt END ASC,
            CASE WHEN :sort = 'year' THEN COALESCE(-a.year, 0) END ASC,
            LOWER(COALESCE(a.artist, 'zzzz')), LOWER(a.title)
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getAlbumsPage(limit: Int, offset: Int, sort: String): List<AlbumSummaryTuple>

    @Query("SELECT COUNT(*) FROM local_albums WHERE id IN (SELECT DISTINCT albumId FROM local_tracks)")
    suspend fun getAlbumCount(): Int

    @Query("SELECT COUNT(*) FROM local_albums WHERE id IN (SELECT DISTINCT albumId FROM local_tracks)")
    fun observeAlbumCount(): Flow<Int>

    @Query(
        """
        SELECT a.id, a.title, a.artist, a.year, a.artHash, a.artColorsJson, a.addedAt,
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs,
               MAX(CASE WHEN t.isDsd = 1 OR LOWER(t.format) IN ('dsf', 'dff', 'dsd') OR COALESCE(t.bitDepth, 0) > 16 OR t.sampleRate > 48000 THEN 1 ELSE 0 END) AS isHiRes
        FROM local_albums a
        INNER JOIN local_tracks t ON t.albumId = a.id
        GROUP BY a.id
        ORDER BY a.addedAt DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentlyAddedAlbums(limit: Int): List<AlbumSummaryTuple>

    @Query(
        """
        SELECT a.id, a.title, a.artist, a.year, a.artHash, a.artColorsJson, a.addedAt,
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs,
               MAX(CASE WHEN t.isDsd = 1 OR LOWER(t.format) IN ('dsf', 'dff', 'dsd') OR COALESCE(t.bitDepth, 0) > 16 OR t.sampleRate > 48000 THEN 1 ELSE 0 END) AS isHiRes
        FROM local_albums a
        INNER JOIN local_tracks t ON t.albumId = a.id
        WHERE t.lastPlayedAt IS NOT NULL
        GROUP BY a.id
        ORDER BY MAX(t.lastPlayedAt) DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentPlayedAlbums(limit: Int): List<AlbumSummaryTuple>

    @Query("DELETE FROM local_albums WHERE id NOT IN (SELECT DISTINCT albumId FROM local_tracks)")
    suspend fun deleteOrphanedAlbums()
}

@Dao
interface LocalTrackDao {
    @Query("SELECT id, documentUri, lastModified, sizeBytes, albumId FROM local_tracks WHERE rootId = :rootId")
    suspend fun getSignaturesForRoot(rootId: Long): List<TrackSignatureTuple>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(track: LocalTrackEntity): Long

    @Update
    suspend fun update(track: LocalTrackEntity)

    @Query("DELETE FROM local_tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT * FROM local_tracks WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): LocalTrackEntity?

    @Query("SELECT documentUri FROM local_tracks WHERE id = :id LIMIT 1")
    suspend fun getDocumentUri(id: Long): String?

    @Query(
        """
        SELECT * FROM local_tracks
        WHERE albumId = :albumId
        ORDER BY COALESCE(discNo, 1) ASC, COALESCE(trackNo, 9999) ASC, LOWER(fileName) ASC
        """,
    )
    suspend fun getTracksForAlbum(albumId: Long): List<LocalTrackEntity>

    @Query(
        """
        SELECT * FROM local_tracks
        ORDER BY LOWER(COALESCE(artist, 'zzzz')), LOWER(albumTitle), COALESCE(discNo, 1), COALESCE(trackNo, 9999), LOWER(title)
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getTracksPage(limit: Int, offset: Int): List<LocalTrackEntity>

    @Query("SELECT COUNT(*) FROM local_tracks")
    suspend fun getTrackCount(): Int

    @Query("SELECT COUNT(*) FROM local_tracks")
    fun observeTrackCount(): Flow<Int>

    @Query("SELECT * FROM local_tracks WHERE isFavorite = 1 ORDER BY addedAt DESC")
    suspend fun getFavorites(): List<LocalTrackEntity>

    @Query(
        """
        SELECT t.* FROM local_tracks t
        INNER JOIN local_tracks_fts fts ON t.id = fts.rowid
        WHERE local_tracks_fts MATCH :ftsQuery
        LIMIT :limit
        """,
    )
    suspend fun searchFts(ftsQuery: String, limit: Int): List<LocalTrackEntity>

    @Query(
        """
        SELECT * FROM local_tracks
        WHERE title LIKE :pattern OR artist LIKE :pattern OR albumTitle LIKE :pattern OR fileName LIKE :pattern
        ORDER BY LOWER(title) ASC
        LIMIT :limit
        """,
    )
    suspend fun searchLike(pattern: String, limit: Int): List<LocalTrackEntity>

    @Query(
        """
        SELECT COALESCE(NULLIF(TRIM(albumArtist), ''), NULLIF(TRIM(artist), ''), 'Unknown Artist') AS name,
               COUNT(DISTINCT albumId) AS albumCount,
               COUNT(*) AS trackCount,
               MAX(artHash) AS artHash
        FROM local_tracks
        GROUP BY name
        ORDER BY LOWER(name) ASC
        """,
    )
    suspend fun getAllArtistsSummary(): List<ArtistSummaryTuple>

    @Query(
        """
        SELECT * FROM local_tracks
        WHERE COALESCE(NULLIF(TRIM(albumArtist), ''), NULLIF(TRIM(artist), ''), 'Unknown Artist') = :artistName
           OR artist = :artistName
        ORDER BY LOWER(albumTitle) ASC, COALESCE(discNo, 1) ASC, COALESCE(trackNo, 9999) ASC
        """,
    )
    suspend fun getTracksForArtist(artistName: String): List<LocalTrackEntity>

    @Query("UPDATE local_tracks SET lastPlayedAt = :playedAt WHERE id = :trackId")
    suspend fun markPlayed(trackId: Long, playedAt: Long)

    @Query("UPDATE local_tracks SET isFavorite = :isFavorite WHERE id = :trackId")
    suspend fun setFavorite(trackId: Long, isFavorite: Boolean)

    @Query("SELECT * FROM local_tracks WHERE rootId = :rootId")
    suspend fun getTracksForRoot(rootId: Long): List<LocalTrackEntity>
}

data class PlaylistSummaryTuple(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val itemCount: Int,
    val durationMs: Long,
    val artHash: String?,
)

data class TopTrackTuple(
    val trackId: Long,
    val title: String,
    val artist: String?,
    val album: String,
    val artHash: String?,
    val playCount: Int,
)

data class TopArtistTuple(
    val artist: String,
    val playCount: Int,
    val artHash: String?,
)

@Dao
interface LocalPlaylistDao {
    @Query(
        """
        SELECT p.id, p.name, p.createdAt, p.updatedAt,
               COUNT(t.id) AS itemCount,
               COALESCE(SUM(t.durationMs), 0) AS durationMs,
               (SELECT t2.artHash FROM local_playlist_tracks pt2
                INNER JOIN local_tracks t2 ON t2.id = pt2.trackId
                WHERE pt2.playlistId = p.id
                ORDER BY pt2.position ASC, pt2.addedAt ASC
                LIMIT 1) AS artHash
        FROM local_playlists p
        LEFT JOIN local_playlist_tracks pt ON pt.playlistId = p.id
        LEFT JOIN local_tracks t ON t.id = pt.trackId
        GROUP BY p.id
        ORDER BY p.updatedAt DESC, LOWER(p.name) ASC
        """,
    )
    suspend fun getPlaylistsSummary(): List<PlaylistSummaryTuple>

    @Query("SELECT * FROM local_playlists WHERE id = :id LIMIT 1")
    suspend fun getPlaylistById(id: Long): LocalPlaylistEntity?

    @Insert
    suspend fun insertPlaylist(playlist: LocalPlaylistEntity): Long

    @Query("UPDATE local_playlists SET name = :name, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String, updatedAt: Long)

    @Query("UPDATE local_playlists SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touchPlaylist(id: Long, updatedAt: Long)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Query(
        """
        SELECT t.* FROM local_tracks t
        INNER JOIN local_playlist_tracks pt ON pt.trackId = t.id
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position ASC, pt.addedAt ASC
        """,
    )
    suspend fun getPlaylistTracks(playlistId: Long): List<LocalTrackEntity>

    @Query("SELECT MAX(position) FROM local_playlist_tracks WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrack(entry: LocalPlaylistTrackEntity): Long

    @Query("DELETE FROM local_playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removePlaylistTrack(playlistId: Long, trackId: Long)
}

@Dao
interface LocalPlayHistoryDao {
    @Insert
    suspend fun insert(entry: LocalPlayHistoryEntity): Long

    @Query("SELECT * FROM local_play_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun getRecentHistory(limit: Int): List<LocalPlayHistoryEntity>

    @Query("SELECT * FROM local_play_history ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecentHistory(limit: Int): Flow<List<LocalPlayHistoryEntity>>

    @Query("SELECT COUNT(*) FROM local_play_history")
    suspend fun getTotalPlays(): Int

    @Query("SELECT COALESCE(SUM(durationMs), 0) FROM local_play_history")
    suspend fun getTotalListeningMs(): Long

    @Query(
        """
        SELECT trackId, title, artist, album, MAX(artHash) AS artHash, COUNT(*) AS playCount
        FROM local_play_history
        GROUP BY trackId, title
        ORDER BY playCount DESC, MAX(playedAt) DESC
        LIMIT :limit
        """,
    )
    suspend fun getTopTracks(limit: Int): List<TopTrackTuple>

    @Query(
        """
        SELECT COALESCE(NULLIF(TRIM(artist), ''), 'Unknown Artist') AS artist,
               COUNT(*) AS playCount,
               MAX(artHash) AS artHash
        FROM local_play_history
        GROUP BY COALESCE(NULLIF(TRIM(artist), ''), 'Unknown Artist')
        ORDER BY playCount DESC, MAX(playedAt) DESC
        LIMIT :limit
        """,
    )
    suspend fun getTopArtists(limit: Int): List<TopArtistTuple>

    @Query("DELETE FROM local_play_history")
    suspend fun clearHistory()
}

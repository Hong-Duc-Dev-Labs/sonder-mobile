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
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs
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
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs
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
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs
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
               COUNT(t.id) AS trackCount, COALESCE(SUM(t.durationMs), 0) AS durationMs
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

    @Query("SELECT * FROM local_tracks WHERE rootId = :rootId")
    suspend fun getTracksForRoot(rootId: Long): List<LocalTrackEntity>
}

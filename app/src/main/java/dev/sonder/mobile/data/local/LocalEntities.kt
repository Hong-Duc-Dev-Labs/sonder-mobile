package dev.sonder.mobile.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_roots",
    indices = [Index(value = ["treeUri"], unique = true)],
)
data class LocalRootEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val treeUri: String,
    val displayName: String,
    val addedAt: Long,
)

@Entity(
    tableName = "local_albums",
    indices = [Index(value = ["groupKey"], unique = true)],
)
data class LocalAlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupKey: String,
    val title: String,
    val artist: String?,
    val year: Int?,
    val artHash: String?,
    val artColorsJson: String = "[]",
    val addedAt: Long,
)

@Entity(
    tableName = "local_tracks",
    foreignKeys = [
        ForeignKey(
            entity = LocalRootEntity::class,
            parentColumns = ["id"],
            childColumns = ["rootId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["documentUri"], unique = true),
        Index(value = ["rootId"]),
        Index(value = ["albumId"]),
    ],
)
data class LocalTrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rootId: Long,
    val documentUri: String,
    val folderKey: String,
    val fileName: String,
    val lastModified: Long,
    val sizeBytes: Long,
    val albumId: Long,
    val albumTitle: String,
    val title: String,
    val artist: String?,
    val albumArtist: String?,
    val trackNo: Int?,
    val discNo: Int?,
    val year: Int?,
    val genre: String?,
    val format: String,
    val sampleRate: Int,
    val bitDepth: Int?,
    val channels: Int,
    val isDsd: Boolean,
    val durationMs: Long,
    val artHash: String?,
    val artColorsJson: String = "[]",
    val lyricsText: String? = null,
    val rgTrackGain: Double? = null,
    val rgTrackPeak: Double? = null,
    val rgAlbumGain: Double? = null,
    val rgAlbumPeak: Double? = null,
    val isFavorite: Boolean = false,
    val addedAt: Long,
    val lastPlayedAt: Long? = null,
)

@Fts4(contentEntity = LocalTrackEntity::class)
@Entity(tableName = "local_tracks_fts")
data class LocalTrackFtsEntity(
    val title: String,
    val artist: String?,
    val albumArtist: String?,
    val albumTitle: String,
    val fileName: String,
)

@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "local_playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = LocalPlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = LocalTrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["trackId"]),
    ],
)
data class LocalPlaylistTrackEntity(
    val playlistId: Long,
    val trackId: Long,
    val position: Int,
    val addedAt: Long,
)

@Entity(
    tableName = "local_play_history",
    indices = [
        Index(value = ["trackId"]),
        Index(value = ["playedAt"]),
    ],
)
data class LocalPlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val title: String,
    val artist: String?,
    val album: String,
    val artHash: String?,
    val durationMs: Long,
    val playedAt: Long,
)

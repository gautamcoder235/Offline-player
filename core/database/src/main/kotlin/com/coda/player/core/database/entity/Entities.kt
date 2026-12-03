package com.coda.player.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["file_path"], unique = true),
        Index(value = ["artist"]),
        Index(value = ["album"]),
        Index(value = ["album_artist"]),
        Index(value = ["play_count"]),
        Index(value = ["last_played"]),
        Index(value = ["title"]),
    ],
)
data class TrackEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "title", collate = ColumnInfo.NOCASE)
    val title: String,
    @ColumnInfo(name = "artist")
    val artist: String,
    @ColumnInfo(name = "album")
    val album: String,
    @ColumnInfo(name = "album_artist")
    val albumArtist: String? = null,
    @ColumnInfo(name = "duration")
    val durationSec: Double,
    @ColumnInfo(name = "duration_str")
    val durationStr: String,
    @ColumnInfo(name = "year")
    val year: Int? = null,
    @ColumnInfo(name = "bitrate")
    val bitrate: Int? = null,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long,
    @ColumnInfo(name = "cover_art")
    val coverArt: String? = null,
    @ColumnInfo(name = "stream_url")
    val streamUrl: String,
    @ColumnInfo(name = "lyrics")
    val lyrics: String? = null,
    @ColumnInfo(name = "replay_gain")
    val replayGainDb: Double? = null,
    @ColumnInfo(name = "track_number")
    val trackNumber: Int? = null,
    @ColumnInfo(name = "disc_number")
    val discNumber: Int? = null,
    @ColumnInfo(name = "genre")
    val genre: String? = null,
    @ColumnInfo(name = "file_format")
    val fileFormat: String? = null,
    @ColumnInfo(name = "date_added")
    val dateAdded: Long,
    @ColumnInfo(name = "play_count", defaultValue = "0")
    val playCount: Int = 0,
    @ColumnInfo(name = "last_played")
    val lastPlayed: Long? = null,
    @ColumnInfo(name = "mtime_ms", defaultValue = "0")
    val mtimeMs: Long = 0L,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "description")
    val description: String? = null,
    @ColumnInfo(name = "cover_art")
    val coverArt: String? = null,
    @ColumnInfo(name = "cover_color")
    val coverColor: String? = null,
    @ColumnInfo(name = "is_smart", defaultValue = "0")
    val isSmart: Boolean = false,
    @ColumnInfo(name = "smart_rules")
    val smartRulesJson: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "sort_order", defaultValue = "custom")
    val sortOrder: String = "custom",
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlist_id", "track_id", "position"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["playlist_id", "position"]),
        Index(value = ["track_id"]),
    ],
)
data class PlaylistTrackEntity(
    @ColumnInfo(name = "playlist_id")
    val playlistId: String,
    @ColumnInfo(name = "track_id")
    val trackId: String,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
)

@Entity(
    tableName = "play_history",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["track_id"]),
    ],
)
data class PlayHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "track_id")
    val trackId: String,
    @ColumnInfo(name = "timestamp")
    val timestampMs: Long,
    @ColumnInfo(name = "duration_played")
    val durationPlayedSec: Double,
    @ColumnInfo(name = "completed")
    val completed: Boolean,
    @ColumnInfo(name = "was_replay")
    val wasReplay: Boolean,
)

@Entity(tableName = "liked_tracks")
data class LikedTrackEntity(
    @PrimaryKey
    @ColumnInfo(name = "track_id")
    val trackId: String,
    @ColumnInfo(name = "liked_at")
    val likedAt: Long,
)

@Entity(tableName = "app_state_kv")
data class AppStateKvEntity(
    @PrimaryKey
    @ColumnInfo(name = "key")
    val key: String,
    @ColumnInfo(name = "value")
    val value: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

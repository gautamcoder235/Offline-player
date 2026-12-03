package com.coda.player.core.database.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import com.coda.player.core.database.entity.PlaylistEntity
import com.coda.player.core.database.entity.PlaylistTrackEntity
import com.coda.player.core.database.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

data class PlaylistTrackOrderRef(
    @ColumnInfo(name = "playlist_id")
    val playlistId: String,
    @ColumnInfo(name = "track_id")
    val trackId: String,
    @ColumnInfo(name = "position")
    val position: Int,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
)

data class PlaylistWithTrackRefs(
    @Embedded
    val playlist: PlaylistEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "playlist_id",
        entity = PlaylistTrackEntity::class,
    )
    val trackRefs: List<PlaylistTrackEntity>,
)

@Dao
interface PlaylistDao {

    @Transaction
    @Query("SELECT * FROM playlists ORDER BY updated_at DESC")
    fun observePlaylistsWithTracks(): Flow<List<PlaylistWithTrackRefs>>

    @Transaction
    @Query("SELECT * FROM playlists ORDER BY updated_at DESC")
    suspend fun getPlaylistsWithTracks(): List<PlaylistWithTrackRefs>

    @Transaction
    @Query("SELECT * FROM playlists WHERE id = :playlistId LIMIT 1")
    suspend fun getPlaylistWithTracks(playlistId: String): PlaylistWithTrackRefs?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistIgnore(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistTrackRefs(refs: List<PlaylistTrackEntity>)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun getMaxPosition(playlistId: String): Int

    @Query("SELECT * FROM playlist_tracks WHERE playlist_id = :playlistId ORDER BY position ASC")
    suspend fun getPlaylistTrackRefs(playlistId: String): List<PlaylistTrackEntity>

    @Query(
        """
        SELECT t.* FROM playlist_tracks pt
        INNER JOIN tracks t ON pt.track_id = t.id
        WHERE pt.playlist_id = :playlistId
        ORDER BY pt.position ASC
        """,
    )
    suspend fun getPlaylistTracksOrdered(playlistId: String): List<TrackEntity>

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId")
    suspend fun clearPlaylistTrackRefs(playlistId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlist_id = :playlistId AND track_id = :trackId")
    suspend fun deleteTrackRef(playlistId: String, trackId: String)

    @Query("UPDATE playlists SET updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun touchPlaylist(playlistId: String, updatedAt: Long)

    @Query(
        """
        UPDATE playlists
        SET name = COALESCE(:name, name),
            description = COALESCE(:description, description),
            cover_art = COALESCE(:coverArt, cover_art),
            cover_color = COALESCE(:coverColor, cover_color),
            updated_at = :updatedAt
        WHERE id = :playlistId
        """,
    )
    suspend fun updatePlaylistMetadata(
        playlistId: String,
        name: String?,
        description: String?,
        coverArt: String?,
        coverColor: String?,
        updatedAt: Long,
    )

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Transaction
    suspend fun createPlaylistWithTracks(
        playlist: PlaylistEntity,
        trackIds: List<String>,
    ) {
        val insertedRowId = insertPlaylistIgnore(playlist)
        if (insertedRowId == -1L) {
            updatePlaylistMetadata(
                playlistId = playlist.id,
                name = playlist.name,
                description = playlist.description,
                coverArt = playlist.coverArt,
                coverColor = playlist.coverColor,
                updatedAt = playlist.updatedAt,
            )
        }
        if (trackIds.isNotEmpty()) {
            val refs = trackIds.mapIndexed { index, trackId ->
                PlaylistTrackEntity(
                    playlistId = playlist.id,
                    trackId = trackId,
                    position = index,
                    addedAt = playlist.createdAt,
                )
            }
            insertPlaylistTrackRefs(refs)
        }
    }

    @Transaction
    suspend fun addTracksToPlaylist(
        playlistId: String,
        trackIds: List<String>,
        nowSec: Long,
    ) {
        if (trackIds.isEmpty()) return
        val startPos = getMaxPosition(playlistId) + 1
        val refs = trackIds.mapIndexed { offset, tid ->
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = tid,
                position = startPos + offset,
                addedAt = nowSec,
            )
        }
        insertPlaylistTrackRefs(refs)
        touchPlaylist(playlistId, nowSec)
    }

    @Transaction
    suspend fun removeTracksAndRepack(
        playlistId: String,
        trackIdsToRemove: Set<String>,
        nowSec: Long,
    ) {
        for (tid in trackIdsToRemove) {
            deleteTrackRef(playlistId, tid)
        }
        val remaining = getPlaylistTrackRefs(playlistId)
        clearPlaylistTrackRefs(playlistId)
        val repacked = remaining.mapIndexed { newPos, ref ->
            ref.copy(position = newPos)
        }
        if (repacked.isNotEmpty()) {
            insertPlaylistTrackRefs(repacked)
        }
        touchPlaylist(playlistId, nowSec)
    }

    @Transaction
    suspend fun reorderPlaylistTracks(
        playlistId: String,
        orderedTrackIds: List<String>,
        nowSec: Long,
    ) {
        val existingAddedAt = getPlaylistTrackRefs(playlistId).associate { it.trackId to it.addedAt }
        clearPlaylistTrackRefs(playlistId)
        val reordered = orderedTrackIds.mapIndexed { pos, tid ->
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackId = tid,
                position = pos,
                addedAt = existingAddedAt[tid] ?: nowSec,
            )
        }
        if (reordered.isNotEmpty()) {
            insertPlaylistTrackRefs(reordered)
        }
        touchPlaylist(playlistId, nowSec)
    }
}

package com.coda.player.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.coda.player.core.database.entity.LikedTrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LikedTracksDao {

    @Query("SELECT track_id FROM liked_tracks ORDER BY liked_at DESC")
    fun observeLikedTrackIds(): Flow<List<String>>

    @Query("SELECT track_id FROM liked_tracks ORDER BY liked_at DESC")
    suspend fun getLikedTrackIds(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM liked_tracks WHERE track_id = :trackId)")
    suspend fun isLiked(trackId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun likeTrack(entity: LikedTrackEntity)

    @Query("DELETE FROM liked_tracks WHERE track_id = :trackId")
    suspend fun unlikeTrack(trackId: String)

    @Query("DELETE FROM liked_tracks")
    suspend fun clearAllLiked()

    @Transaction
    suspend fun toggleLike(trackId: String, nowMs: Long): Boolean {
        return if (isLiked(trackId)) {
            unlikeTrack(trackId)
            false
        } else {
            likeTrack(LikedTrackEntity(trackId = trackId, likedAt = nowMs))
            true
        }
    }
}

package com.coda.player.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.coda.player.core.database.entity.PlayHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PlayHistoryDao {

    @Query("SELECT * FROM play_history ORDER BY timestamp DESC LIMIT :limit")
    fun observePlayHistory(limit: Int = 5000): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getPlayHistory(limit: Int = 5000): List<PlayHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayEvent(event: PlayHistoryEntity)

    @Query(
        """
        UPDATE tracks
        SET play_count = play_count + 1,
            last_played = :playedAtSec
        WHERE id = :trackId
        """,
    )
    suspend fun incrementTrackPlayCount(trackId: String, playedAtSec: Long)

    @Query("UPDATE tracks SET last_played = :playedAtSec WHERE id = :trackId")
    suspend fun updateTrackLastPlayed(trackId: String, playedAtSec: Long)

    @Query(
        """
        DELETE FROM play_history
        WHERE id NOT IN (
            SELECT id FROM play_history ORDER BY timestamp DESC LIMIT :maxEvents
        )
        """,
    )
    suspend fun trimOldEvents(maxEvents: Int = 5000)

    @Transaction
    suspend fun recordPlaybackSession(
        trackId: String,
        timestampMs: Long,
        durationPlayedSec: Double,
        completed: Boolean,
        wasReplay: Boolean,
    ) {
        val eventId = "${trackId}_$timestampMs"
        insertPlayEvent(
            PlayHistoryEntity(
                id = eventId,
                trackId = trackId,
                timestampMs = timestampMs,
                durationPlayedSec = durationPlayedSec,
                completed = completed,
                wasReplay = wasReplay,
            ),
        )
        val playedAtSec = timestampMs / 1000L
        if (durationPlayedSec >= 30.0 || completed) {
            incrementTrackPlayCount(trackId, playedAtSec)
        } else {
            updateTrackLastPlayed(trackId, playedAtSec)
        }
        trimOldEvents(5000)
    }
}

package com.coda.player.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.coda.player.core.database.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {

    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAllTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE file_path = :filePath LIMIT 1")
    suspend fun getTrackByPath(filePath: String): TrackEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrackIgnore(track: TrackEntity): Long

    @Query(
        """
        UPDATE tracks
        SET file_path = :filePath,
            title = :title,
            artist = :artist,
            album = :album,
            album_artist = :albumArtist,
            duration = :durationSec,
            duration_str = :durationStr,
            year = :year,
            bitrate = :bitrate,
            size_bytes = :sizeBytes,
            cover_art = COALESCE(:coverArt, cover_art),
            stream_url = :streamUrl,
            lyrics = COALESCE(:lyrics, lyrics),
            replay_gain = :replayGainDb,
            track_number = :trackNumber,
            disc_number = :discNumber,
            genre = :genre,
            file_format = :fileFormat,
            mtime_ms = :mtimeMs
        WHERE id = :id
        """,
    )
    suspend fun updateTrackMetadataPreserveStats(
        id: String,
        filePath: String,
        title: String,
        artist: String,
        album: String,
        albumArtist: String?,
        durationSec: Double,
        durationStr: String,
        year: Int?,
        bitrate: Int?,
        sizeBytes: Long,
        coverArt: String?,
        streamUrl: String,
        lyrics: String?,
        replayGainDb: Double?,
        trackNumber: Int?,
        discNumber: Int?,
        genre: String?,
        fileFormat: String?,
        mtimeMs: Long,
    )

    @Transaction
    suspend fun upsertTracks(tracks: List<TrackEntity>) {
        for (track in tracks) {
            val insertedRowId = insertTrackIgnore(track)
            if (insertedRowId == -1L) {
                updateTrackMetadataPreserveStats(
                    id = track.id,
                    filePath = track.filePath,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    albumArtist = track.albumArtist,
                    durationSec = track.durationSec,
                    durationStr = track.durationStr,
                    year = track.year,
                    bitrate = track.bitrate,
                    sizeBytes = track.sizeBytes,
                    coverArt = track.coverArt,
                    streamUrl = track.streamUrl,
                    lyrics = track.lyrics,
                    replayGainDb = track.replayGainDb,
                    trackNumber = track.trackNumber,
                    discNumber = track.discNumber,
                    genre = track.genre,
                    fileFormat = track.fileFormat,
                    mtimeMs = track.mtimeMs,
                )
            }
        }
    }

    @Query("UPDATE tracks SET cover_art = :coverArt WHERE id = :trackId")
    suspend fun updateCoverArt(trackId: String, coverArt: String?)

    @Query("UPDATE tracks SET lyrics = :lyrics WHERE id = :trackId")
    suspend fun updateLyrics(trackId: String, lyrics: String?)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteTracksByIds(ids: List<String>): Int

    @Query("DELETE FROM tracks WHERE file_path LIKE :prefix || '%'")
    suspend fun deleteTracksByPathPrefix(prefix: String): Int

    @Query("DELETE FROM tracks")
    suspend fun clearAllTracks()

    // =========================================================================
    // Smart Playlist SQL Queries (matching db.rs evaluate_smart_playlist)
    // =========================================================================

    @Query(
        """
        SELECT * FROM tracks
        WHERE date_added >= :sinceEpochSec
        ORDER BY date_added DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentlyAddedTracks(sinceEpochSec: Long, limit: Int = 50): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks
        WHERE last_played IS NOT NULL
        ORDER BY last_played DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentlyPlayedTracks(limit: Int = 50): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks
        WHERE play_count = 0
        ORDER BY date_added DESC
        LIMIT :limit
        """,
    )
    suspend fun getNeverPlayedTracks(limit: Int = 50): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks
        WHERE play_count > 0
        ORDER BY play_count DESC, last_played DESC
        LIMIT :limit
        """,
    )
    suspend fun getMostPlayedTracks(limit: Int = 50): List<TrackEntity>
}

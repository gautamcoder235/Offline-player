package com.coda.player.core.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import com.coda.player.core.database.CodaDatabase
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.database.dao.LikedTracksDao
import com.coda.player.core.database.dao.PlaylistDao
import com.coda.player.core.database.entity.PlaylistEntity
import com.coda.player.core.database.mapper.toDomain
import com.coda.player.core.model.Playlist
import com.coda.player.core.model.SmartPlaylistRuleType
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Manages custom playlists (with 400px JPEG cover compression or coverColor), liked tracks,
 * track reordering, SQL-backed smart playlist evaluation, and M3U/M3U8 import & export.
 */
@Singleton
class PlaylistRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: CodaDatabase,
    private val playlistDao: PlaylistDao,
    private val likedTracksDao: LikedTracksDao,
    private val libraryDao: LibraryDao,
) {

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    /**
     * Reactive stream of all playlists with their ordered track IDs.
     */
    val playlists: Flow<List<Playlist>> = playlistDao.observePlaylistsWithTracks().map { list ->
        list.map { entry ->
            val orderedIds = entry.trackRefs.sortedBy { it.position }.map { it.trackId }
            entry.playlist.toDomain(orderedIds)
        }
    }

    /**
     * Reactive stream of liked track IDs.
     */
    val likedTrackIds: Flow<Set<String>> = likedTracksDao.observeLikedTrackIds().map { it.toSet() }

    suspend fun getAllPlaylists(): List<Playlist> = withContext(Dispatchers.IO) {
        playlistDao.getPlaylistsWithTracks().map { entry ->
            val orderedIds = entry.trackRefs.sortedBy { it.position }.map { it.trackId }
            entry.playlist.toDomain(orderedIds)
        }
    }

    suspend fun getPlaylistById(playlistId: String): Playlist? = withContext(Dispatchers.IO) {
        playlistDao.getPlaylistWithTracks(playlistId)?.let { entry ->
            val orderedIds = entry.trackRefs.sortedBy { it.position }.map { it.trackId }
            entry.playlist.toDomain(orderedIds)
        }
    }

    suspend fun createPlaylist(
        name: String,
        description: String? = null,
        trackIds: List<String> = emptyList(),
        coverColor: String? = null,
        coverImageBytes: ByteArray? = null,
    ): Playlist = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val nowSec = System.currentTimeMillis() / 1000L
        val coverPath = coverImageBytes?.let { savePlaylistCover(id, it) }
        val distinctTrackIds = trackIds.distinct()

        val entity = PlaylistEntity(
            id = id,
            name = name.trim(),
            description = description?.trim()?.takeIf { it.isNotEmpty() },
            coverArt = coverPath,
            coverColor = coverColor,
            isSmart = false,
            smartRulesJson = null,
            createdAt = nowSec,
            updatedAt = nowSec,
            sortOrder = "custom",
        )
        playlistDao.createPlaylistWithTracks(entity, distinctTrackIds)
        entity.toDomain(distinctTrackIds)
    }

    suspend fun updatePlaylist(
        playlistId: String,
        name: String? = null,
        description: String? = null,
        coverColor: String? = null,
        coverImageBytes: ByteArray? = null,
        clearCoverArt: Boolean = false,
    ): Playlist? = withContext(Dispatchers.IO) {
        val existing = playlistDao.getPlaylistWithTracks(playlistId) ?: return@withContext null
        val nowSec = System.currentTimeMillis() / 1000L

        val newCoverPath = when {
            coverImageBytes != null -> savePlaylistCover(playlistId, coverImageBytes)
            clearCoverArt -> {
                deletePlaylistCoverFile(playlistId)
                null
            }
            else -> existing.playlist.coverArt
        }

        database.withTransaction {
            val current = playlistDao.getPlaylistWithTracks(playlistId) ?: return@withTransaction null
            val updatedEntity = current.playlist.copy(
                name = name?.trim()?.takeIf { it.isNotEmpty() } ?: current.playlist.name,
                description = description?.trim() ?: current.playlist.description,
                coverColor = coverColor ?: current.playlist.coverColor,
                coverArt = newCoverPath,
                updatedAt = nowSec,
            )
            val orderedIds = current.trackRefs.sortedBy { it.position }.map { it.trackId }
            playlistDao.deletePlaylist(playlistId)
            playlistDao.createPlaylistWithTracks(updatedEntity, orderedIds)
            updatedEntity.toDomain(orderedIds)
        }
    }

    suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        playlistDao.deletePlaylist(playlistId)
        deletePlaylistCoverFile(playlistId)
    }

    suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) = withContext(Dispatchers.IO) {
        if (trackIds.isEmpty()) return@withContext
        database.withTransaction {
            val existingIds = playlistDao.getPlaylistTrackRefs(playlistId).mapTo(HashSet()) { it.trackId }
            val toAdd = trackIds.distinct().filter { it !in existingIds }
            if (toAdd.isEmpty()) return@withTransaction
            playlistDao.addTracksToPlaylist(
                playlistId = playlistId,
                trackIds = toAdd,
                nowSec = System.currentTimeMillis() / 1000L,
            )
        }
    }

    suspend fun removeTracksFromPlaylist(
        playlistId: String,
        trackIds: Collection<String>,
    ) = withContext(Dispatchers.IO) {
        if (trackIds.isEmpty()) return@withContext
        playlistDao.removeTracksAndRepack(
            playlistId = playlistId,
            trackIdsToRemove = trackIds.toSet(),
            nowSec = System.currentTimeMillis() / 1000L,
        )
    }

    suspend fun reorderTracks(playlistId: String, orderedIds: List<String>) = withContext(Dispatchers.IO) {
        playlistDao.reorderPlaylistTracks(
            playlistId = playlistId,
            orderedTrackIds = orderedIds.distinct(),
            nowSec = System.currentTimeMillis() / 1000L,
        )
    }

    suspend fun toggleLike(trackId: String): Boolean = withContext(Dispatchers.IO) {
        likedTracksDao.toggleLike(trackId, System.currentTimeMillis())
    }

    suspend fun isLiked(trackId: String): Boolean = withContext(Dispatchers.IO) {
        likedTracksDao.isLiked(trackId)
    }

    /**
     * Evaluates SQL-backed smart playlists matching `db.rs` `evaluate_smart_playlist`.
     */
    suspend fun evaluateSmartPlaylist(
        ruleType: SmartPlaylistRuleType,
        limit: Int = 50,
        windowDays: Int = 30,
    ): List<Track> = withContext(Dispatchers.IO) {
        val entities = when (ruleType) {
            SmartPlaylistRuleType.RECENTLY_ADDED -> {
                val nowSec = System.currentTimeMillis() / 1000L
                val sinceSec = nowSec - (windowDays.toLong().coerceAtLeast(1L) * 86_400L)
                libraryDao.getRecentlyAddedTracks(sinceEpochSec = sinceSec, limit = limit)
            }
            SmartPlaylistRuleType.RECENTLY_PLAYED -> {
                libraryDao.getRecentlyPlayedTracks(limit = limit)
            }
            SmartPlaylistRuleType.NEVER_PLAYED -> {
                libraryDao.getNeverPlayedTracks(limit = limit)
            }
            SmartPlaylistRuleType.MOST_PLAYED -> {
                libraryDao.getMostPlayedTracks(limit = limit)
            }
        }
        entities.map { it.toDomain() }
    }

    /**
     * Exports a playlist as UTF-8 M3U8 (`#EXTM3U`, `#PLAYLIST`, `#EXTINF`) to [outputUri].
     * Returns the number of exported tracks.
     */
    suspend fun exportM3u(playlistId: String, outputUri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val playlist = getPlaylistById(playlistId)
                ?: throw IllegalArgumentException("Playlist not found: $playlistId")
            val allTracks = libraryDao.getAllTracks().associate { it.id to it.toDomain() }
            val orderedTracks = playlist.trackIds.mapNotNull { allTracks[it] }
            val content = M3uUtils.generateM3u8(playlist.name, orderedTracks)
            writeTextToUri(outputUri, content)
            orderedTracks.size
        }
    }

    /**
     * Imports an `.m3u`/`.m3u8` file from [inputUri], matching entries by path, filename, or `artist - title`.
     */
    suspend fun importM3u(
        inputUri: Uri,
        fallbackName: String? = null,
    ): Result<M3uImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val content = readTextFromUri(inputUri)
            val parsed = M3uUtils.parseM3u8(content)
            val resolvedName = parsed.name?.takeIf { it.isNotBlank() }
                ?: fallbackName?.takeIf { it.isNotBlank() }
                ?: derivePlaylistNameFromUri(inputUri)
                ?: "Imported Playlist"

            val libraryTracks = libraryDao.getAllTracks().map { it.toDomain() }
            val matchedIds = M3uUtils.matchEntriesToTrackIds(parsed.entries, libraryTracks)

            val created = if (matchedIds.isNotEmpty()) {
                createPlaylist(name = resolvedName, trackIds = matchedIds)
            } else {
                null
            }

            M3uImportResult(
                playlist = created,
                playlistName = resolvedName,
                totalInFile = parsed.entries.size,
                matchedCount = matchedIds.size,
            )
        }
    }

    private fun savePlaylistCover(playlistId: String, rawBytes: ByteArray): String {
        val compressed = compressToMaxDimensionJpeg(rawBytes, MAX_PLAYLIST_COVER_PX)
        val outFile = File(coversDir, "pl_$playlistId.jpg")
        outFile.writeBytes(compressed)
        return outFile.absolutePath
    }

    private fun deletePlaylistCoverFile(playlistId: String) {
        File(coversDir, "pl_$playlistId.jpg").delete()
    }

    private fun compressToMaxDimensionJpeg(bytes: ByteArray, maxDimensionPx: Int): ByteArray {
        val decoded = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
            ?: return bytes
        return try {
            val width = decoded.width
            val height = decoded.height
            if (width <= 0 || height <= 0) return bytes

            val scaled = if (width > maxDimensionPx || height > maxDimensionPx) {
                val scale = maxDimensionPx.toFloat() / maxOf(width, height).toFloat()
                val targetW = (width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            val ok = scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            if (scaled !== decoded) scaled.recycle()
            if (ok && out.size() > 0) out.toByteArray() else bytes
        } finally {
            decoded.recycle()
        }
    }

    private fun writeTextToUri(uri: Uri, content: String) {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = File(uri.path ?: throw IllegalArgumentException("Invalid file URI: $uri"))
            file.parentFile?.mkdirs()
            file.writeText(content, Charsets.UTF_8)
            return
        }
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri, "w")
            ?: throw IllegalStateException("Unable to open output stream for $uri")
        stream.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        }
    }

    private fun readTextFromUri(uri: Uri): String {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val file = File(uri.path ?: throw IllegalArgumentException("Invalid file URI: $uri"))
            return file.readText(Charsets.UTF_8)
        }
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open input stream for $uri")
        return stream.use { it.bufferedReader(Charsets.UTF_8).readText() }
    }

    private fun derivePlaylistNameFromUri(uri: Uri): String? {
        val rawName = if (uri.scheme.equals("content", ignoreCase = true)) {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            }.getOrNull() ?: uri.lastPathSegment
        } else {
            uri.lastPathSegment
        }
        return rawName
            ?.substringAfterLast('/')
            ?.replace(Regex("\\.m3u8?$", RegexOption.IGNORE_CASE), "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    companion object {
        const val MAX_PLAYLIST_COVER_PX = 400
        private const val JPEG_QUALITY = 88
    }
}

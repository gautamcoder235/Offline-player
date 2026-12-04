package com.coda.player.core.library

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.database.dao.LikedTracksDao
import com.coda.player.core.database.mapper.toDomain
import com.coda.player.core.database.mapper.toEntity
import com.coda.player.core.model.TagUpdate
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Primary repository coordinating library scanning, cache hydration, folder management,
 * external audio import, tag editing, cover enrichment, and Scoped Storage deletion.
 */
@Singleton
class LibraryRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val libraryDao: LibraryDao,
    private val likedTracksDao: LikedTracksDao,
    private val settingsRepository: SettingsRepository,
    private val libraryScanner: LibraryScanner,
    private val metadataExtractor: MetadataExtractor,
    private val tagEditor: TagEditor,
    private val coverArtEnricher: CoverArtEnricher,
    @LibraryScope private val scope: CoroutineScope,
) {

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val scanMutex = Mutex()
    private var enrichmentJob: Job? = null

    init {
        scope.launch {
            libraryDao.observeAllTracks().collectLatest { entities ->
                val sorted = sortTracks(entities.map { it.toDomain() })
                _tracks.value = sorted
            }
        }
    }

    /**
     * Immediately hydrates [tracks] from disk cache / Room DB before a full scan completes.
     */
    suspend fun hydrateCache(): List<Track> {
        val hydrated = libraryScanner.hydrateCache()
        _tracks.value = hydrated
        return hydrated
    }

    /**
     * Scans configured `musicDirectories` (and `MediaStore.Audio.Media`), updates Room + [tracks],
     * and optionally schedules background iTunes cover enrichment for tracks lacking artwork.
     */
    suspend fun scanLibrary(
        directoriesOverride: List<String>? = null,
        includeMediaStore: Boolean = true,
        enrichCovers: Boolean = true,
    ): List<Track> {
        val scannedTracks = scanMutex.withLock {
            _isScanning.value = true
            try {
                val result = libraryScanner.scanLibrary(
                    directoriesOverride = directoriesOverride,
                    includeMediaStore = includeMediaStore,
                )
                _tracks.value = result.tracks
                result.tracks
            } finally {
                _isScanning.value = false
            }
        }

        if (enrichCovers) {
            scheduleCoverEnrichment(scannedTracks)
        }
        return scannedTracks
    }

    /**
     * Adds a music directory [uri] (persisting SAF tree permissions when applicable) and rescans.
     */
    suspend fun addMusicDirectory(uri: Uri, rescan: Boolean = true) {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }.recoverCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        settingsRepository.addMusicDirectory(uri.toString())
        if (rescan) {
            scanLibrary()
        }
    }

    /**
     * Removes [uri] from configured music directories and immediately prunes all tracks
     * residing under that directory from Room, liked tracks, disk cache, and [tracks].
     */
    suspend fun removeMusicDirectory(uri: Uri) = withContext(Dispatchers.IO) {
        val rootStr = uri.toString()
        settingsRepository.removeMusicDirectory(rootStr)

        val currentDbTracks = libraryDao.getAllTracks().map { it.toDomain() }
        val toRemove = currentDbTracks.filter { track ->
            libraryScanner.isTrackUnderRoot(track.filePath, rootStr)
        }

        if (toRemove.isNotEmpty()) {
            val ids = toRemove.map { it.id }
            libraryDao.deleteTracksByIds(ids)
            for (id in ids) {
                likedTracksDao.unlikeTrack(id)
            }
            libraryScanner.removeFromDiskCache(toRemove.map { it.filePath })
        }

        val remaining = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
        _tracks.value = remaining
    }

    /**
     * Imports a single external audio file/URI (e.g. from Share intent or file picker) into the library.
     */
    suspend fun importExternalAudio(uri: Uri): Track? = withContext(Dispatchers.IO) {
        val extracted = metadataExtractor.extractFromUri(uri) ?: return@withContext null
        val ext = extracted.fileFormat?.lowercase()
        if (ext != null && ext !in SUPPORTED_AUDIO_EXTENSIONS) {
            return@withContext null
        }

        val existing = libraryDao.getTrackById(extracted.id) ?: libraryDao.getTrackByPath(extracted.filePath)
        val merged = if (existing != null) {
            val domain = existing.toDomain()
            extracted.copy(
                id = domain.id,
                dateAdded = domain.dateAdded ?: extracted.dateAdded,
                playCount = domain.playCount,
                lastPlayed = domain.lastPlayed,
                coverArt = extracted.coverArt ?: domain.coverArt,
            )
        } else {
            extracted
        }

        libraryDao.upsertTracks(listOf(merged.toEntity()))
        libraryScanner.upsertInDiskCache(merged)
        _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
        merged
    }

    /**
     * Writes updated ID3/Vorbis/MP4 metadata tags and optional cover art bytes to disk/URI,
     * persists changes to Room & delta cache, and updates [tracks].
     */
    suspend fun updateTrackTags(
        trackId: String,
        update: TagUpdate,
        coverBytes: ByteArray? = null,
    ): Result<Track> = withContext(Dispatchers.IO) {
        val existingEntity = libraryDao.getTrackById(trackId)
            ?: return@withContext Result.failure(NoSuchElementException("Track not found: $trackId"))
        val existingTrack = existingEntity.toDomain()

        val editResult = tagEditor.updateTrackTags(existingTrack, update, coverBytes)
        editResult.onSuccess { updatedTrack ->
            libraryDao.upsertTracks(listOf(updatedTrack.toEntity()))
            if (updatedTrack.coverArt == null && update.removeCoverArt) {
                libraryDao.updateCoverArt(updatedTrack.id, null)
            }
            libraryScanner.upsertInDiskCache(updatedTrack)
            _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
        }
        editResult
    }

    /**
     * Removes tracks from the library database and cache without deleting files from storage.
     */
    suspend fun removeTracksFromLibrary(trackIds: List<String>) = withContext(Dispatchers.IO) {
        if (trackIds.isEmpty()) return@withContext
        val targets = trackIds.mapNotNull { libraryDao.getTrackById(it)?.toDomain() }
        libraryDao.deleteTracksByIds(trackIds)
        for (id in trackIds) {
            likedTracksDao.unlikeTrack(id)
        }
        libraryScanner.removeFromDiskCache(targets.map { it.filePath })
        _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
    }

    /**
     * Permanently deletes audio files for [trackIds].
     * - Local filesystem files and SAF `DocumentFile` URIs are deleted directly.
     * - MediaStore URIs attempt direct deletion and, if blocked by Scoped Storage,
     *   return [DeleteFilesResult.RequiresUserConsent] with an `IntentSender` from
     *   `RecoverableSecurityException` (API 29) or `MediaStore.createDeleteRequest` (API 30+).
     */
    suspend fun deleteTrackFiles(trackIds: List<String>): DeleteFilesResult = withContext(Dispatchers.IO) {
        if (trackIds.isEmpty()) return@withContext DeleteFilesResult.Success(emptyList())

        val targetTracks = trackIds.mapNotNull { libraryDao.getTrackById(it)?.toDomain() }
        if (targetTracks.isEmpty()) {
            return@withContext DeleteFilesResult.Success(emptyList())
        }

        val deletedTracks = mutableListOf<Track>()
        val pendingMediaTracks = mutableListOf<Track>()
        val errors = LinkedHashMap<String, String>()

        for (track in targetTracks) {
            val uri = Uri.parse(track.filePath)
            if (uri.scheme.equals("content", ignoreCase = true)) {
                if (isMediaStoreUri(uri)) {
                    try {
                        val rows = context.contentResolver.delete(uri, null, null)
                        if (rows > 0) {
                            deletedTracks.add(track)
                        } else {
                            errors[track.id] = "MediaStore item could not be deleted"
                        }
                    } catch (sec: SecurityException) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                            val remaining = targetTracks
                                .drop(targetTracks.indexOf(track))
                                .map { it.id }
                            finalizeDeletedTracks(deletedTracks)
                            return@withContext DeleteFilesResult.RequiresUserConsent(
                                intentSender = sec.userAction.actionIntent.intentSender,
                                pendingTrackIds = remaining,
                                alreadyDeletedTrackIds = deletedTracks.map { it.id },
                            )
                        }
                        pendingMediaTracks.add(track)
                    } catch (e: Exception) {
                        errors[track.id] = e.message ?: "Failed to delete content URI"
                    }
                } else {
                    val docDeleted = runCatching {
                        val doc = DocumentFile.fromSingleUri(context, uri)
                        if (doc != null && doc.exists()) {
                            doc.delete()
                        } else {
                            DocumentsContract.deleteDocument(context.contentResolver, uri)
                        }
                    }.getOrDefault(false)
                    if (docDeleted) {
                        deletedTracks.add(track)
                    } else {
                        errors[track.id] = "Failed to delete SAF document"
                    }
                }
            } else {
                val file = if (uri.scheme.equals("file", ignoreCase = true)) {
                    File(uri.path ?: track.filePath)
                } else {
                    File(track.filePath)
                }
                if (!file.exists()) {
                    errors[track.id] = "File does not exist on disk"
                } else if (file.delete()) {
                    deletedTracks.add(track)
                } else {
                    errors[track.id] = "Failed to delete file from disk"
                }
            }
        }

        finalizeDeletedTracks(deletedTracks)

        if (pendingMediaTracks.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val pendingUris = pendingMediaTracks.map { Uri.parse(it.filePath) }
            val intentSender = MediaStore.createDeleteRequest(context.contentResolver, pendingUris).intentSender
            return@withContext DeleteFilesResult.RequiresUserConsent(
                intentSender = intentSender,
                pendingTrackIds = pendingMediaTracks.map { it.id },
                alreadyDeletedTrackIds = deletedTracks.map { it.id },
            )
        } else {
            for (t in pendingMediaTracks) {
                errors[t.id] = "Permission denied deleting MediaStore track"
            }
        }

        if (errors.isEmpty()) {
            DeleteFilesResult.Success(deletedTracks.map { it.id })
        } else {
            DeleteFilesResult.PartialFailure(
                deletedTrackIds = deletedTracks.map { it.id },
                errors = errors,
            )
        }
    }

    /**
     * Completes cleanup in Room & cache after the user approves a Scoped Storage delete request.
     */
    suspend fun completePendingFileDeletion(trackIds: List<String>) = withContext(Dispatchers.IO) {
        val tracksToClean = trackIds.mapNotNull { libraryDao.getTrackById(it)?.toDomain() }
        finalizeDeletedTracks(tracksToClean)
    }

    /**
     * Triggers background cover enrichment for tracks without artwork.
     */
    suspend fun enrichMissingCovers(targetTracks: List<Track> = _tracks.value): Map<String, String> {
        return coverArtEnricher.enrichMissingCovers(targetTracks) {
            _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
        }
    }

    /**
     * Persists fetched or edited [lyrics] for [trackId] into Room and disk cache.
     */
    suspend fun updateTrackLyrics(trackId: String, lyrics: String?) = withContext(Dispatchers.IO) {
        libraryDao.updateLyrics(trackId, lyrics)
        val updated = libraryDao.getTrackById(trackId)?.toDomain()
        if (updated != null) {
            libraryScanner.upsertInDiskCache(updated)
        }
        _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
    }

    private fun scheduleCoverEnrichment(scannedTracks: List<Track>) {
        enrichmentJob?.cancel()
        if (scannedTracks.none { it.coverArt.isNullOrBlank() }) return
        enrichmentJob = scope.launch(Dispatchers.IO) {
            coverArtEnricher.enrichMissingCovers(scannedTracks) {
                _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
            }
        }
    }

    private suspend fun finalizeDeletedTracks(deletedTracks: List<Track>) {
        if (deletedTracks.isEmpty()) return
        val ids = deletedTracks.map { it.id }
        libraryDao.deleteTracksByIds(ids)
        for (track in deletedTracks) {
            likedTracksDao.unlikeTrack(track.id)
            deleteCachedCoverForTrack(track)
        }
        libraryScanner.removeFromDiskCache(deletedTracks.map { it.filePath })
        _tracks.value = sortTracks(libraryDao.getAllTracks().map { it.toDomain() })
    }

    private fun deleteCachedCoverForTrack(track: Track) {
        val dir = metadataExtractor.coversDir
        File(dir, "${track.id}.jpg").delete()
        File(dir, "${track.id}.png").delete()
        File(dir, "${track.id}.none").delete()
    }

    private fun isMediaStoreUri(uri: Uri): Boolean {
        return uri.authority.equals(MediaStore.AUTHORITY, ignoreCase = true)
    }

    private fun sortTracks(tracks: List<Track>): List<Track> {
        return tracks.sortedWith(
            compareBy<Track>(
                { it.artist.lowercase() },
                { it.title.lowercase() },
            ),
        )
    }
}

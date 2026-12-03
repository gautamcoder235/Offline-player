package com.coda.player.core.library

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.coda.player.core.database.SettingsRepository
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.database.mapper.toDomain
import com.coda.player.core.database.mapper.toEntity
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Multi-root library scanner walking `MediaStore.Audio.Media`, SAF `OpenDocumentTree` (`DocumentFile`),
 * and local filesystem directories configured in [SettingsRepository].
 * Uses a `(mtimeMs, sizeBytes)` delta cache, filters to supported audio extensions,
 * prunes missing tracks only within actively scanned roots, and upserts to [LibraryDao].
 */
@Singleton
class LibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val libraryDao: LibraryDao,
    private val metadataExtractor: MetadataExtractor,
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    internal data class DeltaCacheEntry(
        val mtimeMs: Long,
        val sizeBytes: Long,
        val track: Track,
    )

    @Serializable
    internal data class LibraryDiskCache(
        val version: Int = 1,
        val entries: Map<String, DeltaCacheEntry> = emptyMap(),
    )

    private val cacheFile: File
        get() = File(context.filesDir, "library_cache.json")

    /**
     * Loads cached tracks immediately from `library_cache.json`, falling back to Room [LibraryDao]
     * if the disk cache is empty or missing.
     */
    suspend fun hydrateCache(): List<Track> = withContext(Dispatchers.IO) {
        val dbTracks = libraryDao.getAllTracks().map { it.toDomain() }
        if (dbTracks.isNotEmpty()) {
            return@withContext sortTracks(dbTracks)
        }
        val diskCache = loadDiskCache()
        val cachedTracks = diskCache.entries.values.map { it.track }
        if (cachedTracks.isNotEmpty()) {
            val nowSec = System.currentTimeMillis() / 1000L
            libraryDao.upsertTracks(cachedTracks.map { it.toEntity(nowSec) })
        }
        sortTracks(cachedTracks)
    }

    /**
     * Scans configured directories (or explicit [directoriesOverride]) plus `MediaStore.Audio.Media`.
     */
    suspend fun scanLibrary(
        directoriesOverride: List<String>? = null,
        includeMediaStore: Boolean = true,
    ): ScanResult = withContext(Dispatchers.IO) {
        val settings = settingsRepository.appSettings.first()
        val roots = buildList {
            val configured = directoriesOverride ?: settings.musicDirectories
            for (dir in configured) {
                val trimmed = dir.trim()
                if (trimmed.isNotEmpty() && !contains(trimmed)) {
                    add(trimmed)
                }
            }
            if (directoriesOverride == null) {
                val dl = settings.downloadDirectory.trim()
                if (dl.isNotEmpty()) {
                    if (!contains(dl)) add(dl)
                } else {
                    val defaultDlDir = defaultDownloadDirectory()
                    if (defaultDlDir.exists() && defaultDlDir.isDirectory) {
                        val defaultPath = defaultDlDir.absolutePath
                        if (!contains(defaultPath)) add(defaultPath)
                    }
                }
            }
        }

        val existingDbTracks = libraryDao.getAllTracks().map { it.toDomain() }.associateBy { it.filePath }
        val diskCache = loadDiskCache().entries.toMutableMap()

        // Seed delta cache with DB tracks if missing from disk cache
        for ((path, track) in existingDbTracks) {
            if (!diskCache.containsKey(path)) {
                diskCache[path] = DeltaCacheEntry(
                    mtimeMs = track.mtimeMs,
                    sizeBytes = track.sizeBytes,
                    track = track,
                )
            }
        }

        val seenPaths = HashSet<String>()
        val seenCanonicalLocalPaths = HashSet<String>()
        val seenSafNameSizeKeys = HashSet<String>()
        val scannedLocalRoots = mutableListOf<File>()
        val scannedSafRoots = mutableListOf<Uri>()
        val resultTracks = mutableListOf<Track>()
        var addedOrUpdated = 0

        // 1. Scan configured local filesystem and SAF OpenDocumentTree directories
        for (rootStr in roots) {
            val uri = runCatching { Uri.parse(rootStr) }.getOrNull()
            if (uri != null && uri.scheme.equals("content", ignoreCase = true)) {
                val treeDoc = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
                if (treeDoc != null && treeDoc.exists() && treeDoc.isDirectory && treeDoc.canRead()) {
                    scannedSafRoots.add(uri)
                    walkDocumentTree(
                        directory = treeDoc,
                        seenPaths = seenPaths,
                        seenCanonicalLocalPaths = seenCanonicalLocalPaths,
                        seenSafNameSizeKeys = seenSafNameSizeKeys,
                        diskCache = diskCache,
                        existingDbTracks = existingDbTracks,
                        resultTracks = resultTracks,
                        onUpdated = { addedOrUpdated++ },
                    )
                }
            } else {
                val localDir = if (uri != null && uri.scheme.equals("file", ignoreCase = true)) {
                    File(uri.path ?: rootStr)
                } else {
                    File(rootStr)
                }
                if (localDir.exists() && localDir.isDirectory) {
                    val canonicalRoot = runCatching { localDir.canonicalFile }.getOrDefault(localDir)
                    scannedLocalRoots.add(canonicalRoot)
                    walkLocalDirectory(
                        rootDir = canonicalRoot,
                        seenPaths = seenPaths,
                        seenCanonicalLocalPaths = seenCanonicalLocalPaths,
                        diskCache = diskCache,
                        existingDbTracks = existingDbTracks,
                        resultTracks = resultTracks,
                        onUpdated = { addedOrUpdated++ },
                    )
                }
            }
        }

        // 2. Scan MediaStore.Audio.Media (if enabled & accessible)
        val mediaStoreScannedOk = if (includeMediaStore) {
            scanMediaStore(
                seenPaths = seenPaths,
                seenCanonicalLocalPaths = seenCanonicalLocalPaths,
                seenSafNameSizeKeys = seenSafNameSizeKeys,
                diskCache = diskCache,
                existingDbTracks = existingDbTracks,
                resultTracks = resultTracks,
                onUpdated = { addedOrUpdated++ },
            )
        } else {
            false
        }

        // 3. Root-scoped pruning: remove missing tracks ONLY if they belong to an actively scanned root
        val tracksToPrune = mutableListOf<Track>()
        for ((path, existingTrack) in existingDbTracks) {
            if (path in seenPaths) continue
            val isUnderScannedRoot = isTrackUnderScannedRoots(
                filePath = path,
                scannedLocalRoots = scannedLocalRoots,
                scannedSafRoots = scannedSafRoots,
                mediaStoreScannedOk = mediaStoreScannedOk,
            )
            if (isUnderScannedRoot) {
                tracksToPrune.add(existingTrack)
            }
        }

        // Also retain unpruned tracks from inactive/unmounted roots in resultTracks
        val prunedPathSet = tracksToPrune.mapTo(HashSet()) { it.filePath }
        for ((path, existingTrack) in existingDbTracks) {
            if (path !in seenPaths && path !in prunedPathSet) {
                resultTracks.add(existingTrack)
            }
        }

        for (pruned in tracksToPrune) {
            diskCache.remove(pruned.filePath)
        }
        diskCache.entries.retainAll { (path, _) ->
            path in seenPaths || path !in prunedPathSet
        }

        if (tracksToPrune.isNotEmpty()) {
            libraryDao.deleteTracksByIds(tracksToPrune.map { it.id })
        }

        if (resultTracks.isNotEmpty()) {
            val nowSec = System.currentTimeMillis() / 1000L
            libraryDao.upsertTracks(resultTracks.map { it.toEntity(nowSec) })
        }

        saveDiskCache(LibraryDiskCache(version = 1, entries = diskCache))

        val sorted = sortTracks(resultTracks)
        ScanResult(
            tracks = sorted,
            addedOrUpdatedCount = addedOrUpdated,
            prunedCount = tracksToPrune.size,
        )
    }

    /**
     * Updates a single track in the delta disk cache (used after tag edits or single-file imports).
     */
    internal fun upsertInDiskCache(track: Track) {
        val current = loadDiskCache().entries.toMutableMap()
        current[track.filePath] = DeltaCacheEntry(
            mtimeMs = track.mtimeMs,
            sizeBytes = track.sizeBytes,
            track = track,
        )
        saveDiskCache(LibraryDiskCache(version = 1, entries = current))
    }

    /**
     * Removes specified file paths from the delta disk cache.
     */
    internal fun removeFromDiskCache(filePaths: Collection<String>) {
        if (filePaths.isEmpty()) return
        val current = loadDiskCache().entries.toMutableMap()
        var changed = false
        for (path in filePaths) {
            if (current.remove(path) != null) {
                changed = true
            }
        }
        if (changed) {
            saveDiskCache(LibraryDiskCache(version = 1, entries = current))
        }
    }

    private fun walkLocalDirectory(
        rootDir: File,
        seenPaths: MutableSet<String>,
        seenCanonicalLocalPaths: MutableSet<String>,
        diskCache: MutableMap<String, DeltaCacheEntry>,
        existingDbTracks: Map<String, Track>,
        resultTracks: MutableList<Track>,
        onUpdated: () -> Unit,
    ) {
        rootDir.walkTopDown()
            .onFail { _, _ -> }
            .forEach { file ->
                if (!file.isFile) return@forEach
                val ext = file.extension.lowercase()
                if (ext !in SUPPORTED_AUDIO_EXTENSIONS) return@forEach

                val pathStr = file.absolutePath
                val canonicalPath = runCatching { file.canonicalPath }.getOrDefault(pathStr)
                if (canonicalPath in seenCanonicalLocalPaths || pathStr in seenCanonicalLocalPaths) {
                    return@forEach
                }
                if (!seenPaths.add(pathStr)) return@forEach
                seenCanonicalLocalPaths.add(pathStr)
                seenCanonicalLocalPaths.add(canonicalPath)

                val mtimeMs = file.lastModified()
                val sizeBytes = file.length()
                val existingStats = existingDbTracks[pathStr]
                val cached = diskCache[pathStr]

                if (
                    cached != null &&
                    mtimeMs > 0L &&
                    sizeBytes > 0L &&
                    cached.mtimeMs == mtimeMs &&
                    cached.sizeBytes == sizeBytes &&
                    hasValidCoverReference(cached.track.coverArt)
                ) {
                    val merged = mergePreservedStats(cached.track, existingStats)
                    resultTracks.add(merged)
                    return@forEach
                }

                val extracted = metadataExtractor.extractFromFile(file, mtimeMs, sizeBytes) ?: return@forEach
                val merged = mergePreservedStats(extracted, existingStats)
                diskCache[pathStr] = DeltaCacheEntry(
                    mtimeMs = mtimeMs,
                    sizeBytes = sizeBytes,
                    track = merged,
                )
                resultTracks.add(merged)
                onUpdated()
            }
    }

    private fun walkDocumentTree(
        directory: DocumentFile,
        seenPaths: MutableSet<String>,
        seenCanonicalLocalPaths: MutableSet<String>,
        seenSafNameSizeKeys: MutableSet<String>,
        diskCache: MutableMap<String, DeltaCacheEntry>,
        existingDbTracks: Map<String, Track>,
        resultTracks: MutableList<Track>,
        onUpdated: () -> Unit,
    ) {
        val children = runCatching { directory.listFiles() }.getOrNull() ?: return
        for (child in children) {
            if (child.isDirectory) {
                walkDocumentTree(
                    directory = child,
                    seenPaths = seenPaths,
                    seenCanonicalLocalPaths = seenCanonicalLocalPaths,
                    seenSafNameSizeKeys = seenSafNameSizeKeys,
                    diskCache = diskCache,
                    existingDbTracks = existingDbTracks,
                    resultTracks = resultTracks,
                    onUpdated = onUpdated,
                )
                continue
            }
            if (!child.isFile) continue
            val name = child.name ?: continue
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in SUPPORTED_AUDIO_EXTENSIONS) continue

            val resolvedLocalPaths = resolveSafLocalPaths(child.uri)
            if (resolvedLocalPaths.any { it in seenCanonicalLocalPaths }) continue

            val pathStr = child.uri.toString()
            if (!seenPaths.add(pathStr)) continue

            seenCanonicalLocalPaths.addAll(resolvedLocalPaths)
            val mtimeMs = child.lastModified()
            val sizeBytes = child.length()
            if (sizeBytes > 0L) {
                seenSafNameSizeKeys.add(nameSizeKey(name, sizeBytes))
            }
            val existingStats = existingDbTracks[pathStr]
            val cached = diskCache[pathStr]

            if (
                cached != null &&
                mtimeMs > 0L &&
                sizeBytes > 0L &&
                cached.mtimeMs == mtimeMs &&
                cached.sizeBytes == sizeBytes &&
                hasValidCoverReference(cached.track.coverArt)
            ) {
                val merged = mergePreservedStats(cached.track, existingStats)
                resultTracks.add(merged)
                continue
            }

            val extracted = metadataExtractor.extractFromUri(
                uri = child.uri,
                parentDocument = directory,
                displayNameHint = name,
                sizeBytesHint = sizeBytes,
                mtimeMsHint = mtimeMs,
            ) ?: continue

            val merged = mergePreservedStats(extracted, existingStats)
            diskCache[pathStr] = DeltaCacheEntry(
                mtimeMs = mtimeMs,
                sizeBytes = sizeBytes,
                track = merged,
            )
            resultTracks.add(merged)
            onUpdated()
        }
    }

    @Suppress("DEPRECATION")
    private fun scanMediaStore(
        seenPaths: MutableSet<String>,
        seenCanonicalLocalPaths: MutableSet<String>,
        seenSafNameSizeKeys: MutableSet<String>,
        diskCache: MutableMap<String, DeltaCacheEntry>,
        existingDbTracks: Map<String, Track>,
        resultTracks: MutableList<Track>,
        onUpdated: () -> Unit,
    ): Boolean {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.IS_MUSIC,
        )

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        return runCatching {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
                    val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                    val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                    val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val mtimeMs = if (modCol >= 0) cursor.getLong(modCol) * 1000L else 0L

                    val ext = (displayName ?: dataPath).orEmpty()
                        .substringAfterLast('.', "")
                        .lowercase()
                    if (ext !in SUPPORTED_AUDIO_EXTENSIONS) continue

                    if (!dataPath.isNullOrBlank()) {
                        val canonical = runCatching { File(dataPath).canonicalPath }.getOrDefault(dataPath)
                        if (canonical in seenCanonicalLocalPaths || dataPath in seenCanonicalLocalPaths) continue
                    }
                    val resolvedName = displayName ?: dataPath?.substringAfterLast('/')
                    if (!resolvedName.isNullOrBlank() && sizeBytes > 0L) {
                        if (nameSizeKey(resolvedName, sizeBytes) in seenSafNameSizeKeys) continue
                    }

                    val pathKey = contentUri.toString()
                    if (!seenPaths.add(pathKey)) continue

                    val existingStats = existingDbTracks[pathKey]
                    val cached = diskCache[pathKey]
                    if (
                        cached != null &&
                        mtimeMs > 0L &&
                        sizeBytes > 0L &&
                        cached.mtimeMs == mtimeMs &&
                        cached.sizeBytes == sizeBytes &&
                        hasValidCoverReference(cached.track.coverArt)
                    ) {
                        resultTracks.add(mergePreservedStats(cached.track, existingStats))
                        continue
                    }

                    val localFile = dataPath?.let(::File)?.takeIf { it.isFile && it.canRead() }
                    val extracted = if (localFile != null) {
                        metadataExtractor.extractFromFile(localFile, mtimeMs, sizeBytes)?.copy(
                            id = deterministicId(pathKey),
                            filePath = pathKey,
                            streamUrl = pathKey,
                        )
                    } else {
                        metadataExtractor.extractFromUri(
                            uri = contentUri,
                            displayNameHint = displayName,
                            sizeBytesHint = sizeBytes,
                            mtimeMsHint = mtimeMs,
                        )
                    } ?: continue

                    val merged = mergePreservedStats(extracted, existingStats)
                    diskCache[pathKey] = DeltaCacheEntry(
                        mtimeMs = mtimeMs,
                        sizeBytes = sizeBytes,
                        track = merged,
                    )
                    resultTracks.add(merged)
                    onUpdated()
                }
            } != null
        }.getOrDefault(false)
    }

    private fun mergePreservedStats(track: Track, existing: Track?): Track {
        if (existing == null) return track
        return track.copy(
            dateAdded = existing.dateAdded ?: track.dateAdded,
            playCount = maxOf(track.playCount, existing.playCount),
            lastPlayed = existing.lastPlayed ?: track.lastPlayed,
            coverArt = track.coverArt ?: existing.coverArt?.takeIf { hasValidCoverReference(it) },
            lyrics = track.lyrics ?: existing.lyrics,
        )
    }

    private fun hasValidCoverReference(coverArt: String?): Boolean {
        if (coverArt.isNullOrBlank()) return true
        if (coverArt.startsWith("content://", ignoreCase = true)) return true
        return File(coverArt).isFile
    }

    internal fun isTrackUnderRoot(filePath: String, root: String): Boolean {
        val rootUri = runCatching { Uri.parse(root) }.getOrNull()
        val trackUri = runCatching { Uri.parse(filePath) }.getOrNull()

        if (rootUri != null && rootUri.scheme.equals("content", ignoreCase = true)) {
            if (trackUri == null || !trackUri.scheme.equals("content", ignoreCase = true)) {
                return false
            }
            return isUriUnderSafTree(trackUri, rootUri)
        }

        val rootDir = if (rootUri != null && rootUri.scheme.equals("file", ignoreCase = true)) {
            File(rootUri.path ?: root)
        } else {
            File(root)
        }
        val trackFile = if (trackUri != null && trackUri.scheme.equals("file", ignoreCase = true)) {
            File(trackUri.path ?: filePath)
        } else if (!filePath.startsWith("content://", ignoreCase = true)) {
            File(filePath)
        } else {
            return false
        }

        val normRoot = runCatching { rootDir.canonicalPath }.getOrDefault(rootDir.absolutePath)
        val normTrack = runCatching { trackFile.canonicalPath }.getOrDefault(trackFile.absolutePath)
        return normTrack == normRoot || normTrack.startsWith(normRoot + File.separator)
    }

    private fun isTrackUnderScannedRoots(
        filePath: String,
        scannedLocalRoots: List<File>,
        scannedSafRoots: List<Uri>,
        mediaStoreScannedOk: Boolean,
    ): Boolean {
        if (filePath.startsWith("content://media/", ignoreCase = true)) {
            return mediaStoreScannedOk
        }
        if (filePath.startsWith("content://", ignoreCase = true)) {
            val trackUri = Uri.parse(filePath)
            return scannedSafRoots.any { isUriUnderSafTree(trackUri, it) }
        }
        val trackFile = runCatching { File(filePath).canonicalFile }.getOrDefault(File(filePath))
        return scannedLocalRoots.any { root ->
            val rootPath = root.path
            val trackPath = trackFile.path
            trackPath == rootPath || trackPath.startsWith(rootPath + File.separator)
        }
    }

    private fun isUriUnderSafTree(trackUri: Uri, treeUri: Uri): Boolean {
        if (!trackUri.authority.equals(treeUri.authority, ignoreCase = true)) return false
        val treePrefix = treeUri.toString().trimEnd('/')
        val trackStr = trackUri.toString()
        if (trackStr == treePrefix || trackStr.startsWith("$treePrefix/")) {
            return true
        }
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        val docId = runCatching { DocumentsContract.getDocumentId(trackUri) }.getOrNull()
        if (!treeId.isNullOrBlank() && !docId.isNullOrBlank()) {
            return docId == treeId || docId.startsWith("$treeId/") || docId.startsWith("$treeId:")
        }
        return false
    }

    private fun loadDiskCache(): LibraryDiskCache {
        val file = cacheFile
        if (!file.isFile) return LibraryDiskCache()
        return runCatching {
            json.decodeFromString<LibraryDiskCache>(file.readText(Charsets.UTF_8))
        }.getOrDefault(LibraryDiskCache())
    }

    private fun saveDiskCache(cache: LibraryDiskCache) {
        val target = cacheFile
        val tmp = File(target.parentFile, "${target.name}.tmp")
        runCatching {
            tmp.writeText(json.encodeToString(cache), Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure {
            tmp.delete()
        }
    }

    private fun sortTracks(tracks: List<Track>): List<Track> {
        return tracks.sortedWith(
            compareBy<Track>(
                { it.artist.lowercase() },
                { it.title.lowercase() },
            ),
        )
    }

    internal fun defaultDownloadDirectory(): File {
        val musicBase = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        return File(musicBase, "CODA")
    }

    internal fun resolveSafLocalPaths(uri: Uri): List<String> {
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return emptyList()
        val colonIdx = docId.indexOf(':')
        if (colonIdx <= 0) return emptyList()
        val volume = docId.substring(0, colonIdx)
        val relPath = docId.substring(colonIdx + 1).trimStart('/')
        val candidates = LinkedHashSet<String>()
        val primaryRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        when {
            volume.equals("primary", ignoreCase = true) -> {
                if (primaryRoot != null) {
                    val f = if (relPath.isEmpty()) primaryRoot else File(primaryRoot, relPath)
                    candidates.add(f.absolutePath)
                    runCatching { candidates.add(f.canonicalPath) }
                }
                val emulated = if (relPath.isEmpty()) "/storage/emulated/0" else "/storage/emulated/0/$relPath"
                candidates.add(emulated)
                runCatching { candidates.add(File(emulated).canonicalPath) }
            }
            volume.equals("home", ignoreCase = true) -> {
                if (primaryRoot != null) {
                    val docsDir = File(primaryRoot, Environment.DIRECTORY_DOCUMENTS)
                    val f = if (relPath.isEmpty()) docsDir else File(docsDir, relPath)
                    candidates.add(f.absolutePath)
                    runCatching { candidates.add(f.canonicalPath) }
                }
                val emulated = if (relPath.isEmpty()) "/storage/emulated/0/Documents" else "/storage/emulated/0/Documents/$relPath"
                candidates.add(emulated)
                runCatching { candidates.add(File(emulated).canonicalPath) }
            }
            volume.equals("raw", ignoreCase = true) -> {
                val rawPath = "/$relPath"
                candidates.add(rawPath)
                runCatching { candidates.add(File(rawPath).canonicalPath) }
            }
            else -> {
                val storagePath = if (relPath.isEmpty()) "/storage/$volume" else "/storage/$volume/$relPath"
                candidates.add(storagePath)
                runCatching { candidates.add(File(storagePath).canonicalPath) }
            }
        }
        return candidates.toList()
    }

    private fun nameSizeKey(name: String, sizeBytes: Long): String =
        "${name.lowercase()}|$sizeBytes"
}

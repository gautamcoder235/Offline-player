package com.coda.player.core.online

import com.coda.player.core.database.dao.AppStateKvDao
import com.coda.player.core.database.entity.AppStateKvEntity
import com.coda.player.core.model.DownloadStatus
import com.coda.player.core.model.DownloadTaskState
import com.coda.player.core.model.OnlineTrackResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Events emitted by [DownloaderRepository] so `app` can rescan the library and
 * auto-create playlists for downloaded Spotify albums/playlists.
 */
sealed interface DownloadCompletionEvent {
    data class TrackCompleted(
        val taskId: String,
        val title: String,
        val artist: String,
        val album: String,
        val fileUriOrPath: String,
        val alreadyExisted: Boolean,
    ) : DownloadCompletionEvent

    data class BatchCompleted(
        val taskId: String,
        val totalCount: Int,
        val succeededCount: Int,
        val failedCount: Int,
        val outputUrisOrPaths: List<String>,
        val isCollection: Boolean,
        val playlistName: String?,
    ) : DownloadCompletionEvent
}

/**
 * Manages the persistent download queue, live terminal logs, stream resolution,
 * byte-progress downloading, >500KB skip checks, and `jaudiotagger` tagging.
 */
@Singleton
class DownloaderRepository @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val onlineSearchRepository: OnlineSearchRepository,
    private val spotifyLinkParser: SpotifyLinkParser,
    private val storage: DownloadStorage,
    private val tagWriter: AudioTagWriter,
    private val workScheduler: DownloadWorkScheduler,
    private val appStateKvDao: AppStateKvDao,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloadQueue = MutableStateFlow<List<DownloadTaskState>>(emptyList())
    val downloadQueue: StateFlow<List<DownloadTaskState>> = _downloadQueue.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val _completedDownloads = MutableSharedFlow<DownloadCompletionEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val completedDownloads: SharedFlow<DownloadCompletionEvent> = _completedDownloads.asSharedFlow()

    private val taskDirMap = ConcurrentHashMap<String, String>()
    private val activeCalls = ConcurrentHashMap<String, MutableSet<Call>>()
    private val cancelledTasks = ConcurrentHashMap.newKeySet<String>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val persistenceMutex = Mutex()
    private val restoreJob: Job = repoScope.launch {
        restorePersistedQueue()
    }

    /**
     * Enqueues a Spotify URL/URI or text search query for background downloading.
     */
    fun enqueueDownload(
        inputUrlOrQuery: String,
        downloadDirUri: String? = null,
    ): String {
        val cleaned = inputUrlOrQuery.trim().trim('"', '\'')
        val taskId = UUID.randomUUID().toString()
        if (cleaned.isEmpty()) {
            return taskId
        }

        val initialState = DownloadTaskState(
            id = taskId,
            queryOrUrl = cleaned,
            title = cleaned,
            status = DownloadStatus.QUEUED,
            progressPercent = 0,
        )
        if (!downloadDirUri.isNullOrBlank()) {
            taskDirMap[taskId] = downloadDirUri.trim()
        }

        _downloadQueue.update { it + initialState }
        appendLog("[START] Queued download: $cleaned")
        persistQueueAsync()

        workScheduler.enqueue(taskId, cleaned, downloadDirUri)
        return taskId
    }

    /**
     * Convenience helper for queuing an [OnlineTrackResult] directly from Online Search.
     */
    fun enqueueTrackDownload(
        track: OnlineTrackResult,
        downloadDirUri: String? = null,
    ): String {
        val query = "${track.artistName} - ${track.trackName}".trim()
        return enqueueDownload(query, downloadDirUri)
    }

    /**
     * Cancels all queued and in-flight downloads.
     */
    fun cancelAll() {
        val activeIds = _downloadQueue.value
            .filter { !isTerminal(it.status) }
            .map { it.id }

        for (id in activeIds) {
            cancelledTasks.add(id)
            cancelActiveCalls(id)
            activeJobs.remove(id)?.cancel()
        }
        workScheduler.cancelAll()

        _downloadQueue.update { list ->
            list.map { item ->
                if (!isTerminal(item.status)) {
                    item.copy(status = DownloadStatus.CANCELLED, errorMessage = "Cancelled by user")
                } else {
                    item
                }
            }
        }
        appendLog("[CANCELLED] User terminated download process")
        persistQueueAsync()
    }

    /**
     * Retries a failed or cancelled download task by ID.
     */
    fun retryTask(id: String) {
        val existing = _downloadQueue.value.firstOrNull { it.id == id } ?: return
        if (existing.status != DownloadStatus.FAILED && existing.status != DownloadStatus.CANCELLED) {
            return
        }
        cancelledTasks.remove(id)
        updateTask(id) {
            it.copy(
                status = DownloadStatus.QUEUED,
                progressPercent = 0,
                currentIndex = 0,
                errorMessage = null,
            )
        }
        appendLog("[RETRY] Re-queued: ${existing.queryOrUrl}")
        persistQueueAsync()
        workScheduler.enqueue(id, existing.queryOrUrl, taskDirMap[id])
    }

    /**
     * Marks a task as cancelled (e.g. when WorkManager stops the worker).
     */
    fun markTaskCancelled(taskId: String) {
        cancelledTasks.add(taskId)
        cancelActiveCalls(taskId)
        updateTask(taskId) {
            if (isTerminal(it.status)) it
            else it.copy(status = DownloadStatus.CANCELLED, errorMessage = "Cancelled")
        }
        persistQueueAsync()
    }

    /**
     * Executes a single download task end-to-end. Called by [DownloadWorker] in production
     * and directly in unit tests.
     */
    suspend fun executeTask(
        taskId: String,
        inputUrlOrQuery: String,
        downloadDirUri: String? = null,
    ): DownloadTaskState = withContext(Dispatchers.IO) {
        val currentJob = coroutineContext[Job]
        if (currentJob != null) {
            activeJobs[taskId] = currentJob
        }
        ensureTaskRegistered(taskId, inputUrlOrQuery)
        restoreJob.join()
        val trimmedDirArg = downloadDirUri?.trim()?.takeIf { it.isNotEmpty() }
        if (trimmedDirArg != null) {
            taskDirMap[taskId] = trimmedDirArg
        }
        val effectiveDir = trimmedDirArg ?: taskDirMap[taskId]

        try {
            checkCancelled(taskId)
            updateTask(taskId) {
                it.copy(status = DownloadStatus.RESOLVING, progressPercent = 5, errorMessage = null)
            }
            appendLog("[RESOLVE] Resolving metadata for: $inputUrlOrQuery")

            val tracksToDownload: List<ResolvedTrackQuery>
            val isCollection: Boolean
            val playlistName: String?
            val collectionCoverFallback: String?

            if (spotifyLinkParser.isSpotifyInput(inputUrlOrQuery)) {
                val parsed = spotifyLinkParser.resolve(inputUrlOrQuery).getOrElse { err ->
                    throw IOException("Failed to resolve Spotify link: ${err.message}", err)
                }
                tracksToDownload = parsed.tracks
                isCollection = parsed.isCollection
                playlistName = parsed.collectionTitle
                collectionCoverFallback = parsed.coverUrl
            } else {
                val itunesMatch = onlineSearchRepository.search(inputUrlOrQuery, limit = 1)
                    .getOrNull()
                    ?.firstOrNull()
                tracksToDownload = if (itunesMatch != null) {
                    listOf(
                        ResolvedTrackQuery(
                            title = itunesMatch.trackName,
                            artist = itunesMatch.artistName,
                            album = itunesMatch.albumName,
                            coverUrl = itunesMatch.artworkUrl,
                            durationMs = itunesMatch.durationMs,
                        ),
                    )
                } else {
                    listOf(SpotifyLinkParser.parsePlainQuery(inputUrlOrQuery))
                }
                isCollection = false
                playlistName = null
                collectionCoverFallback = null
            }

            if (tracksToDownload.isEmpty()) {
                throw IOException("No tracks found for: $inputUrlOrQuery")
            }

            val total = tracksToDownload.size
            updateTask(taskId) {
                it.copy(
                    totalCount = total,
                    isCollection = isCollection,
                    playlistName = playlistName,
                    progressPercent = 15,
                )
            }
            appendLog("[QUEUE] Found $total track(s) to process.")

            var succeeded = 0
            var failed = 0
            val outputUris = mutableListOf<String>()
            var lastErrorMessage: String? = null

            for ((index, trackQuery) in tracksToDownload.withIndex()) {
                checkCancelled(taskId)
                val currentNum = index + 1
                val displayArtist = trackQuery.artist.ifBlank { "Unknown Artist" }
                val baseTitle = trackQuery.title.ifBlank { "Track $currentNum" }

                updateTask(taskId) {
                    it.copy(
                        title = baseTitle,
                        artist = displayArtist,
                        album = trackQuery.album,
                        coverUrl = trackQuery.coverUrl,
                        currentIndex = currentNum,
                        totalCount = total,
                        status = DownloadStatus.RESOLVING,
                    )
                }

                val enrichedTrack = enrichWithItunesIfNeeded(
                    query = trackQuery,
                    collectionCoverUrl = collectionCoverFallback,
                )
                val finalTitle = enrichedTrack.title.ifBlank { baseTitle }
                val finalArtist = enrichedTrack.artist.ifBlank { displayArtist }
                val finalAlbum = enrichedTrack.album
                val finalCoverUrl = enrichedTrack.coverUrl ?: collectionCoverFallback
                val safeBaseName = AndroidDownloadStorage.sanitizeFileName(
                    if (finalArtist != "Unknown Artist") "$finalArtist - $finalTitle" else finalTitle,
                )

                val existing = storage.findExistingTrack(
                    downloadDirUri = effectiveDir,
                    safeBaseName = safeBaseName,
                    preferredExtension = "m4a",
                )
                if (existing != null) {
                    succeeded++
                    outputUris.add(existing.uriOrPath)
                    val pct = computeBatchProgress(index, total, 1f)
                    updateTask(taskId) {
                        it.copy(
                            title = finalTitle,
                            artist = finalArtist,
                            album = finalAlbum,
                            coverUrl = finalCoverUrl,
                            progressPercent = pct,
                            outputFilePath = existing.uriOrPath,
                        )
                    }
                    appendLog("[SKIP] Already downloaded (>500KB): $safeBaseName")
                    _completedDownloads.tryEmit(
                        DownloadCompletionEvent.TrackCompleted(
                            taskId = taskId,
                            title = finalTitle,
                            artist = finalArtist,
                            album = finalAlbum,
                            fileUriOrPath = existing.uriOrPath,
                            alreadyExisted = true,
                        ),
                    )
                    continue
                }

                try {
                    val stream = onlineSearchRepository.resolveAudioStream(
                        title = finalTitle,
                        artist = if (finalArtist == "Unknown Artist") "" else finalArtist,
                        preferM4a = true,
                    ).getOrThrow()

                    checkCancelled(taskId)
                    val ext = normalizeAudioExtension(stream.formatSuffix)
                    val mimeType = normalizeAudioMimeType(ext, stream.mimeType)
                    val fileName = "$safeBaseName.$ext"

                    updateTask(taskId) {
                        it.copy(
                            title = finalTitle,
                            artist = finalArtist,
                            album = finalAlbum,
                            coverUrl = finalCoverUrl,
                            status = DownloadStatus.DOWNLOADING,
                            progressPercent = computeBatchProgress(index, total, 0.05f),
                        )
                    }
                    appendLog("[DOWNLOAD] ($currentNum/$total) $safeBaseName [$ext]")

                    val tempFile = storage.createTempFile("coda_dl", ext)
                    try {
                        downloadFileWithProgress(
                            taskId = taskId,
                            url = stream.url,
                            destTempFile = tempFile,
                        ) { fraction ->
                            val pct = computeBatchProgress(index, total, 0.10f + fraction * 0.75f)
                            updateTask(taskId) { it.copy(progressPercent = pct) }
                        }

                        checkCancelled(taskId)
                        updateTask(taskId) {
                            it.copy(
                                status = DownloadStatus.TAGGING,
                                progressPercent = computeBatchProgress(index, total, 0.90f),
                            )
                        }

                        val coverBytes = finalCoverUrl?.let { downloadCoverBytesSafely(it) }
                        val tagResult = tagWriter.writeTags(
                            audioFile = tempFile,
                            title = finalTitle,
                            artist = finalArtist,
                            album = finalAlbum,
                            albumArtist = finalArtist,
                            coverBytes = coverBytes,
                        )
                        if (tagResult.isFailure) {
                            appendLog(
                                "[WARN] Tagging skipped for $fileName: ${tagResult.exceptionOrNull()?.message}",
                            )
                        }

                        val savedUriOrPath = storage.writeTaggedAudio(
                            downloadDirUri = effectiveDir,
                            fileName = fileName,
                            mimeType = mimeType,
                            tempFile = tempFile,
                        )

                        succeeded++
                        outputUris.add(savedUriOrPath)
                        val pct = computeBatchProgress(index, total, 1f)
                        updateTask(taskId) {
                            it.copy(
                                progressPercent = pct,
                                outputFilePath = savedUriOrPath,
                            )
                        }
                        appendLog("[DONE] ($currentNum/$total) Saved: $fileName")
                        _completedDownloads.tryEmit(
                            DownloadCompletionEvent.TrackCompleted(
                                taskId = taskId,
                                title = finalTitle,
                                artist = finalArtist,
                                album = finalAlbum,
                                fileUriOrPath = savedUriOrPath,
                                alreadyExisted = false,
                            ),
                        )
                    } finally {
                        runCatching { tempFile.delete() }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (trackErr: Throwable) {
                    failed++
                    lastErrorMessage = trackErr.message ?: "Download failed"
                    appendLog("[ERROR] ($currentNum/$total) $safeBaseName failed: $lastErrorMessage")
                }
            }

            val finalState = if (succeeded > 0) {
                updateTaskAndReturn(taskId) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        progressPercent = 100,
                        outputFilePath = outputUris.lastOrNull(),
                        errorMessage = if (failed > 0) "$failed of $total failed" else null,
                    )
                }
            } else {
                updateTaskAndReturn(taskId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        errorMessage = lastErrorMessage ?: "All $total track(s) failed to download",
                    )
                }
            }

            appendLog("[COMPLETE] Finished: $succeeded succeeded, $failed failed.")
            _completedDownloads.tryEmit(
                DownloadCompletionEvent.BatchCompleted(
                    taskId = taskId,
                    totalCount = total,
                    succeededCount = succeeded,
                    failedCount = failed,
                    outputUrisOrPaths = outputUris,
                    isCollection = isCollection,
                    playlistName = playlistName,
                ),
            )
            persistQueueAsync()
            finalState
        } catch (ce: CancellationException) {
            markTaskCancelled(taskId)
            throw ce
        } catch (t: Throwable) {
            val errMsg = t.message ?: "Download failed"
            appendLog("[ERROR] $errMsg")
            val failedState = updateTaskAndReturn(taskId) {
                it.copy(
                    status = DownloadStatus.FAILED,
                    errorMessage = errMsg,
                )
            }
            persistQueueAsync()
            failedState
        } finally {
            cancelActiveCalls(taskId)
            activeJobs.remove(taskId)
        }
    }

    private suspend fun enrichWithItunesIfNeeded(
        query: ResolvedTrackQuery,
        collectionCoverUrl: String? = null,
    ): ResolvedTrackQuery {
        val hasDistinctTrackCover = query.coverUrl != null && query.coverUrl != collectionCoverUrl
        if (hasDistinctTrackCover && query.album.isNotBlank() && query.artist.isNotBlank()) {
            return query
        }
        val primaryArtist = query.artist.split(',', '&').firstOrNull()?.trim().orEmpty()
        val primaryArtistLower = primaryArtist.lowercase()
        val cleanTitleOnly = query.title
            .substringBefore(" (feat.")
            .substringBefore(" [feat.")
            .trim()
        val fallbackSearch = if (primaryArtist.isNotBlank() && cleanTitleOnly.isNotBlank()) {
            "$primaryArtist $cleanTitleOnly"
        } else {
            query.searchQuery
        }

        val candidates = onlineSearchRepository.search(query.searchQuery, limit = 3)
            .getOrNull()
            .orEmpty()
            .ifEmpty {
                if (fallbackSearch != query.searchQuery) {
                    onlineSearchRepository.search(fallbackSearch, limit = 3).getOrNull().orEmpty()
                } else {
                    emptyList()
                }
            }
        val match = candidates.firstOrNull { candidate ->
            primaryArtistLower.isNotBlank() && candidate.artistName.lowercase().contains(primaryArtistLower)
        } ?: candidates.firstOrNull()
            ?: return query

        return query.copy(
            title = query.title.ifBlank { match.trackName },
            artist = query.artist.ifBlank { match.artistName },
            album = query.album.ifBlank { match.albumName },
            coverUrl = if (hasDistinctTrackCover) query.coverUrl else (match.artworkUrl ?: query.coverUrl),
            durationMs = if (query.durationMs > 0L) query.durationMs else match.durationMs,
        )
    }

    private suspend fun downloadFileWithProgress(
        taskId: String,
        url: String,
        destTempFile: File,
        onProgress: (Float) -> Unit,
    ) {
        SsrfGuard.requireSafeRemoteUrl(url)
        val firstChunkRequest = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
            .header("Range", "bytes=0-${DOWNLOAD_CHUNK_SIZE_BYTES - 1}")
            .get()
            .build()

        val firstCall = okHttpClient.newCall(firstChunkRequest)
        registerActiveCall(taskId, firstCall)

        var needsPlainFallback = false
        var parsedTotalBytes = -1L
        var firstRangeEnd = -1L
        var firstChunkBytes = 0L

        try {
            firstCall.execute().use { response ->
                when (response.code) {
                    206 -> {
                        val contentRange = parseContentRange(response.header("Content-Range"))
                        if (response.body == null) {
                            throw IOException("Empty partial audio response body")
                        }
                        if (contentRange == null || contentRange.totalBytes <= 0L || contentRange.start != 0L) {
                            needsPlainFallback = true
                        } else {
                            parsedTotalBytes = contentRange.totalBytes
                            val copied = FileChannel.open(
                                destTempFile.toPath(),
                                StandardOpenOption.CREATE,
                                StandardOpenOption.WRITE,
                                StandardOpenOption.TRUNCATE_EXISTING,
                            ).use { channel ->
                                writeStreamToChannel(
                                    taskId = taskId,
                                    response = response,
                                    channel = channel,
                                    startOffset = 0L,
                                    onChunkBytes = { delta ->
                                        firstChunkBytes += delta
                                    },
                                )
                            }
                            if (copied <= 0L) {
                                needsPlainFallback = true
                            } else {
                                // Advance from the actual number of bytes received in chunk 0.
                                firstRangeEnd = copied - 1L
                                val fraction = (copied.toFloat() / parsedTotalBytes.toFloat()).coerceIn(0f, 1f)
                                onProgress(fraction)
                            }
                        }
                    }

                    416 -> {
                        needsPlainFallback = true
                    }

                    in 200..299 -> {
                        streamResponseToFile(
                            taskId = taskId,
                            response = response,
                            destTempFile = destTempFile,
                            onProgress = onProgress,
                        )
                        return
                    }

                    else -> throw IOException("Audio download failed with HTTP ${response.code}")
                }
            }
        } finally {
            unregisterActiveCall(taskId, firstCall)
        }

        if (needsPlainFallback) {
            downloadFullStreamFallback(taskId, url, destTempFile, onProgress)
            return
        }

        val totalBytes = parsedTotalBytes
        val nextStart = firstRangeEnd + 1L
        if (nextStart >= totalBytes) {
            onProgress(1f)
            return
        }

        val totalWritten = AtomicLong(firstChunkBytes)
        val lastReportedPct = AtomicInteger(((firstChunkBytes.toFloat() / totalBytes.toFloat()) * 100f).toInt())
        val ranges = buildList {
            var cursor = nextStart
            while (cursor < totalBytes) {
                val end = minOf(totalBytes - 1L, cursor + DOWNLOAD_CHUNK_SIZE_BYTES - 1L)
                add(cursor to end)
                cursor = end + 1L
            }
        }

        FileChannel.open(
            destTempFile.toPath(),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
        ).use { channel ->
            val semaphore = Semaphore(DOWNLOAD_PARALLEL_CHUNKS)
            coroutineScope {
                ranges.map { (chunkStart, chunkEnd) ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            downloadRangeChunkWithRetry(
                                taskId = taskId,
                                url = url,
                                channel = channel,
                                rangeStart = chunkStart,
                                rangeEnd = chunkEnd,
                                totalBytes = totalBytes,
                                totalWritten = totalWritten,
                                lastReportedPct = lastReportedPct,
                                onProgress = onProgress,
                            )
                        }
                    }
                }.awaitAll()
            }
        }
        onProgress(1f)
    }

    private suspend fun downloadRangeChunkWithRetry(
        taskId: String,
        url: String,
        channel: FileChannel,
        rangeStart: Long,
        rangeEnd: Long,
        totalBytes: Long,
        totalWritten: AtomicLong,
        lastReportedPct: AtomicInteger,
        onProgress: (Float) -> Unit,
    ) {
        var cursor = rangeStart
        var attempt = 0
        while (cursor <= rangeEnd) {
            coroutineContext.ensureActive()
            checkCancelled(taskId)
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
                .header("Range", "bytes=$cursor-$rangeEnd")
                .get()
                .build()

            val call = okHttpClient.newCall(req)
            registerActiveCall(taskId, call)
            try {
                val written = call.execute().use { resp ->
                    if (resp.code != 206 && !resp.isSuccessful) {
                        throw IOException("Chunk download failed with HTTP ${resp.code} at $cursor-$rangeEnd")
                    }
                    writeStreamToChannel(
                        taskId = taskId,
                        response = resp,
                        channel = channel,
                        startOffset = cursor,
                        expectedMaxBytes = (rangeEnd - cursor) + 1L,
                        onChunkBytes = { delta ->
                            val currentTotal = totalWritten.addAndGet(delta)
                            val fraction = (currentTotal.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            val pctInt = (fraction * 100f).toInt()
                            val prev = lastReportedPct.get()
                            if ((pctInt - prev >= 2 || pctInt == 100) && lastReportedPct.compareAndSet(prev, pctInt)) {
                                onProgress(fraction)
                            }
                        },
                    )
                }
                if (written <= 0L) {
                    throw IOException("Unexpected EOF in range chunk $cursor-$rangeEnd")
                }
                cursor += written
                attempt = 0
            } catch (ce: CancellationException) {
                throw ce
            } catch (io: IOException) {
                attempt++
                if (attempt > MAX_CHUNK_RETRIES || cancelledTasks.contains(taskId)) {
                    throw io
                }
            } finally {
                unregisterActiveCall(taskId, call)
            }
        }
    }

    private suspend fun downloadFullStreamFallback(
        taskId: String,
        url: String,
        destTempFile: File,
        onProgress: (Float) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
            .get()
            .build()

        val call = okHttpClient.newCall(request)
        registerActiveCall(taskId, call)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Audio download failed with HTTP ${response.code}")
                }
                streamResponseToFile(taskId, response, destTempFile, onProgress)
            }
        } finally {
            unregisterActiveCall(taskId, call)
        }
    }

    private suspend fun streamResponseToFile(
        taskId: String,
        response: Response,
        destTempFile: File,
        onProgress: (Float) -> Unit,
    ) {
        val body = response.body ?: throw IOException("Empty audio response body")
        val contentLength = body.contentLength()
        var bytesCopied = 0L
        val buffer = ByteArray(STREAM_COPY_BUFFER_BYTES)
        var lastReportedPct = -1

        body.byteStream().use { input ->
            destTempFile.outputStream().use { output ->
                while (true) {
                    coroutineContext.ensureActive()
                    checkCancelled(taskId)
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    bytesCopied += read
                    if (contentLength > 0L) {
                        val fraction = (bytesCopied.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                        val pctInt = (fraction * 100).toInt()
                        if (pctInt - lastReportedPct >= 2 || pctInt == 100) {
                            lastReportedPct = pctInt
                            onProgress(fraction)
                        }
                    }
                }
            }
        }
        onProgress(1f)
    }

    private suspend fun writeStreamToChannel(
        taskId: String,
        response: Response,
        channel: FileChannel,
        startOffset: Long,
        expectedMaxBytes: Long = Long.MAX_VALUE,
        onChunkBytes: (Long) -> Unit,
    ): Long {
        val body = response.body ?: throw IOException("Empty response body")
        val buffer = ByteArray(STREAM_COPY_BUFFER_BYTES)
        var written = 0L
        var offset = startOffset
        body.byteStream().use { input ->
            while (written < expectedMaxBytes) {
                coroutineContext.ensureActive()
                checkCancelled(taskId)
                val maxToRead = minOf(buffer.size.toLong(), expectedMaxBytes - written).toInt()
                val read = input.read(buffer, 0, maxToRead)
                if (read == -1) break
                val byteBuf = ByteBuffer.wrap(buffer, 0, read)
                while (byteBuf.hasRemaining()) {
                    offset += channel.write(byteBuf, offset).toLong()
                }
                written += read
                onChunkBytes(read.toLong())
            }
        }
        return written
    }

    private fun registerActiveCall(taskId: String, call: Call) {
        val set = activeCalls.computeIfAbsent(taskId) { ConcurrentHashMap.newKeySet() }
        set.add(call)
        if (cancelledTasks.contains(taskId)) {
            call.cancel()
        }
    }

    private fun unregisterActiveCall(taskId: String, call: Call) {
        activeCalls[taskId]?.remove(call)
    }

    private fun cancelActiveCalls(taskId: String) {
        val calls = activeCalls.remove(taskId) ?: return
        for (call in calls) {
            runCatching { call.cancel() }
        }
    }

    private fun downloadCoverBytesSafely(coverUrl: String): ByteArray? {
        if (!SsrfGuard.isSafeRemoteUrl(coverUrl)) return null
        val upgraded = OnlineSearchRepository.upgradeItunesArtworkUrl(coverUrl)
        val request = Request.Builder()
            .url(upgraded)
            .header("User-Agent", OkHttpNewPipeDownloader.DEFAULT_USER_AGENT)
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.bytes()?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    private fun checkCancelled(taskId: String) {
        if (cancelledTasks.contains(taskId)) {
            throw CancellationException("Task $taskId was cancelled")
        }
    }

    private fun ensureTaskRegistered(taskId: String, queryOrUrl: String) {
        _downloadQueue.update { list ->
            if (list.any { it.id == taskId }) list
            else list + DownloadTaskState(
                id = taskId,
                queryOrUrl = queryOrUrl,
                title = queryOrUrl,
                status = DownloadStatus.QUEUED,
            )
        }
    }

    private fun updateTask(taskId: String, transform: (DownloadTaskState) -> DownloadTaskState) {
        _downloadQueue.update { list ->
            list.map { item -> if (item.id == taskId) transform(item) else item }
        }
    }

    private fun updateTaskAndReturn(
        taskId: String,
        transform: (DownloadTaskState) -> DownloadTaskState,
    ): DownloadTaskState {
        var result: DownloadTaskState? = null
        _downloadQueue.update { list ->
            list.map { item ->
                if (item.id == taskId) {
                    transform(item).also { result = it }
                } else {
                    item
                }
            }
        }
        return result ?: DownloadTaskState(id = taskId, queryOrUrl = "")
    }

    private fun appendLog(rawLine: String) {
        val clean = if (rawLine.contains('\r')) {
            rawLine.split('\r').lastOrNull()?.trim().orEmpty()
        } else {
            rawLine.trim()
        }
        if (clean.isEmpty()) return
        _logs.update { current ->
            (current + clean).takeLast(MAX_LOG_LINES)
        }
    }

    private suspend fun restorePersistedQueue() {
        persistenceMutex.withLock {
            val rawQueue = runCatching { appStateKvDao.getValue(KV_QUEUE_KEY) }.getOrNull()
            val restored = rawQueue?.let {
                runCatching { json.decodeFromString<List<DownloadTaskState>>(it) }.getOrNull()
            }.orEmpty()
            val rawDirs = runCatching { appStateKvDao.getValue(KV_TASK_DIRS_KEY) }.getOrNull()
            val restoredDirs = rawDirs?.let {
                runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull()
            }.orEmpty()

            for ((id, dir) in restoredDirs) {
                if (dir.isNotBlank()) {
                    taskDirMap.putIfAbsent(id, dir)
                }
            }
            if (restored.isEmpty()) return

            val normalized = restored.map { item ->
                if (!isTerminal(item.status) && item.status != DownloadStatus.QUEUED) {
                    item.copy(status = DownloadStatus.FAILED, errorMessage = "Interrupted before completion")
                } else {
                    item
                }
            }
            _downloadQueue.update { current ->
                if (current.isEmpty()) {
                    normalized
                } else {
                    val currentIds = current.mapTo(HashSet()) { it.id }
                    val missing = normalized.filter { it.id !in currentIds }
                    (missing + current).takeLast(MAX_PERSISTED_TASKS)
                }
            }
        }
    }

    internal suspend fun awaitRestored() {
        restoreJob.join()
    }

    private fun persistQueueAsync() {
        repoScope.launch {
            restoreJob.join()
            persistenceMutex.withLock {
                runCatching {
                    val snapshot = _downloadQueue.value.takeLast(MAX_PERSISTED_TASKS)
                    val activeIds = snapshot.mapTo(HashSet()) { it.id }
                    val dirSnapshot = taskDirMap.entries
                        .filter { it.key in activeIds && it.value.isNotBlank() }
                        .associate { it.key to it.value }
                    val nowSec = System.currentTimeMillis() / 1000L
                    appStateKvDao.upsertValue(
                        AppStateKvEntity(
                            key = KV_QUEUE_KEY,
                            value = json.encodeToString(snapshot),
                            updatedAt = nowSec,
                        ),
                    )
                    appStateKvDao.upsertValue(
                        AppStateKvEntity(
                            key = KV_TASK_DIRS_KEY,
                            value = json.encodeToString(dirSnapshot),
                            updatedAt = nowSec,
                        ),
                    )
                }
            }
        }
    }

    companion object {
        private const val KV_QUEUE_KEY = "downloader_queue_v1"
        private const val KV_TASK_DIRS_KEY = "downloader_task_dirs_v1"
        private const val MAX_LOG_LINES = 150
        private const val MAX_PERSISTED_TASKS = 100
        internal const val DOWNLOAD_CHUNK_SIZE_BYTES = 512L * 1024L
        internal const val DOWNLOAD_PARALLEL_CHUNKS = 4
        private const val MAX_CHUNK_RETRIES = 2
        private const val STREAM_COPY_BUFFER_BYTES = 64 * 1024
        private val CONTENT_RANGE_REGEX = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

        internal data class ParsedContentRange(
            val start: Long,
            val end: Long,
            val totalBytes: Long,
        )

        internal fun parseContentRange(header: String?): ParsedContentRange? {
            if (header.isNullOrBlank()) return null
            val match = CONTENT_RANGE_REGEX.find(header.trim()) ?: return null
            val start = match.groupValues[1].toLongOrNull() ?: return null
            val end = match.groupValues[2].toLongOrNull() ?: return null
            val total = match.groupValues[3].toLongOrNull() ?: -1L
            if (end < start) return null
            return ParsedContentRange(start = start, end = end, totalBytes = total)
        }

        internal fun computeBatchProgress(index: Int, total: Int, trackFraction: Float): Int {
            if (total <= 0) return 100
            val clamped = trackFraction.coerceIn(0f, 1f)
            val progress = 15f + ((index + clamped) / total.toFloat()) * 85f
            return progress.toInt().coerceIn(0, 100)
        }

        internal fun isTerminal(status: DownloadStatus): Boolean =
            status == DownloadStatus.COMPLETED ||
                status == DownloadStatus.FAILED ||
                status == DownloadStatus.CANCELLED

        internal fun normalizeAudioExtension(rawSuffix: String): String {
            val clean = rawSuffix.trim().trimStart('.').lowercase()
            return when (clean) {
                "m4a", "mp4", "aac" -> "m4a"
                "mp3" -> "mp3"
                "opus" -> "opus"
                "ogg", "oga" -> "ogg"
                "webm", "webma" -> "webm"
                else -> "m4a"
            }
        }

        internal fun normalizeAudioMimeType(ext: String, rawMime: String): String {
            val baseMime = rawMime.substringBefore(';').trim().lowercase()
            if (baseMime.isNotBlank()) return baseMime
            return when (ext) {
                "m4a" -> "audio/mp4"
                "mp3" -> "audio/mpeg"
                "opus" -> "audio/opus"
                "ogg" -> "audio/ogg"
                "webm" -> "audio/webm"
                else -> "audio/mp4"
            }
        }
    }
}

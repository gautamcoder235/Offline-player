package com.coda.player.core.library

import android.content.Context
import com.coda.player.core.database.dao.LibraryDao
import com.coda.player.core.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Batch-throttled iTunes cover art enricher (10 tracks, 60ms throttle) with local disk cache
 * in `filesDir/covers/{id}.(jpg|png)` and `.none` miss sentinels to avoid repeat lookups.
 */
@Singleton
class CoverArtEnricher private constructor(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val libraryDao: LibraryDao,
    private val searchBaseUrl: String,
    private val throttleMs: Long,
) {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @LibraryHttpClient okHttpClient: OkHttpClient,
        libraryDao: LibraryDao,
    ) : this(
        context = context,
        okHttpClient = okHttpClient,
        libraryDao = libraryDao,
        searchBaseUrl = ITUNES_SEARCH_URL,
        throttleMs = DEFAULT_THROTTLE_MS,
    )

    internal constructor(
        context: Context,
        okHttpClient: OkHttpClient,
        libraryDao: LibraryDao,
        searchBaseUrl: String = ITUNES_SEARCH_URL,
        throttleMs: Long = DEFAULT_THROTTLE_MS,
        @Suppress("UNUSED_PARAMETER") testMarker: Boolean = true,
    ) : this(
        context = context,
        okHttpClient = okHttpClient,
        libraryDao = libraryDao,
        searchBaseUrl = searchBaseUrl,
        throttleMs = throttleMs,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val coversDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    /**
     * Fetches and caches cover art for tracks missing `coverArt` in batches of 10 with 60ms throttling.
     * Returns a map of `trackId -> localCoverPath` for newly resolved covers.
     */
    suspend fun enrichMissingCovers(
        tracks: List<Track>,
        onBatchUpdated: suspend (Map<String, String>) -> Unit = {},
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val missing = tracks.filter { it.coverArt.isNullOrBlank() }
        if (missing.isEmpty()) return@withContext emptyMap()

        val allResolved = LinkedHashMap<String, String>()
        val pendingBatch = LinkedHashMap<String, String>()

        for (track in missing) {
            currentCoroutineContext().ensureActive()
            val resolvedPath = fetchCoverArt(track)
            if (resolvedPath != null) {
                allResolved[track.id] = resolvedPath
                pendingBatch[track.id] = resolvedPath
                libraryDao.updateCoverArt(track.id, resolvedPath)
                if (pendingBatch.size >= BATCH_SIZE) {
                    onBatchUpdated(pendingBatch.toMap())
                    pendingBatch.clear()
                }
            }
            if (throttleMs > 0L) {
                delay(throttleMs)
            }
        }

        if (pendingBatch.isNotEmpty()) {
            onBatchUpdated(pendingBatch.toMap())
            pendingBatch.clear()
        }

        allResolved
    }

    /**
     * Resolves cover art for a single [track], checking disk cache and `.none` miss sentinel first,
     * then querying iTunes Search API and upgrading `100x100` artwork URLs to `600x600bb`.
     */
    suspend fun fetchCoverArt(track: Track): String? = withContext(Dispatchers.IO) {
        val dir = coversDir
        val trackId = track.id
        val term = coverSearchTerm(track.artist, track.title)
        val termHash = deterministicId(term)

        // 1. Existing cached cover for trackId or termHash
        findCachedImage(dir, trackId)?.let { return@withContext it.absolutePath }
        findCachedImage(dir, termHash)?.let { existing ->
            val copied = copyToTrackCover(dir, trackId, existing)
            return@withContext copied.absolutePath
        }

        // 2. Existing miss sentinel (.none) -> do not repeat network lookup
        if (File(dir, "$trackId.none").isFile || File(dir, "$termHash.none").isFile) {
            return@withContext null
        }

        if (term.isBlank()) {
            writeMissSentinel(dir, trackId, termHash)
            return@withContext null
        }

        val knownArtist = if (track.artist.contains("unknown", ignoreCase = true)) {
            ""
        } else {
            track.artist.trim()
        }

        // 3. Query iTunes Search API with primary term; never fall back to blind title-only when artist is known.
        val primaryOutcome = searchAndCacheItunes(dir, trackId, termHash, term, knownArtist)
        if (primaryOutcome is LookupOutcome.Found) {
            return@withContext primaryOutcome.path
        }

        var hadNetworkError = primaryOutcome is LookupOutcome.NetworkError
        val cleanTitle = track.title
            .substringBefore('(')
            .substringBefore('[')
            .trim()
        val fallbackQuery = when {
            knownArtist.isNotEmpty() && cleanTitle.isNotBlank() && cleanTitle != track.title.trim() ->
                "$knownArtist $cleanTitle"
            knownArtist.isEmpty() && cleanTitle.isNotBlank() && cleanTitle != term ->
                cleanTitle
            else -> null
        }
        if (fallbackQuery != null && fallbackQuery != term) {
            val fallbackOutcome = searchAndCacheItunes(dir, trackId, termHash, fallbackQuery, knownArtist)
            if (fallbackOutcome is LookupOutcome.Found) {
                return@withContext fallbackOutcome.path
            }
            hadNetworkError = hadNetworkError || (fallbackOutcome is LookupOutcome.NetworkError)
        }

        if (!hadNetworkError) {
            writeMissSentinel(dir, trackId, termHash)
        }
        null
    }

    private sealed interface LookupOutcome {
        data class Found(val path: String) : LookupOutcome
        data object NotFound : LookupOutcome
        data object NetworkError : LookupOutcome
    }

    private fun searchAndCacheItunes(
        dir: File,
        trackId: String,
        termHash: String,
        query: String,
        expectedArtist: String,
    ): LookupOutcome {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val searchUrl = "$searchBaseUrl?term=$encoded&media=music&limit=5"
        val request = Request.Builder().url(searchUrl).get().build()

        val bodyString = try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return if (response.code in 500..599) LookupOutcome.NetworkError else LookupOutcome.NotFound
                }
                response.body?.string()
            }
        } catch (_: Exception) {
            return LookupOutcome.NetworkError
        } ?: return LookupOutcome.NotFound

        val parsed = runCatching { json.decodeFromString<ItunesSearchResponse>(bodyString) }.getOrNull()
            ?: return LookupOutcome.NotFound
        val matchingResult = parsed.results.firstOrNull { item ->
            !item.artworkUrl100.isNullOrBlank() &&
                (expectedArtist.isEmpty() || item.artistName.isNullOrBlank() || hasArtistTokenOverlap(expectedArtist, item.artistName))
        } ?: return LookupOutcome.NotFound
        val rawArtUrl = matchingResult.artworkUrl100?.takeIf { it.isNotBlank() }
            ?: return LookupOutcome.NotFound

        val highResUrl = upgradeArtworkUrl(rawArtUrl)
        val imgRequest = Request.Builder().url(highResUrl).get().build()
        val imgBytes = try {
            okHttpClient.newCall(imgRequest).execute().use { imgResponse ->
                if (!imgResponse.isSuccessful) return LookupOutcome.NetworkError
                imgResponse.body?.bytes()
            }
        } catch (_: Exception) {
            return LookupOutcome.NetworkError
        } ?: return LookupOutcome.NetworkError

        if (imgBytes.isEmpty()) return LookupOutcome.NotFound

        val isPng = imgBytes.size >= 4 &&
            imgBytes[0] == 0x89.toByte() &&
            imgBytes[1] == 0x50.toByte() &&
            imgBytes[2] == 0x4E.toByte() &&
            imgBytes[3] == 0x47.toByte()
        val ext = if (isPng) "png" else "jpg"

        val target = File(dir, "$trackId.$ext")
        target.writeBytes(imgBytes)
        if (termHash != trackId) {
            runCatching { File(dir, "$termHash.$ext").writeBytes(imgBytes) }
        }
        return LookupOutcome.Found(target.absolutePath)
    }

    private fun findCachedImage(dir: File, id: String): File? {
        val jpg = File(dir, "$id.jpg")
        if (jpg.isFile && jpg.length() > 0L) return jpg
        val png = File(dir, "$id.png")
        if (png.isFile && png.length() > 0L) return png
        return null
    }

    private fun copyToTrackCover(dir: File, trackId: String, source: File): File {
        val target = File(dir, "$trackId.${source.extension}")
        if (!target.exists() || target.length() == 0L) {
            runCatching { source.copyTo(target, overwrite = true) }
        }
        return if (target.isFile && target.length() > 0L) target else source
    }

    private fun writeMissSentinel(dir: File, trackId: String, termHash: String) {
        runCatching { File(dir, "$trackId.none").writeText("") }
        if (termHash != trackId) {
            runCatching { File(dir, "$termHash.none").writeText("") }
        }
    }

    @Serializable
    private data class ItunesSearchResponse(
        @SerialName("results")
        val results: List<ItunesResultItem> = emptyList(),
    )

    @Serializable
    private data class ItunesResultItem(
        @SerialName("artworkUrl100")
        val artworkUrl100: String? = null,
        @SerialName("artistName")
        val artistName: String? = null,
    )

    companion object {
        const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
        const val BATCH_SIZE = 10
        const val DEFAULT_THROTTLE_MS = 60L

        internal fun hasArtistTokenOverlap(expectedArtist: String, candidateArtist: String): Boolean {
            val expectedNorm = expectedArtist.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
            val candNorm = candidateArtist.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").trim()
            if (expectedNorm.isEmpty() || candNorm.isEmpty()) return false
            if (expectedNorm == candNorm || candNorm.contains(expectedNorm) || expectedNorm.contains(candNorm)) {
                return true
            }
            val expectedTokens = expectedNorm.split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()
            val candTokens = candNorm.split(Regex("""\s+""")).filter { it.length >= 2 }.toSet()
            if (expectedTokens.isEmpty() || candTokens.isEmpty()) {
                return expectedNorm == candNorm
            }
            return expectedTokens.any { it in candTokens }
        }

        internal fun upgradeArtworkUrl(url: String): String {
            return if (url.contains("100x100bb")) {
                url.replace("100x100bb", "600x600bb")
            } else {
                url.replace("100x100", "600x600bb")
            }
        }
    }
}
